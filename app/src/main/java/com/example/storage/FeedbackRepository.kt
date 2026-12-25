package com.example.storage

import android.os.Build
import android.util.Log
import com.example.BuildConfig
import com.example.config.AppConfig
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class FeedbackCategory(val label: String) {
    BUG("Bug report"),
    SUGGESTION("Suggestion"),
    TIMETABLE("Timetable issue"),
    OTHER("General")
}

sealed class FeedbackSendResult {
    data class Success(
        val needsOwnerActivation: Boolean = false
    ) : FeedbackSendResult()

    data class Error(
        val message: String
    ) : FeedbackSendResult()
}

/**
 * Dispatches user feedback into the Ordin Admin Firestore Inbox (`inboxMessages`)
 * and mirrors to the configured support email as best-effort secondary delivery.
 */
class FeedbackRepository(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    suspend fun sendFeedback(
        senderEmail: String,
        senderName: String,
        category: FeedbackCategory,
        subject: String,
        message: String,
        userProfileSummary: String,
        senderUid: String? = null,
        firestore: FirebaseFirestore? = null
    ): FeedbackSendResult = withContext(Dispatchers.IO) {
        val cleanSenderEmail = senderEmail.trim().take(160)
        val cleanSenderName = senderName.trim()
            .ifBlank { cleanSenderEmail.substringBefore("@").ifBlank { "Ordin User" } }
            .take(120)
        val cleanSubject = subject.trim().take(160)
        val effectiveSubject = cleanSubject.ifBlank { category.label }.take(160)
        val cleanMessage = message.trim().take(4000)
        val cleanClass = userProfileSummary.trim().ifBlank { "No class selected" }.take(140)

        if (cleanSenderEmail.isBlank() || cleanSenderEmail.length < 3) {
            return@withContext FeedbackSendResult.Error(
                "Your account does not have an email address. Please update your email in Account settings first."
            )
        }
        if (cleanMessage.length < 5) {
            return@withContext FeedbackSendResult.Error(
                "Please enter at least 5 characters so we can understand your feedback."
            )
        }

        val deviceInfo = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android device" }.take(120)
        val appVersion = BuildConfig.VERSION_NAME.take(60)

        // Primary delivery: save directly to Firestore inboxMessages for Ordin Admin Inbox
        var savedToInbox = false
        val cleanUid = senderUid?.trim().orEmpty()
        if (firestore != null && cleanUid.isNotBlank()) {
            try {
                val now = System.currentTimeMillis()
                val suffix = UUID.randomUUID().toString().replace("-", "").take(8)
                val docId = "msg_${now}_$suffix"
                val inboxPayload = hashMapOf<String, Any>(
                    "senderUid" to cleanUid,
                    "senderName" to cleanSenderName,
                    "senderEmail" to cleanSenderEmail,
                    "userClass" to cleanClass,
                    "category" to category.label,
                    "subject" to effectiveSubject,
                    "message" to cleanMessage,
                    "read" to false,
                    "createdAtMillis" to now,
                    "appVersion" to appVersion,
                    "deviceInfo" to deviceInfo
                )
                firestore.collection(INBOX_COLLECTION)
                    .document(docId)
                    .set(inboxPayload)
                    .await()
                savedToInbox = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed writing feedback to Admin Inbox", e)
            }
        }

        val recipientEmail = AppConfig.SUPPORT_EMAIL.trim().ifBlank { DEFAULT_RECIPIENT_EMAIL }
        val emailSubject = buildString {
            append("Ordin Feedback [")
            append(category.label)
            append("]")
            if (cleanSubject.isNotBlank()) {
                append(": ")
                append(cleanSubject)
            }
        }

        val fields = linkedMapOf<String, String>().apply {
            put("name", cleanSenderName)
            put("email", cleanSenderEmail)
            put("_replyto", cleanSenderEmail)
            put("_subject", emailSubject)
            put("_template", "table")
            put("_captcha", "false")
            put("Category", category.label)
            if (cleanSubject.isNotBlank()) {
                put("Subject", cleanSubject)
            }
            put("message", cleanMessage)
            put("Ordin Account Email", cleanSenderEmail)
            if (cleanClass.isNotBlank()) {
                put("User Profile", cleanClass)
            }
            put("App Version", appVersion)
            put("Device", deviceInfo)
        }

        val endpointUrl = "https://formsubmit.co/ajax/$recipientEmail"

        try {
            val jsonPayload = JSONObject().apply {
                fields.forEach { (k, v) -> put(k, v) }
            }
            val jsonRequest = Request.Builder()
                .url(endpointUrl)
                .post(jsonPayload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .addHeader("Accept", "application/json")
                .addHeader("Content-Type", "application/json")
                .addHeader("User-Agent", BROWSER_USER_AGENT)
                .addHeader("Origin", FEEDBACK_ORIGIN)
                .addHeader("Referer", FEEDBACK_REFERER)
                .build()

            val primaryResult = executeFormSubmitRequest(jsonRequest)
            if (primaryResult is FeedbackSendResult.Success) {
                return@withContext if (savedToInbox) {
                    FeedbackSendResult.Success(needsOwnerActivation = false)
                } else {
                    primaryResult
                }
            }

            if (savedToInbox) {
                return@withContext FeedbackSendResult.Success(needsOwnerActivation = false)
            }

            val formBodyBuilder = okhttp3.FormBody.Builder()
            fields.forEach { (k, v) -> formBodyBuilder.add(k, v) }
            val formRequest = Request.Builder()
                .url(endpointUrl)
                .post(formBodyBuilder.build())
                .addHeader("Accept", "application/json")
                .addHeader("User-Agent", BROWSER_USER_AGENT)
                .addHeader("Origin", FEEDBACK_ORIGIN)
                .addHeader("Referer", FEEDBACK_REFERER)
                .build()

            executeFormSubmitRequest(formRequest)
        } catch (e: CancellationException) {
            throw e
        } catch (_: UnknownHostException) {
            if (savedToInbox) FeedbackSendResult.Success(needsOwnerActivation = false)
            else FeedbackSendResult.Error("No internet connection. Please connect to the internet and try again.")
        } catch (_: SocketTimeoutException) {
            if (savedToInbox) FeedbackSendResult.Success(needsOwnerActivation = false)
            else FeedbackSendResult.Error("The request timed out. Please try sending your feedback again.")
        } catch (e: IOException) {
            if (savedToInbox) FeedbackSendResult.Success(needsOwnerActivation = false)
            else {
                Log.e(TAG, "Network error sending feedback", e)
                FeedbackSendResult.Error("Could not reach the feedback service. Please try again in a moment.")
            }
        } catch (e: Exception) {
            if (savedToInbox) FeedbackSendResult.Success(needsOwnerActivation = false)
            else {
                Log.e(TAG, "Unexpected error sending feedback", e)
                FeedbackSendResult.Error("Something went wrong while sending feedback. Please try again.")
            }
        }
    }

    private fun executeFormSubmitRequest(request: Request): FeedbackSendResult {
        httpClient.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            val parsed = runCatching { JSONObject(rawBody) }.getOrNull()
            val successRaw = parsed?.opt("success")
            val isSuccessFlag = successRaw == true ||
                successRaw?.toString()?.equals("true", ignoreCase = true) == true
            val serverMessage = parsed?.optString("message").orEmpty().trim()
            val serverMessageLower = serverMessage.lowercase()

            return when {
                response.isSuccessful && isSuccessFlag -> {
                    FeedbackSendResult.Success(needsOwnerActivation = false)
                }
                serverMessageLower.contains("activate") ||
                    serverMessageLower.contains("activation") ||
                    serverMessageLower.contains("confirm") -> {
                    // First-time FormSubmit setup sends a one-time activation link to sameedjaved86@gmail.com
                    FeedbackSendResult.Success(needsOwnerActivation = true)
                }
                else -> {
                    Log.w(TAG, "Feedback dispatch failed (${response.code}): $rawBody")
                    val friendly = if (serverMessage.isNotBlank() && serverMessage.length < 180) {
                        serverMessage
                    } else {
                        "Could not send your feedback right now. Please check your connection and try again."
                    }
                    FeedbackSendResult.Error(friendly)
                }
            }
        }
    }

    companion object {
        private const val TAG = "FeedbackRepository"
        private const val INBOX_COLLECTION = "inboxMessages"
        private const val DEFAULT_RECIPIENT_EMAIL = "sameedjaved86@gmail.com"
        private const val FEEDBACK_ORIGIN = "https://tu.edu.pk"
        private const val FEEDBACK_REFERER = "https://tu.edu.pk/ordin-feedback"
        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }
}
