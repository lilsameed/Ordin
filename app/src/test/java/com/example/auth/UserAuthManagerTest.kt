package com.example.auth

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UserAuthManagerTest {

    @Test
    fun testValidationInCreateAccount() = runTest {
        val manager = UserAuthManager.getInstance()

        // Empty email
        val emptyEmailRes = manager.createAccountWithEmail("", "password123")
        assertTrue(emptyEmailRes is AuthResult.Error)
        assertEquals("invalid-email", (emptyEmailRes as AuthResult.Error).errorCode)

        // Short password
        val shortPassRes = manager.createAccountWithEmail("test@example.com", "short")
        assertTrue(shortPassRes is AuthResult.Error)
        assertEquals("weak-password", (shortPassRes as AuthResult.Error).errorCode)
    }

    @Test
    fun testValidationInSignIn() = runTest {
        val manager = UserAuthManager.getInstance()

        // Empty email
        val emptyEmailRes = manager.signInWithEmail("  ", "password123")
        assertTrue(emptyEmailRes is AuthResult.Error)
        assertEquals("invalid-email", (emptyEmailRes as AuthResult.Error).errorCode)

        // Empty password
        val emptyPassRes = manager.signInWithEmail("test@example.com", "")
        assertTrue(emptyPassRes is AuthResult.Error)
        assertEquals("invalid-credential", (emptyPassRes as AuthResult.Error).errorCode)
    }

    @Test
    fun testValidationInPasswordReset() = runTest {
        val manager = UserAuthManager.getInstance()

        val emptyEmailRes = manager.sendPasswordReset(" ")
        assertTrue(emptyEmailRes is AuthResult.Error)
        assertEquals("invalid-email", (emptyEmailRes as AuthResult.Error).errorCode)
    }

    @Test
    fun testExceptionParsing() {
        // Weak password exception
        val weakPassEx = FirebaseAuthWeakPasswordException("auth/weak-password", "Password is too weak", "123")
        val (code1, msg1) = UserAuthManager.parseAuthException(weakPassEx)
        assertEquals("weak-password", code1)
        assertEquals("Your password must be at least 8 characters.", msg1)

        // Collision exception (existing email)
        val collisionEx = FirebaseAuthUserCollisionException("auth/email-already-in-use", "Email exists")
        val (code2, msg2) = UserAuthManager.parseAuthException(collisionEx)
        assertEquals("email-already-in-use", code2)
        assertEquals("An account with this email already exists. Try signing in instead.", msg2)

        // Invalid credentials
        val invalidCredEx = FirebaseAuthInvalidCredentialsException("auth/invalid-credential", "Invalid password")
        val (code3, msg3) = UserAuthManager.parseAuthException(invalidCredEx)
        assertEquals("invalid-credential", code3)
        assertEquals("Incorrect email or password. Please try again.", msg3)

        // Network error
        val netEx = FirebaseNetworkException("Network error")
        val (code4, msg4) = UserAuthManager.parseAuthException(netEx)
        assertEquals("network-request-failed", code4)
        assertEquals("No internet connection. Check your network and try again.", msg4)

        // Developer error 10
        val devErr = RuntimeException("DEVELOPER_ERROR 10")
        val (code5, msg5) = UserAuthManager.parseAuthException(devErr)
        assertEquals("operation-not-allowed", code5)
        assertEquals("Sign in is temporarily unavailable. Please try again later.", msg5)

        // Status 12500
        val status12500 = RuntimeException("Google Sign-In failed: 12500")
        val (code6, msg6) = UserAuthManager.parseAuthException(status12500)
        assertEquals("operation-not-allowed", code6)
        assertEquals("Sign in is temporarily unavailable. Please try again later.", msg6)
    }

    @Test
    fun testAuthResultDisplayMessage() {
        val errorWithCode = AuthResult.Error(message = "Incorrect email or password. Please try again.", errorCode = "invalid-credential")
        assertEquals("Incorrect email or password. Please try again.", errorWithCode.displayMessage)
        assertFalse(errorWithCode.displayMessage.contains("["))
        assertFalse(errorWithCode.displayMessage.contains("invalid-credential"))

        val errorWithoutCode = AuthResult.Error(message = "Something went wrong. Please try again.", errorCode = null)
        assertEquals("Something went wrong. Please try again.", errorWithoutCode.displayMessage)
    }
}
