package com.example.storage

import android.content.Context
import android.content.SharedPreferences
import com.example.model.CampusNotice
import com.example.util.HolidayEngine
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Source
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Syncs `campusNotices/current` in real time and persists the latest notice
 * locally in SharedPreferences so Home and the Android Home Screen Widget stay
 * up to date online and offline.
 */
class CampusNoticeRepository(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    private val adapter = moshi.adapter(CampusNotice::class.java)

    private val _notice = MutableStateFlow<CampusNotice?>(null)
    val notice: StateFlow<CampusNotice?> = _notice.asStateFlow()

    private var listener: ListenerRegistration? = null

    fun initialize() {
        val cached = prefs.getString(KEY_NOTICE_JSON, null)
        if (!cached.isNullOrBlank()) {
            try {
                _notice.value = adapter.fromJson(cached)
            } catch (_: Exception) {
                _notice.value = null
            }
        }
    }

    fun applyNoticeLocally(next: CampusNotice?): Boolean {
        val sanitized = next?.takeIf { it.active && it.text.isNotBlank() }
        val changed = sanitized != _notice.value
        _notice.value = sanitized
        persistCache(sanitized)
        return changed
    }

    fun startFirestoreNoticeSync(
        firestore: FirebaseFirestore?,
        scope: CoroutineScope,
        onChanged: () -> Unit = {}
    ) {
        if (firestore == null) return
        stopFirestoreNoticeSync()

        listener = firestore.collection(COLLECTION)
            .document(DOC_ID)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                if (snapshot.metadata.isFromCache && !snapshot.exists() && _notice.value != null) {
                    return@addSnapshotListener
                }
                val parsed = parseDocument(snapshot)
                scope.launch(Dispatchers.IO) {
                    val changed = applyNoticeLocally(parsed)
                    if (changed) {
                        onChanged()
                    }
                }
            }
    }

    fun stopFirestoreNoticeSync() {
        listener?.remove()
        listener = null
    }

    suspend fun syncFromRemoteIfAvailable(firestore: FirebaseFirestore?): Boolean =
        withContext(Dispatchers.IO) {
            if (firestore == null) return@withContext false
            try {
                val snapshot = fetchDocServer(firestore) ?: return@withContext false
                val parsed = parseDocument(snapshot)
                applyNoticeLocally(parsed)
            } catch (_: Exception) {
                false
            }
        }

    private suspend fun fetchDocServer(firestore: FirebaseFirestore): DocumentSnapshot? =
        suspendCancellableCoroutine { cont ->
            firestore.collection(COLLECTION)
                .document(DOC_ID)
                .get(Source.SERVER)
                .addOnSuccessListener { snap ->
                    if (cont.isActive) cont.resume(snap)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(null)
                }
        }

    private fun parseDocument(snapshot: DocumentSnapshot): CampusNotice? {
        if (!snapshot.exists()) return null
        val data = snapshot.data ?: return null
        val active = data["active"] as? Boolean ?: false
        val text = (data["text"] as? String)?.trim().orEmpty()
        if (!active || text.isBlank()) return null

        val scopeType = (data["scopeType"] as? String)?.trim()?.lowercase().orEmpty()
            .takeIf { it == "university" || it == "faculty" } ?: "university"
        val facultyId = (data["facultyId"] as? String)?.trim()?.takeIf { it.isNotBlank() }
        val facultyName = (data["facultyName"] as? String)?.trim()?.takeIf { it.isNotBlank() }
        val expiresOn = (data["expiresOn"] as? String)?.trim()
            ?.takeIf { HolidayEngine.isValidDateKey(it) }

        return CampusNotice(
            active = true,
            text = text.take(140),
            scopeType = scopeType,
            facultyId = if (scopeType == "faculty") facultyId else null,
            facultyName = if (scopeType == "faculty") facultyName else null,
            expiresOn = expiresOn,
            updatedByName = (data["updatedByName"] as? String)?.trim()?.takeIf { it.isNotBlank() },
            updatedByUid = (data["updatedByUid"] as? String)?.trim()?.takeIf { it.isNotBlank() },
            updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L
        )
    }

    private fun persistCache(item: CampusNotice?) {
        try {
            if (item == null) {
                prefs.edit().remove(KEY_NOTICE_JSON).apply()
            } else {
                prefs.edit().putString(KEY_NOTICE_JSON, adapter.toJson(item)).apply()
            }
        } catch (_: Exception) {
            // Keep in-memory state if disk write fails
        }
    }

    companion object {
        private const val PREFS_NAME = "tu_campus_notice_prefs"
        private const val KEY_NOTICE_JSON = "campus_notice_json"
        const val COLLECTION = "campusNotices"
        const val DOC_ID = "current"
    }
}
