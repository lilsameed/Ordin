package com.example.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.model.TimetableData
import com.example.model.UserProfile
import com.example.notifications.NotificationHelper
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

enum class WidgetLayoutMode {
    TINY_2X1,
    WIDE_SHORT_4X1,
    MEDIUM_4X2,
    TALL_NARROW,
    LARGE,
    CENTERED,
    CENTERED_TINY
}

data class WidgetLayoutPlan(
    val mode: WidgetLayoutMode,
    val visibleRowCount: Int,
    val overflowCount: Int
)

/**
 * Coordinates loading offline-cached schedule/exam/holiday/notice state, computing an exact
 * zero-clip responsive layout plan from the widget's live width & height (2x1 up to max size),
 * rendering flat Dark/Light RemoteViews, and scheduling automatic refreshes.
 */
object OrdinWidgetUpdater {

    private const val REFRESH_ALARM_REQUEST_CODE = 74011
    private const val MIDNIGHT_ALARM_REQUEST_CODE = 74014
    private const val DEFAULT_WIDGET_WIDTH_DP = 280
    private const val DEFAULT_WIDGET_HEIGHT_DP = 175
    private const val NARROW_WIDTH_BREAKPOINT_DP = 210
    private const val SHORT_HEIGHT_BREAKPOINT_DP = 105
    private const val MEDIUM_MAX_HEIGHT_DP = 205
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

    suspend fun updateAllSync(
        context: Context,
        specificWidgetIds: IntArray? = null,
        optionsOverrides: Map<Int, Bundle> = emptyMap()
    ) {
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
        val isLandscape = appContext.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        for (widgetId in widgetIds) {
            val options = optionsOverrides[widgetId] ?: manager.getAppWidgetOptions(widgetId)
            val views = buildResponsiveRemoteViewsForOptions(appContext, snapshot, isDark, options, isLandscape)
            manager.updateAppWidget(widgetId, views)
        }

        val now = ExamScheduleEngine.nowMillis()
        scheduleNextRefresh(appContext, snapshot.nextRefreshAtMillis)
        scheduleMidnightRefresh(appContext, WidgetStateBuilder.computeNextMidnightMillis(now))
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

    private fun buildResponsiveRemoteViewsForOptions(
        context: Context,
        snapshot: OrdinWidgetSnapshot,
        isDark: Boolean,
        options: Bundle?,
        isLandscape: Boolean
    ): RemoteViews {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && options != null) {
            val sizes = extractAppWidgetSizes(options)
            if (sizes.isNotEmpty()) {
                val uniqueSizes = sizes.filter { it.width > 0f && it.height > 0f }
                if (uniqueSizes.size >= 2) {
                    val viewMapping = linkedMapOf<SizeF, RemoteViews>()
                    for (sz in uniqueSizes) {
                        viewMapping[sz] = buildRemoteViews(
                            context = context,
                            snapshot = snapshot,
                            isDark = isDark,
                            availWidthDp = sz.width.toInt(),
                            availHeightDp = sz.height.toInt()
                        )
                    }
                    return RemoteViews(viewMapping)
                } else if (uniqueSizes.size == 1) {
                    val only = uniqueSizes.first()
                    return buildRemoteViews(
                        context = context,
                        snapshot = snapshot,
                        isDark = isDark,
                        availWidthDp = only.width.toInt(),
                        availHeightDp = only.height.toInt()
                    )
                }
            }
        }
        val (widthDp, heightDp) = resolveWidgetSizeDp(options, isLandscape)
        return buildRemoteViews(context, snapshot, isDark, widthDp, heightDp)
    }

    @Suppress("DEPRECATION")
    private fun extractAppWidgetSizes(options: Bundle): List<SizeF> {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
                    ?: emptyList()
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                    ?: emptyList()
            } else {
                emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    internal fun resolveWidgetSizeDp(
        options: Bundle?,
        isLandscape: Boolean = false
    ): Pair<Int, Int> {
        if (options == null) return Pair(DEFAULT_WIDGET_WIDTH_DP, DEFAULT_WIDGET_HEIGHT_DP)
        val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
        val maxWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
        val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
        val maxHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)

        // Android convention:
        // Portrait uses MIN_WIDTH x MAX_HEIGHT; Landscape uses MAX_WIDTH x MIN_HEIGHT.
        val rawWidth = if (isLandscape) {
            if (maxWidth > 0) maxWidth else minWidth
        } else {
            if (minWidth > 0) minWidth else maxWidth
        }
        val rawHeight = if (isLandscape) {
            if (minHeight > 0) minHeight else maxHeight
        } else {
            if (maxHeight > 0) maxHeight else minHeight
        }

        val widthDp = if (rawWidth > 0) rawWidth else DEFAULT_WIDGET_WIDTH_DP
        val heightDp = if (rawHeight > 0) rawHeight else DEFAULT_WIDGET_HEIGHT_DP
        return Pair(widthDp, heightDp)
    }

    /**
     * Pure, deterministic responsive planner mapping live widget width & height (dp) to one of the
     * dedicated flat layouts, guaranteeing zero clipped rows and zero empty headings.
     */
    fun computeWidgetLayoutPlan(
        snapshot: OrdinWidgetSnapshot,
        availWidthDp: Int,
        availHeightDp: Int
    ): WidgetLayoutPlan {
        val safeWidth = availWidthDp.coerceAtLeast(100)
        val safeHeight = availHeightDp.coerceAtLeast(40)

        // 1. Nothing left / holiday / weekend / setup -> centred message with next date
        if (snapshot.isCenteredState) {
            val mode = if (safeHeight < SHORT_HEIGHT_BREAKPOINT_DP) {
                WidgetLayoutMode.CENTERED_TINY
            } else {
                WidgetLayoutMode.CENTERED
            }
            return WidgetLayoutPlan(mode = mode, visibleRowCount = 0, overflowCount = 0)
        }

        val totalRows = snapshot.upcomingRows.size.coerceAtMost(WidgetStateBuilder.MAX_UPCOMING_ROWS)

        // 2. Very small (2x1): subject, time and room only; refresh icon hidden
        if (safeWidth < NARROW_WIDTH_BREAKPOINT_DP && safeHeight < SHORT_HEIGHT_BREAKPOINT_DP) {
            return WidgetLayoutPlan(
                mode = WidgetLayoutMode.TINY_2X1,
                visibleRowCount = 0,
                overflowCount = 0
            )
        }

        // 3. Wide and short (4x1): time left, subject & teacher middle, room right + refresh icon
        if (safeWidth >= NARROW_WIDTH_BREAKPOINT_DP && safeHeight < SHORT_HEIGHT_BREAKPOINT_DP) {
            return WidgetLayoutPlan(
                mode = WidgetLayoutMode.WIDE_SHORT_4X1,
                visibleRowCount = 0,
                overflowCount = 0
            )
        }

        // 4. Tall and narrow (2x3 or more): header + stacked list with time above each subject
        if (safeWidth < NARROW_WIDTH_BREAKPOINT_DP && safeHeight >= SHORT_HEIGHT_BREAKPOINT_DP) {
            if (totalRows == 0) {
                return WidgetLayoutPlan(
                    mode = WidgetLayoutMode.TALL_NARROW,
                    visibleRowCount = 0,
                    overflowCount = 0
                )
            }
            val rootPadDp = 28
            val headerAndDividerDp = 48
            val heroTitleWidthDp = (safeWidth - 40).coerceAtLeast(70)
            val heroCharsPerLine = (heroTitleWidthDp / 7.2f).toInt().coerceAtLeast(10)
            val heroTitleLines = if (snapshot.heroTitle.length > heroCharsPerLine) 2 else 1
            val heroSubtitlePresent = snapshot.heroRoom.isNotBlank() || snapshot.statusText.isNotBlank()
            val heroDp = 14 + // time line
                (heroTitleLines * 17) +
                (if (heroSubtitlePresent) 16 else 0) +
                (if (snapshot.progressPercent != null) 9 else 0)
            val sectionDividerDp = 13
            val safetyMarginDp = 6
            val remainingDp = safeHeight - rootPadDp - headerAndDividerDp - heroDp - sectionDividerDp - safetyMarginDp

            if (remainingDp <= 0) {
                return WidgetLayoutPlan(
                    mode = WidgetLayoutMode.TALL_NARROW,
                    visibleRowCount = 0,
                    overflowCount = 0
                )
            }

            val rowHeights = snapshot.upcomingRows.take(totalRows).map { row ->
                val metaDp = if (row.meta.isNotBlank()) 14 else 0
                10 + 14 + 16 + metaDp // padding + time + subject + optional meta
            }
            val (visible, overflow) = fitRowsWithoutClipping(rowHeights, remainingDp, overflowFooterDp = 18)
            return WidgetLayoutPlan(
                mode = WidgetLayoutMode.TALL_NARROW,
                visibleRowCount = visible,
                overflowCount = overflow
            )
        }

        // 5. Medium (4x2): small header, current or next item, then 1 row if it fits cleanly
        if (safeHeight <= MEDIUM_MAX_HEIGHT_DP) {
            if (totalRows == 0) {
                return WidgetLayoutPlan(
                    mode = WidgetLayoutMode.MEDIUM_4X2,
                    visibleRowCount = 0,
                    overflowCount = 0
                )
            }
            val requiredForOneRowDp = if (snapshot.progressPercent != null) 168 else 158
            return if (safeHeight >= requiredForOneRowDp) {
                WidgetLayoutPlan(
                    mode = WidgetLayoutMode.MEDIUM_4X2,
                    visibleRowCount = 1,
                    overflowCount = (totalRows - 1).coerceAtLeast(0)
                )
            } else {
                WidgetLayoutPlan(
                    mode = WidgetLayoutMode.MEDIUM_4X2,
                    visibleRowCount = 0,
                    overflowCount = 0
                )
            }
        }

        // 6. Large (4x3 and above): header, highlighted current/next item, then all rows that fit
        if (totalRows == 0) {
            return WidgetLayoutPlan(
                mode = WidgetLayoutMode.LARGE,
                visibleRowCount = 0,
                overflowCount = 0
            )
        }

        val rootPadDp = 28
        val headerAndDividerDp = 56
        val noticeDp = if (!snapshot.campusNoticeText.isNullOrBlank()) 30 else 0
        val heroTextWidthDp = (safeWidth - 44).coerceAtLeast(120)
        val heroCharsPerLine = (heroTextWidthDp / 8.0f).toInt().coerceAtLeast(16)
        val heroTitleLines = if (snapshot.heroTitle.length > heroCharsPerLine) 2 else 1
        val heroDp = 15 + // badge + status row
            4 + (heroTitleLines * 19) +
            (if (snapshot.heroSubtitle.isNotBlank()) 17 else 0) +
            (if (snapshot.heroTime.isNotBlank() || snapshot.heroRoom.isNotBlank()) 22 else 0) +
            (if (snapshot.progressPercent != null) 10 else 0)

        val upcomingOverheadDp = 21 + 18 // divider + margins + heading
        val safetyMarginDp = 8
        val remainingDp = safeHeight - rootPadDp - headerAndDividerDp - noticeDp - heroDp - upcomingOverheadDp - safetyMarginDp

        if (remainingDp <= 0) {
            return WidgetLayoutPlan(
                mode = WidgetLayoutMode.LARGE,
                visibleRowCount = 0,
                overflowCount = 0
            )
        }

        val rowTitleWidthDp = (safeWidth - 100).coerceAtLeast(100)
        val rowCharsPerLine = (rowTitleWidthDp / 6.9f).toInt().coerceAtLeast(15)
        val rowHeights = snapshot.upcomingRows.take(totalRows).map { row ->
            val titleLines = if (row.title.length > rowCharsPerLine) 2 else 1
            val metaDp = if (row.meta.isNotBlank()) 16 else 0
            val titleDp = titleLines * 17
            maxOf(42, titleDp + metaDp + 12)
        }

        val (visible, overflow) = fitRowsWithoutClipping(rowHeights, remainingDp, overflowFooterDp = 20)
        return WidgetLayoutPlan(
            mode = WidgetLayoutMode.LARGE,
            visibleRowCount = visible,
            overflowCount = overflow
        )
    }

    private fun fitRowsWithoutClipping(
        rowHeights: List<Int>,
        budgetDp: Int,
        overflowFooterDp: Int
    ): Pair<Int, Int> {
        val totalRows = rowHeights.size
        if (totalRows == 0 || budgetDp <= 0) return Pair(0, 0)

        val totalAllRowsDp = rowHeights.sum() + ((totalRows - 1).coerceAtLeast(0) * 1)
        if (totalAllRowsDp <= budgetDp) {
            return Pair(totalRows, 0)
        }

        val budgetWithFooterDp = budgetDp - overflowFooterDp
        if (budgetWithFooterDp <= 0) return Pair(0, 0)

        var usedDp = 0
        var fitCount = 0
        for (i in 0 until totalRows) {
            val dividerDp = if (i > 0) 1 else 0
            val needed = rowHeights[i] + dividerDp
            if (usedDp + needed <= budgetWithFooterDp) {
                usedDp += needed
                fitCount++
            } else {
                break
            }
        }
        return if (fitCount == 0) {
            Pair(0, 0)
        } else {
            Pair(fitCount, totalRows - fitCount)
        }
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
        availWidthDp: Int = DEFAULT_WIDGET_WIDTH_DP,
        availHeightDp: Int = DEFAULT_WIDGET_HEIGHT_DP
    ): RemoteViews {
        val plan = computeWidgetLayoutPlan(snapshot, availWidthDp, availHeightDp)
        val layoutRes = when (plan.mode) {
            WidgetLayoutMode.TINY_2X1 -> if (isDark) R.layout.widget_ordin_tiny_dark else R.layout.widget_ordin_tiny_light
            WidgetLayoutMode.WIDE_SHORT_4X1 -> if (isDark) R.layout.widget_ordin_wide_short_dark else R.layout.widget_ordin_wide_short_light
            WidgetLayoutMode.MEDIUM_4X2 -> if (isDark) R.layout.widget_ordin_medium_dark else R.layout.widget_ordin_medium_light
            WidgetLayoutMode.TALL_NARROW -> if (isDark) R.layout.widget_ordin_tall_narrow_dark else R.layout.widget_ordin_tall_narrow_light
            WidgetLayoutMode.LARGE -> if (isDark) R.layout.widget_ordin_large_dark else R.layout.widget_ordin_large_light
            WidgetLayoutMode.CENTERED -> if (isDark) R.layout.widget_ordin_centered_dark else R.layout.widget_ordin_centered_light
            WidgetLayoutMode.CENTERED_TINY -> if (isDark) R.layout.widget_ordin_centered_tiny_dark else R.layout.widget_ordin_centered_tiny_light
        }
        val views = RemoteViews(context.packageName, layoutRes)

        // Tap anywhere on widget -> open today's timetable directly
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(NotificationHelper.EXTRA_OPEN_TARGET, NotificationHelper.TARGET_TIMETABLE_UPDATED)
        }
        val launchPending = PendingIntent.getActivity(
            context,
            74010,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_root, launchPending)

        // Tap refresh button -> immediate refresh (kept on every size EXCEPT very small 2x1)
        val refreshIntent = Intent(context, OrdinWidgetProvider::class.java).apply {
            action = OrdinWidgetProvider.ACTION_REFRESH
        }
        val refreshPending = PendingIntent.getBroadcast(
            context,
            74013,
            refreshIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        when (plan.mode) {
            WidgetLayoutMode.TINY_2X1 -> bindTiny2x1(views, snapshot)
            WidgetLayoutMode.WIDE_SHORT_4X1 -> {
                views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPending)
                bindWideShort4x1(views, snapshot)
            }
            WidgetLayoutMode.MEDIUM_4X2 -> {
                views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPending)
                bindMedium4x2(views, snapshot, plan)
            }
            WidgetLayoutMode.TALL_NARROW -> {
                views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPending)
                bindTallNarrow(views, snapshot, plan)
            }
            WidgetLayoutMode.LARGE -> {
                views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPending)
                bindLarge(views, snapshot, plan)
            }
            WidgetLayoutMode.CENTERED -> {
                views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPending)
                bindCentered(views, snapshot)
            }
            WidgetLayoutMode.CENTERED_TINY -> {
                val showRefresh = availWidthDp >= NARROW_WIDTH_BREAKPOINT_DP
                if (showRefresh) {
                    views.setViewVisibility(R.id.widget_refresh_btn, View.VISIBLE)
                    views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPending)
                } else {
                    views.setViewVisibility(R.id.widget_refresh_btn, View.GONE)
                }
                bindCenteredTiny(views, snapshot)
            }
        }

        return views
    }

    private fun bindTiny2x1(views: RemoteViews, snapshot: OrdinWidgetSnapshot) {
        views.setTextViewText(R.id.widget_hero_title, snapshot.heroTitle)
        val timeText = snapshot.heroCompactTime.ifBlank { snapshot.heroTime }
        views.setTextViewText(R.id.widget_hero_time, timeText)
        if (snapshot.heroRoom.isNotBlank()) {
            views.setViewVisibility(R.id.widget_hero_room, View.VISIBLE)
            views.setTextViewText(R.id.widget_hero_room, snapshot.heroRoom)
        } else {
            views.setViewVisibility(R.id.widget_hero_room, View.GONE)
        }
    }

    private fun bindWideShort4x1(views: RemoteViews, snapshot: OrdinWidgetSnapshot) {
        val start = snapshot.heroStartTime.ifBlank { snapshot.heroTime.substringBefore(" - ").trim() }
        val end = snapshot.heroEndTime.ifBlank { snapshot.heroTime.substringAfter(" - ", "").trim() }
        views.setTextViewText(R.id.widget_hero_start, start)
        if (end.isNotBlank()) {
            views.setViewVisibility(R.id.widget_hero_end, View.VISIBLE)
            views.setTextViewText(R.id.widget_hero_end, end)
        } else {
            views.setViewVisibility(R.id.widget_hero_end, View.GONE)
        }

        views.setTextViewText(R.id.widget_hero_title, snapshot.heroTitle)
        val middleSub = snapshot.heroTeacherOrClass.ifBlank { snapshot.heroSubtitle }
        if (middleSub.isNotBlank()) {
            views.setViewVisibility(R.id.widget_hero_subtitle, View.VISIBLE)
            views.setTextViewText(R.id.widget_hero_subtitle, middleSub)
        } else {
            views.setViewVisibility(R.id.widget_hero_subtitle, View.GONE)
        }

        if (snapshot.heroRoom.isNotBlank()) {
            views.setViewVisibility(R.id.widget_hero_room, View.VISIBLE)
            views.setTextViewText(R.id.widget_hero_room, snapshot.heroRoom)
        } else {
            views.setViewVisibility(R.id.widget_hero_room, View.GONE)
        }
    }

    private fun bindMedium4x2(
        views: RemoteViews,
        snapshot: OrdinWidgetSnapshot,
        plan: WidgetLayoutPlan
    ) {
        views.setTextViewText(R.id.widget_header_title, snapshot.headerTitle)
        views.setTextViewText(R.id.widget_header_date, "· ${snapshot.dateLabel}")
        views.setTextViewText(R.id.widget_hero_badge, snapshot.badge)
        views.setTextViewText(R.id.widget_hero_status, snapshot.statusText)
        views.setTextViewText(R.id.widget_hero_title, snapshot.heroTitle)

        val metaLine = listOfNotNull(
            snapshot.heroTime.takeIf { it.isNotBlank() },
            snapshot.heroTeacherOrClass.ifBlank { snapshot.heroSubtitle }.takeIf { it.isNotBlank() }
        ).joinToString(" · ")
        views.setTextViewText(R.id.widget_hero_meta_line, metaLine)

        if (snapshot.heroRoom.isNotBlank()) {
            views.setViewVisibility(R.id.widget_hero_room, View.VISIBLE)
            views.setTextViewText(R.id.widget_hero_room, snapshot.heroRoom)
        } else {
            views.setViewVisibility(R.id.widget_hero_room, View.GONE)
        }

        bindProgressBar(views, snapshot.progressPercent)

        val firstUpcoming = if (plan.visibleRowCount >= 1) snapshot.upcomingRows.firstOrNull() else null
        if (firstUpcoming != null) {
            views.setViewVisibility(R.id.widget_upcoming_section, View.VISIBLE)
            views.setTextViewText(R.id.widget_row_1_start, firstUpcoming.startTime)
            if (firstUpcoming.endTime.isNotBlank()) {
                views.setViewVisibility(R.id.widget_row_1_end, View.VISIBLE)
                views.setTextViewText(R.id.widget_row_1_end, firstUpcoming.endTime)
            } else {
                views.setViewVisibility(R.id.widget_row_1_end, View.GONE)
            }
            views.setTextViewText(R.id.widget_row_1_title, firstUpcoming.title)
            if (firstUpcoming.meta.isNotBlank()) {
                views.setViewVisibility(R.id.widget_row_1_meta, View.VISIBLE)
                views.setTextViewText(R.id.widget_row_1_meta, firstUpcoming.meta)
            } else {
                views.setViewVisibility(R.id.widget_row_1_meta, View.GONE)
            }
            if (plan.overflowCount > 0) {
                views.setViewVisibility(R.id.widget_overflow_text, View.VISIBLE)
                views.setTextViewText(R.id.widget_overflow_text, "+${plan.overflowCount}")
            } else {
                views.setViewVisibility(R.id.widget_overflow_text, View.GONE)
            }
        } else {
            views.setViewVisibility(R.id.widget_upcoming_section, View.GONE)
        }
    }

    private fun bindTallNarrow(
        views: RemoteViews,
        snapshot: OrdinWidgetSnapshot,
        plan: WidgetLayoutPlan
    ) {
        views.setTextViewText(R.id.widget_header_title, snapshot.headerTitle)
        views.setTextViewText(R.id.widget_header_date, snapshot.dateLabel)

        val topTimeLine = listOfNotNull(
            snapshot.badge.takeIf { it.isNotBlank() },
            snapshot.heroCompactTime.ifBlank { snapshot.heroTime }.takeIf { it.isNotBlank() }
        ).joinToString(" · ")
        views.setTextViewText(R.id.widget_hero_time, topTimeLine)
        views.setTextViewText(R.id.widget_hero_title, snapshot.heroTitle)

        val topSub = listOfNotNull(
            snapshot.heroRoom.takeIf { it.isNotBlank() },
            snapshot.statusText.takeIf { it.isNotBlank() }
        ).joinToString(" · ")
        if (topSub.isNotBlank()) {
            views.setViewVisibility(R.id.widget_hero_subtitle, View.VISIBLE)
            views.setTextViewText(R.id.widget_hero_subtitle, topSub)
        } else {
            views.setViewVisibility(R.id.widget_hero_subtitle, View.GONE)
        }

        bindProgressBar(views, snapshot.progressPercent)

        if (plan.visibleRowCount <= 0) {
            views.setViewVisibility(R.id.widget_upcoming_section, View.GONE)
            return
        }

        views.setViewVisibility(R.id.widget_upcoming_section, View.VISIBLE)
        val rowSpecs = listOf(
            StackedRowIds(R.id.widget_row_1, null, R.id.widget_row_1_start, R.id.widget_row_1_title, R.id.widget_row_1_meta),
            StackedRowIds(R.id.widget_row_2, R.id.widget_div_2, R.id.widget_row_2_start, R.id.widget_row_2_title, R.id.widget_row_2_meta),
            StackedRowIds(R.id.widget_row_3, R.id.widget_div_3, R.id.widget_row_3_start, R.id.widget_row_3_title, R.id.widget_row_3_meta),
            StackedRowIds(R.id.widget_row_4, R.id.widget_div_4, R.id.widget_row_4_start, R.id.widget_row_4_title, R.id.widget_row_4_meta),
            StackedRowIds(R.id.widget_row_5, R.id.widget_div_5, R.id.widget_row_5_start, R.id.widget_row_5_title, R.id.widget_row_5_meta),
            StackedRowIds(R.id.widget_row_6, R.id.widget_div_6, R.id.widget_row_6_start, R.id.widget_row_6_title, R.id.widget_row_6_meta)
        )

        rowSpecs.forEachIndexed { idx, spec ->
            val item = if (idx < plan.visibleRowCount) snapshot.upcomingRows.getOrNull(idx) else null
            if (item != null) {
                spec.topDivider?.let { views.setViewVisibility(it, View.VISIBLE) }
                views.setViewVisibility(spec.container, View.VISIBLE)
                views.setTextViewText(spec.time, formatStackedRowTime(item))
                views.setTextViewText(spec.title, item.title)
                if (item.meta.isNotBlank()) {
                    views.setViewVisibility(spec.meta, View.VISIBLE)
                    views.setTextViewText(spec.meta, item.meta)
                } else {
                    views.setViewVisibility(spec.meta, View.GONE)
                }
            } else {
                spec.topDivider?.let { views.setViewVisibility(it, View.GONE) }
                views.setViewVisibility(spec.container, View.GONE)
            }
        }

        if (plan.overflowCount > 0) {
            views.setViewVisibility(R.id.widget_overflow_text, View.VISIBLE)
            views.setTextViewText(R.id.widget_overflow_text, "+${plan.overflowCount} more")
        } else {
            views.setViewVisibility(R.id.widget_overflow_text, View.GONE)
        }
    }

    private fun bindLarge(
        views: RemoteViews,
        snapshot: OrdinWidgetSnapshot,
        plan: WidgetLayoutPlan
    ) {
        views.setTextViewText(R.id.widget_header_title, snapshot.headerTitle)
        views.setTextViewText(R.id.widget_header_date, snapshot.dateLabel)

        if (!snapshot.campusNoticeText.isNullOrBlank()) {
            views.setViewVisibility(R.id.widget_notice_container, View.VISIBLE)
            views.setTextViewText(R.id.widget_notice_text, snapshot.campusNoticeText)
        } else {
            views.setViewVisibility(R.id.widget_notice_container, View.GONE)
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

        bindProgressBar(views, snapshot.progressPercent)
        bindUpcomingList(views, snapshot, plan)
    }

    private fun bindCentered(views: RemoteViews, snapshot: OrdinWidgetSnapshot) {
        views.setTextViewText(R.id.widget_header_title, snapshot.headerTitle)
        views.setTextViewText(R.id.widget_header_date, snapshot.dateLabel)

        if (!snapshot.campusNoticeText.isNullOrBlank()) {
            views.setViewVisibility(R.id.widget_notice_container, View.VISIBLE)
            views.setTextViewText(R.id.widget_notice_text, snapshot.campusNoticeText)
        } else {
            views.setViewVisibility(R.id.widget_notice_container, View.GONE)
        }

        views.setTextViewText(R.id.widget_centered_badge, snapshot.badge)
        views.setTextViewText(R.id.widget_centered_title, snapshot.heroTitle)
        if (snapshot.heroSubtitle.isNotBlank()) {
            views.setViewVisibility(R.id.widget_centered_subtitle, View.VISIBLE)
            views.setTextViewText(R.id.widget_centered_subtitle, snapshot.heroSubtitle)
        } else {
            views.setViewVisibility(R.id.widget_centered_subtitle, View.GONE)
        }
        if (snapshot.centeredDetail.isNotBlank()) {
            views.setViewVisibility(R.id.widget_centered_detail, View.VISIBLE)
            views.setTextViewText(R.id.widget_centered_detail, snapshot.centeredDetail)
        } else {
            views.setViewVisibility(R.id.widget_centered_detail, View.GONE)
        }
    }

    private fun bindCenteredTiny(views: RemoteViews, snapshot: OrdinWidgetSnapshot) {
        views.setTextViewText(R.id.widget_centered_title, snapshot.heroTitle)
        val sub = snapshot.heroSubtitle.ifBlank { snapshot.centeredDetail }
        if (sub.isNotBlank()) {
            views.setViewVisibility(R.id.widget_centered_subtitle, View.VISIBLE)
            views.setTextViewText(R.id.widget_centered_subtitle, sub)
        } else {
            views.setViewVisibility(R.id.widget_centered_subtitle, View.GONE)
        }
    }

    private fun bindProgressBar(views: RemoteViews, progressPercent: Int?) {
        if (progressPercent != null) {
            views.setViewVisibility(R.id.widget_hero_progress, View.VISIBLE)
            views.setProgressBar(R.id.widget_hero_progress, 100, progressPercent.coerceIn(0, 100), false)
        } else {
            views.setViewVisibility(R.id.widget_hero_progress, View.GONE)
        }
    }

    private fun formatStackedRowTime(row: WidgetUpcomingRow): String {
        val isDatePrefix = row.startTime.any { it.isLetter() }
        return when {
            row.endTime.isBlank() -> row.startTime
            isDatePrefix -> "${row.startTime} · ${row.endTime}"
            else -> "${row.startTime} - ${row.endTime}"
        }
    }

    private fun bindUpcomingList(
        views: RemoteViews,
        snapshot: OrdinWidgetSnapshot,
        plan: WidgetLayoutPlan
    ) {
        if (plan.visibleRowCount <= 0) {
            views.setViewVisibility(R.id.widget_upcoming_section, View.GONE)
            return
        }

        views.setViewVisibility(R.id.widget_upcoming_section, View.VISIBLE)
        views.setTextViewText(
            R.id.widget_upcoming_heading,
            snapshot.upcomingHeading.ifBlank { "UP NEXT" }
        )

        val rowSpecs = listOf(
            RowIds(R.id.widget_row_1, null, R.id.widget_row_1_start, R.id.widget_row_1_end, R.id.widget_row_1_title, R.id.widget_row_1_meta),
            RowIds(R.id.widget_row_2, R.id.widget_div_2, R.id.widget_row_2_start, R.id.widget_row_2_end, R.id.widget_row_2_title, R.id.widget_row_2_meta),
            RowIds(R.id.widget_row_3, R.id.widget_div_3, R.id.widget_row_3_start, R.id.widget_row_3_end, R.id.widget_row_3_title, R.id.widget_row_3_meta),
            RowIds(R.id.widget_row_4, R.id.widget_div_4, R.id.widget_row_4_start, R.id.widget_row_4_end, R.id.widget_row_4_title, R.id.widget_row_4_meta),
            RowIds(R.id.widget_row_5, R.id.widget_div_5, R.id.widget_row_5_start, R.id.widget_row_5_end, R.id.widget_row_5_title, R.id.widget_row_5_meta),
            RowIds(R.id.widget_row_6, R.id.widget_div_6, R.id.widget_row_6_start, R.id.widget_row_6_end, R.id.widget_row_6_title, R.id.widget_row_6_meta)
        )

        rowSpecs.forEachIndexed { idx, spec ->
            val shouldShow = idx < plan.visibleRowCount
            val item = if (shouldShow) snapshot.upcomingRows.getOrNull(idx) else null
            if (item != null) {
                spec.topDivider?.let { views.setViewVisibility(it, View.VISIBLE) }
                views.setViewVisibility(spec.container, View.VISIBLE)
                views.setTextViewText(spec.startTime, item.startTime)
                if (item.endTime.isNotBlank()) {
                    views.setViewVisibility(spec.endTime, View.VISIBLE)
                    views.setTextViewText(spec.endTime, item.endTime)
                } else {
                    views.setViewVisibility(spec.endTime, View.GONE)
                }
                views.setTextViewText(spec.title, item.title)
                if (item.meta.isNotBlank()) {
                    views.setViewVisibility(spec.meta, View.VISIBLE)
                    views.setTextViewText(spec.meta, item.meta)
                } else {
                    views.setViewVisibility(spec.meta, View.GONE)
                }
            } else {
                spec.topDivider?.let { views.setViewVisibility(it, View.GONE) }
                views.setViewVisibility(spec.container, View.GONE)
            }
        }

        if (plan.overflowCount > 0) {
            views.setViewVisibility(R.id.widget_overflow_text, View.VISIBLE)
            views.setTextViewText(R.id.widget_overflow_text, "+${plan.overflowCount} more")
        } else {
            views.setViewVisibility(R.id.widget_overflow_text, View.GONE)
        }
    }

    private data class RowIds(
        val container: Int,
        val topDivider: Int?,
        val startTime: Int,
        val endTime: Int,
        val title: Int,
        val meta: Int
    )

    private data class StackedRowIds(
        val container: Int,
        val topDivider: Int?,
        val time: Int,
        val title: Int,
        val meta: Int
    )

    private fun scheduleNextRefresh(context: Context, triggerAtMillis: Long) {
        scheduleAlarm(
            context = context,
            requestCode = REFRESH_ALARM_REQUEST_CODE,
            triggerAtMillis = maxOf(triggerAtMillis, System.currentTimeMillis() + 30_000L)
        )
    }

    private fun scheduleMidnightRefresh(context: Context, midnightMillis: Long) {
        scheduleAlarm(
            context = context,
            requestCode = MIDNIGHT_ALARM_REQUEST_CODE,
            triggerAtMillis = maxOf(midnightMillis, System.currentTimeMillis() + 60_000L)
        )
    }

    private fun scheduleAlarm(context: Context, requestCode: Int, triggerAtMillis: Long) {
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, OrdinWidgetProvider::class.java).apply {
                action = OrdinWidgetProvider.ACTION_REFRESH
            }
            val pending = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val canUseExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && canUseExact -> {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC, triggerAtMillis, pending)
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M -> {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC, triggerAtMillis, pending)
                }
                else -> {
                    alarmManager.setExact(AlarmManager.RTC, triggerAtMillis, pending)
                }
            }
        } catch (_: Exception) {
            // Safe fallback if system restricts alarms
        }
    }

    fun cancelScheduledRefresh(context: Context) {
        cancelAlarm(context, REFRESH_ALARM_REQUEST_CODE)
        cancelAlarm(context, MIDNIGHT_ALARM_REQUEST_CODE)
    }

    private fun cancelAlarm(context: Context, requestCode: Int) {
        try {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, OrdinWidgetProvider::class.java).apply {
                action = OrdinWidgetProvider.ACTION_REFRESH
            }
            val pending = PendingIntent.getBroadcast(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pending != null) {
                alarmManager.cancel(pending)
            }
        } catch (_: Exception) {}
    }
}
