package com.example.storage

import android.content.Context
import android.content.SharedPreferences
import com.example.config.AppConfig
import com.example.model.ExamClassSchedule
import com.example.model.ExamDateSheet
import com.example.model.ExamValidationResult
import com.example.model.UserProfile
import com.example.notifications.NotificationHelper
import com.example.notifications.UpdateNotificationTracker
import com.example.util.ExamScheduleEngine
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class ExamPublishResult(
    val localSaved: Boolean,
    val remotePublished: Boolean,
    val message: String
)

data class ExamRemoteApplyResult(
    val changed: Boolean,
    val notified: Boolean
)

/**
 * Manages the active exam date sheet (uploaded via Ordin Admin website and synced through
 * Firestore, or optional local admin upload) plus the "Classes continue during exams" setting.
 */
class ExamRepository(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("tu_exam_prefs", Context.MODE_PRIVATE)

    private val _examDateSheet = MutableStateFlow<ExamDateSheet?>(null)
    val examDateSheet: StateFlow<ExamDateSheet?> = _examDateSheet.asStateFlow()

    private val _classesContinueDuringExams = MutableStateFlow(
        prefs.getBoolean(KEY_CLASSES_CONTINUE, false)
    )
    val classesContinueDuringExams: StateFlow<Boolean> = _classesContinueDuringExams.asStateFlow()

    private val _examSourceLabel = MutableStateFlow(SOURCE_NONE)
    val examSourceLabel: StateFlow<String> = _examSourceLabel.asStateFlow()

    private val _hasLocalOverride = MutableStateFlow(false)
    val hasLocalOverride: StateFlow<Boolean> = _hasLocalOverride.asStateFlow()

    private val _examUpdatedAtMillis = MutableStateFlow(prefs.getLong(KEY_UPDATED_AT, 0L))
    val examUpdatedAtMillis: StateFlow<Long> = _examUpdatedAtMillis.asStateFlow()

    private var firestoreExamListener: ListenerRegistration? = null
    private val facultyExamListeners = mutableListOf<ListenerRegistration>()
    private val facultyExamCache = java.util.concurrent.ConcurrentHashMap<String, FirestoreExamPayload>()
    private val receivedInitialExamSources = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val settledExamSources = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var examDispatchJob: kotlinx.coroutines.Job? = null
    @Volatile private var legacyExamCache: FirestoreExamPayload? = null

    fun initialize() {
        val savedJson = prefs.getString(KEY_PUBLISHED_JSON, null)
        val savedSource = prefs.getString(KEY_SOURCE_LABEL, null)
        if (!savedJson.isNullOrBlank() && savedSource != LEGACY_SOURCE_BUNDLED) {
            val validation = ExamScheduleEngine.parseAndValidateJson(savedJson)
            if (validation.isValid && validation.dateSheet != null) {
                _examDateSheet.value = validation.dateSheet
                _hasLocalOverride.value = true
                _examSourceLabel.value = savedSource ?: SOURCE_LOCAL_ADMIN
                _classesContinueDuringExams.value = prefs.getBoolean(KEY_CLASSES_CONTINUE, false)
                _examUpdatedAtMillis.value = prefs.getLong(KEY_UPDATED_AT, 0L)
                return
            }
        }

        // No bundled exam date sheet is shipped inside the app; start empty until published
        if (savedSource == LEGACY_SOURCE_BUNDLED) {
            prefs.edit()
                .remove(KEY_PUBLISHED_JSON)
                .remove(KEY_SOURCE_LABEL)
                .remove(KEY_UPDATED_AT)
                .apply()
        }
        _examDateSheet.value = null
        _hasLocalOverride.value = false
        _examSourceLabel.value = SOURCE_NONE
        _examUpdatedAtMillis.value = 0L
    }

    fun setClassesContinueDuringExams(enabled: Boolean) {
        _classesContinueDuringExams.value = enabled
        prefs.edit().putBoolean(KEY_CLASSES_CONTINUE, enabled).apply()
    }

    fun validateExamJson(rawJson: String): ExamValidationResult {
        return ExamScheduleEngine.parseAndValidateJson(rawJson)
    }

    fun savePublishedLocally(rawJson: String, dateSheet: ExamDateSheet, sourceLabel: String = SOURCE_LOCAL_ADMIN) {
        val now = System.currentTimeMillis()
        prefs.edit()
            .putString(KEY_PUBLISHED_JSON, rawJson)
            .putString(KEY_SOURCE_LABEL, sourceLabel)
            .putLong(KEY_UPDATED_AT, now)
            .apply()
        _examDateSheet.value = dateSheet
        _hasLocalOverride.value = true
        _examSourceLabel.value = sourceLabel
        _examUpdatedAtMillis.value = now
    }

    fun clearPublishedExamDateSheet() {
        prefs.edit()
            .remove(KEY_PUBLISHED_JSON)
            .remove(KEY_SOURCE_LABEL)
            .remove(KEY_UPDATED_AT)
            .remove(KEY_REMOTE_UPDATED_AT)
            .remove(KEY_REMOTE_VERSION_KEY)
            .remove(KEY_VERSION_LABEL)
            .apply()
        _examDateSheet.value = null
        _hasLocalOverride.value = false
        _examSourceLabel.value = SOURCE_NONE
        _examUpdatedAtMillis.value = 0L
    }

    fun getMatchedScheduleForProfile(profile: UserProfile?): ExamClassSchedule? {
        val student = profile as? UserProfile.Student ?: return null
        return ExamScheduleEngine.matchClassSchedule(
            dateSheet = _examDateSheet.value,
            programCode = student.programCode,
            semester = student.semester,
            shift = student.shift,
            section = student.section
        )
    }

    /**
     * Subscribes to all 5 separate examFaculties/{facultyId} documents plus legacy
     * examDateSheets/latest so every published faculty's exam sheet syncs automatically.
     */
    fun startFirestoreExamSync(
        firestore: FirebaseFirestore?,
        scope: CoroutineScope,
        updatesAlertEnabled: () -> Boolean = { true },
        onApplied: (ExamRemoteApplyResult, FirestoreExamPayload) -> Unit = { _, _ -> },
        onCleared: () -> Unit = {}
    ) {
        stopFirestoreExamSync()
        if (firestore == null) return

        receivedInitialExamSources.clear()
        settledExamSources.clear()
        val expectedSources = (MultiFacultyMerger.FACULTY_IDS + "legacy").toSet()

        val dispatchMerged: () -> Unit = {
            if (receivedInitialExamSources.containsAll(expectedSources)) {
                examDispatchJob?.cancel()
                examDispatchJob = scope.launch(Dispatchers.IO) {
                    kotlinx.coroutines.delay(200L)
                    val merged = MultiFacultyMerger.mergeExamPayloads(
                        facultyPayloads = HashMap(facultyExamCache),
                        legacyComputing = legacyExamCache
                    )
                    if (merged != null) {
                        val result = applyRemoteExamPayload(
                            payload = merged,
                            notifyIfNewVersion = true,
                            updatesAlertEnabled = updatesAlertEnabled()
                        )
                        onApplied(result, merged)
                    } else if (settledExamSources.containsAll(expectedSources)) {
                        val hadSheet = _examDateSheet.value != null
                        clearPublishedExamDateSheet()
                        UpdateNotificationTracker.markExamEmptyConfirmed(context)
                        if (hadSheet) {
                            onCleared()
                        }
                    }
                }
            }
        }

        for (facultyId in MultiFacultyMerger.FACULTY_IDS) {
            val reg = try {
                firestore.collection(EXAM_FACULTIES_COLLECTION)
                    .document(facultyId)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null || snapshot == null) {
                            receivedInitialExamSources.add(facultyId)
                            dispatchMerged()
                            return@addSnapshotListener
                        }
                        if (!snapshot.exists()) {
                            // Never treat offline cache miss as deletion
                            if (!snapshot.metadata.isFromCache) {
                                facultyExamCache.remove(facultyId)
                            }
                        } else {
                            val parsed = FirestoreExamParser.parseSnapshot(snapshot)
                            if (parsed != null) {
                                facultyExamCache[facultyId] = parsed
                            } else if (!snapshot.metadata.isFromCache) {
                                facultyExamCache.remove(facultyId)
                            }
                        }
                        receivedInitialExamSources.add(facultyId)
                        if (!snapshot.metadata.isFromCache || snapshot.exists()) {
                            settledExamSources.add(facultyId)
                        }
                        dispatchMerged()
                    }
            } catch (_: Exception) {
                receivedInitialExamSources.add(facultyId)
                null
            }
            if (reg != null) facultyExamListeners.add(reg)
        }

        firestoreExamListener = try {
            firestore.collection(EXAM_COLLECTION)
                .document(EXAM_LATEST_DOC)
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) {
                        receivedInitialExamSources.add("legacy")
                        dispatchMerged()
                        return@addSnapshotListener
                    }
                    if (!snapshot.exists()) {
                        if (!snapshot.metadata.isFromCache) {
                            legacyExamCache = null
                            settledExamSources.add("legacy")
                        }
                        receivedInitialExamSources.add("legacy")
                        dispatchMerged()
                        return@addSnapshotListener
                    }
                    val payload = FirestoreExamParser.parseSnapshot(snapshot)
                    if (payload != null) {
                        legacyExamCache = payload
                        settledExamSources.add("legacy")
                    } else if (!snapshot.metadata.isFromCache) {
                        legacyExamCache = null
                        settledExamSources.add("legacy")
                    }
                    receivedInitialExamSources.add("legacy")
                    dispatchMerged()
                }
        } catch (_: Exception) {
            receivedInitialExamSources.add("legacy")
            null
        }
    }

    fun stopFirestoreExamSync() {
        examDispatchJob?.cancel()
        examDispatchJob = null
        try {
            firestoreExamListener?.remove()
        } catch (_: Exception) {}
        firestoreExamListener = null
        facultyExamListeners.forEach { reg ->
            try { reg.remove() } catch (_: Exception) {}
        }
        facultyExamListeners.clear()
        receivedInitialExamSources.clear()
        settledExamSources.clear()
    }

    private sealed interface RemoteExamResult {
        data class Found(val payload: FirestoreExamPayload) : RemoteExamResult
        data object NotFound : RemoteExamResult
        data object Unavailable : RemoteExamResult
    }

    private suspend fun fetchSingleExamDoc(
        firestore: FirebaseFirestore,
        collectionName: String,
        docId: String
    ): RemoteExamResult = suspendCancellableCoroutine { cont ->
        firestore.collection(collectionName)
            .document(docId)
            .get(Source.SERVER)
            .addOnSuccessListener { doc ->
                val result = if (doc != null && doc.exists()) {
                    val payload = FirestoreExamParser.parseSnapshot(doc)
                    if (payload != null) {
                        RemoteExamResult.Found(payload)
                    } else {
                        RemoteExamResult.NotFound
                    }
                } else {
                    RemoteExamResult.NotFound
                }
                if (cont.isActive) cont.resume(result)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(RemoteExamResult.Unavailable)
            }
    }

    private suspend fun fetchRemoteExamStatus(
        firestore: FirebaseFirestore
    ): RemoteExamResult = coroutineScope {
        val facultyJobs = MultiFacultyMerger.FACULTY_IDS.map { facultyId ->
            facultyId to async { fetchSingleExamDoc(firestore, EXAM_FACULTIES_COLLECTION, facultyId) }
        }
        val legacyJob = async { fetchSingleExamDoc(firestore, EXAM_COLLECTION, EXAM_LATEST_DOC) }

        val perFaculty = LinkedHashMap<String, FirestoreExamPayload>()
        val serverNotFoundFaculties = mutableListOf<String>()
        var anyUnavailable = false

        for ((facultyId, job) in facultyJobs) {
            when (val res = job.await()) {
                is RemoteExamResult.Found -> perFaculty[facultyId] = res.payload
                RemoteExamResult.NotFound -> serverNotFoundFaculties.add(facultyId)
                RemoteExamResult.Unavailable -> anyUnavailable = true
            }
        }

        val legacyRes = legacyJob.await()
        if (legacyRes is RemoteExamResult.Unavailable) {
            anyUnavailable = true
        }

        // Never treat offline or partial network failure as deletion of cached exams
        if (anyUnavailable) {
            return@coroutineScope RemoteExamResult.Unavailable
        }

        for ((facultyId, payload) in perFaculty) {
            facultyExamCache[facultyId] = payload
        }
        for (facultyId in serverNotFoundFaculties) {
            facultyExamCache.remove(facultyId)
        }
        val legacyPayload = when (legacyRes) {
            is RemoteExamResult.Found -> {
                legacyExamCache = legacyRes.payload
                legacyRes.payload
            }
            else -> {
                legacyExamCache = null
                null
            }
        }

        val merged = MultiFacultyMerger.mergeExamPayloads(perFaculty, legacyPayload)
        if (merged != null) RemoteExamResult.Found(merged) else RemoteExamResult.NotFound
    }

    suspend fun fetchLatestFromFirestoreOnce(
        firestore: FirebaseFirestore
    ): FirestoreExamPayload? = when (val result = fetchRemoteExamStatus(firestore)) {
        is RemoteExamResult.Found -> result.payload
        RemoteExamResult.NotFound, RemoteExamResult.Unavailable -> null
    }

    fun applyRemoteExamPayload(
        payload: FirestoreExamPayload,
        notifyIfNewVersion: Boolean = true,
        updatesAlertEnabled: Boolean = true
    ): ExamRemoteApplyResult {
        val previousVersionKey = prefs.getString(KEY_REMOTE_VERSION_KEY, null)
        val previousUpdatedAt = prefs.getLong(KEY_REMOTE_UPDATED_AT, 0L)
        val previousClassesContinue = _classesContinueDuringExams.value

        val versionChanged = previousVersionKey != payload.versionKey
        val classesContinueChanged = payload.classesContinueDuringExams != null &&
            payload.classesContinueDuringExams != previousClassesContinue

        val editor = prefs.edit()
            .putString(KEY_PUBLISHED_JSON, payload.serializedJson)
            .putString(KEY_SOURCE_LABEL, SOURCE_REMOTE)
            .putLong(KEY_UPDATED_AT, payload.updatedAtMillis)
            .putLong(KEY_REMOTE_UPDATED_AT, payload.updatedAtMillis)
            .putString(KEY_REMOTE_VERSION_KEY, payload.versionKey)
            .putString(KEY_VERSION_LABEL, payload.versionLabel)

        if (payload.classesContinueDuringExams != null) {
            editor.putBoolean(KEY_CLASSES_CONTINUE, payload.classesContinueDuringExams)
        }
        editor.apply()

        _examDateSheet.value = payload.dateSheet
        _hasLocalOverride.value = true
        _examSourceLabel.value = SOURCE_REMOTE
        _examUpdatedAtMillis.value = payload.updatedAtMillis
        if (payload.classesContinueDuringExams != null) {
            _classesContinueDuringExams.value = payload.classesContinueDuringExams
        }

        val shouldNotify = UpdateNotificationTracker.recordAndShouldNotifyExam(
            context = context,
            versionKey = payload.versionKey,
            updatedAtMillis = payload.updatedAtMillis,
            existingBaselineUpdatedAtMillis = previousUpdatedAt
        )

        var notified = false
        if (shouldNotify && notifyIfNewVersion && updatesAlertEnabled) {
            NotificationHelper.sendImmediateNotification(
                context = context,
                title = "Exam date sheet updated",
                body = "${payload.dateSheet.title} (${payload.versionLabel}) is live. Tap to view your papers.",
                notificationId = NotificationHelper.NOTIFICATION_ID_EXAM_UPDATED,
                openTarget = NotificationHelper.TARGET_EXAM_UPDATED
            )
            notified = true
        }

        return ExamRemoteApplyResult(
            changed = versionChanged || classesContinueChanged,
            notified = notified
        )
    }

    /**
     * Attempts to sync a newer published exam date sheet from Firestore (same pattern as timetable updates).
     * Silently keeps the saved sheet (or empty state) if remote collection is unavailable.
     */
    suspend fun syncFromRemoteIfAvailable(
        firestore: FirebaseFirestore?,
        updatesAlertEnabled: Boolean = true,
        notifyIfNewVersion: Boolean = true
    ): Boolean = withContext(Dispatchers.IO) {
        if (firestore == null) return@withContext false
        try {
            when (val remote = fetchRemoteExamStatus(firestore)) {
                is RemoteExamResult.Found -> {
                    val result = applyRemoteExamPayload(
                        payload = remote.payload,
                        notifyIfNewVersion = notifyIfNewVersion,
                        updatesAlertEnabled = updatesAlertEnabled
                    )
                    result.changed
                }
                RemoteExamResult.NotFound -> {
                    val hadSheet = _examDateSheet.value != null
                    if (hadSheet) {
                        clearPublishedExamDateSheet()
                    }
                    UpdateNotificationTracker.markExamEmptyConfirmed(context)
                    hadSheet
                }
                RemoteExamResult.Unavailable -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Validates and applies the exam date sheet locally immediately, then attempts to publish
     * it to the admin backend endpoint so students can receive it automatically.
     * If remote publishing is not deployed on the server yet, reports that clearly while
     * keeping the local/bundled sheet working.
     */
    suspend fun publishExamDateSheet(
        rawJson: String,
        idToken: String?
    ): ExamPublishResult = withContext(Dispatchers.IO) {
        val validation = ExamScheduleEngine.parseAndValidateJson(rawJson)
        if (!validation.isValid || validation.dateSheet == null) {
            return@withContext ExamPublishResult(
                localSaved = false,
                remotePublished = false,
                message = validation.errorMessage ?: "Invalid exam date sheet JSON."
            )
        }

        val sheet = validation.dateSheet
        savePublishedLocally(rawJson, sheet, SOURCE_LOCAL_ADMIN)

        if (idToken.isNullOrBlank()) {
            return@withContext ExamPublishResult(
                localSaved = true,
                remotePublished = false,
                message = "Saved locally (${validation.totalClasses} classes, ${validation.totalPapers} papers). Publish from the Ordin Admin website to sync to all students."
            )
        }

        return@withContext try {
            val client = OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .build()

            val payload = JSONObject().apply {
                put("rawJson", rawJson)
                put("classesContinueDuringExams", _classesContinueDuringExams.value)
            }.toString()

            val request = Request.Builder()
                .url("${AppConfig.BACKEND_URL}/admin?action=publishExamSheet")
                .addHeader("Authorization", "Bearer $idToken")
                .addHeader("Content-Type", "application/json")
                .post(payload.toRequestBody("application/json".toMediaTypeOrNull()))
                .build()

            val response = client.newCall(request).execute()
            if (response.isSuccessful) {
                savePublishedLocally(rawJson, sheet, SOURCE_REMOTE)
                ExamPublishResult(
                    localSaved = true,
                    remotePublished = true,
                    message = "Published ${sheet.title} (${validation.totalClasses} classes, ${validation.totalPapers} papers) to students."
                )
            } else {
                ExamPublishResult(
                    localSaved = true,
                    remotePublished = false,
                    message = "Applied locally (${validation.totalClasses} classes, ${validation.totalPapers} papers). Remote server publishing is not enabled yet (HTTP ${response.code}). Publish from Ordin Admin to sync to all students."
                )
            }
        } catch (_: Exception) {
            ExamPublishResult(
                localSaved = true,
                remotePublished = false,
                message = "Applied locally (${validation.totalClasses} classes, ${validation.totalPapers} papers). Remote server publishing is not reachable yet. Publish from Ordin Admin to sync to all students."
            )
        }
    }

    companion object {
        const val EXAM_FACULTIES_COLLECTION = "examFaculties"
        const val EXAM_COLLECTION = "examDateSheets"
        const val EXAM_LATEST_DOC = "latest"
        const val SOURCE_NONE = "Not published yet"
        const val SOURCE_LOCAL_ADMIN = "Published on this device"
        const val SOURCE_REMOTE = "Published from server"
        private const val LEGACY_SOURCE_BUNDLED = "Bundled (exam_seed.json)"

        private const val KEY_PUBLISHED_JSON = "exam_published_json"
        private const val KEY_CLASSES_CONTINUE = "exam_classes_continue"
        private const val KEY_SOURCE_LABEL = "exam_source_label"
        private const val KEY_UPDATED_AT = "exam_updated_at_millis"
        private const val KEY_REMOTE_UPDATED_AT = "exam_remote_updated_at_millis"
        private const val KEY_REMOTE_VERSION_KEY = "exam_remote_version_key"
        private const val KEY_VERSION_LABEL = "exam_version_label"
    }
}
