package com.example.storage

import android.content.Context
import android.content.SharedPreferences
import com.example.config.AppConfig
import com.example.model.*
import com.example.notifications.NotificationHelper
import com.example.notifications.NotificationScheduler
import com.example.notifications.NotificationSettings
import com.example.notifications.ScheduledNotification
import com.example.notifications.UpdateNotificationTracker
import com.example.parser.TeacherNormalizer
import com.example.parser.TimetableParser
import com.example.storage.local.LectureEntity
import com.example.storage.local.OfflineCacheInfo
import com.example.storage.local.TimetableCacheDao
import com.example.storage.local.TimetableCacheMapper
import com.example.storage.local.TimetableCacheMapper.toDomainLecture
import com.example.storage.local.TimetableDatabase
import com.example.storage.local.TimetableMetaEntity
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Source
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.InputStreamReader
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

class TimetableRepository(
    private val context: Context,
    database: TimetableDatabase = TimetableDatabase.getInstance(context),
    val examRepository: ExamRepository = ExamRepository(context),
    val holidayRepository: HolidayRepository = HolidayRepository(context),
    val campusNoticeRepository: CampusNoticeRepository = CampusNoticeRepository(context)
) {

    private val prefs: SharedPreferences = context.getSharedPreferences("tu_timetable_prefs", Context.MODE_PRIVATE)
    private val cacheDao: TimetableCacheDao = database.timetableCacheDao()

    private val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()
    private val dataAdapter = moshi.adapter(TimetableData::class.java)

    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val _timetableState = MutableStateFlow<TimetableData?>(null)
    val timetableState: StateFlow<TimetableData?> = _timetableState.asStateFlow()

    private val _teacherIndex = MutableStateFlow<TeacherIndex?>(null)
    val teacherIndex: StateFlow<TeacherIndex?> = _teacherIndex.asStateFlow()

    private val _userProfile = MutableStateFlow<UserProfile?>(null)
    val userProfile: StateFlow<UserProfile?> = _userProfile.asStateFlow()

    private val _selectedClass = MutableStateFlow<SelectedClassFilter?>(null)
    val selectedClass: StateFlow<SelectedClassFilter?> = _selectedClass.asStateFlow()

    private val _isLiveSource = MutableStateFlow(false)
    val isLiveSource: StateFlow<Boolean> = _isLiveSource.asStateFlow()

    private val _lastCheckedTime = MutableStateFlow<String>("")
    val lastCheckedTime: StateFlow<String> = _lastCheckedTime.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _syncMessage = MutableStateFlow<String?>(null)
    val syncMessage: StateFlow<String?> = _syncMessage.asStateFlow()

    private var firestoreListener: ListenerRegistration? = null
    private val facultyTimetableListeners = mutableListOf<ListenerRegistration>()
    private val facultyTimetableCache = java.util.concurrent.ConcurrentHashMap<String, FirestoreTimetablePayload>()
    private val receivedInitialTimetableSources = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val settledTimetableSources = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var timetableDispatchJob: kotlinx.coroutines.Job? = null
    private val timetableApplyMutex = Mutex()
    @Volatile private var legacyTimetableCache: FirestoreTimetablePayload? = null
    private var hasFirestoreTimetable: Boolean = false

    private val _notificationSettings = MutableStateFlow(NotificationSettings())
    val notificationSettings: StateFlow<NotificationSettings> = _notificationSettings.asStateFlow()

    private val _scheduledNotifications = MutableStateFlow<List<ScheduledNotification>>(emptyList())
    val scheduledNotifications: StateFlow<List<ScheduledNotification>> = _scheduledNotifications.asStateFlow()

    private val alertsListAdapter = moshi.adapter<List<AlertItem>>(
        com.squareup.moshi.Types.newParameterizedType(List::class.java, AlertItem::class.java)
    )

    private val studentListAdapter = moshi.adapter<List<UserProfile.Student>>(
        com.squareup.moshi.Types.newParameterizedType(List::class.java, UserProfile.Student::class.java)
    )

    private val _alerts = MutableStateFlow<List<AlertItem>>(emptyList())
    val alerts: StateFlow<List<AlertItem>> = _alerts.asStateFlow()

    private val _recentClasses = MutableStateFlow<List<UserProfile.Student>>(emptyList())
    val recentClasses: StateFlow<List<UserProfile.Student>> = _recentClasses.asStateFlow()

    private val _themeOverride = MutableStateFlow("dark")
    val themeOverride: StateFlow<String> = _themeOverride.asStateFlow()

    private val _weekViewMode = MutableStateFlow("list")
    val weekViewMode: StateFlow<String> = _weekViewMode.asStateFlow()

    private val _weekPeriodMode = MutableStateFlow("week")
    val weekPeriodMode: StateFlow<String> = _weekPeriodMode.asStateFlow()

    private val _dismissedAllDoneDate = MutableStateFlow<String?>(null)
    val dismissedAllDoneDate: StateFlow<String?> = _dismissedAllDoneDate.asStateFlow()

    val offlineCacheInfo: Flow<OfflineCacheInfo> = combine(
        cacheDao.observeMeta(),
        cacheDao.observeClassCount(),
        cacheDao.observeLectureCount()
    ) { meta, classCount, lectureCount ->
        if (meta == null || classCount == 0) {
            OfflineCacheInfo(isAvailable = false)
        } else {
            OfflineCacheInfo(
                isAvailable = true,
                version = meta.version,
                classCount = classCount,
                lectureCount = lectureCount,
                isLiveSource = meta.isLiveSource,
                cachedAtMillis = meta.cachedAtMillis
            )
        }
    }

    fun observeCachedTimetable(): Flow<TimetableData?> = combine(
        cacheDao.observeMeta(),
        cacheDao.observeTimeSlots(),
        cacheDao.observeClasses(),
        cacheDao.observeAllLectures()
    ) { meta, timeSlots, classes, lectures ->
        if (meta == null || classes.isEmpty()) {
            null
        } else {
            TimetableCacheMapper.toTimetableData(meta, timeSlots, classes, lectures)
        }
    }

    fun observeCachedLecturesForClass(classId: String): Flow<List<Lecture>> {
        return cacheDao.observeLecturesForClass(classId).map { list ->
            list.map { it.toDomainLecture() }
        }
    }

    fun observeCachedLecturesForTeacher(teacherKey: String): Flow<List<LectureEntity>> {
        return cacheDao.observeLecturesForTeacher(teacherKey)
    }

    init {
        loadSavedProfile()
        loadNotificationSettings()
        loadAlerts()
        loadRecentClasses()
        _themeOverride.value = prefs.getString("theme_override", "dark") ?: "dark"
        _weekViewMode.value = prefs.getString("week_view_mode", "list") ?: "list"
        _weekPeriodMode.value = prefs.getString("week_period_mode", "week") ?: "week"
        _dismissedAllDoneDate.value = prefs.getString("dismissed_all_done_date", null)
        _lastCheckedTime.value = prefs.getString("last_checked_time", "") ?: ""
        _isLiveSource.value = prefs.getBoolean("is_live_source", false)
        hasFirestoreTimetable = prefs.getBoolean("has_firestore_timetable", false)
        examRepository.initialize()
        holidayRepository.initialize()
        campusNoticeRepository.initialize()
        NotificationHelper.createNotificationChannel(context)
    }

    fun loadAlerts() {
        val json = prefs.getString("recent_alerts_json", null)
        if (!json.isNullOrBlank()) {
            try {
                _alerts.value = alertsListAdapter.fromJson(json) ?: emptyList()
            } catch (_: Exception) {}
        }
    }

    fun saveAlerts(list: List<AlertItem>) {
        val updated = list.take(30)
        _alerts.value = updated
        try {
            val json = alertsListAdapter.toJson(updated)
            prefs.edit().putString("recent_alerts_json", json).apply()
        } catch (_: Exception) {}
    }

    fun addAlert(title: String, body: String) {
        val newItem = AlertItem(
            id = java.util.UUID.randomUUID().toString(),
            title = title,
            body = body,
            timestamp = System.currentTimeMillis(),
            read = false
        )
        val current = _alerts.value.toMutableList()
        current.add(0, newItem)
        saveAlerts(current)
    }

    fun markAllAlertsAsRead() {
        val current = _alerts.value.map { it.copy(read = true) }
        saveAlerts(current)
    }

    fun deleteAlert(id: String) {
        val updated = _alerts.value.filterNot { it.id == id }
        saveAlerts(updated)
    }

    fun loadRecentClasses() {
        val json = prefs.getString("recent_classes_json", null)
        if (!json.isNullOrBlank()) {
            try {
                _recentClasses.value = studentListAdapter.fromJson(json) ?: emptyList()
            } catch (_: Exception) {}
        }
    }

    fun saveRecentClasses(list: List<UserProfile.Student>) {
        val updated = list.distinctBy { it.programCode + "-" + it.semester + "-" + (it.section ?: "") + "-" + it.shift }.take(3)
        _recentClasses.value = updated
        try {
            val json = studentListAdapter.toJson(updated)
            prefs.edit().putString("recent_classes_json", json).apply()
        } catch (_: Exception) {}
    }

    fun addRecentClass(student: UserProfile.Student) {
        val current = _recentClasses.value.toMutableList()
        current.removeAll { it.programCode == student.programCode && it.semester == student.semester && it.shift == student.shift && it.section == student.section }
        current.add(0, student)
        saveRecentClasses(current)
    }

    fun saveThemeOverride(theme: String) {
        _themeOverride.value = theme
        prefs.edit().putString("theme_override", theme).apply()
        com.example.widget.OrdinWidgetUpdater.updateAllAsync(context)
    }

    fun saveWeekViewMode(mode: String) {
        val normalized = if (mode.equals("grid", ignoreCase = true)) "grid" else "list"
        _weekViewMode.value = normalized
        prefs.edit().putString("week_view_mode", normalized).apply()
    }

    fun saveWeekPeriodMode(mode: String) {
        val normalized = if (mode.equals("month", ignoreCase = true)) "month" else "week"
        _weekPeriodMode.value = normalized
        prefs.edit().putString("week_period_mode", normalized).apply()
    }

    fun dismissAllDoneForDate(dateKey: String) {
        _dismissedAllDoneDate.value = dateKey
        prefs.edit().putString("dismissed_all_done_date", dateKey).apply()
    }

    fun clearSyncMessage() {
        _syncMessage.value = null
    }

    fun loadNotificationSettings(): NotificationSettings {
        val settings = NotificationSettings(
            enabled = prefs.getBoolean("notif_enabled", true),
            leadMinutes = prefs.getInt("notif_lead_minutes", 10),
            timetableUpdatesAlert = prefs.getBoolean("notif_updates_alert", true),
            morningSummaryEnabled = prefs.getBoolean("notif_morning_summary_enabled", false),
            morningSummaryTime = prefs.getString("notif_morning_summary_time", "07:00") ?: "07:00",
            lastPermissionPromptTime = prefs.getLong("notif_last_prompt_time", 0L),
            hasAskedPermission = prefs.getBoolean("notif_has_asked_permission", false)
        )
        _notificationSettings.value = settings
        return settings
    }

    fun saveNotificationSettings(settings: NotificationSettings) {
        _notificationSettings.value = settings
        prefs.edit()
            .putBoolean("notif_enabled", settings.enabled)
            .putInt("notif_lead_minutes", settings.leadMinutes)
            .putBoolean("notif_updates_alert", settings.timetableUpdatesAlert)
            .putBoolean("notif_morning_summary_enabled", settings.morningSummaryEnabled)
            .putString("notif_morning_summary_time", settings.morningSummaryTime)
            .putLong("notif_last_prompt_time", settings.lastPermissionPromptTime)
            .putBoolean("notif_has_asked_permission", settings.hasAskedPermission)
            .apply()

        rescheduleNotifications()
    }

    fun rescheduleNotifications(nowMillisOverride: Long? = null) {
        val settings = _notificationSettings.value
        val data = _timetableState.value
        val profile = _userProfile.value
        val classId = when (profile) {
            is UserProfile.Student -> {
                val filter = profile.toFilter()
                data?.resolveClassId(filter) ?: filter.classId
            }
            is UserProfile.Teacher -> "teacher:${profile.teacherKey}"
            null -> null
        }

        val effectiveNow = nowMillisOverride ?: com.example.util.ExamScheduleEngine.nowMillis()
        val now = Calendar.getInstance(TimeZone.getTimeZone("Asia/Karachi")).apply {
            timeInMillis = effectiveNow
        }
        val matchedExamSchedule = examRepository.getMatchedScheduleForProfile(profile)
        val classesContinue = examRepository.classesContinueDuringExams.value

        val teacherExamState = if (profile is UserProfile.Teacher) {
            val teacherInfo = _teacherIndex.value?.teachers?.firstOrNull { it.key == profile.teacherKey }
            val teacherFaculties = com.example.util.ExamScheduleEngine.resolveFacultiesFromNames(
                faculties = teacherInfo?.faculties.orEmpty(),
                department = teacherInfo?.department ?: profile.department
            )
            com.example.util.ExamScheduleEngine.evaluateForTeacher(
                dateSheet = examRepository.examDateSheet.value,
                teacherName = profile.teacherName,
                teacherFaculties = teacherFaculties,
                nowMillis = effectiveNow
            )
        } else {
            null
        }
        val teacherPauseBounds = if (
            teacherExamState?.firstExamDate != null &&
            teacherExamState.firstClassDayAfterExams != null
        ) {
            Pair(teacherExamState.firstExamDate, teacherExamState.firstClassDayAfterExams)
        } else {
            null
        }

        val todayDateKey = com.example.util.ScheduleClock.getKarachiDateKey(effectiveNow)
        val holidays = holidayRepository.holidays.value
        val examResumeDate: String? = when {
            teacherExamState?.firstClassDayAfterExams != null -> teacherExamState.firstClassDayAfterExams
            matchedExamSchedule != null && matchedExamSchedule.papers.isNotEmpty() -> {
                val lastExamDate = matchedExamSchedule.papers.maxOf { it.date }
                com.example.util.ExamScheduleEngine.firstClassDayAfter(lastExamDate)
            }
            else -> null
        }
        val holidayResumeDate: String? = com.example.util.HolidayEngine.latestHolidayResumeDateWithinWindow(
            holidays = holidays,
            todayDateKey = todayDateKey
        )
        val resumeDateForHorizon: String? = listOfNotNull(examResumeDate, holidayResumeDate).maxOrNull()
        val effectiveHorizonDays = if (resumeDateForHorizon != null) {
            val daysUntilResume = com.example.util.ExamScheduleEngine.calendarDaysBetween(
                todayDateKey,
                resumeDateForHorizon
            )
            if (daysUntilResume in 0..25) {
                maxOf(7, daysUntilResume + 5).coerceAtMost(30)
            } else {
                7
            }
        } else {
            7
        }

        val list = NotificationScheduler.buildSchedule(
            data = data,
            classId = classId,
            settings = settings,
            nowCalendar = now,
            horizonDays = effectiveHorizonDays,
            teacherIndex = _teacherIndex.value,
            examSchedule = matchedExamSchedule,
            classesContinueDuringExams = if (profile is UserProfile.Teacher) false else classesContinue,
            examPauseDateBoundsOverride = teacherPauseBounds,
            teacherExamPapers = teacherExamState?.allTeacherPapers.orEmpty(),
            holidays = holidays,
            studentProfile = profile as? UserProfile.Student
        )

        _scheduledNotifications.value = list
        NotificationHelper.scheduleAll(context, list)
        com.example.widget.OrdinWidgetUpdater.updateAllAsync(context)
    }

    private data class CachedRoomSnapshot(
        val data: TimetableData,
        val meta: TimetableMetaEntity
    )

    private suspend fun loadFromRoomCache(): CachedRoomSnapshot? = withContext(Dispatchers.IO) {
        val meta = cacheDao.getMeta() ?: return@withContext null
        val classes = cacheDao.getClasses()
        if (classes.isEmpty()) return@withContext null
        val timeSlots = cacheDao.getTimeSlots()
        val lectures = cacheDao.getAllLectures()
        val data = TimetableCacheMapper.toTimetableData(meta, timeSlots, classes, lectures)
        CachedRoomSnapshot(data = data, meta = meta)
    }

    suspend fun saveToRoomCache(
        data: TimetableData,
        contentHash: String,
        isLiveSource: Boolean,
        cachedAtMillis: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        val snapshot = TimetableCacheMapper.toEntities(
            data = data,
            contentHash = contentHash,
            isLiveSource = isLiveSource,
            cachedAtMillis = cachedAtMillis
        )
        cacheDao.replaceSnapshot(
            meta = snapshot.meta,
            timeSlots = snapshot.timeSlots,
            classes = snapshot.classes,
            lectures = snapshot.lectures
        )
    }

    suspend fun initialize(skipRemoteCheck: Boolean = false) = withContext(Dispatchers.IO) {
        // 1. Load offline cached timetable from Room database (ignore & wipe any legacy bundled seed)
        var data: TimetableData? = null
        val existingMeta = try {
            cacheDao.getMeta()
        } catch (_: Exception) {
            null
        }
        val isLegacyBundled = existingMeta != null &&
            existingMeta.contentHash.startsWith("bundled_")
        if (isLegacyBundled) {
            clearLocalTimetableCache()
        } else {
            val roomCached = try {
                loadFromRoomCache()
            } catch (_: Exception) {
                null
            }
            if (roomCached != null) {
                data = roomCached.data
                _isLiveSource.value = roomCached.meta.isLiveSource
            }
        }

        // 2. Migrate any legacy SharedPreferences JSON cache into Room once (only if it was a live update)
        if (data == null || data.classes.isEmpty()) {
            val legacyJson = prefs.getString("cached_timetable_json", null)
            val legacyIsLive = prefs.getBoolean("is_live_source", false)
            if (!legacyJson.isNullOrBlank() && legacyIsLive) {
                try {
                    val migrated = dataAdapter.fromJson(legacyJson)
                    if (migrated != null && migrated.classes.isNotEmpty()) {
                        data = migrated
                        val legacyHash = prefs.getString("last_content_hash", "") ?: ""
                        saveToRoomCache(
                            data = migrated,
                            contentHash = legacyHash,
                            isLiveSource = true
                        )
                        prefs.edit().remove("cached_timetable_json").apply()
                    }
                } catch (_: Exception) {}
            } else if (!legacyJson.isNullOrBlank()) {
                prefs.edit().remove("cached_timetable_json").apply()
            }
        }

        // 3. No bundled timetable is shipped inside the app; start empty until uploaded from Ordin Admin
        val initialData = data ?: emptyTimetableData()
        updateTimetableData(initialData)
        rescheduleNotifications()

        // 4. Only use legacy remote sheet URL if no Firestore timetable has been published
        if (!skipRemoteCheck && !hasFirestoreTimetable) {
            checkAndUpdateTimetable(isUserTriggered = false)
        }
    }

    private sealed interface RemoteTimetableResult {
        data class Found(val payload: FirestoreTimetablePayload) : RemoteTimetableResult
        data object NotFound : RemoteTimetableResult
        data object Unavailable : RemoteTimetableResult
    }

    suspend fun clearLocalTimetableCache() = withContext(Dispatchers.IO) {
        hasFirestoreTimetable = false
        _isLiveSource.value = false
        _lastCheckedTime.value = ""
        try {
            cacheDao.clearAll()
        } catch (_: Exception) {}
        prefs.edit()
            .remove("cached_timetable_json")
            .remove("last_content_hash")
            .remove("last_checked_time")
            .remove("firestore_updated_at_millis")
            .putBoolean("is_live_source", false)
            .putBoolean("has_firestore_timetable", false)
            .apply()
        UpdateNotificationTracker.markTimetableEmptyConfirmed(context)
        updateTimetableData(emptyTimetableData())
        rescheduleNotifications()
    }

    /**
     * Subscribes to all 5 separate timetableFaculties/{facultyId} documents plus legacy
     * timetableVersions/latest (used as fallback for Computing until moved), merging them
     * cleanly for the app and caching offline in Room.
     */
    fun startFirestoreTimetableSync(firestore: FirebaseFirestore?, scope: CoroutineScope) {
        stopFirestoreTimetableSync()
        if (firestore == null) return

        receivedInitialTimetableSources.clear()
        settledTimetableSources.clear()
        val expectedSources = (MultiFacultyMerger.FACULTY_IDS + "legacy").toSet()

        val dispatchMerged: () -> Unit = {
            if (receivedInitialTimetableSources.containsAll(expectedSources)) {
                timetableDispatchJob?.cancel()
                timetableDispatchJob = scope.launch(Dispatchers.IO) {
                    kotlinx.coroutines.delay(200L)
                    val merged = MultiFacultyMerger.mergeTimetablePayloads(
                        facultyPayloads = HashMap(facultyTimetableCache),
                        legacyComputing = legacyTimetableCache
                    )
                    if (merged != null) {
                        applyFirestoreTimetable(merged, isUserTriggered = false)
                    } else if (settledTimetableSources.containsAll(expectedSources)) {
                        clearLocalTimetableCache()
                    }
                }
            }
        }

        // Listen to each of the 5 separate faculty documents
        for (facultyId in MultiFacultyMerger.FACULTY_IDS) {
            val reg = try {
                firestore.collection("timetableFaculties")
                    .document(facultyId)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null || snapshot == null) {
                            receivedInitialTimetableSources.add(facultyId)
                            dispatchMerged()
                            return@addSnapshotListener
                        }
                        if (!snapshot.exists()) {
                            // Never treat offline cache miss as deletion; only remove when server confirms missing
                            if (!snapshot.metadata.isFromCache) {
                                facultyTimetableCache.remove(facultyId)
                            }
                        } else {
                            val parsed = FirestoreTimetableParser.parseSnapshot(snapshot)
                            if (parsed != null) {
                                facultyTimetableCache[facultyId] = parsed
                            } else if (!snapshot.metadata.isFromCache) {
                                facultyTimetableCache.remove(facultyId)
                            }
                        }
                        receivedInitialTimetableSources.add(facultyId)
                        if (!snapshot.metadata.isFromCache || snapshot.exists()) {
                            settledTimetableSources.add(facultyId)
                        }
                        dispatchMerged()
                    }
            } catch (_: Exception) {
                receivedInitialTimetableSources.add(facultyId)
                null
            }
            if (reg != null) facultyTimetableListeners.add(reg)
        }

        // Legacy fallback listener for Computing (V1.18, 36 classes, 498 lectures)
        firestoreListener = try {
            firestore.collection("timetableVersions")
                .document("latest")
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) {
                        receivedInitialTimetableSources.add("legacy")
                        dispatchMerged()
                        return@addSnapshotListener
                    }
                    if (!snapshot.exists()) {
                        if (!snapshot.metadata.isFromCache) {
                            legacyTimetableCache = null
                            settledTimetableSources.add("legacy")
                        }
                        receivedInitialTimetableSources.add("legacy")
                        dispatchMerged()
                        return@addSnapshotListener
                    }
                    val payload = FirestoreTimetableParser.parseSnapshot(snapshot)
                    if (payload != null) {
                        legacyTimetableCache = payload
                        settledTimetableSources.add("legacy")
                    } else if (!snapshot.metadata.isFromCache) {
                        legacyTimetableCache = null
                        settledTimetableSources.add("legacy")
                    }
                    receivedInitialTimetableSources.add("legacy")
                    dispatchMerged()
                }
        } catch (_: Exception) {
            receivedInitialTimetableSources.add("legacy")
            null
        }
    }

    fun stopFirestoreTimetableSync() {
        timetableDispatchJob?.cancel()
        timetableDispatchJob = null
        try {
            firestoreListener?.remove()
        } catch (_: Exception) {}
        firestoreListener = null
        facultyTimetableListeners.forEach { reg ->
            try { reg.remove() } catch (_: Exception) {}
        }
        facultyTimetableListeners.clear()
        receivedInitialTimetableSources.clear()
        settledTimetableSources.clear()
    }

    /**
     * Checks Firestore timetableFaculties/{facultyId} and legacy timetableVersions/latest on the server first.
     * - Found: applies and caches the published timetable.
     * - NotFound: clears any stale local cache so the app stays empty until uploaded from Ordin Admin.
     * - Unavailable: keeps the saved offline copy when the device cannot reach the server.
     */
    suspend fun refreshFromFirestoreOrFallback(
        firestore: FirebaseFirestore?,
        isUserTriggered: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        if (firestore != null) {
            _isRefreshing.value = true
            try {
                when (val result = fetchLatestFromFirestoreStatus(firestore)) {
                    is RemoteTimetableResult.Found -> {
                        applyFirestoreTimetable(result.payload, isUserTriggered = isUserTriggered)
                        return@withContext true
                    }
                    RemoteTimetableResult.NotFound -> {
                        clearLocalTimetableCache()
                        if (isUserTriggered) {
                            _syncMessage.value = "No timetable published yet"
                        }
                    }
                    RemoteTimetableResult.Unavailable -> {
                        if (hasFirestoreTimetable) {
                            if (isUserTriggered) {
                                _syncMessage.value = "Using saved timetable (could not reach server)"
                            }
                            return@withContext false
                        }
                    }
                }
            } catch (e: Exception) {
                if (hasFirestoreTimetable) {
                    if (isUserTriggered) {
                        val appErr = com.example.error.ErrorManager.mapError(e, "timetable_sync")
                        _syncMessage.value = appErr.message
                    }
                    return@withContext false
                }
            } finally {
                _isRefreshing.value = false
            }
        }

        // Only fall back to legacy sheet link when nothing is published in Firestore
        if (!hasFirestoreTimetable) {
            return@withContext checkAndUpdateTimetable(isUserTriggered = isUserTriggered)
        }
        false
    }

    private suspend fun fetchSingleDocFromServer(
        firestore: FirebaseFirestore,
        collectionName: String,
        docId: String
    ): RemoteTimetableResult = suspendCancellableCoroutine { cont ->
        firestore.collection(collectionName)
            .document(docId)
            .get(Source.SERVER)
            .addOnSuccessListener { doc ->
                val result = if (doc != null && doc.exists()) {
                    val payload = FirestoreTimetableParser.parseSnapshot(doc)
                    if (payload != null) {
                        RemoteTimetableResult.Found(payload)
                    } else {
                        RemoteTimetableResult.NotFound
                    }
                } else {
                    RemoteTimetableResult.NotFound
                }
                if (cont.isActive) cont.resume(result)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(RemoteTimetableResult.Unavailable)
            }
    }

    private suspend fun fetchLatestFromFirestoreStatus(
        firestore: FirebaseFirestore
    ): RemoteTimetableResult = coroutineScope {
        val facultyDeferred = MultiFacultyMerger.FACULTY_IDS.map { facultyId ->
            facultyId to async { fetchSingleDocFromServer(firestore, "timetableFaculties", facultyId) }
        }
        val legacyDeferred = async { fetchSingleDocFromServer(firestore, "timetableVersions", "latest") }

        val perFaculty = LinkedHashMap<String, FirestoreTimetablePayload>()
        val serverNotFoundFaculties = mutableListOf<String>()
        var anyUnavailable = false

        for ((facultyId, job) in facultyDeferred) {
            when (val res = job.await()) {
                is RemoteTimetableResult.Found -> perFaculty[facultyId] = res.payload
                RemoteTimetableResult.NotFound -> serverNotFoundFaculties.add(facultyId)
                RemoteTimetableResult.Unavailable -> anyUnavailable = true
            }
        }

        val legacyRes = legacyDeferred.await()
        if (legacyRes is RemoteTimetableResult.Unavailable) {
            anyUnavailable = true
        }

        // Never treat offline or partial network failures as deletion of cached faculties
        if (anyUnavailable) {
            return@coroutineScope RemoteTimetableResult.Unavailable
        }

        for ((facultyId, payload) in perFaculty) {
            facultyTimetableCache[facultyId] = payload
        }
        for (facultyId in serverNotFoundFaculties) {
            facultyTimetableCache.remove(facultyId)
        }
        val legacyPayload = when (legacyRes) {
            is RemoteTimetableResult.Found -> {
                legacyTimetableCache = legacyRes.payload
                legacyRes.payload
            }
            else -> {
                legacyTimetableCache = null
                null
            }
        }

        val merged = MultiFacultyMerger.mergeTimetablePayloads(perFaculty, legacyPayload)
        if (merged != null) RemoteTimetableResult.Found(merged) else RemoteTimetableResult.NotFound
    }

    /**
     * One-shot Firestore timetable check used by WorkManager in the background.
     * Returns true if a newer timetable was fetched and applied.
     */
    suspend fun checkFirestoreTimetableOnce(firestore: FirebaseFirestore?): Boolean = withContext(Dispatchers.IO) {
        if (firestore == null) return@withContext false
        try {
            when (val result = fetchLatestFromFirestoreStatus(firestore)) {
                is RemoteTimetableResult.Found ->
                    applyFirestoreTimetable(result.payload, isUserTriggered = false)
                RemoteTimetableResult.NotFound -> {
                    clearLocalTimetableCache()
                    false
                }
                RemoteTimetableResult.Unavailable -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun applyFirestoreTimetable(
        payload: FirestoreTimetablePayload,
        isUserTriggered: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        timetableApplyMutex.withLock {
            val parsedData = payload.timetableData
            if (parsedData.classes.isEmpty() || parsedData.timetable.isEmpty()) {
                return@withLock false
            }

            val lectureCount = parsedData.timetable.values.sumOf { dayMap ->
                dayMap.values.sumOf { it.size }
            }
            val classIdsHash = parsedData.classes.map { it.id }.sorted().joinToString(",").hashCode()
            val newHash = "fs_${payload.version}_${payload.updatedAtMillis}_${parsedData.classes.size}_${lectureCount}_$classIdsHash"
            val roomMeta = try {
                cacheDao.getMeta()
            } catch (_: Exception) {
                null
            }
            val oldHash = roomMeta?.contentHash ?: prefs.getString("last_content_hash", "") ?: ""

            val previousFirestoreUpdatedAt = prefs.getLong("firestore_updated_at_millis", 0L)
            val versionKey = "${payload.version}_${payload.updatedAtMillis}"
            val shouldNotify = UpdateNotificationTracker.recordAndShouldNotifyTimetable(
                context = context,
                versionKey = versionKey,
                updatedAtMillis = payload.updatedAtMillis,
                existingBaselineUpdatedAtMillis = previousFirestoreUpdatedAt
            )

            val displayMillis = payload.updatedAtMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
            val updatedFormatted = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
                .format(Date(displayMillis))

            val isChanged = newHash != oldHash
            val inMemoryMissing = _timetableState.value?.classes.isNullOrEmpty()
            val roomMissing = roomMeta == null

            if (isChanged || !_isLiveSource.value || !hasFirestoreTimetable || inMemoryMissing || roomMissing) {
                try {
                    saveToRoomCache(
                        data = parsedData,
                        contentHash = newHash,
                        isLiveSource = true,
                        cachedAtMillis = displayMillis
                    )
                } catch (_: Exception) {
                    // Never allow local cache persistence failures to block live UI state
                }
                prefs.edit()
                    .remove("cached_timetable_json")
                    .putString("last_content_hash", newHash)
                    .putString("last_checked_time", updatedFormatted)
                    .putBoolean("is_live_source", true)
                    .putBoolean("has_firestore_timetable", true)
                    .putLong("firestore_updated_at_millis", payload.updatedAtMillis)
                    .apply()

                hasFirestoreTimetable = true
                _isLiveSource.value = true
                _lastCheckedTime.value = updatedFormatted
                updateTimetableData(parsedData)
                rescheduleNotifications()

                if (shouldNotify) {
                    _syncMessage.value = "Timetable updated to ${payload.version}"
                } else if (isUserTriggered) {
                    _syncMessage.value = if (isChanged) {
                        "Timetable updated to ${payload.version}"
                    } else {
                        "Timetable is already up to date"
                    }
                }

                if (shouldNotify) {
                    addAlert(
                        title = "Timetable updated",
                        body = "Timetable updated to ${payload.version} ($updatedFormatted)."
                    )
                    if (!isUserTriggered && _notificationSettings.value.timetableUpdatesAlert) {
                        NotificationHelper.sendImmediateNotification(
                            context = context,
                            title = "Timetable updated",
                            body = "Timetable updated to ${payload.version}. Tap to check your classes.",
                            notificationId = NotificationHelper.NOTIFICATION_ID_TIMETABLE_UPDATED,
                            openTarget = NotificationHelper.TARGET_TIMETABLE_UPDATED
                        )
                    }
                }
            } else {
                _lastCheckedTime.value = updatedFormatted
                prefs.edit().putString("last_checked_time", updatedFormatted).apply()
                if (isUserTriggered) {
                    _syncMessage.value = "Timetable is already up to date"
                }
            }

            true
        }
    }

    private fun updateTimetableData(data: TimetableData) {
        _timetableState.value = data
        val index = TeacherNormalizer.buildTeacherIndex(data, data.meta.department)
        _teacherIndex.value = index

        // Validate current profile against new timetable data (only once classes are loaded)
        val currentProfile = _userProfile.value
        if (currentProfile is UserProfile.Student) {
            val classFilter = currentProfile.toFilter()
            if (data.classes.isNotEmpty()) {
                val resolved = data.resolveClassInfo(classFilter)
                if (resolved != null) {
                    _selectedClass.value = classFilter.copy(resolvedClassId = resolved.id)
                } else {
                    _selectedClass.value = classFilter
                    _syncMessage.value = "Your saved class is not in the updated timetable. Please select your class again."
                }
            } else {
                _selectedClass.value = classFilter
            }
        } else if (currentProfile is UserProfile.Teacher && data.classes.isNotEmpty()) {
            val exists = index.teachers.any { it.key == currentProfile.teacherKey }
            if (!exists) {
                _syncMessage.value = "Your saved teacher profile is not in the updated timetable. Please select again."
            }
        }
    }

    suspend fun checkAndUpdateTimetable(isUserTriggered: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        val rawSourceUrl = getCustomSourceUrl().ifEmpty { AppConfig.DEFAULT_TIMETABLE_SOURCE_URL }
        val finalUrl = AppConfig.normalizeSourceUrl(rawSourceUrl)

        val nowFormatted = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date())

        if (finalUrl.isBlank()) {
            _lastCheckedTime.value = ""
            prefs.edit().putString("last_checked_time", "").apply()
            return@withContext false
        }

        _isRefreshing.value = true
        try {
            val request = Request.Builder()
                .url(finalUrl)
                .header("User-Agent", "Mozilla/5.0 (Android; TU-Timetable)")
                .build()

            val response = okHttpClient.newCall(request).execute()
            if (!response.isSuccessful) {
                _syncMessage.value = "Server returned code: ${response.code}"
                return@withContext false
            }

            val bodyText = response.body?.string() ?: ""
            if (bodyText.isBlank() || bodyText.contains("<html", ignoreCase = true)) {
                _syncMessage.value = "Using saved timetable (could not read remote sheet)"
                return@withContext false
            }

            val newHash = hashString(bodyText)
            val oldHash = try {
                cacheDao.getMeta()?.contentHash
            } catch (_: Exception) {
                null
            } ?: prefs.getString("last_content_hash", "")

            val parsedData = TimetableParser.parseCsv(bodyText, "Remote University Sheet")
            if (parsedData.classes.isNotEmpty() && parsedData.timetable.isNotEmpty()) {
                saveToRoomCache(
                    data = parsedData,
                    contentHash = newHash,
                    isLiveSource = true,
                    cachedAtMillis = System.currentTimeMillis()
                )
                prefs.edit()
                    .remove("cached_timetable_json")
                    .putString("last_content_hash", newHash)
                    .putString("last_checked_time", nowFormatted)
                    .putBoolean("is_live_source", true)
                    .apply()

                _isLiveSource.value = true
                _lastCheckedTime.value = nowFormatted
                updateTimetableData(parsedData)

                if (newHash != oldHash) {
                    _syncMessage.value = "Timetable updated to ${parsedData.meta.version}"
                    if (_notificationSettings.value.timetableUpdatesAlert) {
                        NotificationHelper.sendImmediateNotification(
                            context = context,
                            title = "Timetable Updated",
                            body = "Timetable updated to ${parsedData.meta.version}. Tap to check your classes.",
                            notificationId = 888888
                        )
                    }
                } else if (isUserTriggered) {
                    _syncMessage.value = "Timetable is already up to date"
                }

                rescheduleNotifications()
                return@withContext true
            } else {
                val appErr = com.example.error.ErrorManager.mapError("timetable-update-failed", "timetable_sync")
                if (isUserTriggered) {
                    _syncMessage.value = appErr.message
                }
                return@withContext false
            }
        } catch (e: Exception) {
            val appErr = com.example.error.ErrorManager.mapError(e, "timetable_sync")
            if (isUserTriggered) {
                _syncMessage.value = appErr.message
            }
            return@withContext false
        } finally {
            _isRefreshing.value = false
        }
    }

    suspend fun cacheDownloadedTimetable(
        parsedData: TimetableData,
        contentHash: String = hashString(parsedData.meta.version + parsedData.classes.size),
        isLiveSource: Boolean = true
    ) = withContext(Dispatchers.IO) {
        if (parsedData.classes.isEmpty()) return@withContext
        val nowFormatted = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date())
        try {
            saveToRoomCache(
                data = parsedData,
                contentHash = contentHash,
                isLiveSource = isLiveSource,
                cachedAtMillis = System.currentTimeMillis()
            )
        } catch (_: Exception) {}
        prefs.edit()
            .remove("cached_timetable_json")
            .putString("last_content_hash", contentHash)
            .putString("last_checked_time", nowFormatted)
            .putBoolean("is_live_source", isLiveSource)
            .apply()
        _isLiveSource.value = isLiveSource
        _lastCheckedTime.value = nowFormatted
        updateTimetableData(parsedData)
        rescheduleNotifications()
    }

    private fun emptyTimetableData(): TimetableData {
        return TimetableData(
            meta = com.example.model.MetaData(),
            timeSlots = emptyList(),
            days = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday"),
            classes = emptyList(),
            timetable = emptyMap()
        )
    }

    fun getCustomSourceUrl(): String {
        return prefs.getString("custom_source_url", "") ?: ""
    }

    fun saveCustomSourceUrl(url: String) {
        prefs.edit().putString("custom_source_url", url.trim()).apply()
    }

    fun saveUserProfile(profile: UserProfile) {
        _userProfile.value = profile
        val editor = prefs.edit()

        when (profile) {
            is UserProfile.Student -> {
                editor.putString("profile_role", "student")
                    .putString("student_department", profile.department)
                    .putString("student_program_code", profile.programCode)
                    .putString("student_program_name", profile.programName)
                    .putInt("student_semester", profile.semester)
                    .putString("student_shift", profile.shift)
                    .putString("student_section", profile.section)
                    .remove("teacher_name")
                    .remove("teacher_key")
                val filter = profile.toFilter()
                val resolvedId = _timetableState.value?.resolveClassInfo(filter)?.id
                _selectedClass.value = if (resolvedId != null) filter.copy(resolvedClassId = resolvedId) else filter
                addRecentClass(profile)
            }
            is UserProfile.Teacher -> {
                editor.putString("profile_role", "teacher")
                    .putString("teacher_department", profile.department)
                    .putString("teacher_name", profile.teacherName)
                    .putString("teacher_key", profile.teacherKey)
                    .remove("student_department")
                    .remove("student_program_code")
                    .remove("student_program_name")
                    .remove("student_semester")
                    .remove("student_shift")
                    .remove("student_section")
            }
        }
        editor.apply()
        rescheduleNotifications()
    }

    fun clearUserProfile() {
        _userProfile.value = null
        _selectedClass.value = null
        prefs.edit()
            .remove("profile_role")
            .remove("student_department")
            .remove("student_program_code")
            .remove("student_program_name")
            .remove("student_semester")
            .remove("student_shift")
            .remove("student_section")
            .remove("teacher_department")
            .remove("teacher_name")
            .remove("teacher_key")
            .apply()
        rescheduleNotifications()
    }

    fun saveGuestMode(isGuest: Boolean) {
        prefs.edit().putBoolean("is_guest_mode", isGuest).apply()
    }

    fun getGuestMode(): Boolean {
        return prefs.getBoolean("is_guest_mode", false)
    }

    private fun loadSavedProfile() {
        val role = prefs.getString("profile_role", null) ?: return
        if (role == "student") {
            val dept = prefs.getString("student_department", null)
            val pCode = prefs.getString("student_program_code", null)
            val pName = prefs.getString("student_program_name", null)
            val sem = prefs.getInt("student_semester", -1)
            val shift = prefs.getString("student_shift", null)
            val section = prefs.getString("student_section", null)

            if (dept != null && pCode != null && pName != null && sem != -1 && shift != null) {
                val profile = UserProfile.Student(
                    department = dept,
                    programCode = pCode,
                    programName = pName,
                    semester = sem,
                    shift = shift,
                    section = section
                )
                val filter = profile.toFilter()
                val resolvedId = _timetableState.value?.resolveClassInfo(filter)?.id
                _userProfile.value = profile
                _selectedClass.value = if (resolvedId != null) filter.copy(resolvedClassId = resolvedId) else filter
            }
        } else if (role == "teacher") {
            val dept = prefs.getString("teacher_department", "Faculty of Computing") ?: "Faculty of Computing"
            val name = prefs.getString("teacher_name", null)
            val key = prefs.getString("teacher_key", null)
            if (name != null && key != null) {
                _userProfile.value = UserProfile.Teacher(
                    department = dept,
                    teacherName = name,
                    teacherKey = key
                )
            }
        }
    }

    private fun hashString(input: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(input.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun getCustomUserName(): String? = prefs.getString("custom_user_name", null)

    fun saveCustomUserName(name: String) {
        prefs.edit().putString("custom_user_name", name).apply()
    }

    fun getCustomProfileImage(): String? = prefs.getString("custom_profile_image", null)

    fun saveCustomProfileImage(uriStr: String) {
        prefs.edit().putString("custom_profile_image", uriStr).apply()
    }

    private fun emailPhotoKeySuffix(email: String?): String? {
        val normalized = email?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
        return hashString(normalized)
    }

    private fun isUsablePhotoUri(uriStr: String?): Boolean {
        val clean = uriStr?.trim()?.takeIf { it.isNotBlank() } ?: return false
        if (clean.startsWith("file://")) {
            val path = runCatching { android.net.Uri.parse(clean).path }.getOrNull()
            return !path.isNullOrBlank() && java.io.File(path).exists()
        }
        return true
    }

    fun saveCustomProfileImageForAccount(email: String?, uid: String?, uriStr: String) {
        val clean = uriStr.trim()
        if (clean.isBlank()) {
            clearCustomProfileImageForAccount(email, uid)
            return
        }
        val emailSuffix = emailPhotoKeySuffix(email)
        val cleanUid = uid?.trim()?.takeIf { it.isNotBlank() }
        val owner = emailSuffix ?: cleanUid
        val editor = prefs.edit()
            .putString("custom_profile_image", clean)
        if (owner != null) {
            editor.putString("custom_profile_image_owner", owner)
        }
        if (emailSuffix != null) {
            editor.putString("custom_profile_email_$emailSuffix", clean)
        }
        if (cleanUid != null) {
            editor.putString("custom_profile_uid_$cleanUid", clean)
        }
        editor.apply()
    }

    fun getCustomProfileImageForAccount(email: String?, uid: String?): String? {
        val emailSuffix = emailPhotoKeySuffix(email)
        val cleanUid = uid?.trim()?.takeIf { it.isNotBlank() }

        if (emailSuffix != null) {
            val byEmail = prefs.getString("custom_profile_email_$emailSuffix", null)
            if (isUsablePhotoUri(byEmail)) return byEmail
        }
        if (cleanUid != null) {
            val byUid = prefs.getString("custom_profile_uid_$cleanUid", null)
            if (isUsablePhotoUri(byUid)) {
                // Backfill email key so switching providers keeps the same custom photo
                if (emailSuffix != null) {
                    prefs.edit().putString("custom_profile_email_$emailSuffix", byUid).apply()
                }
                return byUid
            }
        }
        val legacy = prefs.getString("custom_profile_image", null)
        val legacyOwner = prefs.getString("custom_profile_image_owner", null)
        val ownerMatches = legacyOwner.isNullOrBlank() ||
            legacyOwner == emailSuffix ||
            legacyOwner == cleanUid
        if (ownerMatches && isUsablePhotoUri(legacy)) {
            if (emailSuffix != null && legacy != null) {
                prefs.edit()
                    .putString("custom_profile_email_$emailSuffix", legacy)
                    .putString("custom_profile_image_owner", emailSuffix)
                    .apply()
            }
            return legacy
        }
        return null
    }

    fun clearCustomProfileImageForAccount(email: String?, uid: String?) {
        val emailSuffix = emailPhotoKeySuffix(email)
        val cleanUid = uid?.trim()?.takeIf { it.isNotBlank() }
        val editor = prefs.edit()
        if (emailSuffix != null) {
            editor.remove("custom_profile_email_$emailSuffix")
        }
        if (cleanUid != null) {
            editor.remove("custom_profile_uid_$cleanUid")
        }
        val legacyOwner = prefs.getString("custom_profile_image_owner", null)
        if (legacyOwner.isNullOrBlank() || legacyOwner == emailSuffix || legacyOwner == cleanUid) {
            editor.remove("custom_profile_image")
                .remove("custom_profile_image_owner")
        }
        editor.apply()
    }

    fun saveProviderProfileImage(email: String?, uid: String?, url: String) {
        val clean = url.trim()
        if (!clean.startsWith("http://") && !clean.startsWith("https://")) return
        val emailSuffix = emailPhotoKeySuffix(email)
        val cleanUid = uid?.trim()?.takeIf { it.isNotBlank() }
        val editor = prefs.edit()
        if (emailSuffix != null) {
            editor.putString("provider_photo_email_$emailSuffix", clean)
        }
        if (cleanUid != null) {
            editor.putString("provider_photo_uid_$cleanUid", clean)
        }
        editor.apply()
    }

    fun getProviderProfileImage(email: String?, uid: String?): String? {
        val emailSuffix = emailPhotoKeySuffix(email)
        val cleanUid = uid?.trim()?.takeIf { it.isNotBlank() }
        if (emailSuffix != null) {
            val byEmail = prefs.getString("provider_photo_email_$emailSuffix", null)
            if (!byEmail.isNullOrBlank()) return byEmail
        }
        if (cleanUid != null) {
            val byUid = prefs.getString("provider_photo_uid_$cleanUid", null)
            if (!byUid.isNullOrBlank()) return byUid
        }
        return null
    }

    fun migrateAccountPhotosForEmailChange(oldEmail: String?, newEmail: String?, uid: String?) {
        val oldSuffix = emailPhotoKeySuffix(oldEmail)
        val newSuffix = emailPhotoKeySuffix(newEmail) ?: return
        val existingCustom = getCustomProfileImageForAccount(oldEmail, uid)
        val existingProvider = getProviderProfileImage(oldEmail, uid)
        val editor = prefs.edit()
        if (!existingCustom.isNullOrBlank()) {
            editor.putString("custom_profile_email_$newSuffix", existingCustom)
            editor.putString("custom_profile_image_owner", newSuffix)
        }
        if (!existingProvider.isNullOrBlank()) {
            editor.putString("provider_photo_email_$newSuffix", existingProvider)
        }
        if (oldSuffix != null && oldSuffix != newSuffix) {
            editor.remove("custom_profile_email_$oldSuffix")
            editor.remove("provider_photo_email_$oldSuffix")
        }
        editor.apply()
    }

    fun registerLocalAccount(email: String, password: String, displayName: String): Boolean {
        val normalizedEmail = email.trim().lowercase()
        val key = "user_pwd_" + hashString(normalizedEmail)
        val nameKey = "user_name_" + hashString(normalizedEmail)
        prefs.edit()
            .putString(key, hashString(password))
            .putString(nameKey, displayName)
            .apply()
        return true
    }

    fun hasLocalAccount(email: String): Boolean {
        val normalizedEmail = email.trim().lowercase()
        val key = "user_pwd_" + hashString(normalizedEmail)
        return prefs.contains(key)
    }

    fun verifyLocalAccount(email: String, password: String): Boolean {
        val normalizedEmail = email.trim().lowercase()
        val key = "user_pwd_" + hashString(normalizedEmail)
        val storedHash = prefs.getString(key, null) ?: return false
        return storedHash == hashString(password)
    }

    fun getLocalAccountName(email: String): String? {
        val normalizedEmail = email.trim().lowercase()
        val nameKey = "user_name_" + hashString(normalizedEmail)
        return prefs.getString(nameKey, null)
    }

    fun saveAuthSession(user: AuthUser?) {
        val editor = prefs.edit()
        if (user == null) {
            editor.remove("auth_session_uid")
                .remove("auth_session_email")
                .remove("auth_session_name")
                .remove("auth_session_photo")
                .remove("auth_session_is_google")
        } else {
            editor.putString("auth_session_uid", user.uid)
                .putString("auth_session_email", user.email)
                .putString("auth_session_name", user.displayName)
                .putString("auth_session_photo", user.photoUrl)
                .putBoolean("auth_session_is_google", user.isGoogleAccount)
        }
        editor.apply()
    }

    fun getSavedAuthSession(): AuthUser? {
        val uid = prefs.getString("auth_session_uid", null) ?: return null
        val email = prefs.getString("auth_session_email", null)
        val name = prefs.getString("auth_session_name", null)
        val photo = prefs.getString("auth_session_photo", null)
        val isGoogle = prefs.getBoolean("auth_session_is_google", false)
        return AuthUser(
            uid = uid,
            email = email,
            displayName = name,
            photoUrl = photo,
            isGoogleAccount = isGoogle
        )
    }
}
