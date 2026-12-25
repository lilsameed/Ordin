package com.example.error

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.auth.AuthResult
import com.example.auth.UserAuthManager
import com.example.viewmodel.TimetableViewModel
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScreenErrorTest {

    private lateinit var app: Application
    private lateinit var viewModel: TimetableViewModel

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        viewModel = TimetableViewModel(app)
        ErrorManager.clearDiagnostics()
    }

    private fun assertNoTechnicalText(message: String) {
        val forbidden = listOf(
            "firebase", "exception", "errorcode", "stacktrace", "http", "https",
            "com.google", "aiza", "bearer", "status 10", "status: ", "code: ", "—"
        )
        val lower = message.lowercase()
        for (f in forbidden) {
            assertFalse(
                "Message '$message' contains technical text: '$f'",
                lower.contains(f)
            )
        }
    }

    @Test
    fun testSignInWithWrongPassword() = runTest {
        // Scenario 1: User signs in with wrong password
        val wrongPasswordEx = FirebaseAuthInvalidCredentialsException("ERROR_WRONG_PASSWORD", "The password is invalid or the user does not have a password.")
        val mapped = ErrorManager.mapError(wrongPasswordEx, "sign_in")

        assertEquals("Incorrect email or password. Please try again.", mapped.message)
        assertNoTechnicalText(mapped.message)

        // Ensure user-not-found produces identical message (never reveals whether account exists)
        val userNotFoundEx = FirebaseAuthInvalidCredentialsException("ERROR_USER_NOT_FOUND", "No user record found")
        val mappedUserNotFound = ErrorManager.mapError(userNotFoundEx, "sign_in")
        assertEquals(mapped.message, mappedUserNotFound.message)
    }

    @Test
    fun testSignInWithInvalidEmail() = runTest {
        // Scenario 2: User enters an invalid email format in sign in
        var callbackSuccess: Boolean? = null
        var callbackMsg = ""

        viewModel.authenticateWithEmail("invalid-email-format", "password123", isSignUp = false) { success, msg ->
            callbackSuccess = success
            callbackMsg = msg
        }

        assertEquals(false, callbackSuccess)
        assertEquals("Please enter a valid email address.", callbackMsg)
        assertNoTechnicalText(callbackMsg)

        // Also test exception level
        val invalidEmailEx = FirebaseAuthInvalidCredentialsException("ERROR_INVALID_EMAIL", "The email address is badly formatted.")
        val mapped = ErrorManager.mapError(invalidEmailEx, "sign_in")
        assertEquals("Please enter a valid email address.", mapped.message)
        assertNoTechnicalText(mapped.message)
    }

    @Test
    fun testCreateAccountWithExistingEmail() = runTest {
        // Scenario 3: User attempts to create an account with an existing email
        val collisionEx = FirebaseAuthUserCollisionException("ERROR_EMAIL_ALREADY_IN_USE", "The email address is already in use by another account.")
        val mapped = ErrorManager.mapError(collisionEx, "create_account")

        assertEquals("An account with this email already exists. Try signing in instead.", mapped.message)
        assertNoTechnicalText(mapped.message)
    }

    @Test
    fun testOfflineSignIn() = runTest {
        // Scenario 4: User signs in while offline / network request fails
        val networkEx = FirebaseNetworkException("A network error (such as timeout, interrupted connection or unreachable host) has occurred.")
        val mapped = ErrorManager.mapError(networkEx, "sign_in")

        assertEquals("No internet connection. Check your network and try again.", mapped.message)
        assertNoTechnicalText(mapped.message)

        // Also test via string code
        val mappedCode = ErrorManager.mapError("no connection", "sign_in")
        assertEquals("No internet connection. Check your network and try again.", mappedCode.message)
        assertNoTechnicalText(mappedCode.message)
    }

    @Test
    fun testOperationNotAllowedCase() = runTest {
        // Scenario 5: Setup problem - operation-not-allowed
        val opNotAllowedEx = FirebaseAuthException(
            "ERROR_OPERATION_NOT_ALLOWED",
            "This operation is not allowed. This may be because the given sign-in provider is disabled for this Firebase project..."
        )
        val mapped = ErrorManager.mapError(opNotAllowedEx, "sign_in")

        assertEquals("Sign in is temporarily unavailable. Please try again later.", mapped.message)
        assertNoTechnicalText(mapped.message)

        // Verify that diagnostics recorded the technical error and admin hint privately
        val diagnostics = ErrorManager.diagnosticsLog.value
        assertTrue(diagnostics.isNotEmpty())
        val entry = diagnostics[0]
        assertEquals("sign_in", entry.context)
        assertEquals("operation-not-allowed", entry.errorCode)
        assertNotNull(entry.adminHint)
        assertTrue(entry.adminHint!!.contains("Firebase Console setting missing"))
        assertTrue(entry.adminHint!!.contains("Authentication > Sign-in method"))
    }
}
