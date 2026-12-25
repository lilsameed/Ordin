package com.example.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.model.TimetableData
import com.example.model.UserProfile
import com.example.parser.TeacherNormalizer
import com.example.storage.CampusNoticeRepository
import com.example.storage.ExamRepository
import com.example.storage.HolidayRepository
import com.example.storage.local.TimetableCacheMapper
import com.example.storage.local.TimetableDatabase
import com.example.util.ExamScheduleEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Coordinates loading offline-cached schedule/exam/holiday/notice state, rendering
 * responsive Compact (4x2) or Expanded (4x4) Dark/Light RemoteViews, and scheduling
 * boundary refreshes for all pinned Ordin Home Screen Widgets.
 */
object OrdinWidgetUpdater {

    private const val EXPANDED_MIN_HEIGHT_DP = 175
    private const val REFRESH_ALARM_REQUEST_CODE = 74011
    private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun updateAllAsync(context: Context) {
        val appContext = context.applicationContext
        widgetScope.launch {
            try {
                updateAllSync(appContext)
            } catch (_: Exception) {
                // Never crash caller on widget update failure
            }
        }
    }

    suspend fun updateAllSync(context: Context, specificWidgetIds: IntArray? = null) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext)
        val widgetIds = specificWidgetIds ?: manager.getAppWidgetIds(
            ComponentName(appContext, OrdinWidgetProvider::class.java)
        )
        if (widgetIds.isEmpty()) {
            cancelScheduledRefresh(appContext)
            return
        }

        val snapshot = loadCurrentSnapshot(appContext)
        val isDark = resolveIsDarkTheme(appContext)

        for (widgetId in widgetIds) {
            val options = manager.getAppWidgetOptions(widgetId)
            val isExpanded = isExpandedWidget(options)
            val views = buildRemoteViews(appContext, snapshot, isDark, isExpanded)
            manager.updateAppWidget(widgetId, views)
        }

        scheduleNextRefresh(appContext, snapshot.nextRefreshAtMillis)
    }

    fun hasPinnedWidgets(context: Context): Boolean {
        return try {
            val manager = AppWidgetManager.getInstance(context.applicationContext)
            val ids = manager.getAppWidgetIds(
                ComponentName(context.applicationContext, OrdinWidgetProvider::class.java)
            )
            ids.isNotEmpty()
        } catch (_: Exception) {
            false
        }
    }

    fun isPinSupported(context: Context): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && try {
            AppWidgetManager.getInstance(context.applicationContext).isRequestPinAppWidgetSupported
        } catch (_: Exception) {
            false
        }
    }

    fun requestPinWidget(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return try {
            val manager = AppWidgetManager.getInstance(context.applicationContext)
            if (!manager.isRequestPinAppWidgetSupported) return false
            val provider = ComponentName(context.applicationContext, OrdinWidgetProvider::class.java)
            val callbackIntent = Intent(context.applicationContext, OrdinWidgetProvider::class.java).apply {
                action = OrdinWidgetProvider.ACTION_REFRESH
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val successCallback = PendingIntent.getBroadcast(
                context.applicationContext,
                74012,
                callbackIntent,
                flags
            )
            manager.requestPinAppWidget(provider, null, successCallback)
        } catch (_: Exception) {
            false
        }
    }

    fun resolveIsDarkTheme(context: Context): Boolean {
        val prefs = context.getSharedPreferences("tu_timetable_prefs", Context.MODE_PRIVATE)
        return when (prefs.getString("theme_override", "dark") ?: "dark") {
            "light" -> false
            "system" -> {
                val nightFlags = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                nightFlags == Configuration.UI_MODE_NIGHT_YES
            }
            else -> true
        }
    }

    private fun isExpandedWidget(options: Bundle?): Boolean {
        if (options == null) return false
        val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        val maxHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
        return minHeight >= EXPANDED_MIN_HEIGHT_DP || maxHeight >= 240
    }

    private suspend fun loadCurrentSnapshot(context: Context): OrdinWidgetSnapshot {
        val prefs = context.getSharedPreferences("tu_timetable_prefs", Context.MODE_PRIVATE)
        val profile = readProfileFromPrefs(prefs)

        val timetable: TimetableData? = try {
            val dao = TimetableDatabase.getInstance(context).timetableCacheDao()
            val meta = dao.getMeta()
            val classes = dao.getClasses()
            if (meta != null && classes.isNotEmpty()) {
                val slots = dao.getTimeSlots()
                val lectures = dao.getAllLectures()
                TimetableCacheMapper.toTimetableData(meta, slots, classes, lectures)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }

        val teacherIndex = timetable?.let { TeacherNormalizer.buildTeacherIndex(it, it.meta.department) }

        val examRepo = ExamRepository(context).apply { initialize() }
        val holidayRepo = HolidayRepository(context).apply { initialize() }
        val noticeRepo = CampusNoticeRepository(context).apply { initialize() }

        return WidgetStateBuilder.build(
            timetable = timetable,
            teacherIndex = teacherIndex,
            profile = profile,
            examDateSheet = examRepo.examDateSheet.value,
            classesContinueDuringExams = examRepo.classesContinueDuringExams.value,
            holidays = holidayRepo.holidays.value,
            campusNotice = noticeRepo.notice.value,
            nowMillis = ExamScheduleEngine.nowMillis()
        )
    }

    private fun readProfileFromPrefs(prefs: android.content.SharedPreferences): UserProfile? {
        val role = prefs.getString("profile_role", null) ?: return null
        return when (role) {
            "student" -> {
                val dept = prefs.getString("student_department", null) ?: return null
                val code = prefs.getString("student_program_code", null) ?: return null
                val name = prefs.getString("student_program_name", null) ?: return null
                val sem = prefs.getInt("student_semester", -1)
                val shift = prefs.getString("student_shift", null) ?: return null
                val section = prefs.getString("student_section", null)
                if (sem == -1) return null
                UserProfile.Student(
                    department = dept,
                    programCode = code,
                    programName = name,
                    semester = sem,
                    shift = shift,
                    section = section
                )
            }
            "teacher" -> {
                val dept = prefs.getString("teacher_department", "Faculty of Computing") ?: "Faculty of Computing"
                val name = prefs.getString("teacher_name", null) ?: return null
                val key = prefs.getString("teacher_key", null) ?: return null
                UserProfile.Teacher(
                    department = dept,
                    teacherName = name,
                    teacherKey = key
                )
            }
            else -> null
        }
    }

    internal fun buildRemoteViews(
        context: Context,
        snapshot: OrdinWidgetSnapshot,
        isDark: Boolean,
        isExpanded: Boolean
    ): RemoteViews {
        val layoutRes = when {
            isExpanded && isDark -> R.layout.widget_ordin_expanded_dark
            isExpanded && !isDark -> R.layout.widget_ordin_expanded_light
            !isExpanded && isDark -> R.layout.widget_ordin_compact_dark
            else -> R.layout.widget_ordin_compact_light
        }
        val views = RemoteViews(context.packageName, layoutRes)

        // Header
        views.setTextViewText(R.id.widget_header_title, snapshot.headerTitle)
        views.setTextViewText(R.id.widget_header_date, snapshot.dateLabel)

        // Tap anywhere on widget -> open Ordin
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val launchPending = PendingIntent.getActivity(
            context,
            74010,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, launchPending)

        // Tap refresh button -> immediate refresh
        val refreshIntent = Intent(context, OrdinWidgetProvider::class.java).apply {
            action = OrdinWidgetProvider.ACTION_REFRESH
        }
        val refreshPending = PendingIntent.getBroadcast(
            context,
            74013,
            refreshIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPending)

        // Campus Notice Banner
        if (!snapshot.campusNoticeText.isNullOrBlank()) {
            views.setViewVisibility(R.id.widget_notice_container, View.VISIBLE)
            views.setTextViewText(R.id.widget_notice_text, snapshot.campusNoticeText)
        } else {
            views.setViewVisibility(R.id.widget_notice_container, View.GONE)
        }

        // Hero card
        val heroBgRes = when {
            snapshot.isHeroHighlighted -> R.drawable.widget_hero_sand
            isDark -> R.drawable.widget_hero_surface_dark
            else -> R.drawable.widget_hero_surface_light
        }
        views.setInt(R.id.widget_hero_card, "setBackgroundResource", heroBgRes)

        if (snapshot.isHeroHighlighted) {
            val inkPrimary = Color.parseColor("#0A0A0A")
            val inkSecondary = Color.parseColor("#2B2820")
            views.setInt(R.id.widget_hero_badge, "setBackgroundResource", R.drawable.widget_pill_light)
            views.setTextColor(R.id.widget_hero_badge, Color.parseColor("#F2F1ED"))
            views.setTextColor(R.id.widget_hero_status, inkSecondary)
            views.setTextColor(R.id.widget_hero_title, inkPrimary)
            views.setTextColor(R.id.widget_hero_subtitle, inkSecondary)
            views.setTextColor(R.id.widget_hero_time, inkPrimary)
            views.setTextColor(R.id.widget_hero_room, inkPrimary)
        } else if (isDark) {
            views.setInt(R.id.widget_hero_badge, "setBackgroundResource", R.drawable.widget_pill_dark)
            views.setTextColor(R.id.widget_hero_badge, Color.parseColor("#BEB7A4"))
            views.setTextColor(R.id.widget_hero_status, Color.parseColor("#B0AA9A"))
            views.setTextColor(R.id.widget_hero_title, Color.parseColor("#EDEDED"))
            views.setTextColor(R.id.widget_hero_subtitle, Color.parseColor("#B0AA9A"))
            views.setTextColor(R.id.widget_hero_time, Color.parseColor("#EDEDED"))
            views.setTextColor(R.id.widget_hero_room, Color.parseColor("#EDEDED"))
        } else {
            views.setInt(R.id.widget_hero_badge, "setBackgroundResource", R.drawable.widget_pill_light)
            views.setTextColor(R.id.widget_hero_badge, Color.parseColor("#F2F1ED"))
            views.setTextColor(R.id.widget_hero_status, Color.parseColor("#5F5B51"))
            views.setTextColor(R.id.widget_hero_title, Color.parseColor("#0A0A0A"))
            views.setTextColor(R.id.widget_hero_subtitle, Color.parseColor("#5F5B51"))
            views.setTextColor(R.id.widget_hero_time, Color.parseColor("#0A0A0A"))
            views.setTextColor(R.id.widget_hero_room, Color.parseColor("#0A0A0A"))
        }

        views.setTextViewText(R.id.widget_hero_badge, snapshot.badge)
        views.setTextViewText(R.id.widget_hero_status, snapshot.statusText)
        views.setTextViewText(R.id.widget_hero_title, snapshot.heroTitle)

        if (snapshot.heroSubtitle.isNotBlank()) {
            views.setViewVisibility(R.id.widget_hero_subtitle, View.VISIBLE)
            views.setTextViewText(R.id.widget_hero_subtitle, snapshot.heroSubtitle)
        } else {
            views.setViewVisibility(R.id.widget_hero_subtitle, View.GONE)
        }

        if (snapshot.heroTime.isNotBlank() || snapshot.heroRoom.isNotBlank()) {
            views.setViewVisibility(R.id.widget_hero_meta_row, View.VISIBLE)
            views.setTextViewText(R.id.widget_hero_time, snapshot.heroTime)
            views.setTextViewText(R.id.widget_hero_room, snapshot.heroRoom)
        } else {
            views.setViewVisibility(R.id.widget_hero_meta_row, View.GONE)
        }

        // Expanded 4x4 upcoming rows
        if (isExpanded) {
            if (snapshot.upcomingRows.isNotEmpty()) {
                views.setViewVisibility(R.id.widget_upcoming_section, View.VISIBLE)
                views.setTextViewText(
                    R.id.widget_upcoming_heading,
                    snapshot.upcomingHeading.ifBlank { "UP NEXT" }
                )

                val rowSpecs = listOf(
                    RowIds(R.id.widget_row_1, R.id.widget_row_1_title, R.id.widget_row_1_meta, R.id.widget_row_1_time),
                    RowIds(R.id.widget_row_2, R.id.widget_row_2_title, R.id.widget_row_2_meta, R.id.widget_row_2_time),
                    RowIds(R.id.widget_row_3, R.id.widget_row_3_title, R.id.widget_row_3_meta, R.id.widget_row_3_time),
                    RowIds(R.id.widget_row_4, R.id.widget_row_4_title, R.id.widget_row_4_meta, R.id.widget_row_4_time)
                )
                rowSpecs.forEachIndexed { idx, spec ->
                    val item = snapshot.upcomingRows.getOrNull(idx)
                    if (item != null) {
                        views.setViewVisibility(spec.container, View.VISIBLE)
                        views.setTextViewText(spec.title, item.title)
                        if (item.meta.isNotBlank()) {
                            views.setViewVisibility(spec.meta, View.VISIBLE)
                            views.setTextViewText(spec.meta, item.meta)
                        } else {
                            views.setViewVisibility(spec.meta, View.GONE)
                        }
                        views.setTextViewText(spec.time, item.time)
                    } else {
                        views.setViewVisibility(spec.container, View.GONE)
                    }
                }
            } else {
                views.setViewVisibility(R.id.widget_upcoming_section, View.GONE)
            }
        }

        return views
    }

    private data class RowIds(
        val container: Int,
        val title: Int,
        val meta: Int,
        val time: Int
    )

    private fun scheduleNextRefresh(context: Context, triggerAtMillis: Long) {
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, OrdinWidgetProvider::class.java).apply {
                action = OrdinWidgetProvider.ACTION_REFRESH
            }
            val pending = PendingIntent.getBroadcast(
                context,
                REFRESH_ALARM_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val safeTrigger = maxOf(triggerAtMillis, System.currentTimeMillis() + 60_000L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC, safeTrigger, pending)
            } else {
                alarmManager.set(AlarmManager.RTC, safeTrigger, pending)
            }
        } catch (_: Exception) {
            // Safe fallback if system restricts alarms
        }
    }

    fun cancelScheduledRefresh(context: Context) {
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, OrdinWidgetProvider::class.java).apply {
                action = OrdinWidgetProvider.ACTION_REFRESH
            }
            val pending = PendingIntent.getBroadcast(
                context,
                REFRESH_ALARM_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pending != null) {
                alarmManager.cancel(pending)
            }
        } catch (_: Exception) {}
    }
}
