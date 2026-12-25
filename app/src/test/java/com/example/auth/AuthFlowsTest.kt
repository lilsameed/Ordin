package com.example.auth

import android.app.Activity
import android.app.Application
import android.content.ContextWrapper
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import androidx.test.core.app.ApplicationProvider
import com.example.error.ErrorManager
import com.example.ui.screens.validateAuthForm
import com.example.viewmodel.TimetableViewModel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuthFlowsTest {

    @Test
    fun signUpValidation_requiresValidNameEmailPasswordAndMatchingConfirmPassword() {
        // All blank
        val empty = validateAuthForm(
            isSignUpMode = true,
            fullName = "  ",
            email = "",
            password = "",
            confirmPassword = ""
        )
        assertFalse(empty.isValid)
        assertEquals("Please enter your name", empty.nameError)
        assertEquals("Please enter your email", empty.emailError)
        assertEquals("Please enter your password", empty.passwordError)
        assertEquals("Please confirm your password", empty.confirmPasswordError)

        // Short name and numeric-only name
        val shortName = validateAuthForm(true, "A", "ali@tu.edu.pk", "Pass@1234", "Pass@1234")
        assertFalse(shortName.isValid)
        assertNotNull(shortName.nameError)

        val numericName = validateAuthForm(true, "12345", "ali@tu.edu.pk", "Pass@1234", "Pass@1234")
        assertFalse(numericName.isValid)
        assertNotNull(numericName.nameError)

        // Mismatched confirm password
        val mismatch = validateAuthForm(true, "Ali Raza", "ali@tu.edu.pk", "Pass@1234", "Pass@9999")
        assertFalse(mismatch.isValid)
        assertNull(mismatch.nameError)
        assertNull(mismatch.emailError)
        assertNull(mismatch.passwordError)
        assertEquals("Passwords do not match", mismatch.confirmPasswordError)

        // Short password (< 8 chars) rejected
        val shortPass = validateAuthForm(true, "Ali Raza", "ali@tu.edu.pk", "1234567", "1234567")
        assertFalse(shortPass.isValid)
        assertEquals("Password must be at least 8 characters", shortPass.passwordError)

        // Any 8 characters accepted (all digits, all uppercase, etc.)
        val allDigits = validateAuthForm(true, "Ali Raza", "ali@tu.edu.pk", "12345678", "12345678")
        assertTrue(allDigits.isValid)
        assertNull(allDigits.passwordError)

        val allUppercase = validateAuthForm(true, "Ali Raza", "ali@tu.edu.pk", "ABCDEFGH", "ABCDEFGH")
        assertTrue(allUppercase.isValid)
        assertNull(allUppercase.passwordError)

        // Mixed 8+ character password also valid
        val valid = validateAuthForm(true, "Ali Raza", "ali@tu.edu.pk", "Pass@1234", "Pass@1234")
        assertTrue(valid.isValid)
        assertNull(valid.nameError)
        assertNull(valid.emailError)
        assertNull(valid.passwordError)
        assertNull(valid.confirmPasswordError)
    }

    @Test
    fun signInValidation_ignoresNameAndConfirmPasswordAndAllowsAnyNonBlankPassword() {
        val valid = validateAuthForm(
            isSignUpMode = false,
            fullName = "",
            email = "ali@tu.edu.pk",
            password = "short",
            confirmPassword = ""
        )
        assertTrue(valid.isValid)

        val missingPass = validateAuthForm(
            isSignUpMode = false,
            fullName = "",
            email = "ali@tu.edu.pk",
            password = "",
            confirmPassword = ""
        )
        assertFalse(missingPass.isValid)
        assertEquals("Please enter your password", missingPass.passwordError)
    }

    @Test
    fun signUp_savesDisplayName_andSignInAndForgotPasswordAndGoogleWorkEndToEnd() = runTest {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = TimetableViewModel(app)

        // 1. Sign up with Name + Email + Password
        var success = false
        var msg = ""
        viewModel.authenticateWithEmail(
            email = "sara.khan@tu.edu.pk",
            pword = "secure1234",
            isSignUp = true,
            displayName = "Sara Khan"
        ) { ok, m ->
            success = ok
            msg = m
        }
        assertTrue("Sign up should succeed: $msg", success)
        assertEquals("Sara Khan", viewModel.currentUser.value?.displayName)
        assertEquals("sara.khan@tu.edu.pk", viewModel.currentUser.value?.email)

        // 2. Duplicate sign up rejected cleanly
        viewModel.authenticateWithEmail(
            email = "sara.khan@tu.edu.pk",
            pword = "secure1234",
            isSignUp = true,
            displayName = "Sara Khan"
        ) { ok, m ->
            success = ok
            msg = m
        }
        assertFalse(success)
        assertEquals("An account with this email already exists. Try signing in instead.", msg)

        // 3. Sign out then sign in with wrong password -> unified message
        viewModel.signOutUser()
        assertNull(viewModel.currentUser.value)

        viewModel.authenticateWithEmail("sara.khan@tu.edu.pk", "wrongpass", isSignUp = false) { ok, m ->
            success = ok
            msg = m
        }
        assertFalse(success)
        assertEquals("Incorrect email or password. Please try again.", msg)

        // 4. Sign in with unknown email -> exact same message
        var unknownMsg = ""
        viewModel.authenticateWithEmail("nobody@tu.edu.pk", "wrongpass", isSignUp = false) { ok, m ->
            success = ok
            unknownMsg = m
        }
        assertFalse(success)
        assertEquals(msg, unknownMsg)

        // 5. Sign in with valid password preserves saved display name
        viewModel.authenticateWithEmail("sara.khan@tu.edu.pk", "secure1234", isSignUp = false) { ok, m ->
            success = ok
            msg = m
        }
        assertTrue(success)
        assertEquals("Sara Khan", viewModel.currentUser.value?.displayName)

        // 6. Forgot password rejects malformed email and succeeds for valid email
        viewModel.sendPasswordReset("bad-email") { ok, m ->
            success = ok
            msg = m
        }
        assertFalse(success)
        assertEquals("Please enter a valid email address.", msg)

        viewModel.sendPasswordReset("sara.khan@tu.edu.pk") { ok, m ->
            success = ok
            msg = m
        }
        assertTrue(success)
        assertTrue(msg.contains("Password reset", ignoreCase = true))

        // 7. Continue with Google
        viewModel.signOutUser()
        viewModel.continueWithGoogle("sara.google@tu.edu.pk") { ok, _ ->
            success = ok
        }
        assertTrue(success)
        assertEquals("sara.google@tu.edu.pk", viewModel.currentUser.value?.email)
        assertTrue(viewModel.currentUser.value?.isGoogleAccount == true)
    }

    @Test
    fun googleSignInHelpers_unwrapWrappedActivityAndMapCredentialErrorsCleanly() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val wrapped = ContextWrapper(ContextWrapper(activity))
        assertEquals(activity, UserAuthManager.findActivity(wrapped))

        val cancelledErr = ErrorManager.mapError(GetCredentialCancellationException("User cancelled"), "google_sign_in")
        assertEquals("Sign in cancelled.", cancelledErr.message)

        val noCredErr = ErrorManager.mapError(NoCredentialException("No credentials"), "google_sign_in")
        assertEquals("no-credentials", noCredErr.originalCode)
        assertTrue(noCredErr.message.contains("No Google account", ignoreCase = true))
    }
}
