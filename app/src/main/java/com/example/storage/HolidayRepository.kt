package com.example.storage

import android.content.Context
import android.content.SharedPreferences
import com.example.model.HolidayItem
import com.example.model.HolidayScopeType
import com.example.util.HolidayEngine
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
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
 * Syncs the Firestore `/holidays` collection in real time and persists the latest list
 * locally in SharedPreferences so holidays work offline and update on the next sync
 * whenever an admin adds, edits, or deletes a holiday.
 */
class HolidayRepository(private val context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    private val listAdapter = moshi.adapter<List<HolidayItem>>(
        Types.newParameterizedType(List::class.java, HolidayItem::class.java)
    )

    private val _holidays = MutableStateFlow<List<HolidayItem>>(emptyList())
    val holidays: StateFlow<List<HolidayItem>> = _holidays.asStateFlow()

    private var listener: ListenerRegistration? = null

    fun initialize() {
        val cachedJson = prefs.getString(KEY_HOLIDAYS_JSON, null)
        if (!cachedJson.isNullOrBlank()) {
            try {
                val parsed = listAdapter.fromJson(cachedJson).orEmpty()
                _holidays.value = sortHolidays(parsed)
            } catch (_: Exception) {
                _holidays.value = emptyList()
            }
        }
    }

    fun applyHolidaysLocally(items: List<HolidayItem>): Boolean {
        val normalized = sortHolidays(items)
        val changed = normalized != _holidays.value
        _holidays.value = normalized
        persistCache(normalized)
        return changed
    }

    fun startFirestoreHolidaySync(
        firestore: FirebaseFirestore?,
        scope: CoroutineScope,
        onChanged: () -> Unit = {}
    ) {
        if (firestore == null) return
        stopFirestoreHolidaySync()

        listener = firestore.collection(HOLIDAYS_COLLECTION)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                // Never treat an empty offline cache snapshot as deletion of saved holidays
                if (snapshot.metadata.isFromCache && snapshot.isEmpty && _holidays.value.isNotEmpty()) {
                    return@addSnapshotListener
                }
                val parsed = parseSnapshot(snapshot)
                scope.launch(Dispatchers.IO) {
                    val changed = applyHolidaysLocally(parsed)
                    if (changed) {
                        onChanged()
                    }
                }
            }
    }

    fun stopFirestoreHolidaySync() {
        listener?.remove()
        listener = null
    }

    /**
     * One-shot server fetch used on manual refresh and periodic background sync.
     * Preserves local offline cache if the device is offline or the request fails.
     */
    suspend fun syncFromRemoteIfAvailable(firestore: FirebaseFirestore?): Boolean =
        withContext(Dispatchers.IO) {
            if (firestore == null) return@withContext false
            try {
                val snapshot = fetchCollectionServer(firestore) ?: return@withContext false
                val parsed = parseSnapshot(snapshot)
                applyHolidaysLocally(parsed)
            } catch (_: Exception) {
                false
            }
        }

    private suspend fun fetchCollectionServer(firestore: FirebaseFirestore): QuerySnapshot? =
        suspendCancellableCoroutine { cont ->
            firestore.collection(HOLIDAYS_COLLECTION)
                .get(Source.SERVER)
                .addOnSuccessListener { snap ->
                    if (cont.isActive) cont.resume(snap)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(null)
                }
        }

    private fun parseSnapshot(snapshot: QuerySnapshot): List<HolidayItem> {
        val items = mutableListOf<HolidayItem>()
        for (doc in snapshot.documents) {
            val data = doc.data ?: continue
            val title = (data["title"] as? String)?.trim().orEmpty()
            val startDate = (data["startDate"] as? String)?.trim().orEmpty()
            val endDate = (data["endDate"] as? String)?.trim().orEmpty().ifBlank { startDate }
            val scopeRaw = (data["scopeType"] as? String)?.trim()?.lowercase().orEmpty()
            if (title.isBlank() ||
                !HolidayEngine.isValidDateKey(startDate) ||
                !HolidayEngine.isValidDateKey(endDate) ||
                endDate < startDate ||
                HolidayScopeType.fromWireValue(scopeRaw) == null
            ) {
                continue
            }
            items.add(
                HolidayItem(
                    id = doc.id,
                    title = title,
                    startDate = startDate,
                    endDate = endDate,
                    scopeType = scopeRaw,
                    facultyId = (data["facultyId"] as? String)?.trim()?.takeIf { it.isNotBlank() },
                    facultyName = (data["facultyName"] as? String)?.trim()?.takeIf { it.isNotBlank() },
                    department = (data["department"] as? String)?.trim()?.takeIf { it.isNotBlank() },
                    program = (data["program"] as? String)?.trim()?.takeIf { it.isNotBlank() },
                    createdByName = (data["createdByName"] as? String)?.trim()?.takeIf { it.isNotBlank() },
                    createdByUid = (data["createdByUid"] as? String)?.trim()?.takeIf { it.isNotBlank() },
                    createdAtMillis = (data["createdAtMillis"] as? Number)?.toLong() ?: 0L,
                    updatedAtMillis = (data["updatedAtMillis"] as? Number)?.toLong() ?: 0L
                )
            )
        }
        return sortHolidays(items)
    }

    private fun sortHolidays(items: List<HolidayItem>): List<HolidayItem> {
        return items.sortedWith(compareBy<HolidayItem>({ it.startDate }, { it.endDate }, { it.title }, { it.id }))
    }

    private fun persistCache(items: List<HolidayItem>) {
        try {
            val json = listAdapter.toJson(items)
            prefs.edit().putString(KEY_HOLIDAYS_JSON, json).apply()
        } catch (_: Exception) {
            // Keep in-memory state if disk write fails
        }
    }

    companion object {
        private const val PREFS_NAME = "tu_holiday_prefs"
        private const val KEY_HOLIDAYS_JSON = "holidays_json"
        const val HOLIDAYS_COLLECTION = "holidays"
    }
}
