package com.example.error

import android.content.Context
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.*
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.*

enum class ErrorSeverity {
    INFO,
    WARNING,
    ERROR
}

data class AppError(
    val title: String,
    val message: String,
    val action: String? = null,
    val severity: ErrorSeverity = ErrorSeverity.ERROR,
    val originalCode: String? = null
)

data class DiagnosticEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestamp: Long = System.currentTimeMillis(),
    val timeFormatted: String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timestamp)),
    val context: String,
    val errorCode: String,
    val technicalMessage: String,
    val adminHint: String? = null
)

object ErrorManager {
    private const val MAX_LOG_SIZE = 50

    private val _diagnosticsLog = MutableStateFlow<List<DiagnosticEntry>>(emptyList())
    val diagnosticsLog: StateFlow<List<DiagnosticEntry>> = _diagnosticsLog.asStateFlow()

    fun clearDiagnostics() {
        _diagnosticsLog.value = emptyList()
    }

    /**
     * Map any error or exception to a user-friendly AppError.
     * Records the technical details in private diagnostics for administrators.
     */
    fun mapError(error: Any?, context: String? = null): AppError {
        val ctx = context ?: "general"
        val rawMessage = when (error) {
            is Throwable -> error.message ?: error.localizedMessage ?: error.javaClass.simpleName
            is String -> error
            else -> error?.toString() ?: "Unknown error"
        }

        val code = extractErrorCode(error)
        val adminHint = generateAdminHint(code, rawMessage)

        // Record sanitized technical diagnostics
        recordDiagnostic(
            context = ctx,
            errorCode = code,
            technicalMessage = sanitize(rawMessage),
            adminHint = adminHint
        )

        return buildFriendlyError(code, rawMessage)
    }

    private fun extractErrorCode(error: Any?): String {
        return when (error) {
            is FirebaseAuthWeakPasswordException -> "weak-password"
            is FirebaseAuthUserCollisionException -> "email-already-in-use"
            is FirebaseAuthInvalidCredentialsException -> {
                val errCode = error.errorCode.lowercase()
                if (errCode.contains("invalid_email") || errCode.contains("invalid-email")) {
                    "invalid-email"
                } else {
                    "invalid-credential"
                }
            }
            is FirebaseAuthInvalidUserException -> "user-not-found"
            is FirebaseAuthException -> {
                normalizeFirebaseErrorCode(error.errorCode)
            }
            is FirebaseNetworkException -> "network-request-failed"
            is FirebaseFirestoreException -> {
                when (error.code) {
                    FirebaseFirestoreException.Code.PERMISSION_DENIED -> "permission-denied"
                    FirebaseFirestoreException.Code.UNAVAILABLE -> "unavailable"
                    FirebaseFirestoreException.Code.DEADLINE_EXCEEDED -> "deadline-exceeded"
                    else -> error.code.name.lowercase().replace("_", "-")
                }
            }
            is GetCredentialCancellationException -> "user-cancelled"
            is NoCredentialException -> "no-credentials"
            is GetCredentialException -> {
                val msg = error.message?.lowercase() ?: ""
                when {
                    msg.contains("12501") || msg.contains("cancel") || msg.contains("16") -> "user-cancelled"
                    msg.contains("10") || msg.contains("developer_error") -> "developer-error"
                    msg.contains("12500") -> "status-12500"
                    else -> "developer-error"
                }
            }
            is UnknownHostException, is SocketTimeoutException, is IOException -> "network-request-failed"
            is String -> {
                val lower = error.lowercase().trim()
                when {
                    lower == "wrong-password" || lower == "user-not-found" || lower == "invalid-credential" ||
                            lower == "invalid-login-credentials" || lower.contains("wrong password") ||
                            lower.contains("user not found") || lower.contains("invalid credential") -> "invalid-credential"
                    lower == "invalid-email" || lower.contains("invalid email") -> "invalid-email"
                    lower == "email-already-in-use" || lower.contains("email already in use") -> "email-already-in-use"
                    lower == "weak-password" || lower.contains("weak password") -> "weak-password"
                    lower == "too-many-requests" || lower.contains("too many requests") -> "too-many-requests"
                    lower == "user-disabled" || lower.contains("user disabled") -> "user-disabled"
                    lower == "network-request-failed" || lower == "no connection" || lower == "no-connection" ||
                            lower.contains("network") || lower.contains("no connection") || lower.contains("offline") -> "network-request-failed"
                    lower == "requires-recent-login" || lower.contains("recent-login") || lower.contains("recent login") -> "requires-recent-login"
                    lower == "expired-action-code" || lower == "invalid-action-code" || lower.contains("action-code") || lower.contains("action code") -> "expired-action-code"
                    lower == "user-cancelled" || lower == "12501" || lower.contains("cancelled") || lower.contains("canceled") || lower.contains("12501") -> "user-cancelled"
                    lower == "operation-not-allowed" || lower == "configuration-not-found" || lower == "invalid-api-key" ||
                            lower == "app-not-authorized" || lower == "unauthorized-domain" || lower == "developer_error" ||
                            lower == "developer-error" || lower == "status 10" || lower == "status-10" || lower == "10" ||
                            lower == "status 12500" || lower == "status-12500" || lower == "12500" ||
                            lower.contains("operation-not-allowed") || lower.contains("developer") -> "operation-not-allowed"
                    lower == "notification-permission-denied" || lower.contains("notification") -> "notification-permission-denied"
                    lower == "permission-denied" || (!lower.contains("notification") && (lower.contains("permission denied") || lower.contains("permission-denied"))) -> "permission-denied"
                    lower == "unavailable" || lower == "deadline-exceeded" || lower == "server 5xx" || lower == "server-5xx" ||
                            lower.contains("500") || lower.contains("502") || lower.contains("503") || lower.contains("504") ||
                            lower.contains("5xx") || lower.contains("deadline") || lower.contains("unavailable") || lower.contains("busy") -> "unavailable"
                    lower == "timetable-update-failed" || (lower.contains("timetable") && (lower.contains("update") || lower.contains("download"))) -> "timetable-update-failed"
                    lower == "invalid-timetable" || (lower.contains("timetable") && (lower.contains("invalid") || lower.contains("header") || lower.contains("sheet") || lower.contains("empty") || lower.contains("format") || lower.contains("csv") || lower.contains("excel") || lower.contains("parse"))) -> "invalid-timetable"
                    else -> normalizeFirebaseErrorCode(error)
                }
            }
            is Throwable -> {
                val msg = (error.message ?: "").lowercase()
                when {
                    msg.contains("12501") || msg.contains("cancelled") || msg.contains("canceled") -> "user-cancelled"
                    msg.contains("operation-not-allowed") || msg.contains("operation not allowed") || msg.contains("configuration-not-found") ||
                            msg.contains("invalid-api-key") || msg.contains("app-not-authorized") || msg.contains("unauthorized-domain") ||
                            msg.contains("developer_error") || msg.contains("status 10") || msg.contains("12500") -> "operation-not-allowed"
                    msg.contains("notification") -> "notification-permission-denied"
                    msg.contains("permission-denied") || msg.contains("permission denied") -> "permission-denied"
                    msg.contains("network") || msg.contains("connect") || msg.contains("offline") || msg.contains("timeout") || msg.contains("no connection") -> "network-request-failed"
                    msg.contains("unavailable") || msg.contains("busy") || msg.contains("deadline") || Regex("\\b50[0-4]\\b").containsMatchIn(msg) || msg.contains("5xx") -> "unavailable"
                    msg.contains("invalid-credential") || msg.contains("invalid credential") || msg.contains("wrong-password") ||
                            msg.contains("wrong password") || msg.contains("user-not-found") || msg.contains("user not found") ||
                            msg.contains("invalid-login-credentials") -> "invalid-credential"
                    msg.contains("invalid-email") || msg.contains("invalid email") -> "invalid-email"
                    msg.contains("email-already-in-use") || msg.contains("email already in use") -> "email-already-in-use"
                    msg.contains("weak-password") || msg.contains("weak password") -> "weak-password"
                    msg.contains("too-many-requests") || msg.contains("too many requests") -> "too-many-requests"
                    msg.contains("user-disabled") || msg.contains("user disabled") -> "user-disabled"
                    msg.contains("requires-recent-login") || msg.contains("recent login") -> "requires-recent-login"
                    msg.contains("expired-action-code") || msg.contains("invalid-action-code") || msg.contains("action code") -> "expired-action-code"
                    (msg.contains("timetable") || msg.contains("header") || msg.contains("sheet") || msg.contains("excel")) &&
                            (msg.contains("invalid") || msg.contains("header") || msg.contains("empty") || msg.contains("sheet") || msg.contains("format") || msg.contains("csv") || msg.contains("corrupt")) -> "invalid-timetable"
                    msg.contains("timetable") && (msg.contains("update") || msg.contains("download")) -> "timetable-update-failed"
                    else -> "unknown"
                }
            }
            else -> "unknown"
        }
    }

    private fun normalizeFirebaseErrorCode(code: String): String {
        val lower = code.lowercase().trim()
        val cleaned = lower
            .removePrefix("auth/")
            .removePrefix("error_")
            .replace("_", "-")
        return cleaned
    }

    private fun buildFriendlyError(code: String, rawMessage: String): AppError {
        val c = code.lowercase()
        return when {
            // Sign in and sign up: invalid credential, wrong password, user not found, invalid login credentials
            c == "invalid-credential" || c == "wrong-password" || c == "user-not-found" ||
                    c == "invalid-login-credentials" || c.contains("wrong-password") || c.contains("user-not-found") -> {
                AppError(
                    title = "Sign In Failed",
                    message = "Incorrect email or password. Please try again.",
                    action = "Reset password",
                    severity = ErrorSeverity.ERROR,
                    originalCode = "invalid-credential"
                )
            }

            // Invalid email
            c == "invalid-email" || c.contains("invalid-email") -> {
                AppError(
                    title = "Invalid Email",
                    message = "Please enter a valid email address.",
                    action = "Check email",
                    severity = ErrorSeverity.WARNING,
                    originalCode = "invalid-email"
                )
            }

            // Email already in use
            c == "email-already-in-use" || c.contains("email-already-in-use") -> {
                AppError(
                    title = "Account Exists",
                    message = "An account with this email already exists. Try signing in instead.",
                    action = "Sign in",
                    severity = ErrorSeverity.INFO,
                    originalCode = "email-already-in-use"
                )
            }

            // Weak password
            c == "weak-password" || c.contains("weak-password") -> {
                AppError(
                    title = "Weak Password",
                    message = "Your password must be at least 8 characters.",
                    action = null,
                    severity = ErrorSeverity.WARNING,
                    originalCode = "weak-password"
                )
            }

            // Too many requests
            c == "too-many-requests" || c.contains("too-many-requests") -> {
                AppError(
                    title = "Too Many Attempts",
                    message = "Too many attempts. Please wait a few minutes or reset your password.",
                    action = "Reset password",
                    severity = ErrorSeverity.WARNING,
                    originalCode = "too-many-requests"
                )
            }

            // User disabled
            c == "user-disabled" || c.contains("user-disabled") -> {
                AppError(
                    title = "Account Disabled",
                    message = "This account has been disabled. Please contact support.",
                    action = "Contact support",
                    severity = ErrorSeverity.ERROR,
                    originalCode = "user-disabled"
                )
            }

            // Network request failed or no connection
            c == "network-request-failed" || c == "no-connection" || c.contains("network") -> {
                AppError(
                    title = "No Internet Connection",
                    message = "No internet connection. Check your network and try again.",
                    action = "Check internet",
                    severity = ErrorSeverity.WARNING,
                    originalCode = "network-request-failed"
                )
            }

            // Requires recent login
            c == "requires-recent-login" || c.contains("requires-recent-login") -> {
                AppError(
                    title = "Sign In Required",
                    message = "For your security, please sign in again.",
                    action = "Sign in",
                    severity = ErrorSeverity.INFO,
                    originalCode = "requires-recent-login"
                )
            }

            // Expired or invalid action code
            c == "expired-action-code" || c == "invalid-action-code" || c.contains("action-code") -> {
                AppError(
                    title = "Link Expired",
                    message = "This link has expired. Please request a new one.",
                    action = "Request link",
                    severity = ErrorSeverity.WARNING,
                    originalCode = "expired-action-code"
                )
            }

            // Google sign in cancelled by user
            c == "user-cancelled" || c.contains("cancelled") || c.contains("canceled") || c == "12501" -> {
                AppError(
                    title = "Cancelled",
                    message = "Sign in cancelled.",
                    action = null,
                    severity = ErrorSeverity.INFO,
                    originalCode = "user-cancelled"
                )
            }

            // No Google credentials on device
            c == "no-credentials" -> {
                AppError(
                    title = "No Google Account",
                    message = "No Google account found on this device. Add one in settings or sign in with email.",
                    action = "Use email",
                    severity = ErrorSeverity.INFO,
                    originalCode = "no-credentials"
                )
            }

            // Setup or configuration problems
            c == "operation-not-allowed" || c == "configuration-not-found" || c == "invalid-api-key" ||
                    c == "app-not-authorized" || c == "unauthorized-domain" || c == "developer-error" ||
                    c == "developer_error" || c == "status-10" || c == "status 10" || c == "10" ||
                    c == "status-12500" || c == "status 12500" || c == "12500" ||
                    c.contains("operation-not-allowed") || c.contains("developer") ||
                    c.contains("configuration-not-found") || c.contains("invalid-api-key") ||
                    c.contains("app-not-authorized") || c.contains("unauthorized-domain") ||
                    c.contains("12500") || c.contains("status 10") -> {
                AppError(
                    title = "Service Unavailable",
                    message = "Sign in is temporarily unavailable. Please try again later.",
                    action = "Try again",
                    severity = ErrorSeverity.ERROR,
                    originalCode = "operation-not-allowed"
                )
            }

            // Notification permission denied
            c == "notification-permission-denied" || c.contains("notification") -> {
                AppError(
                    title = "Notifications Disabled",
                    message = "Notifications are turned off. You can turn them on in your phone settings.",
                    action = "Phone settings",
                    severity = ErrorSeverity.INFO,
                    originalCode = "notification-permission-denied"
                )
            }

            // Firestore permission denied
            c == "permission-denied" || c.contains("permission-denied") || c.contains("permission denied") -> {
                AppError(
                    title = "Access Denied",
                    message = "You do not have permission to do that.",
                    action = null,
                    severity = ErrorSeverity.ERROR,
                    originalCode = "permission-denied"
                )
            }

            // Firestore unavailable or deadline exceeded or server 5xx
            c == "unavailable" || c == "deadline-exceeded" || c == "server 5xx" || c == "server-5xx" ||
                    c.contains("500") || c.contains("502") || c.contains("503") || c.contains("504") ||
                    c.contains("5xx") || c.contains("deadline") || c.contains("busy") || c.contains("server 5xx") -> {
                AppError(
                    title = "Service Busy",
                    message = "The service is busy right now. Please try again in a moment.",
                    action = "Try again",
                    severity = ErrorSeverity.WARNING,
                    originalCode = "service-busy"
                )
            }

            // Timetable update or download failed
            c == "timetable-update-failed" || c.contains("timetable-update") -> {
                AppError(
                    title = "Timetable Update",
                    message = "Could not update the timetable. Showing your saved timetable.",
                    action = "Try again",
                    severity = ErrorSeverity.WARNING,
                    originalCode = "timetable-update-failed"
                )
            }

            // Timetable file or link invalid (admin only)
            c == "invalid-timetable" || c.contains("invalid-timetable") -> {
                val shortReason = when {
                    rawMessage.contains("header", ignoreCase = true) -> "Missing table header rows."
                    rawMessage.contains("empty", ignoreCase = true) -> "File appears to be empty."
                    rawMessage.contains("sheet", ignoreCase = true) -> "Expected timetable sheet not found."
                    else -> "Please verify the format."
                }
                AppError(
                    title = "Invalid Timetable",
                    message = "This file does not look like a valid timetable. $shortReason",
                    action = "Check file",
                    severity = ErrorSeverity.WARNING,
                    originalCode = "invalid-timetable"
                )
            }

            // Anything unknown
            else -> {
                AppError(
                    title = "Notice",
                    message = "Something went wrong. Please try again.",
                    action = "Try again",
                    severity = ErrorSeverity.ERROR,
                    originalCode = "unknown"
                )
            }
        }
    }

    private fun generateAdminHint(code: String, rawMessage: String): String? {
        val lowerCode = code.lowercase()
        val lowerMsg = rawMessage.lowercase()
        return when {
            lowerMsg.contains("developer") || lowerCode.contains("developer") ||
                    lowerMsg.contains("status 10") || lowerMsg.contains("status-10") || lowerMsg.contains("sha") ||
                    lowerCode == "status-10" || lowerCode == "10" ->
                "Fingerprint mismatch: Ensure the SHA-1 and SHA-256 certificate fingerprints in Firebase Console match your signing key for this package."
            lowerMsg.contains("12500") || lowerCode.contains("12500") ->
                "Google configuration missing: In Firebase Console, ensure the Web Client ID matches and OAuth Consent Screen is configured in Google Cloud."
            lowerMsg.contains("unauthorized-domain") || lowerCode.contains("unauthorized-domain") ->
                "Domain not authorized: In Firebase Console, go to Authentication > Settings > Authorized domains and add your host domain."
            lowerMsg.contains("permission-denied") || lowerCode.contains("permission-denied") ->
                "Firestore rules restriction: Check firestore.rules for write access on users collection or admin privileges."
            lowerMsg.contains("invalid-api-key") || lowerMsg.contains("api-key") || lowerCode.contains("invalid-api-key") ->
                "API Key configuration: Ensure google-services.json contains a valid current_key with Authentication and Firestore APIs enabled in Google Cloud."
            lowerCode.contains("operation-not-allowed") || lowerMsg.contains("operation-not-allowed") ->
                "Firebase Console setting missing: In Firebase Console, go to Authentication > Sign-in method, then click Email/Password or Google and toggle Enable to On."
            else -> null
        }
    }

    private fun sanitize(text: String): String {
        return text
            // Redact emails
            .replace(Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), "[REDACTED_EMAIL]")
            // Redact passwords in query parameters or text
            .replace(Regex("(?i)(password|pword|pass)\\s*=\\s*[^&\\s]+"), "$1=[REDACTED_PASSWORD]")
            .replace(Regex("(?i)(password|pword|pass)\\s*:\\s*[^,\\s}]+"), "$1:\"[REDACTED_PASSWORD]\"")
            // Redact Bearer tokens
            .replace(Regex("Bearer\\s+[A-Za-z0-9._-]+"), "Bearer [REDACTED_TOKEN]")
            // Redact Firebase API keys
            .replace(Regex("AIza[0-9A-Za-z_-]{10,}"), "[REDACTED_KEY]")
            // Redact URLs
            .replace(Regex("https?://[^\\s]+"), "[REDACTED_URL]")
            // Redact Google Project numbers
            .replace(Regex("gen-lang-client-[0-9]+"), "[REDACTED_PROJECT]")
    }

    private fun recordDiagnostic(
        context: String,
        errorCode: String,
        technicalMessage: String,
        adminHint: String?
    ) {
        val entry = DiagnosticEntry(
            context = context,
            errorCode = errorCode,
            technicalMessage = technicalMessage,
            adminHint = adminHint
        )
        val current = _diagnosticsLog.value.toMutableList()
        current.add(0, entry)
        if (current.size > MAX_LOG_SIZE) {
            _diagnosticsLog.value = current.take(MAX_LOG_SIZE)
        } else {
            _diagnosticsLog.value = current
        }
    }
}
