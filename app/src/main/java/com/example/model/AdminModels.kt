package com.example.model

data class AdminVersionItem(
    val id: String,
    val version: String = id,
    val status: String = "published",
    val sha256Hash: String? = null,
    val totalClasses: Int = 0,
    val totalLectures: Int = 0,
    val updatedAtMillis: Long = 0L,
    val sourceUrl: String? = null,
    val reviewReason: String? = null
)

data class AdminLogItem(
    val id: String = "",
    val success: Boolean = true,
    val action: String? = null,
    val source: String? = "relay",
    val version: String? = null,
    val sha256Hash: String? = null,
    val totalClasses: Int = 0,
    val totalLectures: Int = 0,
    val reason: String? = null,
    val formattedTime: String? = null
)

data class AdminDashboardState(
    val latest: AdminVersionItem? = null,
    val versions: List<AdminVersionItem> = emptyList(),
    val logs: List<AdminLogItem> = emptyList()
)
