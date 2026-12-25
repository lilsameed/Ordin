package com.example.error

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.firestore.FirebaseFirestoreException
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ErrorManagerTest {

    @Before
    fun setUp() {
        ErrorManager.clearDiagnostics()
    }

    @Test
    fun testSignInAndSignUpCodes() {
        // 1. invalid-credential, wrong-password, user-not-found, invalid-login-credentials
        val err1 = ErrorManager.mapError("invalid-credential")
        assertEquals("Incorrect email or password. Please try again.", err1.message)

        val err2 = ErrorManager.mapError("wrong-password")
        assertEquals("Incorrect email or password. Please try again.", err2.message)

        val err3 = ErrorManager.mapError("user-not-found")
        assertEquals("Incorrect email or password. Please try again.", err3.message)

        val err4 = ErrorManager.mapError("invalid-login-credentials")
        assertEquals("Incorrect email or password. Please try again.", err4.message)

        val errWrongPassEx = ErrorManager.mapError(FirebaseAuthInvalidCredentialsException("ERROR_WRONG_PASSWORD", "Wrong pass"))
        assertEquals("Incorrect email or password. Please try again.", errWrongPassEx.message)

        val errUserNotFoundEx = ErrorManager.mapError(FirebaseAuthInvalidUserException("ERROR_USER_NOT_FOUND", "User not found"))
        assertEquals("Incorrect email or password. Please try again.", errUserNotFoundEx.message)

        // 2. invalid-email
        val errInvalidEmail = ErrorManager.mapError("invalid-email")
        assertEquals("Please enter a valid email address.", errInvalidEmail.message)

        val errInvalidEmailEx = ErrorManager.mapError(FirebaseAuthInvalidCredentialsException("ERROR_INVALID_EMAIL", "Bad email"))
        assertEquals("Please enter a valid email address.", errInvalidEmailEx.message)

        // 3. email-already-in-use
        val errEmailInUse = ErrorManager.mapError("email-already-in-use")
        assertEquals("An account with this email already exists. Try signing in instead.", errEmailInUse.message)

        val errCollisionEx = ErrorManager.mapError(FirebaseAuthUserCollisionException("ERROR_EMAIL_ALREADY_IN_USE", "Collision"))
        assertEquals("An account with this email already exists. Try signing in instead.", errCollisionEx.message)

        // 4. weak-password
        val errWeakPass = ErrorManager.mapError("weak-password")
        assertEquals("Your password must be at least 8 characters.", errWeakPass.message)

        val errWeakPassEx = ErrorManager.mapError(FirebaseAuthWeakPasswordException("ERROR_WEAK_PASSWORD", "Weak", "123"))
        assertEquals("Your password must be at least 8 characters.", errWeakPassEx.message)

        // 5. too-many-requests
        val errTooMany = ErrorManager.mapError("too-many-requests")
        assertEquals("Too many attempts. Please wait a few minutes or reset your password.", errTooMany.message)

        // 6. user-disabled
        val errDisabled = ErrorManager.mapError("user-disabled")
        assertEquals("This account has been disabled. Please contact support.", errDisabled.message)

        // 7. network-request-failed or no connection
        val errNetwork = ErrorManager.mapError("network-request-failed")
        assertEquals("No internet connection. Check your network and try again.", errNetwork.message)

        val errNoConn = ErrorManager.mapError("no connection")
        assertEquals("No internet connection. Check your network and try again.", errNoConn.message)

        val errNetworkEx = ErrorManager.mapError(FirebaseNetworkException("A network error occurred"))
        assertEquals("No internet connection. Check your network and try again.", errNetworkEx.message)

        val errHostEx = ErrorManager.mapError(UnknownHostException("Unable to resolve host"))
        assertEquals("No internet connection. Check your network and try again.", errHostEx.message)

        val errTimeoutEx = ErrorManager.mapError(SocketTimeoutException("Read timed out"))
        assertEquals("No internet connection. Check your network and try again.", errTimeoutEx.message)

        val errIoEx = ErrorManager.mapError(IOException("Connection reset"))
        assertEquals("No internet connection. Check your network and try again.", errIoEx.message)

        // 8. requires-recent-login
        val errRecentLogin = ErrorManager.mapError("requires-recent-login")
        assertEquals("For your security, please sign in again.", errRecentLogin.message)

        // 9. expired-action-code or invalid-action-code
        val errExpiredCode = ErrorManager.mapError("expired-action-code")
        assertEquals("This link has expired. Please request a new one.", errExpiredCode.message)

        val errInvalidCode = ErrorManager.mapError("invalid-action-code")
        assertEquals("This link has expired. Please request a new one.", errInvalidCode.message)

        // 10. Google sign in cancelled by user
        val errCancelled = ErrorManager.mapError("user-cancelled")
        assertEquals("Sign in cancelled.", errCancelled.message)

        val err12501 = ErrorManager.mapError("12501")
        assertEquals("Sign in cancelled.", err12501.message)

        // 11. Setup or configuration problems
        val errOpNotAllowed = ErrorManager.mapError("operation-not-allowed")
        assertEquals("Sign in is temporarily unavailable. Please try again later.", errOpNotAllowed.message)

        val errConfigNotFound = ErrorManager.mapError("configuration-not-found")
        assertEquals("Sign in is temporarily unavailable. Please try again later.", errConfigNotFound.message)

        val errInvalidApiKey = ErrorManager.mapError("invalid-api-key")
        assertEquals("Sign in is temporarily unavailable. Please try again later.", errInvalidApiKey.message)

        val errAppNotAuth = ErrorManager.mapError("app-not-authorized")
        assertEquals("Sign in is temporarily unavailable. Please try again later.", errAppNotAuth.message)

        val errUnauthDomain = ErrorManager.mapError("unauthorized-domain")
        assertEquals("Sign in is temporarily unavailable. Please try again later.", errUnauthDomain.message)

        val errDevError = ErrorManager.mapError("DEVELOPER_ERROR")
        assertEquals("Sign in is temporarily unavailable. Please try again later.", errDevError.message)

        val errStatus10 = ErrorManager.mapError("status 10")
        assertEquals("Sign in is temporarily unavailable. Please try again later.", errStatus10.message)

        val errStatus12500 = ErrorManager.mapError("12500")
        assertEquals("Sign in is temporarily unavailable. Please try again later.", errStatus12500.message)
    }

    @Test
    fun testDataAndServerCodes() {
        // 12. Firestore permission-denied
        val errPermission = ErrorManager.mapError("permission-denied")
        assertEquals("You do not have permission to do that.", errPermission.message)

        val errPermissionEx = ErrorManager.mapError(
            FirebaseFirestoreException("Missing permissions", FirebaseFirestoreException.Code.PERMISSION_DENIED)
        )
        assertEquals("You do not have permission to do that.", errPermissionEx.message)

        // 13. Firestore unavailable or deadline-exceeded or server 5xx
        val errUnavailable = ErrorManager.mapError("unavailable")
        assertEquals("The service is busy right now. Please try again in a moment.", errUnavailable.message)

        val errDeadline = ErrorManager.mapError("deadline-exceeded")
        assertEquals("The service is busy right now. Please try again in a moment.", errDeadline.message)

        val errServer5xx = ErrorManager.mapError("server 5xx")
        assertEquals("The service is busy right now. Please try again in a moment.", errServer5xx.message)

        val errFirestoreUnavailEx = ErrorManager.mapError(
            FirebaseFirestoreException("Service unavailable", FirebaseFirestoreException.Code.UNAVAILABLE)
        )
        assertEquals("The service is busy right now. Please try again in a moment.", errFirestoreUnavailEx.message)

        // 14. Timetable update or download failed
        val errTimetableUpdate = ErrorManager.mapError("timetable-update-failed")
        assertEquals("Could not update the timetable. Showing your saved timetable.", errTimetableUpdate.message)

        // 15. Timetable file or link invalid (admin only)
        val errTimetableInvalid = ErrorManager.mapError("invalid-timetable")
        assertTrue(errTimetableInvalid.message.startsWith("This file does not look like a valid timetable."))
        assertFalse(errTimetableInvalid.message.contains("Exception"))

        val errHeaderInvalid = ErrorManager.mapError(IllegalArgumentException("Missing header row in timetable CSV"))
        assertTrue(errHeaderInvalid.message.startsWith("This file does not look like a valid timetable."))
        assertFalse(errHeaderInvalid.message.contains("IllegalArgumentException"))

        // 16. Notification permission denied
        val errNotif = ErrorManager.mapError("notification-permission-denied")
        assertEquals("Notifications are turned off. You can turn them on in your phone settings.", errNotif.message)

        // 17. Unknown error
        val errUnknown = ErrorManager.mapError("random_unexpected_code_12345")
        assertEquals("Something went wrong. Please try again.", errUnknown.message)
    }

    @Test
    fun testDiagnosticsLoggingAndSanitization() {
        ErrorManager.clearDiagnostics()
        assertEquals(0, ErrorManager.diagnosticsLog.value.size)

        // Map an error with sensitive content (email, password, API key, Bearer token, URL)
        val sensitiveMsg = "Error logging in user student.123@tu.edu.pk with password=supersecretpass and token Bearer eyJhbGciOiJIUzI1NiJ9 using key AIzaSyD9V7_2testkey at https://firestore.googleapis.com/v1"
        ErrorManager.mapError(RuntimeException(sensitiveMsg), "test_context")

        val log = ErrorManager.diagnosticsLog.value
        assertEquals(1, log.size)

        val entry = log[0]
        assertEquals("test_context", entry.context)
        assertFalse(entry.technicalMessage.contains("student.123@tu.edu.pk"))
        assertTrue(entry.technicalMessage.contains("[REDACTED_EMAIL]"))

        assertFalse(entry.technicalMessage.contains("supersecretpass"))
        assertTrue(entry.technicalMessage.contains("[REDACTED_PASSWORD]"))

        assertFalse(entry.technicalMessage.contains("AIzaSyD9V7_2testkey"))
        assertTrue(entry.technicalMessage.contains("[REDACTED_KEY]"))

        assertFalse(entry.technicalMessage.contains("Bearer eyJhbGciOiJIUzI1NiJ9"))
        assertTrue(entry.technicalMessage.contains("[REDACTED_TOKEN]"))

        assertFalse(entry.technicalMessage.contains("https://firestore.googleapis.com"))
        assertTrue(entry.technicalMessage.contains("[REDACTED_URL]"))
    }

    @Test
    fun testAdminHintsForSetupProblems() {
        // operation-not-allowed
        ErrorManager.mapError("operation-not-allowed", "auth")
        val hint1 = ErrorManager.diagnosticsLog.value[0].adminHint
        assertNotNull(hint1)
        assertTrue(hint1!!.contains("Firebase Console", ignoreCase = true))
        assertTrue(hint1.contains("Authentication", ignoreCase = true))

        // developer-error / status 10
        ErrorManager.mapError("developer-error", "google_sign_in")
        val hint2 = ErrorManager.diagnosticsLog.value[0].adminHint
        assertNotNull(hint2)
        assertTrue(hint2!!.contains("SHA-1", ignoreCase = true))

        // status 12500
        ErrorManager.mapError("status-12500", "google_sign_in")
        val hint3 = ErrorManager.diagnosticsLog.value[0].adminHint
        assertNotNull(hint3)
        assertTrue(hint3!!.contains("Web Client ID", ignoreCase = true))

        // unauthorized-domain
        ErrorManager.mapError("unauthorized-domain", "auth")
        val hint4 = ErrorManager.diagnosticsLog.value[0].adminHint
        assertNotNull(hint4)
        assertTrue(hint4!!.contains("Authorized domains", ignoreCase = true))

        // permission-denied
        ErrorManager.mapError("permission-denied", "firestore")
        val hint5 = ErrorManager.diagnosticsLog.value[0].adminHint
        assertNotNull(hint5)
        assertTrue(hint5!!.contains("firestore.rules", ignoreCase = true))

        // invalid-api-key
        ErrorManager.mapError("invalid-api-key", "config")
        val hint6 = ErrorManager.diagnosticsLog.value[0].adminHint
        assertNotNull(hint6)
        assertTrue(hint6!!.contains("google-services.json", ignoreCase = true))
    }

    @Test
    fun testDiagnosticsLogCapacityLimit() {
        ErrorManager.clearDiagnostics()
        for (i in 1..65) {
            ErrorManager.mapError("test-code-$i", "context-$i")
        }
        val list = ErrorManager.diagnosticsLog.value
        assertEquals(50, list.size)
        // Most recent should be first
        assertEquals("context-65", list[0].context)
    }

    @Test
    fun testNoEmDashesInAnyMessages() {
        val testCodes = listOf(
            "invalid-credential", "wrong-password", "user-not-found", "invalid-login-credentials",
            "invalid-email", "email-already-in-use", "weak-password", "too-many-requests",
            "user-disabled", "network-request-failed", "no connection", "requires-recent-login",
            "expired-action-code", "invalid-action-code", "user-cancelled", "12501",
            "operation-not-allowed", "configuration-not-found", "invalid-api-key", "app-not-authorized",
            "unauthorized-domain", "DEVELOPER_ERROR", "status 10", "12500", "permission-denied",
            "unavailable", "deadline-exceeded", "server 5xx", "timetable-update-failed",
            "invalid-timetable", "notification-permission-denied", "unknown"
        )

        for (code in testCodes) {
            val appErr = ErrorManager.mapError(code)
            assertFalse("Code $code message contains em dash: ${appErr.message}", appErr.message.contains("—"))
            assertFalse("Code $code title contains em dash: ${appErr.title}", appErr.title.contains("—"))
        }
    }
}
