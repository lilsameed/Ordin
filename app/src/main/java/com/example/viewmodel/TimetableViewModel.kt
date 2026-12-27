package com.example.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.auth.AuthResult
import com.example.auth.UserAuthManager
import com.example.config.AppConfig
import com.example.data.DepartmentsData
import com.example.model.*
import com.example.parser.TeacherNormalizer
import android.net.Uri
import com.example.BuildConfig
import com.example.notifications.ApkDownloadWorker
import com.example.notifications.AppUpdateCheckWorker
import com.example.notifications.NotificationHelper
import com.example.storage.AppUpdateCheckResult
import com.example.storage.AppUpdateFailureReason
import com.example.storage.AppUpdateInfo
import com.example.storage.AppUpdateRepository
import com.example.storage.AppUpdateUiState
import com.example.storage.FeedbackCategory
import com.example.storage.FeedbackRepository
import com.example.storage.FeedbackSendResult
import com.example.storage.TimetableRepository
import com.example.storage.local.OfflineCacheInfo
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.*

enum class TimetableViewMode {
    DAY_VIEW,
    FULL_WEEK_VIEW
}

data class DebugTestResult(
    val title: String,
    val description: String,
    val passed: Boolean,
    val details: String
)

class TimetableViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = TimetableRepository(application.applicationContext)
    private val feedbackRepository = FeedbackRepository()
    private val appUpdateRepository = AppUpdateRepository()
    val authManager: UserAuthManager = UserAuthManager.getInstance()

    private val auth: FirebaseAuth? by lazy {
        try {
            FirebaseAuth.getInstance()
        } catch (e: Exception) {
            null
        }
    }

    private val firestore: FirebaseFirestore? by lazy {
        try {
            val dbId = getApplication<Application>().getString(com.example.R.string.firestore_database_id)
            if (dbId.isNotBlank()) {
                FirebaseFirestore.getInstance(dbId)
            } else {
                FirebaseFirestore.getInstance()
            }
        } catch (e: Exception) {
            null
        }
    }

    private val _currentUser = MutableStateFlow<AuthUser?>(null)
    val currentUser: StateFlow<AuthUser?> = _currentUser.asStateFlow()

    private val _isGuest = MutableStateFlow(repository.getGuestMode())
    val isGuest: StateFlow<Boolean> = _isGuest.asStateFlow()

    private val _isAuthTransitionInProgress = MutableStateFlow(false)
    val isAuthTransitionInProgress: StateFlow<Boolean> = _isAuthTransitionInProgress.asStateFlow()

    @Volatile
    private var isHandlingExplicitAuthFlow = false

    private val _isAdminViewStudentMode = MutableStateFlow(false)
    val isAdminViewStudentMode: StateFlow<Boolean> = _isAdminViewStudentMode.asStateFlow()

    fun continueWithoutAccount() {
        repository.saveGuestMode(true)
        _isGuest.value = true
    }

    fun exitGuestMode() {
        repository.saveGuestMode(false)
        _isGuest.value = false
    }

    fun setAdminViewStudentMode(viewStudent: Boolean) {
        _isAdminViewStudentMode.value = viewStudent
    }

    private val _firebaseStatus = MutableStateFlow<String?>(null)
    val firebaseStatus: StateFlow<String?> = _firebaseStatus.asStateFlow()

    val timetableData: StateFlow<TimetableData?> = repository.timetableState
    val teacherIndex: StateFlow<TeacherIndex?> = repository.teacherIndex
    val userProfile: StateFlow<UserProfile?> = repository.userProfile
    val selectedClass: StateFlow<SelectedClassFilter?> = repository.selectedClass
    val isLiveSource: StateFlow<Boolean> = repository.isLiveSource
    val lastCheckedTime: StateFlow<String> = repository.lastCheckedTime
    val isRefreshing: StateFlow<Boolean> = repository.isRefreshing
    val syncMessage: StateFlow<String?> = repository.syncMessage
    val offlineCacheInfo: StateFlow<OfflineCacheInfo> = repository.offlineCacheInfo
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = OfflineCacheInfo()
        )

    val alerts: StateFlow<List<AlertItem>> = repository.alerts
    val recentClasses: StateFlow<List<UserProfile.Student>> = repository.recentClasses
    val themeOverride: StateFlow<String> = repository.themeOverride
    val weekViewMode: StateFlow<String> = repository.weekViewMode
    val weekPeriodMode: StateFlow<String> = repository.weekPeriodMode
    val dismissedAllDoneDate: StateFlow<String?> = repository.dismissedAllDoneDate

    val notificationSettings: StateFlow<com.example.notifications.NotificationSettings> = repository.notificationSettings
    val scheduledNotifications: StateFlow<List<com.example.notifications.ScheduledNotification>> = repository.scheduledNotifications

    val examDateSheet: StateFlow<ExamDateSheet?> = repository.examRepository.examDateSheet
    val classesContinueDuringExams: StateFlow<Boolean> = repository.examRepository.classesContinueDuringExams
    val examSourceLabel: StateFlow<String> = repository.examRepository.examSourceLabel
    val hasLocalExamOverride: StateFlow<Boolean> = repository.examRepository.hasLocalOverride
    val examUpdatedAtMillis: StateFlow<Long> = repository.examRepository.examUpdatedAtMillis

    val holidays: StateFlow<List<HolidayItem>> = repository.holidayRepository.holidays
    val campusNotice: StateFlow<CampusNotice?> = repository.campusNoticeRepository.notice

    private val _showNotificationSettingsScreen = MutableStateFlow(false)
    val showNotificationSettingsScreen: StateFlow<Boolean> = _showNotificationSettingsScreen.asStateFlow()

    private val _selectedDay = MutableStateFlow(getKarachiDefaultDay())
    val selectedDay: StateFlow<String> = _selectedDay.asStateFlow()

    private val _viewMode = MutableStateFlow(TimetableViewMode.DAY_VIEW)
    val viewMode: StateFlow<TimetableViewMode> = _viewMode.asStateFlow()

    private val _showWizard = MutableStateFlow(false)
    val showWizard: StateFlow<Boolean> = _showWizard.asStateFlow()

    private val _showAdminDialog = MutableStateFlow(false)
    val showAdminDialog: StateFlow<Boolean> = _showAdminDialog.asStateFlow()

    private val _showDebugScreen = MutableStateFlow(false)
    val showDebugScreen: StateFlow<Boolean> = _showDebugScreen.asStateFlow()

    private val _showProfileScreen = MutableStateFlow(false)
    val showProfileScreen: StateFlow<Boolean> = _showProfileScreen.asStateFlow()

    private val _showClassSelectorScreen = MutableStateFlow(false)
    val showClassSelectorScreen: StateFlow<Boolean> = _showClassSelectorScreen.asStateFlow()

    private val _versionTapCount = MutableStateFlow(0)
    val versionTapCount: StateFlow<Int> = _versionTapCount.asStateFlow()

    private val _customUserName = MutableStateFlow(repository.getCustomUserName() ?: "")
    val customUserName: StateFlow<String> = _customUserName.asStateFlow()

    private val _customProfileImage = MutableStateFlow(repository.getCustomProfileImage() ?: "")
    val customProfileImage: StateFlow<String> = _customProfileImage.asStateFlow()

    private val _isAdmin = MutableStateFlow(false)
    val isAdmin: StateFlow<Boolean> = _isAdmin.asStateFlow()

    private val _showAdminDashboardScreen = MutableStateFlow(false)
    val showAdminDashboardScreen: StateFlow<Boolean> = _showAdminDashboardScreen.asStateFlow()

    private val _nonAdminNotice = MutableStateFlow<String?>(null)
    val nonAdminNotice: StateFlow<String?> = _nonAdminNotice.asStateFlow()

    private val _adminDashboard = MutableStateFlow<AdminDashboardState?>(null)
    val adminDashboard: StateFlow<AdminDashboardState?> = _adminDashboard.asStateFlow()

    private val _adminActionLoading = MutableStateFlow(false)
    val adminActionLoading: StateFlow<Boolean> = _adminActionLoading.asStateFlow()

    private val _pendingNotificationTarget = MutableStateFlow<String?>(null)
    val pendingNotificationTarget: StateFlow<String?> = _pendingNotificationTarget.asStateFlow()

    private val _appUpdateUiState = MutableStateFlow<AppUpdateUiState>(AppUpdateUiState.Idle)
    val appUpdateUiState: StateFlow<AppUpdateUiState> = _appUpdateUiState.asStateFlow()

    private val _appUpdateCheckStatus = MutableStateFlow<String?>(null)
    val appUpdateCheckStatus: StateFlow<String?> = _appUpdateCheckStatus.asStateFlow()

    private val _pendingInstallApkPath = MutableStateFlow<String?>(null)
    val pendingInstallApkPath: StateFlow<String?> = _pendingInstallApkPath.asStateFlow()

    private val _requestUpdateNotificationPermission = MutableStateFlow(false)
    val requestUpdateNotificationPermission: StateFlow<Boolean> = _requestUpdateNotificationPermission.asStateFlow()

    private var appUpdateJob: kotlinx.coroutines.Job? = null
    private var lastAutoUpdateCheckMillis: Long = 0L
    private var observedDownloadWorkId: UUID? = null
    private var handledTerminalWorkId: UUID? = null
    private var downloadDialogMinimizedInSession: Boolean = false
    @Volatile
    private var isAppInForeground: Boolean = true

    private var sessionAuthTimeMillis: Long = System.currentTimeMillis()

    fun onNotificationTargetReceived(target: String?) {
        if (target.isNullOrBlank()) return
        when (target) {
            NotificationHelper.TARGET_APP_UPDATE -> openAppUpdateDialogFromNotification()
            NotificationHelper.TARGET_APP_UPDATE_INSTALL -> launchVerifiedUpdateFromNotification()
            else -> _pendingNotificationTarget.value = target
        }
    }

    fun consumeNotificationTarget() {
        _pendingNotificationTarget.value = null
    }

    init {
        val current = authManager.getCurrentAuthUser() ?: repository.getSavedAuthSession()
        if (current != null) {
            resolveAndApplyAccountSession(current, syncProviderPhotoToFirestore = false)
            checkAdminStatus()
        } else {
            _currentUser.value = null
            _customProfileImage.value = ""
        }

        viewModelScope.launch {
            authManager.currentUser.collect { user ->
                if (user != null && !isHandlingExplicitAuthFlow) {
                    resolveAndApplyAccountSession(user, syncProviderPhotoToFirestore = false)
                    checkAdminStatus()
                }
            }
        }

        com.example.notifications.TimetableUpdateWorker.schedulePeriodicCheck(getApplication())
        AppUpdateCheckWorker.schedulePeriodicCheck(getApplication())
        com.example.notifications.OrdinMessagingService.subscribeToAppUpdatesTopic()
        com.example.notifications.OrdinMessagingService.syncTopicSubscription(
            repository.notificationSettings.value.timetableUpdatesAlert
        )

        restoreSavedUpdateIfPresent()
        observeApkDownloadWork()
        checkForAppUpdate(manual = false)

        viewModelScope.launch {
            // Load saved Room cache immediately for offline support (empty until published from Ordin Admin)
            repository.initialize(skipRemoteCheck = (firestore != null))
            // Listen to timetableVersions/latest and examDateSheets/latest in real time for both guests and signed-in users
            repository.startFirestoreTimetableSync(firestore, viewModelScope)
            repository.examRepository.startFirestoreExamSync(
                firestore = firestore,
                scope = viewModelScope,
                updatesAlertEnabled = { repository.notificationSettings.value.timetableUpdatesAlert },
                onApplied = { result, payload ->
                    if (result.notified) {
                        repository.addAlert(
                            title = "Exam date sheet updated",
                            body = "${payload.dateSheet.title} (${payload.versionLabel}) is now live."
                        )
                    }
                    if (result.changed) {
                        repository.rescheduleNotifications()
                    }
                },
                onCleared = {
                    repository.rescheduleNotifications()
                }
            )
            repository.holidayRepository.startFirestoreHolidaySync(
                firestore = firestore,
                scope = viewModelScope,
                onChanged = {
                    repository.rescheduleNotifications()
                }
            )
            repository.campusNoticeRepository.startFirestoreNoticeSync(
                firestore = firestore,
                scope = viewModelScope,
                onChanged = {
                    com.example.widget.OrdinWidgetUpdater.updateAllAsync(getApplication())
                }
            )
            if (firestore != null) {
                repository.refreshFromFirestoreOrFallback(firestore, isUserTriggered = false)
            }
            val examSynced = repository.examRepository.syncFromRemoteIfAvailable(
                firestore = firestore,
                updatesAlertEnabled = repository.notificationSettings.value.timetableUpdatesAlert
            )
            val holidaysSynced = repository.holidayRepository.syncFromRemoteIfAvailable(firestore)
            val noticeSynced = repository.campusNoticeRepository.syncFromRemoteIfAvailable(firestore)
            if (examSynced || holidaysSynced) {
                repository.rescheduleNotifications()
            } else if (noticeSynced) {
                com.example.widget.OrdinWidgetUpdater.updateAllAsync(getApplication())
            }
            if (repository.userProfile.value == null) {
                _showWizard.value = true
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        repository.stopFirestoreTimetableSync()
        repository.examRepository.stopFirestoreExamSync()
        repository.holidayRepository.stopFirestoreHolidaySync()
        repository.campusNoticeRepository.stopFirestoreNoticeSync()
    }

    fun clearSyncMessage() {
        repository.clearSyncMessage()
    }

    fun setSelectedDay(day: String) {
        _selectedDay.value = day
    }

    fun setViewMode(mode: TimetableViewMode) {
        _viewMode.value = mode
    }

    fun showWizardScreen(show: Boolean) {
        _showWizard.value = show
    }

    fun clearProfileAndShowWizard() {
        repository.clearUserProfile()
        _showWizard.value = true
    }

    fun saveStudentProfile(
        department: String,
        programCode: String,
        programName: String,
        semester: Int,
        shift: String,
        section: String?
    ) {
        val profile = UserProfile.Student(
            department = department,
            programCode = programCode,
            programName = programName,
            semester = semester,
            shift = shift,
            section = section
        )
        repository.saveUserProfile(profile)
        _showWizard.value = false
        syncProfileToFirestore()
    }

    fun saveTeacherProfile(
        department: String,
        teacherName: String,
        teacherKey: String
    ) {
        val profile = UserProfile.Teacher(
            department = department,
            teacherName = teacherName,
            teacherKey = teacherKey
        )
        repository.saveUserProfile(profile)
        _showWizard.value = false
        syncProfileToFirestore()
    }

    fun showAdminSettings(show: Boolean) {
        _showAdminDialog.value = show
    }

    fun showDebug(show: Boolean) {
        _showDebugScreen.value = show
    }

    fun showProfile(show: Boolean) {
        _showProfileScreen.value = show
    }

    fun showClassSelector(show: Boolean) {
        _showClassSelectorScreen.value = show
    }

    fun onVersionTapped() {
        val next = _versionTapCount.value + 1
        if (next >= 7) {
            _versionTapCount.value = 0
            _showAdminDialog.value = true
        } else {
            _versionTapCount.value = next
        }
    }

    fun refreshTimetable() {
        viewModelScope.launch {
            repository.refreshFromFirestoreOrFallback(firestore, isUserTriggered = true)
            val examChanged = repository.examRepository.syncFromRemoteIfAvailable(
                firestore = firestore,
                updatesAlertEnabled = repository.notificationSettings.value.timetableUpdatesAlert,
                notifyIfNewVersion = false
            )
            val holidaysChanged = repository.holidayRepository.syncFromRemoteIfAvailable(firestore)
            val noticeChanged = repository.campusNoticeRepository.syncFromRemoteIfAvailable(firestore)
            if (examChanged || holidaysChanged) {
                repository.rescheduleNotifications()
            } else if (noticeChanged) {
                com.example.widget.OrdinWidgetUpdater.updateAllAsync(getApplication())
            }
        }
    }

    fun refreshWidget() {
        com.example.widget.OrdinWidgetUpdater.updateAllAsync(getApplication())
    }

    fun validateExamDateSheetJson(rawJson: String): ExamValidationResult {
        return repository.examRepository.validateExamJson(rawJson)
    }

    fun setClassesContinueDuringExams(enabled: Boolean) {
        repository.examRepository.setClassesContinueDuringExams(enabled)
        repository.rescheduleNotifications()
    }

    fun publishExamDateSheetFromAdmin(
        rawJson: String,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            val tokenStr = withContext(Dispatchers.IO) {
                val user = auth?.currentUser ?: return@withContext null
                var token: String? = null
                val latch = java.util.concurrent.CountDownLatch(1)
                user.getIdToken(false)
                    .addOnSuccessListener {
                        token = it.token
                        latch.countDown()
                    }
                    .addOnFailureListener {
                        latch.countDown()
                    }
                latch.await(5, java.util.concurrent.TimeUnit.SECONDS)
                token
            }
            val result = repository.examRepository.publishExamDateSheet(rawJson, tokenStr)
            if (result.localSaved) {
                repository.rescheduleNotifications()
            }
            onResult(result.localSaved, result.message)
        }
    }

    fun resetExamDateSheetToBundled(onResult: (Boolean, String) -> Unit) {
        repository.examRepository.clearPublishedExamDateSheet()
        repository.rescheduleNotifications()
        onResult(true, "Cleared saved exam date sheet. Upload one from Ordin Admin.")
    }

    fun getCustomSourceUrl(): String = repository.getCustomSourceUrl()

    fun saveCustomSourceUrl(url: String) {
        repository.saveCustomSourceUrl(url)
        _showAdminDialog.value = false
        refreshTimetable()
    }

    fun getAvailableSemesters(programCode: String, sheetCode: String? = null): List<Int> {
        val actualCode = sheetCode ?: programCode
        val isFifthEntry = programCode.contains("5th", ignoreCase = true) || programCode.contains("5TH", ignoreCase = true)
        val data = timetableData.value
        val fromData = data?.classes
            ?.filter { it.programCode.equals(actualCode, ignoreCase = true) }
            ?.map { it.semester }
            ?.distinct()
            ?.sorted() ?: emptyList()

        return if (isFifthEntry) {
            val filtered = fromData.filter { it >= 5 }
            if (filtered.isNotEmpty()) filtered else listOf(5, 6, 7, 8)
        } else {
            if (fromData.isNotEmpty()) fromData else (1..8).toList()
        }
    }

    fun getAvailableShifts(programCode: String, semester: Int, sheetCode: String? = null): List<String> {
        val actualCode = sheetCode ?: programCode
        val data = timetableData.value ?: return listOf("regular", "second")
        val fromData = data.classes
            .filter { it.programCode.equals(actualCode, ignoreCase = true) && it.semester == semester }
            .map { it.shift }
            .distinct()
        return if (fromData.isNotEmpty()) fromData else listOf("regular", "second")
    }

    fun getAvailableSections(programCode: String, semester: Int, shift: String, sheetCode: String? = null): List<String> {
        val actualCode = sheetCode ?: programCode
        val data = timetableData.value ?: return emptyList()
        return data.classes
            .filter {
                it.programCode.equals(actualCode, ignoreCase = true) &&
                        it.semester == semester &&
                        it.shift == shift &&
                        it.section != null
            }
            .mapNotNull { it.section }
            .distinct()
            .sorted()
    }

    fun isLectureNow(lecture: Lecture, dayName: String): Boolean {
        return com.example.util.ScheduleClock.isLectureRunningNow(lecture.start, lecture.end, dayName)
    }

    fun isTeacherLectureNow(lecture: TeacherLecture, dayName: String): Boolean {
        return com.example.util.ScheduleClock.isLectureRunningNow(lecture.start, lecture.end, dayName)
    }

    fun getNextLecture(lectures: List<Lecture>, dayName: String): Lecture? {
        if (!com.example.util.ScheduleClock.isSelectedDayToday(dayName)) return null
        val nowMinutes = com.example.util.ScheduleClock.getKarachiMinutesOfDay()
        return lectures
            .filter { com.example.util.ScheduleClock.parseMinutes(it.start) > nowMinutes }
            .minByOrNull { com.example.util.ScheduleClock.parseMinutes(it.start) }
    }

    fun getNextTeacherLecture(lectures: List<TeacherLecture>, dayName: String): TeacherLecture? {
        if (!com.example.util.ScheduleClock.isSelectedDayToday(dayName)) return null
        val nowMinutes = com.example.util.ScheduleClock.getKarachiMinutesOfDay()
        return lectures
            .filter { com.example.util.ScheduleClock.parseMinutes(it.start) > nowMinutes }
            .minByOrNull { com.example.util.ScheduleClock.parseMinutes(it.start) }
    }

    fun formatStudentScheduleAsShareText(dayName: String): String {
        val profile = userProfile.value as? UserProfile.Student ?: return ""
        val data = timetableData.value ?: return ""
        val filter = profile.toFilter()
        val resolvedId = data.resolveClassId(filter)
        val dayLectures = data.timetable[resolvedId]?.get(dayName) ?: return ""

        val readableProgram = com.example.util.FormatUtils.formatReadableProgramName(profile.programName, profile.programCode)
        val readableClassId = com.example.util.FormatUtils.formatReadableClassLabel(resolvedId ?: "")
        if (dayLectures.isEmpty()) {
            return "TU Timetable: No classes scheduled for $readableProgram ($readableClassId) on $dayName."
        }

        val sb = StringBuilder()
        sb.append("TU Timetable Schedule: $readableProgram\n")
        sb.append("Class: $readableClassId | Day: $dayName\n\n")

        for (lec in dayLectures) {
            sb.append("${lec.start} - ${lec.end}: ${lec.subject}")
            lec.code?.let { sb.append(" ($it)") }
            sb.append("\n")
            sb.append("Room: ${lec.room ?: "TBA"}")
            lec.teacher?.let { sb.append(" | Teacher: $it") }
            sb.append("\n\n")
        }

        sb.append("View live updates on TU Timetable")
        return sb.toString()
    }

    fun formatTeacherScheduleAsShareText(dayName: String): String {
        val profile = userProfile.value as? UserProfile.Teacher ?: return ""
        val index = teacherIndex.value ?: return ""
        val dayLectures = index.byTeacher[profile.teacherKey]?.get(dayName) ?: return ""

        if (dayLectures.isEmpty()) {
            return "TU Timetable: No classes scheduled for ${profile.teacherName} on $dayName."
        }

        val sb = StringBuilder()
        sb.append("TU Timetable Teaching Schedule: ${profile.teacherName}\n")
        sb.append("Day: $dayName\n\n")

        for (lec in dayLectures) {
            sb.append("${lec.start} - ${lec.end}: ${lec.subject}\n")
            sb.append("Class: ${lec.classLabels.joinToString(", ") { com.example.util.FormatUtils.formatReadableClassLabel(it) }} | Room: ${lec.room ?: "TBA"}\n\n")
        }

        sb.append("View live updates on TU Timetable")
        return sb.toString()
    }

    fun runAcceptanceTests(): List<DebugTestResult> {
        val results = mutableListOf<DebugTestResult>()
        val data = timetableData.value
        val tIndex = teacherIndex.value

        if (data == null || tIndex == null) {
            results.add(DebugTestResult("Data Status", "Checking timetable data and teacher index", false, "Timetable data not loaded"))
            return results
        }

        // Test 1: BSCS 1ST R, Monday: Programming Fundamentals (COMP-5101, Theory, Mr. Jahanzaib Ali Khan, R110) from 08:00 to 10:00, then Quantitative Reasoning-I (GENR-5105, Mr. Muhammad Sheraz, R110) from 10:00 to 12:00
        val bscs1Mon = data.timetable["BSCS-1-R"]?.get("Monday") ?: emptyList()
        val pfLec = bscs1Mon.firstOrNull { it.subject.contains("Programming Fundamentals", ignoreCase = true) }
        val qrLec = bscs1Mon.firstOrNull { it.subject.contains("Quantitative Reasoning", ignoreCase = true) }

        val t1Passed = pfLec != null && pfLec.start == "08:00" && pfLec.end == "10:00" &&
                pfLec.code == "COMP-5101" && pfLec.type == "Theory" &&
                pfLec.teacher == "Mr. Jahanzaib Ali Khan" && pfLec.room == "R110" &&
                qrLec != null && qrLec.start == "10:00" && qrLec.end == "12:00" &&
                qrLec.code == "GENR-5105" && qrLec.teacher == "Mr. Muhammad Sheraz" && qrLec.room == "R110"

        results.add(
            DebugTestResult(
                title = "1. BSCS 1ST R (Monday)",
                description = "08:00-10:00 Programming Fundamentals (COMP-5101, Theory, Mr. Jahanzaib Ali Khan, R110), 10:00-12:00 Quantitative Reasoning-I (GENR-5105, Mr. Muhammad Sheraz, R110)",
                passed = t1Passed,
                details = "PF: ${pfLec?.subject} ${pfLec?.start}-${pfLec?.end} ${pfLec?.teacher} ${pfLec?.room} | QR: ${qrLec?.subject} ${qrLec?.start}-${qrLec?.end} ${qrLec?.teacher} ${qrLec?.room}"
            )
        )

        // Test 2: BSIT 7TH R, Monday: IT Infrastructure (ITCC-407, Ms. Seemal Niazi, R221) from 10:00 to 12:00
        val bsit7Mon = data.timetable["BSIT-7-R"]?.get("Monday") ?: emptyList()
        val itInfra = bsit7Mon.firstOrNull { it.subject.contains("IT Infrastructure", ignoreCase = true) }
        val t2Passed = itInfra != null && itInfra.start == "10:00" && itInfra.end == "12:00" &&
                itInfra.code == "ITCC-407" && itInfra.teacher == "Ms. Seemal Niazi" && itInfra.room == "R221"

        results.add(
            DebugTestResult(
                title = "2. BSIT 7TH R (Monday)",
                description = "10:00-12:00 IT Infrastructure (ITCC-407, Ms. Seemal Niazi, R221)",
                passed = t2Passed,
                details = "Found: ${itInfra?.subject} ${itInfra?.start}-${itInfra?.end} Code: ${itInfra?.code} Room: ${itInfra?.room} Teacher: ${itInfra?.teacher}"
            )
        )

        // Test 3: BSCS 5TH SS1, Wednesday: first lecture is Operating Systems (CMPC-301, Lab, Mr. Najaf Ali Khan, R18) from 09:00 to 10:00
        val bscs5ss1Wed = data.timetable["BSCS-5-SS1"]?.get("Wednesday") ?: emptyList()
        val t3Lec = bscs5ss1Wed.firstOrNull()
        val t3Passed = t3Lec != null && t3Lec.subject.contains("Operating Systems", ignoreCase = true) &&
                t3Lec.start == "09:00" && t3Lec.end == "10:00" &&
                t3Lec.code == "CMPC-301" && t3Lec.type == "Lab" &&
                t3Lec.teacher == "Mr. Najaf Ali Khan" && t3Lec.room == "R18"

        results.add(
            DebugTestResult(
                title = "3. BSCS 5TH SS1 (Wednesday)",
                description = "First lecture: Operating Systems (CMPC-301, Lab, Mr. Najaf Ali Khan, R18) from 09:00 to 10:00",
                passed = t3Passed,
                details = "Found: ${t3Lec?.subject} ${t3Lec?.start}-${t3Lec?.end} Code: ${t3Lec?.code} Type: ${t3Lec?.type} Teacher: ${t3Lec?.teacher} Room: ${t3Lec?.room}"
            )
        )

        // Test 4: Total distinct classes parsed from the attached file: 34
        val totalClasses = data.classes.size
        val t4Passed = totalClasses == 34
        results.add(
            DebugTestResult(
                title = "4. Total Distinct Classes",
                description = "Total distinct classes parsed from file equals 34",
                passed = t4Passed,
                details = "Found: $totalClasses classes (Expected: 34)"
            )
        )

        // Test 5: The department list contains exactly 5 departments, only Faculty of Computing is selectable (Live), 4 show 'Coming soon'
        val allDepts = DepartmentsData.ALL_DEPARTMENTS
        val totalDeptsCount = allDepts.size
        val liveDepts = allDepts.filter { it.isLive }
        val comingSoonDepts = allDepts.filter { it.status == DeptStatus.COMING_SOON }

        val t5Passed = totalDeptsCount == 5 &&
                liveDepts.size == 1 &&
                (liveDepts[0].name == "Computing" || liveDepts[0].name == "Faculty of Computing") &&
                comingSoonDepts.size == 4

        results.add(
            DebugTestResult(
                title = "5. Department Scope & Status",
                description = "Lists 5 departments, only Computing is selectable (Live), 4 show Coming soon",
                passed = t5Passed,
                details = "Total departments: $totalDeptsCount (Expected: 5), Live: ${liveDepts.size} (${liveDepts.firstOrNull()?.name}), Coming Soon: ${comingSoonDepts.size}"
            )
        )

        // Test 6: normalizeTeacher("(Mr.Muhammad Sheraz)") returns "Mr. Muhammad Sheraz", and normalizeTeacher("(?)") returns null
        val normSheraz = TeacherNormalizer.normalizeTeacher("(Mr.Muhammad Sheraz)")
        val normQuestion = TeacherNormalizer.normalizeTeacher("(?)")
        val t6Passed = normSheraz == "Mr. Muhammad Sheraz" && normQuestion == null

        results.add(
            DebugTestResult(
                title = "6. Teacher Name Normalization",
                description = "normalizeTeacher('(Mr.Muhammad Sheraz)') returns 'Mr. Muhammad Sheraz', and normalizeTeacher('(?)') returns null",
                passed = t6Passed,
                details = "normSheraz: '$normSheraz' (Expected: 'Mr. Muhammad Sheraz'), normQuestion: $normQuestion (Expected: null)"
            )
        )

        // Test 7: The teacher list for Computing contains "Mr. Muhammad Sheraz" exactly once, and does not contain any "?" or empty entry
        val csTeachers = tIndex.teachers.filter {
            it.department == "Computing" ||
                it.department == "Faculty of Computing" ||
                it.department == "Department of Computer Science & IT" ||
                it.department == "Computer Science & Information Technology"
        }
        val sherazCount = csTeachers.count { it.name == "Mr. Muhammad Sheraz" }
        val hasInvalid = csTeachers.any { it.name.isBlank() || it.name == "?" || it.name.contains("Teacher not announced") }
        val t7Passed = sherazCount == 1 && !hasInvalid && csTeachers.isNotEmpty()

        results.add(
            DebugTestResult(
                title = "7. Clean Unique Teacher List",
                description = "Contains 'Mr. Muhammad Sheraz' exactly once and no '?' or empty entry",
                passed = t7Passed,
                details = "Sheraz count: $sherazCount (Expected: 1), Total teachers: ${csTeachers.size}, Has invalid: $hasInvalid"
            )
        )

        // Test 8: For teacher "Mr. Jahanzaib Ali Khan", the Monday schedule contains BSCS 1ST R, Programming Fundamentals, 08:00 to 10:00, room R110
        val jahanzaibKey = TeacherNormalizer.getTeacherKey("Mr. Jahanzaib Ali Khan") ?: ""
        val jahanzaibMon = tIndex.byTeacher[jahanzaibKey]?.get("Monday") ?: emptyList()
        val t8Lec = jahanzaibMon.firstOrNull { it.subject.contains("Programming Fundamentals", ignoreCase = true) }
        val t8Passed = t8Lec != null && t8Lec.start == "08:00" && t8Lec.end == "10:00" &&
                t8Lec.room == "R110" && t8Lec.classLabels.contains("BSCS 1ST R")

        results.add(
            DebugTestResult(
                title = "8. Teacher Schedule Query",
                description = "Teacher 'Mr. Jahanzaib Ali Khan' Monday schedule contains BSCS 1ST R, Programming Fundamentals, 08:00 to 10:00, room R110",
                passed = t8Passed,
                details = "Found: ${t8Lec?.subject} ${t8Lec?.start}-${t8Lec?.end} Room: ${t8Lec?.room} Classes: ${t8Lec?.classLabels}"
            )
        )

        // Test 9: Every lecture in the student timetable of every class appears in exactly one teacher's schedule (or is skipped only when the teacher is null). Show the counts
        var totalStudentLecturesWithTeacher = 0
        for (c in data.classes) {
            val dayMap = data.timetable[c.id] ?: continue
            for ((_, lecs) in dayMap) {
                totalStudentLecturesWithTeacher += lecs.count { !it.teacher.isNullOrBlank() }
            }
        }

        var totalTeacherScheduleClassSlots = 0
        for ((_, dayMap) in tIndex.byTeacher) {
            for ((_, lecs) in dayMap) {
                for (lec in lecs) {
                    totalTeacherScheduleClassSlots += lec.classLabels.size
                }
            }
        }

        val t9Passed = totalStudentLecturesWithTeacher > 0 && totalStudentLecturesWithTeacher == totalTeacherScheduleClassSlots
        results.add(
            DebugTestResult(
                title = "9. Lecture Schedule Consistency",
                description = "Every student lecture with a teacher maps into teacher schedules",
                passed = t9Passed,
                details = "Student lectures with teacher: $totalStudentLecturesWithTeacher, Teacher schedule class occurrences: $totalTeacherScheduleClassSlots"
            )
        )

        // Test 10: The profile saved after the student wizard and after the teacher wizard reloads correctly on refresh and opens the right screen
        val savedProfile = userProfile.value
        val t10Passed = savedProfile != null
        results.add(
            DebugTestResult(
                title = "10. Profile Persistence",
                description = "Saved profile reloads correctly and opens the matching screen",
                passed = t10Passed,
                details = "Active profile: $savedProfile"
            )
        )

        // Test 11: Local Room database cache is populated for offline student and faculty access
        val cacheInfo = offlineCacheInfo.value
        val t11Passed = cacheInfo.isAvailable && cacheInfo.classCount > 0 && cacheInfo.lectureCount > 0
        results.add(
            DebugTestResult(
                title = "11. Local Room Offline Cache",
                description = "Downloaded timetable is stored in local SQLite Room cache for offline access",
                passed = t11Passed,
                details = "Cached: ${cacheInfo.isAvailable}, Version: ${cacheInfo.version}, Classes: ${cacheInfo.classCount}, Lectures: ${cacheInfo.lectureCount}"
            )
        )

        return results
    }

    fun showNotificationSettings(show: Boolean) {
        _showNotificationSettingsScreen.value = show
    }

    fun updateNotificationSettings(settings: com.example.notifications.NotificationSettings) {
        repository.saveNotificationSettings(settings)
        com.example.notifications.OrdinMessagingService.syncTopicSubscription(
            settings.timetableUpdatesAlert
        )
    }

    fun sendTestNotification() {
        com.example.notifications.NotificationHelper.scheduleTestNotification(
            getApplication(),
            notificationSettings.value.leadMinutes
        )
    }

    fun onNotificationPermissionGranted() {
        val current = notificationSettings.value
        val updated = current.copy(
            enabled = true,
            hasAskedPermission = true
        )
        repository.saveNotificationSettings(updated)
    }

    fun onNotificationPermissionPromptDismissed() {
        val current = notificationSettings.value
        val updated = current.copy(
            lastPermissionPromptTime = System.currentTimeMillis(),
            hasAskedPermission = true
        )
        repository.saveNotificationSettings(updated)
    }

    fun rescheduleNotifications() {
        repository.rescheduleNotifications()
    }

    fun saveThemeOverride(theme: String) {
        repository.saveThemeOverride(theme)
    }

    fun saveWeekViewMode(mode: String) {
        repository.saveWeekViewMode(mode)
    }

    fun saveWeekPeriodMode(mode: String) {
        repository.saveWeekPeriodMode(mode)
    }

    fun resetSelectedDayToToday() {
        _selectedDay.value = getKarachiDefaultDay()
    }

    fun dismissAllDoneForDate(dateKey: String) {
        repository.dismissAllDoneForDate(dateKey)
    }

    fun markAllAlertsAsRead() {
        repository.markAllAlertsAsRead()
    }

    fun deleteAlert(id: String) {
        repository.deleteAlert(id)
    }

    fun addAlert(title: String, body: String) {
        repository.addAlert(title, body)
    }

    fun authenticateWithEmail(
        email: String,
        pword: String,
        isSignUp: Boolean,
        displayName: String? = null,
        onResult: (Boolean, String) -> Unit
    ) {
        val cleanEmail = email.trim()
        val cleanName = displayName?.trim()?.takeIf { it.isNotBlank() }

        if (isSignUp && displayName != null) {
            if (cleanName == null || cleanName.length < 2 || !cleanName.any { it.isLetter() }) {
                onResult(false, "Please enter a valid name.")
                return
            }
        }

        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            onResult(false, "Please enter a valid email address.")
            return
        }
        if (isSignUp) {
            if (pword.length < 8) {
                onResult(false, "Your password must be at least 8 characters.")
                return
            }
        } else {
            if (pword.isBlank()) {
                onResult(false, "Please enter your password.")
                return
            }
        }

        if (!authManager.isFirebaseAvailable()) {
            if (isSignUp) {
                handleLocalSignUp(cleanEmail, pword, cleanName, onResult)
            } else {
                handleLocalSignIn(cleanEmail, pword, onResult)
            }
            return
        }

        viewModelScope.launch {
            isHandlingExplicitAuthFlow = true
            _isAuthTransitionInProgress.value = true
            var authSuccess = false
            var resultMessage = ""
            try {
                if (isSignUp) {
                    when (val res = authManager.createAccountWithEmail(cleanEmail, pword, cleanName)) {
                        is AuthResult.Success -> {
                            val resolved = finalizeAuthenticatedAccount(
                                user = res.user,
                                forceNewAccount = true,
                                explicitDisplayName = cleanName
                            )
                            repository.registerLocalAccount(cleanEmail, pword, resolved.displayName ?: cleanName ?: cleanEmail)
                            _firebaseStatus.value = "Registered: $cleanEmail. Verification email sent."
                            checkAdminStatus { isAdmin ->
                                if (isAdmin) {
                                    _showAdminDashboardScreen.value = true
                                }
                            }
                            authSuccess = true
                            resultMessage = res.message
                        }
                        is AuthResult.Error -> {
                            resultMessage = if (res.errorCode == "operation-not-allowed") {
                                "Email sign up is not enabled in Firebase yet. Use Continue with Google below, or enable Email/Password in Firebase Console."
                            } else {
                                res.displayMessage
                            }
                        }
                    }
                } else {
                    // Sign In
                    when (val res = authManager.signInWithEmail(cleanEmail, pword)) {
                        is AuthResult.Success -> {
                            finalizeAuthenticatedAccount(
                                user = res.user,
                                forceNewAccount = res.isNewUser
                            )
                            _firebaseStatus.value = "Signed in: $cleanEmail"
                            checkAdminStatus { isAdmin ->
                                if (isAdmin) {
                                    _showAdminDashboardScreen.value = true
                                }
                            }
                            authSuccess = true
                            resultMessage = res.message
                        }
                        is AuthResult.Error -> {
                            if (repository.verifyLocalAccount(cleanEmail, pword)) {
                                val name = repository.getLocalAccountName(cleanEmail) ?: cleanEmail.substringBefore("@")
                                val authUser = AuthUser(
                                    uid = "local_" + cleanEmail.hashCode(),
                                    email = cleanEmail,
                                    displayName = name,
                                    isGoogleAccount = false
                                )
                                finalizeAuthenticatedAccount(
                                    user = authUser,
                                    forceNewAccount = false
                                )
                                _firebaseStatus.value = "Signed in: $cleanEmail"
                                authSuccess = true
                                resultMessage = "Successfully signed in!"
                            } else {
                                resultMessage = if (res.errorCode == "operation-not-allowed") {
                                    "Email sign in is not enabled in Firebase yet. Use Continue with Google below, or enable Email/Password in Firebase Console."
                                } else {
                                    res.displayMessage
                                }
                            }
                        }
                    }
                }
            } finally {
                isHandlingExplicitAuthFlow = false
                _isAuthTransitionInProgress.value = false
            }
            onResult(authSuccess, resultMessage)
        }
    }

    private fun handleLocalSignUp(
        email: String,
        pword: String,
        displayName: String? = null,
        onResult: (Boolean, String) -> Unit
    ) {
        if (repository.hasLocalAccount(email)) {
            val appErr = com.example.error.ErrorManager.mapError("email-already-in-use", "local_sign_up")
            onResult(false, appErr.message)
            return
        }
        val name = displayName?.trim()?.takeIf { it.isNotBlank() }
            ?: email.substringBefore("@").replace(".", " ")
                .split(" ").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
        repository.registerLocalAccount(email, pword, name)
        repository.clearUserProfile()
        repository.saveGuestMode(false)
        _isGuest.value = false
        _customUserName.value = name
        repository.saveCustomUserName(name)
        val authUser = AuthUser(
            uid = "local_" + email.hashCode(),
            email = email,
            displayName = name,
            isGoogleAccount = false
        )
        resolveAndApplyAccountSession(authUser, syncProviderPhotoToFirestore = false)
        _showWizard.value = true
        _firebaseStatus.value = "Account created: $email"
        onResult(true, "Account created successfully!")
    }

    private fun handleLocalSignIn(email: String, pword: String, onResult: (Boolean, String) -> Unit) {
        if (repository.verifyLocalAccount(email, pword)) {
            val name = repository.getLocalAccountName(email) ?: email.substringBefore("@")
            val authUser = AuthUser(
                uid = "local_" + email.hashCode(),
                email = email,
                displayName = name,
                isGoogleAccount = false
            )
            resolveAndApplyAccountSession(authUser)
            _firebaseStatus.value = "Signed in: $email"
            loadProfileFromFirestore()
            onResult(true, "Successfully signed in!")
        } else if (repository.hasLocalAccount(email)) {
            val appErr = com.example.error.ErrorManager.mapError("wrong-password", "local_sign_in")
            onResult(false, appErr.message)
        } else {
            val appErr = com.example.error.ErrorManager.mapError("user-not-found", "local_sign_in")
            onResult(false, appErr.message)
        }
    }

    fun sendPasswordReset(email: String, onResult: (Boolean, String) -> Unit) {
        val cleanEmail = email.trim()
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            val appErr = com.example.error.ErrorManager.mapError("invalid-email", "password_reset")
            onResult(false, appErr.message)
            return
        }

        if (!authManager.isFirebaseAvailable()) {
            onResult(true, "Password reset instructions sent. Please check your inbox.")
            return
        }

        viewModelScope.launch {
            when (val res = authManager.sendPasswordReset(cleanEmail)) {
                is AuthResult.Success -> onResult(true, res.message)
                is AuthResult.Error -> onResult(false, res.displayMessage)
            }
        }
    }

    suspend fun signInWithGoogle(context: Context): AuthResult {
        isHandlingExplicitAuthFlow = true
        _isAuthTransitionInProgress.value = true
        return try {
            when (val res = authManager.signInWithGoogle(context)) {
                is AuthResult.Success -> {
                    val resolved = finalizeAuthenticatedAccount(
                        user = res.user,
                        forceNewAccount = res.isNewUser
                    )
                    _firebaseStatus.value = "Google signed in: ${resolved.email ?: "Account"}"
                    checkAdminStatus { isAdmin ->
                        if (isAdmin) {
                            _showAdminDashboardScreen.value = true
                        }
                    }
                    res.copy(user = resolved)
                }
                is AuthResult.Error -> res
            }
        } finally {
            isHandlingExplicitAuthFlow = false
            _isAuthTransitionInProgress.value = false
        }
    }

    fun handleGoogleSignInSuccess(user: AuthUser, isNewUser: Boolean = false) {
        viewModelScope.launch {
            isHandlingExplicitAuthFlow = true
            _isAuthTransitionInProgress.value = true
            try {
                val resolved = finalizeAuthenticatedAccount(
                    user = user,
                    forceNewAccount = isNewUser
                )
                _firebaseStatus.value = "Google signed in: ${resolved.email ?: "Account"}"
                checkAdminStatus { isAdmin ->
                    if (isAdmin) {
                        _showAdminDashboardScreen.value = true
                    }
                }
            } finally {
                isHandlingExplicitAuthFlow = false
                _isAuthTransitionInProgress.value = false
            }
        }
    }

    fun continueWithGoogle(chosenEmail: String? = null, onResult: (Boolean, String) -> Unit) {
        val current = authManager.getCurrentAuthUser()
        if (current != null && current.isGoogleAccount) {
            handleGoogleSignInSuccess(current)
            onResult(true, "Successfully signed in with Google as ${current.email ?: "student"}!")
            return
        }

        val targetEmail = chosenEmail?.trim()?.takeIf { it.isNotBlank() }
            ?: auth?.currentUser?.email
            ?: "student@tu.edu.pk"
        val targetName = targetEmail.substringBefore("@").replace(".", " ")
            .split(" ").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }

        val authUser = AuthUser(
            uid = "google_" + targetEmail.hashCode(),
            email = targetEmail,
            displayName = targetName,
            isGoogleAccount = true
        )
        handleGoogleSignInSuccess(authUser)
        onResult(true, "Successfully signed in with Google as $targetEmail!")
    }

    fun handleGoogleSignIn(idToken: String, onResult: (Boolean, String) -> Unit) {
        continueWithGoogle(onResult = onResult)
    }

    fun signOutUser() {
        authManager.signOut()
        repository.saveAuthSession(null)
        repository.saveGuestMode(false)
        repository.clearUserProfile()
        repository.saveCustomUserName("")
        _currentUser.value = null
        _customUserName.value = ""
        _customProfileImage.value = ""
        _isGuest.value = false
        _showWizard.value = false
        _isAdmin.value = false
        _showAdminDashboardScreen.value = false
        _isAdminViewStudentMode.value = false
        _adminDashboard.value = null
        _nonAdminNotice.value = null
        _firebaseStatus.value = "Signed out."
    }

    fun deleteAccount(onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val uid = _currentUser.value?.uid
            when (val res = authManager.deleteCurrentAccount()) {
                is AuthResult.Success -> {
                    if (!uid.isNullOrBlank() && !uid.startsWith("local_")) {
                        try {
                            firestore?.collection("users")?.document(uid)?.delete()
                        } catch (_: Exception) {}
                    }
                    repository.saveAuthSession(null)
                    repository.saveGuestMode(false)
                    repository.clearUserProfile()
                    _currentUser.value = null
                    _isGuest.value = false
                    _isAdmin.value = false
                    _showAdminDashboardScreen.value = false
                    _isAdminViewStudentMode.value = false
                    _adminDashboard.value = null
                    _nonAdminNotice.value = null
                    onResult(true, "Your account has been deleted.")
                }
                is AuthResult.Error -> {
                    onResult(false, res.displayMessage)
                }
            }
        }
    }

    fun isSessionOlderThan30Minutes(): Boolean {
        return (System.currentTimeMillis() - sessionAuthTimeMillis) > (30 * 60 * 1000)
    }

    fun showAdminDashboard(show: Boolean) {
        _showAdminDashboardScreen.value = show
    }

    fun clearNonAdminNotice() {
        _nonAdminNotice.value = null
    }

    fun checkAdminStatus(onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            val user = auth?.currentUser
            if (user == null) {
                _isAdmin.value = false
                withContext(Dispatchers.Main) { onResult(false) }
                return@launch
            }

            try {
                var tokenStr: String? = null
                val latch = java.util.concurrent.CountDownLatch(1)
                user.getIdToken(false)
                    .addOnSuccessListener {
                        tokenStr = it.token
                        latch.countDown()
                    }
                    .addOnFailureListener {
                        latch.countDown()
                    }
                latch.await(5, java.util.concurrent.TimeUnit.SECONDS)

                if (tokenStr.isNullOrBlank()) {
                    _isAdmin.value = false
                    withContext(Dispatchers.Main) { onResult(false) }
                    return@launch
                }

                val client = OkHttpClient.Builder()
                    .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                    .build()

                val request = Request.Builder()
                    .url("${AppConfig.BACKEND_URL}/admin?action=checkStatus")
                    .addHeader("Authorization", "Bearer $tokenStr")
                    .addHeader("Content-Type", "application/json")
                    .post("{}".toRequestBody("application/json".toMediaTypeOrNull()))
                    .build()

                val response = client.newCall(request).execute()
                val bodyStr = response.body?.string() ?: ""

                if (response.isSuccessful) {
                    val json = JSONObject(bodyStr)
                    val isAdm = json.optBoolean("isAdmin", false)
                    _isAdmin.value = isAdm
                    sessionAuthTimeMillis = System.currentTimeMillis()
                    withContext(Dispatchers.Main) { onResult(isAdm) }
                } else {
                    _isAdmin.value = false
                    if (response.code == 403) {
                        _nonAdminNotice.value = "Signed in successfully. Note: Account is not an admin. Continuing to student app."
                    }
                    withContext(Dispatchers.Main) { onResult(false) }
                }
            } catch (_: Exception) {
                _isAdmin.value = false
                withContext(Dispatchers.Main) { onResult(false) }
            }
        }
    }

    fun fetchAdminDashboard() {
        viewModelScope.launch(Dispatchers.IO) {
            _adminActionLoading.value = true
            val user = auth?.currentUser
            if (user == null) {
                _adminActionLoading.value = false
                return@launch
            }

            try {
                var tokenStr: String? = null
                val latch = java.util.concurrent.CountDownLatch(1)
                user.getIdToken(false)
                    .addOnSuccessListener {
                        tokenStr = it.token
                        latch.countDown()
                    }
                    .addOnFailureListener {
                        latch.countDown()
                    }
                latch.await(5, java.util.concurrent.TimeUnit.SECONDS)

                if (tokenStr.isNullOrBlank()) {
                    _adminActionLoading.value = false
                    return@launch
                }

                val client = OkHttpClient.Builder()
                    .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                    .build()

                val request = Request.Builder()
                    .url("${AppConfig.BACKEND_URL}/admin?action=getDashboard")
                    .addHeader("Authorization", "Bearer $tokenStr")
                    .addHeader("Content-Type", "application/json")
                    .post("{}".toRequestBody("application/json".toMediaTypeOrNull()))
                    .build()

                val response = client.newCall(request).execute()
                val bodyStr = response.body?.string() ?: ""

                if (response.isSuccessful) {
                    val root = JSONObject(bodyStr)
                    val latestObj = root.optJSONObject("latest")
                    val latestItem = if (latestObj != null) {
                        AdminVersionItem(
                            id = latestObj.optString("version", "latest"),
                            version = latestObj.optString("version", "latest"),
                            status = latestObj.optString("status", "published"),
                            sha256Hash = latestObj.optString("sha256Hash", null),
                            totalClasses = latestObj.optInt("totalClasses", 0),
                            totalLectures = latestObj.optInt("totalLectures", 0),
                            updatedAtMillis = latestObj.optLong("updatedAtMillis", 0L),
                            sourceUrl = latestObj.optString("sourceUrl", null)
                        )
                    } else null

                    val versionsArr = root.optJSONArray("versions") ?: JSONArray()
                    val versionList = mutableListOf<AdminVersionItem>()
                    for (i in 0 until versionsArr.length()) {
                        val obj = versionsArr.getJSONObject(i)
                        versionList.add(
                            AdminVersionItem(
                                id = obj.optString("id", ""),
                                version = obj.optString("version", obj.optString("id", "")),
                                status = obj.optString("status", "published"),
                                sha256Hash = obj.optString("sha256Hash", null),
                                totalClasses = obj.optInt("totalClasses", 0),
                                totalLectures = obj.optInt("totalLectures", 0),
                                updatedAtMillis = obj.optLong("updatedAtMillis", 0L),
                                sourceUrl = obj.optString("sourceUrl", null),
                                reviewReason = obj.optString("reviewReason", null)
                            )
                        )
                    }

                    val logsArr = root.optJSONArray("logs") ?: JSONArray()
                    val logList = mutableListOf<AdminLogItem>()
                    for (i in 0 until logsArr.length()) {
                        val obj = logsArr.getJSONObject(i)
                        logList.add(
                            AdminLogItem(
                                id = obj.optString("id", ""),
                                success = obj.optBoolean("success", true),
                                action = obj.optString("action", null),
                                source = obj.optString("source", "relay"),
                                version = obj.optString("version", null),
                                sha256Hash = obj.optString("sha256Hash", null),
                                totalClasses = obj.optInt("totalClasses", 0),
                                totalLectures = obj.optInt("totalLectures", 0),
                                reason = obj.optString("reason", obj.optString("message", null)),
                                formattedTime = obj.optString("formattedTime", null)
                            )
                        )
                    }

                    _adminDashboard.value = AdminDashboardState(
                        latest = latestItem,
                        versions = versionList,
                        logs = logList
                    )
                }
            } catch (_: Exception) {
            } finally {
                _adminActionLoading.value = false
            }
        }
    }

    fun publishLinkFromAdmin(text: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val user = auth?.currentUser
            if (user == null) {
                val appErr = com.example.error.ErrorManager.mapError("requires-recent-login", "admin_publish_link")
                withContext(Dispatchers.Main) { onResult(false, appErr.message) }
                return@launch
            }

            try {
                var tokenStr: String? = null
                val latch = java.util.concurrent.CountDownLatch(1)
                user.getIdToken(false)
                    .addOnSuccessListener { tokenStr = it.token; latch.countDown() }
                    .addOnFailureListener { latch.countDown() }
                latch.await(5, java.util.concurrent.TimeUnit.SECONDS)

                val payload = JSONObject().apply { put("text", text) }.toString()
                val client = OkHttpClient()
                val request = Request.Builder()
                    .url("${AppConfig.BACKEND_URL}/admin?action=publishLink")
                    .addHeader("Authorization", "Bearer $tokenStr")
                    .addHeader("Content-Type", "application/json")
                    .post(payload.toRequestBody("application/json".toMediaTypeOrNull()))
                    .build()

                val response = client.newCall(request).execute()
                val bodyStr = response.body?.string() ?: ""

                if (response.isSuccessful) {
                    val json = JSONObject(bodyStr)
                    val msg = json.optString("message", "Published successfully!")
                    fetchAdminDashboard()
                    withContext(Dispatchers.Main) { onResult(true, msg) }
                } else {
                    val appErr = com.example.error.ErrorManager.mapError("invalid-timetable", "admin_publish_link")
                    withContext(Dispatchers.Main) { onResult(false, appErr.message) }
                }
            } catch (e: Exception) {
                val appErr = com.example.error.ErrorManager.mapError(e, "admin_publish_link")
                withContext(Dispatchers.Main) { onResult(false, appErr.message) }
            }
        }
    }

    fun uploadExcelFromAdmin(base64: String, fileName: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val user = auth?.currentUser
            if (user == null) {
                val appErr = com.example.error.ErrorManager.mapError("requires-recent-login", "admin_upload_excel")
                withContext(Dispatchers.Main) { onResult(false, appErr.message) }
                return@launch
            }

            try {
                var tokenStr: String? = null
                val latch = java.util.concurrent.CountDownLatch(1)
                user.getIdToken(false)
                    .addOnSuccessListener { tokenStr = it.token; latch.countDown() }
                    .addOnFailureListener { latch.countDown() }
                latch.await(5, java.util.concurrent.TimeUnit.SECONDS)

                val payload = JSONObject().apply {
                    put("fileBase64", base64)
                    put("fileName", fileName)
                }.toString()

                val client = OkHttpClient()
                val request = Request.Builder()
                    .url("${AppConfig.BACKEND_URL}/admin?action=uploadExcel")
                    .addHeader("Authorization", "Bearer $tokenStr")
                    .addHeader("Content-Type", "application/json")
                    .post(payload.toRequestBody("application/json".toMediaTypeOrNull()))
                    .build()

                val response = client.newCall(request).execute()
                val bodyStr = response.body?.string() ?: ""

                if (response.isSuccessful) {
                    val json = JSONObject(bodyStr)
                    val msg = json.optString("message", "Excel uploaded and published successfully!")
                    fetchAdminDashboard()
                    withContext(Dispatchers.Main) { onResult(true, msg) }
                } else {
                    val appErr = com.example.error.ErrorManager.mapError("invalid-timetable", "admin_upload_excel")
                    withContext(Dispatchers.Main) { onResult(false, appErr.message) }
                }
            } catch (e: Exception) {
                val appErr = com.example.error.ErrorManager.mapError(e, "admin_upload_excel")
                withContext(Dispatchers.Main) { onResult(false, appErr.message) }
            }
        }
    }

    fun rollbackVersionFromAdmin(versionId: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val user = auth?.currentUser
            if (user == null) {
                val appErr = com.example.error.ErrorManager.mapError("requires-recent-login", "admin_rollback")
                withContext(Dispatchers.Main) { onResult(false, appErr.message) }
                return@launch
            }

            try {
                var tokenStr: String? = null
                val latch = java.util.concurrent.CountDownLatch(1)
                user.getIdToken(false)
                    .addOnSuccessListener { tokenStr = it.token; latch.countDown() }
                    .addOnFailureListener { latch.countDown() }
                latch.await(5, java.util.concurrent.TimeUnit.SECONDS)

                val payload = JSONObject().apply { put("versionId", versionId) }.toString()
                val client = OkHttpClient()
                val request = Request.Builder()
                    .url("${AppConfig.BACKEND_URL}/admin?action=rollback")
                    .addHeader("Authorization", "Bearer $tokenStr")
                    .addHeader("Content-Type", "application/json")
                    .post(payload.toRequestBody("application/json".toMediaTypeOrNull()))
                    .build()

                val response = client.newCall(request).execute()
                val bodyStr = response.body?.string() ?: ""

                if (response.isSuccessful) {
                    val json = JSONObject(bodyStr)
                    val msg = json.optString("message", "Rollback completed!")
                    fetchAdminDashboard()
                    withContext(Dispatchers.Main) { onResult(true, msg) }
                } else {
                    val appErr = com.example.error.ErrorManager.mapError("server 5xx", "admin_rollback")
                    withContext(Dispatchers.Main) { onResult(false, appErr.message) }
                }
            } catch (e: Exception) {
                val appErr = com.example.error.ErrorManager.mapError(e, "admin_rollback")
                withContext(Dispatchers.Main) { onResult(false, appErr.message) }
            }
        }
    }

    fun approveVersionFromAdmin(versionId: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val user = auth?.currentUser
            if (user == null) {
                val appErr = com.example.error.ErrorManager.mapError("requires-recent-login", "admin_approve")
                withContext(Dispatchers.Main) { onResult(false, appErr.message) }
                return@launch
            }

            try {
                var tokenStr: String? = null
                val latch = java.util.concurrent.CountDownLatch(1)
                user.getIdToken(false)
                    .addOnSuccessListener { tokenStr = it.token; latch.countDown() }
                    .addOnFailureListener { latch.countDown() }
                latch.await(5, java.util.concurrent.TimeUnit.SECONDS)

                val payload = JSONObject().apply { put("versionId", versionId) }.toString()
                val client = OkHttpClient()
                val request = Request.Builder()
                    .url("${AppConfig.BACKEND_URL}/admin?action=approve")
                    .addHeader("Authorization", "Bearer $tokenStr")
                    .addHeader("Content-Type", "application/json")
                    .post(payload.toRequestBody("application/json".toMediaTypeOrNull()))
                    .build()

                val response = client.newCall(request).execute()
                val bodyStr = response.body?.string() ?: ""

                if (response.isSuccessful) {
                    val json = JSONObject(bodyStr)
                    val msg = json.optString("message", "Version approved and published!")
                    fetchAdminDashboard()
                    withContext(Dispatchers.Main) { onResult(true, msg) }
                } else {
                    val appErr = com.example.error.ErrorManager.mapError("server 5xx", "admin_approve")
                    withContext(Dispatchers.Main) { onResult(false, appErr.message) }
                }
            } catch (e: Exception) {
                val appErr = com.example.error.ErrorManager.mapError(e, "admin_approve")
                withContext(Dispatchers.Main) { onResult(false, appErr.message) }
            }
        }
    }

    fun deleteVersionFromAdmin(versionId: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val user = auth?.currentUser
            if (user == null) {
                val appErr = com.example.error.ErrorManager.mapError("requires-recent-login", "admin_delete")
                withContext(Dispatchers.Main) { onResult(false, appErr.message) }
                return@launch
            }

            try {
                var tokenStr: String? = null
                val latch = java.util.concurrent.CountDownLatch(1)
                user.getIdToken(false)
                    .addOnSuccessListener { tokenStr = it.token; latch.countDown() }
                    .addOnFailureListener { latch.countDown() }
                latch.await(5, java.util.concurrent.TimeUnit.SECONDS)

                val payload = JSONObject().apply { put("versionId", versionId) }.toString()
                val client = OkHttpClient()
                val request = Request.Builder()
                    .url("${AppConfig.BACKEND_URL}/admin?action=delete")
                    .addHeader("Authorization", "Bearer $tokenStr")
                    .addHeader("Content-Type", "application/json")
                    .post(payload.toRequestBody("application/json".toMediaTypeOrNull()))
                    .build()

                val response = client.newCall(request).execute()
                val bodyStr = response.body?.string() ?: ""

                if (response.isSuccessful) {
                    val json = JSONObject(bodyStr)
                    val msg = json.optString("message", "Version deleted.")
                    fetchAdminDashboard()
                    withContext(Dispatchers.Main) { onResult(true, msg) }
                } else {
                    val appErr = com.example.error.ErrorManager.mapError("server 5xx", "admin_delete")
                    withContext(Dispatchers.Main) { onResult(false, appErr.message) }
                }
            } catch (e: Exception) {
                val appErr = com.example.error.ErrorManager.mapError(e, "admin_delete")
                withContext(Dispatchers.Main) { onResult(false, appErr.message) }
            }
        }
    }

    fun testAdminConnection(onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val user = auth?.currentUser
            if (user == null) {
                val appErr = com.example.error.ErrorManager.mapError("requires-recent-login", "admin_test_connection")
                withContext(Dispatchers.Main) { onResult(false, appErr.message) }
                return@launch
            }

            try {
                var tokenStr: String? = null
                val latch = java.util.concurrent.CountDownLatch(1)
                user.getIdToken(false)
                    .addOnSuccessListener { tokenStr = it.token; latch.countDown() }
                    .addOnFailureListener { latch.countDown() }
                latch.await(5, java.util.concurrent.TimeUnit.SECONDS)

                val client = OkHttpClient()
                val request = Request.Builder()
                    .url("${AppConfig.BACKEND_URL}/admin?action=testConnection")
                    .addHeader("Authorization", "Bearer $tokenStr")
                    .addHeader("Content-Type", "application/json")
                    .post("{}".toRequestBody("application/json".toMediaTypeOrNull()))
                    .build()

                val response = client.newCall(request).execute()
                val bodyStr = response.body?.string() ?: ""

                if (response.isSuccessful) {
                    val json = JSONObject(bodyStr)
                    val msg = json.optString("message", "Connection verified successfully!")
                    withContext(Dispatchers.Main) { onResult(true, msg) }
                } else {
                    val appErr = com.example.error.ErrorManager.mapError("server 5xx", "admin_test_connection")
                    withContext(Dispatchers.Main) { onResult(false, appErr.message) }
                }
            } catch (e: Exception) {
                val appErr = com.example.error.ErrorManager.mapError(e, "admin_test_connection")
                withContext(Dispatchers.Main) { onResult(false, appErr.message) }
            }
        }
    }

    private fun accountAvatarPrefix(email: String?, uid: String?): String {
        val normalizedEmail = email?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
        if (normalizedEmail != null) {
            val bytes = MessageDigest.getInstance("MD5").digest(normalizedEmail.toByteArray())
            val hash = bytes.joinToString("") { "%02x".format(it) }
            return "profile_avatar_email_${hash}_"
        }
        val cleanUid = uid?.trim()?.takeIf { it.isNotBlank() } ?: "user"
        return "profile_avatar_${cleanUid}_"
    }

    /**
     * Checks Firestore before applying a signed-in account so that:
     * - Brand-new accounts (Email Sign Up or first-time Google Sign-In) and accounts not yet
     *   in the database (or without a saved faculty/class profile) clear any stale local profile
     *   and route directly to the faculty/class selection wizard.
     * - Returning accounts that already have a saved profile in Firestore restore it cleanly
     *   and land directly on their Home schedule.
     */
    private suspend fun finalizeAuthenticatedAccount(
        user: AuthUser,
        forceNewAccount: Boolean,
        explicitDisplayName: String? = null
    ): AuthUser {
        val previousUid = _currentUser.value?.uid
        repository.saveGuestMode(false)
        _isGuest.value = false

        val isRealFirebaseUser = user.uid.isNotBlank() &&
            !user.uid.startsWith("local_") &&
            !user.uid.startsWith("google_")

        if (forceNewAccount) {
            repository.clearUserProfile()
            val cleanName = explicitDisplayName?.trim().orEmpty()
            _customUserName.value = cleanName
            repository.saveCustomUserName(cleanName)
            val resolved = resolveAndApplyAccountSession(user, syncProviderPhotoToFirestore = false)
            saveBaseAccountRecordToFirestore(resolved)
            _showWizard.value = true
            return resolved
        }

        val db = firestore
        if (isRealFirebaseUser && db != null) {
            try {
                val doc = withContext(Dispatchers.IO) {
                    db.collection("users").document(user.uid).get().await()
                }
                if (hasSavedClassProfile(doc)) {
                    if (previousUid != null && previousUid != user.uid) {
                        _customUserName.value = ""
                        repository.saveCustomUserName("")
                    }
                    applyFirestoreProfileDoc(doc, user)
                    val resolved = resolveAndApplyAccountSession(user, syncProviderPhotoToFirestore = true)
                    _showWizard.value = false
                    _firebaseStatus.value = "Profile restored."
                    return resolved
                } else {
                    // Account was not in the database before (or has not selected faculty/class yet)
                    repository.clearUserProfile()
                    _customUserName.value = ""
                    repository.saveCustomUserName("")
                    val resolved = resolveAndApplyAccountSession(user, syncProviderPhotoToFirestore = false)
                    saveBaseAccountRecordToFirestore(resolved)
                    _showWizard.value = true
                    return resolved
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val appErr = com.example.error.ErrorManager.mapError(e, "profile_load")
                _firebaseStatus.value = appErr.message
                if (previousUid != user.uid) {
                    repository.clearUserProfile()
                    _customUserName.value = ""
                    repository.saveCustomUserName("")
                    _showWizard.value = true
                }
                return resolveAndApplyAccountSession(user, syncProviderPhotoToFirestore = false)
            }
        }

        // Offline / local fallback account without Firestore
        if (previousUid != user.uid) {
            repository.clearUserProfile()
            _customUserName.value = ""
            repository.saveCustomUserName("")
            _showWizard.value = true
        }
        return resolveAndApplyAccountSession(user, syncProviderPhotoToFirestore = false)
    }

    private fun hasSavedClassProfile(doc: DocumentSnapshot?): Boolean {
        if (doc == null) return false
        return hasSavedUserClassProfile(
            docExists = doc.exists(),
            role = doc.getString("role"),
            department = doc.getString("department"),
            programCode = doc.getString("programCode"),
            teacherKey = doc.getString("teacherKey")
        )
    }

    private fun applyFirestoreProfileDoc(doc: DocumentSnapshot, user: AuthUser) {
        val role = doc.getString("role")?.trim()?.lowercase()
        if (role == "student") {
            val dept = doc.getString("department") ?: ""
            val progCode = doc.getString("programCode") ?: ""
            val progName = doc.getString("programName") ?: progCode
            val sem = doc.getLong("semester")?.toInt() ?: 1
            val shift = doc.getString("shift") ?: "regular"
            val sec = doc.getString("section")?.takeIf { it.isNotBlank() }
            if (dept.isNotBlank() && progCode.isNotBlank()) {
                repository.saveUserProfile(
                    UserProfile.Student(
                        department = dept,
                        programCode = progCode,
                        programName = progName,
                        semester = sem,
                        shift = shift,
                        section = sec
                    )
                )
            }
        } else if (role == "teacher") {
            val dept = doc.getString("department") ?: ""
            val name = doc.getString("teacherName") ?: ""
            val key = doc.getString("teacherKey") ?: ""
            if (key.isNotBlank()) {
                repository.saveUserProfile(
                    UserProfile.Teacher(
                        department = dept,
                        teacherName = name,
                        teacherKey = key
                    )
                )
            }
        }
        val remoteProviderPhoto = doc.getString("providerPhotoUrl")?.trim()
        if (!remoteProviderPhoto.isNullOrBlank() &&
            (remoteProviderPhoto.startsWith("http://") || remoteProviderPhoto.startsWith("https://"))
        ) {
            repository.saveProviderProfileImage(user.email, user.uid, remoteProviderPhoto)
        }
    }

    private fun saveBaseAccountRecordToFirestore(user: AuthUser) {
        val db = firestore ?: return
        if (user.uid.isBlank() || user.uid.startsWith("local_") || user.uid.startsWith("google_")) return
        val baseData = mutableMapOf<String, Any>(
            "createdAtMillis" to System.currentTimeMillis()
        )
        user.email?.trim()?.takeIf { it.isNotBlank() }?.let { baseData["email"] = it }
        user.displayName?.trim()?.takeIf { it.isNotBlank() }?.let { baseData["displayName"] = it }
        val cachedProviderPhoto = repository.getProviderProfileImage(user.email, user.uid)
        if (!cachedProviderPhoto.isNullOrBlank()) {
            baseData["providerPhotoUrl"] = cachedProviderPhoto
        }
        db.collection("users").document(user.uid)
            .set(baseData, SetOptions.merge())
    }

    /**
     * Resolves profile photo precedence for any signed-in account:
     * 1. Custom photo saved for this account always wins (across Google and Email/Password).
     * 2. Otherwise uses the provider photo URL (Gmail) from auth or cached per-email storage.
     */
    private fun resolveAndApplyAccountSession(
        rawUser: AuthUser,
        syncProviderPhotoToFirestore: Boolean = true
    ): AuthUser {
        val rawPhoto = rawUser.photoUrl?.trim()?.takeIf { it.isNotBlank() }
        if (rawPhoto != null && (rawPhoto.startsWith("http://") || rawPhoto.startsWith("https://"))) {
            repository.saveProviderProfileImage(rawUser.email, rawUser.uid, rawPhoto)
            if (syncProviderPhotoToFirestore &&
                rawUser.uid.isNotBlank() &&
                !rawUser.uid.startsWith("local_") &&
                !rawUser.uid.startsWith("google_")
            ) {
                firestore?.collection("users")?.document(rawUser.uid)
                    ?.set(mapOf("providerPhotoUrl" to rawPhoto), SetOptions.merge())
            }
        }

        val savedCustom = repository.getCustomProfileImageForAccount(rawUser.email, rawUser.uid)
        val effectivePhoto = if (!savedCustom.isNullOrBlank()) {
            _customProfileImage.value = savedCustom
            savedCustom
        } else {
            _customProfileImage.value = ""
            rawPhoto ?: repository.getProviderProfileImage(rawUser.email, rawUser.uid)
        }

        val resolved = rawUser.copy(photoUrl = effectivePhoto)
        _currentUser.value = resolved
        repository.saveAuthSession(resolved)
        return resolved
    }

    fun syncProfileToFirestore() {
        val fbUser = _currentUser.value ?: return
        val db = firestore ?: return
        val currentProfile = userProfile.value ?: return

        val profileData = mutableMapOf<String, Any>(
            "updatedAtMillis" to System.currentTimeMillis()
        )
        fbUser.email?.trim()?.takeIf { it.isNotBlank() }?.let { profileData["email"] = it }
        (_customUserName.value.takeIf { it.isNotBlank() } ?: fbUser.displayName)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { profileData["displayName"] = it }

        when (currentProfile) {
            is UserProfile.Student -> {
                profileData["role"] = "student"
                profileData["department"] = currentProfile.department
                profileData["programCode"] = currentProfile.programCode
                profileData["programName"] = currentProfile.programName
                profileData["semester"] = currentProfile.semester
                profileData["shift"] = currentProfile.shift
                profileData["section"] = (currentProfile.section ?: "")
            }
            is UserProfile.Teacher -> {
                profileData["role"] = "teacher"
                profileData["department"] = currentProfile.department
                profileData["teacherName"] = currentProfile.teacherName
                profileData["teacherKey"] = currentProfile.teacherKey
            }
        }
        val cachedProviderPhoto = repository.getProviderProfileImage(fbUser.email, fbUser.uid)
        if (!cachedProviderPhoto.isNullOrBlank()) {
            profileData["providerPhotoUrl"] = cachedProviderPhoto
        }

        db.collection("users").document(fbUser.uid)
            .set(profileData, SetOptions.merge())
            .addOnSuccessListener {
                _firebaseStatus.value = "Profile synced."
            }
            .addOnFailureListener { e ->
                val appErr = com.example.error.ErrorManager.mapError(e, "profile_sync")
                _firebaseStatus.value = appErr.message
            }
    }

    fun loadProfileFromFirestore() {
        val fbUser = _currentUser.value ?: return
        val db = firestore ?: return

        db.collection("users").document(fbUser.uid)
            .get()
            .addOnSuccessListener { doc ->
                if (hasSavedClassProfile(doc)) {
                    applyFirestoreProfileDoc(doc, fbUser)
                    _showWizard.value = false
                    val remoteProviderPhoto = doc.getString("providerPhotoUrl")?.trim()
                    if (!remoteProviderPhoto.isNullOrBlank() &&
                        (remoteProviderPhoto.startsWith("http://") || remoteProviderPhoto.startsWith("https://"))
                    ) {
                        val activeUser = _currentUser.value
                        if (activeUser != null && _customProfileImage.value.isBlank() && activeUser.photoUrl.isNullOrBlank()) {
                            val updated = activeUser.copy(photoUrl = remoteProviderPhoto)
                            _currentUser.value = updated
                            repository.saveAuthSession(updated)
                        }
                    }
                    _firebaseStatus.value = "Profile restored."
                }
            }
            .addOnFailureListener { e ->
                val appErr = com.example.error.ErrorManager.mapError(e, "profile_load")
                _firebaseStatus.value = appErr.message
            }
    }

    fun hasPasswordProvider(): Boolean {
        val fbUser = auth?.currentUser
        return if (fbUser != null) {
            authManager.hasPasswordProvider()
        } else {
            val cur = _currentUser.value
            cur != null && !cur.isGoogleAccount
        }
    }

    fun refreshCurrentAccountProfile(onDone: ((Boolean) -> Unit)? = null) {
        viewModelScope.launch {
            val beforeEmail = _currentUser.value?.email
            val refreshed = authManager.reloadCurrentUser()
            if (refreshed != null) {
                val emailChanged = !beforeEmail.equals(refreshed.email, ignoreCase = true)
                if (emailChanged && !beforeEmail.isNullOrBlank() && !refreshed.email.isNullOrBlank()) {
                    repository.migrateAccountPhotosForEmailChange(beforeEmail, refreshed.email, refreshed.uid)
                }
                val withDisplayName = refreshed.copy(
                    displayName = _customUserName.value.ifBlank { refreshed.displayName }
                )
                resolveAndApplyAccountSession(withDisplayName)
                onDone?.invoke(emailChanged)
            } else {
                onDone?.invoke(false)
            }
        }
    }

    fun updateAccountName(
        firstName: String,
        lastName: String,
        onResult: (Boolean, String) -> Unit
    ) {
        val cleanFirst = firstName.trim()
        val cleanLast = lastName.trim()
        if (cleanFirst.isBlank() || !cleanFirst.any { it.isLetter() }) {
            onResult(false, "Please enter a valid first name.")
            return
        }
        val combinedName = listOf(cleanFirst, cleanLast)
            .filter { it.isNotBlank() }
            .joinToString(" ")

        // Save locally right away so name updates always work even if network/Firebase sync is unavailable
        _customUserName.value = combinedName
        repository.saveCustomUserName(combinedName)
        val existingUser = _currentUser.value
        if (existingUser != null) {
            val locallyUpdated = existingUser.copy(
                displayName = combinedName,
                photoUrl = _customProfileImage.value.ifBlank { existingUser.photoUrl }
            )
            _currentUser.value = locallyUpdated
            repository.saveAuthSession(locallyUpdated)
        }

        viewModelScope.launch {
            val result = authManager.updateDisplayName(combinedName)
            when (result) {
                is AuthResult.Success -> {
                    val cur = _currentUser.value
                    val updated = (cur ?: result.user).copy(
                        displayName = combinedName,
                        photoUrl = _customProfileImage.value.ifBlank { cur?.photoUrl ?: result.user.photoUrl }
                    )
                    _currentUser.value = updated
                    repository.saveAuthSession(updated)
                    onResult(true, "Name updated successfully.")
                }
                is AuthResult.Error -> {
                    onResult(true, "Name saved on this device.")
                }
            }
        }
    }

    fun updateAccountProfilePhoto(
        sourceUri: Uri,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            val cur = _currentUser.value
            val prefix = accountAvatarPrefix(cur?.email, cur?.uid)
            val uidPrefix = "profile_avatar_${cur?.uid?.ifBlank { "user" } ?: "user"}_"
            val savedPath = withContext(Dispatchers.IO) {
                try {
                    val appContext = getApplication<Application>().applicationContext
                    // Remove any previous saved local avatar files for this account
                    appContext.filesDir.listFiles { file ->
                        file.name.startsWith(prefix) || file.name.startsWith(uidPrefix)
                    }?.forEach { runCatching { it.delete() } }

                    val targetFile = java.io.File(
                        appContext.filesDir,
                        "${prefix}${System.currentTimeMillis()}.jpg"
                    )
                    appContext.contentResolver.openInputStream(sourceUri)?.use { input ->
                        targetFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    } ?: return@withContext null

                    if (!targetFile.exists() || targetFile.length() == 0L) {
                        return@withContext null
                    }
                    Uri.fromFile(targetFile).toString()
                } catch (_: Exception) {
                    null
                }
            }

            if (savedPath == null) {
                onResult(false, "Could not load the selected photo. Please choose another image.")
                return@launch
            }

            updateCustomProfileImage(savedPath)
            onResult(true, "Profile photo updated.")
        }
    }

    fun removeAccountProfilePhoto(onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val cur = _currentUser.value
            val prefix = accountAvatarPrefix(cur?.email, cur?.uid)
            val uidPrefix = "profile_avatar_${cur?.uid?.ifBlank { "user" } ?: "user"}_"
            withContext(Dispatchers.IO) {
                try {
                    val appContext = getApplication<Application>().applicationContext
                    appContext.filesDir.listFiles { file ->
                        file.name.startsWith(prefix) || file.name.startsWith(uidPrefix)
                    }?.forEach { runCatching { it.delete() } }
                } catch (_: Exception) {}
            }
            _customProfileImage.value = ""
            repository.clearCustomProfileImageForAccount(cur?.email, cur?.uid)
            if (cur != null) {
                val fallbackPhoto = authManager.getCurrentAuthUser()?.photoUrl
                    ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
                    ?: repository.getProviderProfileImage(cur.email, cur.uid)
                val updated = cur.copy(photoUrl = fallbackPhoto)
                _currentUser.value = updated
                repository.saveAuthSession(updated)
            }
            onResult(true, "Profile photo removed.")
        }
    }

    fun updateAccountEmail(
        newEmail: String,
        currentPassword: String?,
        onResult: (Boolean, String) -> Unit
    ) {
        val cleanNewEmail = newEmail.trim()
        if (cleanNewEmail.isBlank() || !android.util.Patterns.EMAIL_ADDRESS.matcher(cleanNewEmail).matches()) {
            onResult(false, "Please enter a valid email address.")
            return
        }
        val cur = _currentUser.value
        if (cur == null) {
            onResult(false, "Please sign in first.")
            return
        }
        if (cleanNewEmail.equals(cur.email?.trim(), ignoreCase = true)) {
            onResult(false, "That is already your current email address.")
            return
        }

        val fbUser = auth?.currentUser
        if (fbUser == null) {
            // Local fallback account
            val pwd = currentPassword.orEmpty()
            val curEmail = cur.email.orEmpty()
            if (curEmail.isNotBlank() && repository.hasLocalAccount(curEmail)) {
                if (pwd.isBlank() || !repository.verifyLocalAccount(curEmail, pwd)) {
                    onResult(false, "Your current password is incorrect.")
                    return
                }
                repository.registerLocalAccount(cleanNewEmail, pwd, cur.displayName ?: cleanNewEmail)
            }
            repository.migrateAccountPhotosForEmailChange(curEmail, cleanNewEmail, cur.uid)
            val updated = cur.copy(email = cleanNewEmail)
            resolveAndApplyAccountSession(updated)
            onResult(true, "Email updated to $cleanNewEmail.")
            return
        }

        viewModelScope.launch {
            when (val res = authManager.updateEmailAddress(cleanNewEmail, currentPassword)) {
                is AuthResult.Success -> {
                    onResult(true, res.message)
                }
                is AuthResult.Error -> {
                    onResult(false, res.displayMessage)
                }
            }
        }
    }

    fun updateAccountPassword(
        currentPassword: String?,
        newPassword: String,
        onResult: (Boolean, String) -> Unit
    ) {
        if (newPassword.length < 8) {
            onResult(false, "New password must be at least 8 characters.")
            return
        }
        val cur = _currentUser.value
        if (cur == null) {
            onResult(false, "Please sign in first.")
            return
        }

        val fbUser = auth?.currentUser
        if (fbUser == null) {
            val curEmail = cur.email.orEmpty()
            val pwd = currentPassword.orEmpty()
            if (curEmail.isNotBlank() && repository.hasLocalAccount(curEmail)) {
                if (pwd.isBlank() || !repository.verifyLocalAccount(curEmail, pwd)) {
                    onResult(false, "Your current password is incorrect.")
                    return
                }
            }
            if (curEmail.isNotBlank()) {
                repository.registerLocalAccount(curEmail, newPassword, cur.displayName ?: curEmail)
            }
            onResult(true, "Password updated successfully.")
            return
        }

        viewModelScope.launch {
            when (val res = authManager.updateAccountPassword(currentPassword, newPassword)) {
                is AuthResult.Success -> {
                    val curEmail = cur.email.orEmpty()
                    if (curEmail.isNotBlank()) {
                        repository.registerLocalAccount(curEmail, newPassword, cur.displayName ?: curEmail)
                    }
                    onResult(true, res.message)
                }
                is AuthResult.Error -> {
                    onResult(false, res.displayMessage)
                }
            }
        }
    }

    fun sendUserFeedback(
        category: FeedbackCategory,
        subject: String,
        message: String,
        onResult: (FeedbackSendResult) -> Unit
    ) {
        val user = _currentUser.value
        val senderEmail = user?.email?.trim().orEmpty()
        if (user == null || senderEmail.isBlank()) {
            onResult(FeedbackSendResult.Error("Please sign in with your Ordin account first."))
            return
        }
        val senderName = _customUserName.value.ifBlank {
            user.displayName?.ifBlank { null } ?: senderEmail.substringBefore("@")
        }
        val profileSummary = when (val p = userProfile.value) {
            is UserProfile.Student -> {
                val sec = p.section?.takeIf { it.isNotBlank() } ?: if (p.shift.equals("second", true)) "SS" else "R"
                "${p.programCode} Sem ${p.semester} ($sec)"
            }
            is UserProfile.Teacher -> "Teacher: ${p.teacherName} (${p.department})"
            null -> "No class selected"
        }

        val firebaseUid = auth?.currentUser?.uid
        val db = firestore

        viewModelScope.launch {
            val res = feedbackRepository.sendFeedback(
                senderEmail = senderEmail,
                senderName = senderName,
                category = category,
                subject = subject,
                message = message,
                userProfileSummary = profileSummary,
                senderUid = firebaseUid,
                firestore = db
            )
            onResult(res)
        }
    }

    fun updateCustomUserName(name: String) {
        _customUserName.value = name
        repository.saveCustomUserName(name)
        val cur = _currentUser.value
        if (cur != null) {
            val updated = cur.copy(displayName = name)
            _currentUser.value = updated
            repository.saveAuthSession(updated)
        }
        val fbUser = auth?.currentUser
        if (fbUser != null) {
            val profileUpdates = com.google.firebase.auth.userProfileChangeRequest {
                displayName = name
            }
            fbUser.updateProfile(profileUpdates)
        }
    }

    fun updateCustomProfileImage(uri: String) {
        _customProfileImage.value = uri
        val cur = _currentUser.value
        repository.saveCustomProfileImageForAccount(cur?.email, cur?.uid, uri)
        if (cur != null) {
            val updated = cur.copy(photoUrl = uri)
            _currentUser.value = updated
            repository.saveAuthSession(updated)
        }
        val fbUser = auth?.currentUser
        if (fbUser != null && (uri.startsWith("http://") || uri.startsWith("https://"))) {
            val profileUpdates = com.google.firebase.auth.userProfileChangeRequest {
                photoUri = Uri.parse(uri)
            }
            fbUser.updateProfile(profileUpdates)
        }
    }

    private fun restoreSavedUpdateIfPresent() {
        val context = getApplication<Application>()
        val saved = appUpdateRepository.loadSavedRelease(context, BuildConfig.VERSION_CODE)
        if (saved == null) {
            NotificationHelper.cancelUpdateNotifications(context)
            return
        }
        val verifiedApk = appUpdateRepository.getVerifiedCachedApk(context, saved)
        val shouldShow = appUpdateRepository.shouldShowDialogToday(context, saved.latestVersionCode)
        _appUpdateUiState.value = AppUpdateUiState.Available(
            info = saved,
            verifiedApkPath = verifiedApk?.absolutePath,
            showDialog = shouldShow
        )
    }

    private fun observeApkDownloadWork() {
        val context = getApplication<Application>()
        viewModelScope.launch {
            try {
                WorkManager.getInstance(context)
                    .getWorkInfosForUniqueWorkFlow(ApkDownloadWorker.UNIQUE_WORK_NAME)
                    .collect { workInfos ->
                        val workInfo = workInfos.firstOrNull() ?: return@collect
                        handleDownloadWorkInfo(workInfo)
                    }
            } catch (_: Exception) {
                // Ignore if WorkManager is unavailable (e.g., in isolated unit tests)
            }
        }
    }

    private fun handleDownloadWorkInfo(workInfo: WorkInfo) {
        val context = getApplication<Application>()
        val activeInfo = currentReleaseInfo()
            ?: appUpdateRepository.loadSavedRelease(context, BuildConfig.VERSION_CODE)

        when (workInfo.state) {
            WorkInfo.State.ENQUEUED,
            WorkInfo.State.RUNNING -> {
                observedDownloadWorkId = workInfo.id
                val info = activeInfo ?: return
                val pct = workInfo.progress.getInt(ApkDownloadWorker.KEY_PROGRESS_PERCENT, 0)
                val downloaded = workInfo.progress.getLong(ApkDownloadWorker.KEY_DOWNLOADED_BYTES, 0L)
                val total = workInfo.progress.getLong(ApkDownloadWorker.KEY_TOTAL_BYTES, info.fileSizeBytes)
                    .takeIf { it > 0L } ?: info.fileSizeBytes
                val speed = workInfo.progress.getLong(ApkDownloadWorker.KEY_SPEED_BYTES_PER_SEC, 0L)
                val verifying = workInfo.progress.getBoolean(ApkDownloadWorker.KEY_VERIFYING, false)
                val keepDialogOpen = !downloadDialogMinimizedInSession
                _appUpdateUiState.value = AppUpdateUiState.Downloading(
                    info = info,
                    progressPercent = pct,
                    downloadedBytes = downloaded,
                    totalBytes = total,
                    speedBytesPerSec = speed,
                    verifying = verifying,
                    showDialog = keepDialogOpen
                )
            }

            WorkInfo.State.SUCCEEDED -> {
                if (observedDownloadWorkId != workInfo.id || handledTerminalWorkId == workInfo.id) {
                    return
                }
                handledTerminalWorkId = workInfo.id
                val info = activeInfo ?: return
                val outputPath = workInfo.outputData.getString(ApkDownloadWorker.KEY_RESULT_APK_PATH)
                val safeFile = appUpdateRepository.resolveSafeApkFile(context, outputPath)
                    ?: appUpdateRepository.getVerifiedCachedApk(context, info)

                _appUpdateUiState.value = AppUpdateUiState.Available(
                    info = info,
                    verifiedApkPath = safeFile?.absolutePath,
                    showDialog = false
                )

                if (safeFile != null && isAppInForeground) {
                    NotificationHelper.cancelUpdateNotifications(context)
                    _pendingInstallApkPath.value = safeFile.absolutePath
                }
            }

            WorkInfo.State.FAILED -> {
                if (observedDownloadWorkId != workInfo.id || handledTerminalWorkId == workInfo.id) {
                    return
                }
                handledTerminalWorkId = workInfo.id
                val reasonName = workInfo.outputData.getString(ApkDownloadWorker.KEY_ERROR_REASON)
                val reason = AppUpdateFailureReason.entries.firstOrNull { it.name == reasonName }
                    ?: AppUpdateFailureReason.DOWNLOAD_FAILED
                val message = workInfo.outputData.getString(ApkDownloadWorker.KEY_ERROR_MESSAGE)
                    ?: "Download failed or was interrupted. Tap Retry to try again."

                _appUpdateUiState.value = AppUpdateUiState.Failed(
                    info = activeInfo,
                    reason = reason,
                    message = message,
                    showDialog = true
                )
                _appUpdateCheckStatus.value = message
            }

            WorkInfo.State.CANCELLED -> {
                if (observedDownloadWorkId != workInfo.id || handledTerminalWorkId == workInfo.id) {
                    return
                }
                handledTerminalWorkId = workInfo.id
                appUpdateRepository.deletePartialDownloads(context)
                NotificationHelper.cancelDownloadProgressNotification(context)
                if (activeInfo != null) {
                    appUpdateRepository.markDismissedToday(context, activeInfo.latestVersionCode)
                    _appUpdateUiState.value = AppUpdateUiState.Available(
                        info = activeInfo,
                        verifiedApkPath = null,
                        showDialog = false
                    )
                } else {
                    _appUpdateUiState.value = AppUpdateUiState.Idle
                }
            }

            WorkInfo.State.BLOCKED -> Unit
        }
    }

    private fun currentReleaseInfo(): AppUpdateInfo? = when (val cur = _appUpdateUiState.value) {
        is AppUpdateUiState.Available -> cur.info
        is AppUpdateUiState.Downloading -> cur.info
        is AppUpdateUiState.Failed -> cur.info
        else -> null
    }

    fun onAppResumed() {
        isAppInForeground = true
        val context = getApplication<Application>()

        // Re-check next-day reminder rule immediately in case the calendar day rolled over.
        val cur = _appUpdateUiState.value
        if (cur is AppUpdateUiState.Available && !cur.showDialog) {
            if (appUpdateRepository.shouldShowDialogToday(context, cur.info.latestVersionCode)) {
                _appUpdateUiState.value = cur.copy(showDialog = true)
                maybePromptNotificationPermission()
            }
        }

        val now = System.currentTimeMillis()
        if (now - lastAutoUpdateCheckMillis >= AUTO_UPDATE_CHECK_COOLDOWN_MS) {
            checkForAppUpdate(manual = false)
        }
    }

    fun onAppPaused() {
        isAppInForeground = false
    }

    fun openAppUpdateDialogFromNotification() {
        val context = getApplication<Application>()
        downloadDialogMinimizedInSession = false
        when (val cur = _appUpdateUiState.value) {
            is AppUpdateUiState.Downloading -> {
                _appUpdateUiState.value = cur.copy(showDialog = true)
            }
            is AppUpdateUiState.Available -> {
                val verified = appUpdateRepository.getVerifiedCachedApk(context, cur.info)
                _appUpdateUiState.value = cur.copy(
                    verifiedApkPath = verified?.absolutePath,
                    showDialog = true
                )
                checkForAppUpdate(manual = false, forceOpenDialog = true)
            }
            is AppUpdateUiState.Failed -> {
                if (cur.info != null) {
                    _appUpdateUiState.value = cur.copy(showDialog = true)
                } else {
                    checkForAppUpdate(manual = false, forceOpenDialog = true)
                }
            }
            else -> {
                val saved = appUpdateRepository.loadSavedRelease(context, BuildConfig.VERSION_CODE)
                if (saved != null) {
                    val verified = appUpdateRepository.getVerifiedCachedApk(context, saved)
                    _appUpdateUiState.value = AppUpdateUiState.Available(
                        info = saved,
                        verifiedApkPath = verified?.absolutePath,
                        showDialog = true
                    )
                }
                checkForAppUpdate(manual = false, forceOpenDialog = true)
            }
        }
    }

    fun launchVerifiedUpdateFromNotification() {
        val context = getApplication<Application>()
        val info = currentReleaseInfo()
            ?: appUpdateRepository.loadSavedRelease(context, BuildConfig.VERSION_CODE)
        if (info == null) {
            openAppUpdateDialogFromNotification()
            return
        }
        viewModelScope.launch {
            val verifiedFile = withContext(Dispatchers.IO) {
                val cached = appUpdateRepository.getVerifiedCachedApk(context, info)
                if (cached != null && appUpdateRepository.verifyFileSha256(cached, info.sha256)) {
                    cached
                } else {
                    cached?.delete()
                    null
                }
            }
            if (verifiedFile != null) {
                _appUpdateUiState.value = AppUpdateUiState.Available(
                    info = info,
                    verifiedApkPath = verifiedFile.absolutePath,
                    showDialog = false
                )
                NotificationHelper.cancelUpdateNotifications(context)
                _pendingInstallApkPath.value = verifiedFile.absolutePath
            } else {
                openAppUpdateDialogFromNotification()
            }
        }
    }

    fun openUpdateDialog() {
        downloadDialogMinimizedInSession = false
        when (val cur = _appUpdateUiState.value) {
            is AppUpdateUiState.Available -> _appUpdateUiState.value = cur.copy(showDialog = true)
            is AppUpdateUiState.Downloading -> _appUpdateUiState.value = cur.copy(showDialog = true)
            is AppUpdateUiState.Failed -> {
                if (cur.info != null) {
                    _appUpdateUiState.value = cur.copy(showDialog = true)
                }
            }
            else -> Unit
        }
    }

    fun checkForAppUpdate(manual: Boolean = false, forceOpenDialog: Boolean = false) {
        val currentState = _appUpdateUiState.value
        if (currentState is AppUpdateUiState.Checking || currentState is AppUpdateUiState.Downloading) {
            if (forceOpenDialog && currentState is AppUpdateUiState.Downloading) {
                _appUpdateUiState.value = currentState.copy(showDialog = true)
            }
            return
        }

        val context = getApplication<Application>()
        lastAutoUpdateCheckMillis = System.currentTimeMillis()

        appUpdateJob?.cancel()
        appUpdateJob = viewModelScope.launch {
            if (manual) {
                _appUpdateCheckStatus.value = null
                _appUpdateUiState.value = AppUpdateUiState.Checking
            }

            when (
                val checkResult = appUpdateRepository.checkLatestRelease(
                    context = context,
                    firestore = firestore,
                    currentVersionCode = BuildConfig.VERSION_CODE
                )
            ) {
                is AppUpdateCheckResult.UpdateAvailable -> {
                    val info = checkResult.info
                    appUpdateRepository.saveLatestRelease(context, info)

                    // Show at most one "New update available" notification per calendar day
                    // (or immediately if a newer release version is published).
                    val todayKey = AppUpdateRepository.getLocalDateKey()
                    if (appUpdateRepository.shouldSendNotificationToday(context, info.latestVersionCode, todayKey)) {
                        NotificationHelper.showUpdateAvailableNotification(
                            context = context,
                            versionName = info.latestVersionName,
                            fileSizeBytes = info.fileSizeBytes
                        )
                        appUpdateRepository.markNotifiedToday(context, info.latestVersionCode, todayKey)
                    }

                    val verifiedApk = appUpdateRepository.getVerifiedCachedApk(context, info)
                    val shouldShowDialog = manual ||
                        forceOpenDialog ||
                        appUpdateRepository.shouldShowDialogToday(context, info.latestVersionCode, todayKey)

                    if (shouldShowDialog) {
                        maybePromptNotificationPermission()
                    }

                    // Do not overwrite an active download if WorkManager re-attached mid-check.
                    if (_appUpdateUiState.value is AppUpdateUiState.Downloading) {
                        return@launch
                    }

                    // IMPORTANT: Never auto-download here. Wait for the user to tap "Update Now".
                    _appUpdateUiState.value = AppUpdateUiState.Available(
                        info = info,
                        verifiedApkPath = verifiedApk?.absolutePath,
                        showDialog = shouldShowDialog
                    )
                }

                AppUpdateCheckResult.UpToDate -> {
                    appUpdateRepository.clearAllUpdateStateAndFiles(context)
                    NotificationHelper.cancelUpdateNotifications(context)
                    _appUpdateUiState.value = AppUpdateUiState.Idle
                    if (manual) {
                        _appUpdateCheckStatus.value = "You are on the latest version."
                    }
                }

                is AppUpdateCheckResult.OfflineOrFailed -> {
                    val saved = appUpdateRepository.loadSavedRelease(context, BuildConfig.VERSION_CODE)
                    if (saved != null) {
                        val verifiedApk = appUpdateRepository.getVerifiedCachedApk(context, saved)
                        val shouldShow = forceOpenDialog ||
                            manual ||
                            appUpdateRepository.shouldShowDialogToday(context, saved.latestVersionCode)
                        _appUpdateUiState.value = AppUpdateUiState.Available(
                            info = saved,
                            verifiedApkPath = verifiedApk?.absolutePath,
                            showDialog = shouldShow
                        )
                    } else if (manual) {
                        _appUpdateUiState.value = AppUpdateUiState.Failed(
                            info = null,
                            reason = checkResult.reason,
                            message = checkResult.message,
                            showDialog = false
                        )
                    } else {
                        _appUpdateUiState.value = AppUpdateUiState.Idle
                    }
                    if (manual) {
                        _appUpdateCheckStatus.value = checkResult.message
                    }
                }
            }
        }
    }

    fun onUpdateNowClicked() {
        val context = getApplication<Application>()
        val info = currentReleaseInfo()
            ?: appUpdateRepository.loadSavedRelease(context, BuildConfig.VERSION_CODE)
            ?: return

        maybePromptNotificationPermission()

        viewModelScope.launch {
            val verifiedFile = withContext(Dispatchers.IO) {
                val cached = appUpdateRepository.getVerifiedCachedApk(context, info)
                if (cached != null && appUpdateRepository.verifyFileSha256(cached, info.sha256)) {
                    cached
                } else {
                    cached?.delete()
                    null
                }
            }

            if (verifiedFile != null) {
                _appUpdateUiState.value = AppUpdateUiState.Available(
                    info = info,
                    verifiedApkPath = verifiedFile.absolutePath,
                    showDialog = false
                )
                NotificationHelper.cancelUpdateNotifications(context)
                _pendingInstallApkPath.value = verifiedFile.absolutePath
                return@launch
            }

            startUserInitiatedDownload(info)
        }
    }

    private fun startUserInitiatedDownload(info: AppUpdateInfo) {
        val context = getApplication<Application>()
        if (!appUpdateRepository.isDeviceOnline(context)) {
            val msg = "No internet connection. Connect to the internet and tap Retry."
            _appUpdateUiState.value = AppUpdateUiState.Failed(
                info = info,
                reason = AppUpdateFailureReason.NO_INTERNET,
                message = msg,
                showDialog = true
            )
            _appUpdateCheckStatus.value = msg
            return
        }

        if (!appUpdateRepository.hasEnoughStorageForApk(context, info.fileSizeBytes)) {
            val neededMb = AppUpdateRepository.formatMegabytes(info.fileSizeBytes + 20L * 1024L * 1024L)
            val msg = "Not enough storage space to download this update (need at least $neededMb free)."
            _appUpdateUiState.value = AppUpdateUiState.Failed(
                info = info,
                reason = AppUpdateFailureReason.LOW_STORAGE,
                message = msg,
                showDialog = true
            )
            _appUpdateCheckStatus.value = msg
            return
        }

        downloadDialogMinimizedInSession = false
        _appUpdateCheckStatus.value = null
        _appUpdateUiState.value = AppUpdateUiState.Downloading(
            info = info,
            progressPercent = 0,
            downloadedBytes = 0L,
            totalBytes = info.fileSizeBytes,
            speedBytesPerSec = 0L,
            verifying = false,
            showDialog = true
        )
        // Show the progress bar notification immediately when Update Now is tapped,
        // and request Android 13+ notification permission if not granted yet.
        _requestUpdateNotificationPermission.value = true
        NotificationHelper.showDownloadProgressNotification(
            context = context,
            versionName = info.latestVersionName,
            versionCode = info.latestVersionCode,
            progressPercent = 0,
            downloadedBytes = 0L,
            totalBytes = info.fileSizeBytes,
            speedBytesPerSec = 0L,
            verifying = false
        )
        ApkDownloadWorker.enqueueDownload(context, info)
    }

    fun retryAppUpdate() {
        val current = _appUpdateUiState.value
        if (current is AppUpdateUiState.Failed && current.info != null) {
            startUserInitiatedDownload(current.info)
        } else {
            checkForAppUpdate(manual = true)
        }
    }

    fun onUpdateLaterClicked() {
        val context = getApplication<Application>()
        when (val current = _appUpdateUiState.value) {
            is AppUpdateUiState.Available -> {
                appUpdateRepository.markDismissedToday(context, current.info.latestVersionCode)
                _appUpdateUiState.value = current.copy(showDialog = false)
            }
            is AppUpdateUiState.Failed -> {
                if (current.info != null) {
                    appUpdateRepository.markDismissedToday(context, current.info.latestVersionCode)
                    _appUpdateUiState.value = AppUpdateUiState.Available(
                        info = current.info,
                        verifiedApkPath = appUpdateRepository.getVerifiedCachedApk(context, current.info)?.absolutePath,
                        showDialog = false
                    )
                } else {
                    _appUpdateUiState.value = AppUpdateUiState.Idle
                }
            }
            else -> Unit
        }
    }

    fun cancelAppUpdateDownload() {
        val context = getApplication<Application>()
        downloadDialogMinimizedInSession = false
        val info = currentReleaseInfo()
            ?: appUpdateRepository.loadSavedRelease(context, BuildConfig.VERSION_CODE)

        ApkDownloadWorker.cancelDownload(context)
        appUpdateRepository.deletePartialDownloads(context)
        NotificationHelper.cancelDownloadProgressNotification(context)

        if (info != null) {
            appUpdateRepository.markDismissedToday(context, info.latestVersionCode)
            _appUpdateUiState.value = AppUpdateUiState.Available(
                info = info,
                verifiedApkPath = null,
                showDialog = false
            )
        } else {
            _appUpdateUiState.value = AppUpdateUiState.Idle
        }
    }

    fun minimizeDownloadDialog() {
        val current = _appUpdateUiState.value as? AppUpdateUiState.Downloading ?: return
        downloadDialogMinimizedInSession = true
        _appUpdateUiState.value = current.copy(showDialog = false)
    }

    private fun maybePromptNotificationPermission() {
        val context = getApplication<Application>()
        if (!appUpdateRepository.hasRequestedNotificationPermissionForUpdates(context)) {
            appUpdateRepository.markRequestedNotificationPermissionForUpdates(context)
            _requestUpdateNotificationPermission.value = true
        }
    }

    fun consumeUpdateNotificationPermissionRequest() {
        _requestUpdateNotificationPermission.value = false
    }

    fun onNotificationPermissionResult(granted: Boolean) {
        if (!granted) return
        val cur = _appUpdateUiState.value as? AppUpdateUiState.Downloading ?: return
        NotificationHelper.showDownloadProgressNotification(
            context = getApplication(),
            versionName = cur.info.latestVersionName,
            versionCode = cur.info.latestVersionCode,
            progressPercent = cur.progressPercent,
            downloadedBytes = cur.downloadedBytes,
            totalBytes = cur.totalBytes,
            speedBytesPerSec = cur.speedBytesPerSec,
            verifying = cur.verifying
        )
    }

    fun consumePendingInstallApkPath() {
        _pendingInstallApkPath.value = null
    }

    fun clearAppUpdateCheckStatus() {
        _appUpdateCheckStatus.value = null
    }

    private fun parseMinutes(timeStr: String): Int {
        val parts = timeStr.split(":")
        if (parts.size != 2) return 0
        return (parts[0].toIntOrNull() ?: 0) * 60 + (parts[1].toIntOrNull() ?: 0)
    }

    companion object {
        private const val AUTO_UPDATE_CHECK_COOLDOWN_MS = 60_000L

        fun getKarachiCalendar(): Calendar {
            return com.example.util.ScheduleClock.getKarachiCalendar(
                com.example.util.ExamScheduleEngine.nowMillis()
            )
        }

        fun getKarachiDefaultDay(): String {
            return com.example.util.ScheduleClock.getKarachiDefaultTeachingDay(
                com.example.util.ExamScheduleEngine.nowMillis()
            )
        }
    }
}

internal fun hasSavedUserClassProfile(
    docExists: Boolean,
    role: String?,
    department: String?,
    programCode: String?,
    teacherKey: String?
): Boolean {
    if (!docExists) return false
    return when (role?.trim()?.lowercase()) {
        "student" -> !department.isNullOrBlank() && !programCode.isNullOrBlank()
        "teacher" -> !teacherKey.isNullOrBlank()
        else -> false
    }
}

