package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.example.error.AppError
import com.example.error.ErrorManager
import com.example.model.AuthUser
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Result representation for authentication operations.
 */
sealed class AuthResult {
    data class Success(
        val user: AuthUser,
        val message: String = "",
        val isNewUser: Boolean = false
    ) : AuthResult()

    data class Error(
        val message: String,
        val errorCode: String? = null,
        val rawException: Throwable? = null,
        val appError: AppError? = null
    ) : AuthResult() {
        val displayMessage: String
            get() = appError?.message ?: message
    }
}

/**
 * Centralized manager for Firebase Authentication and Google Sign-In
 * via Jetpack Credential Manager.
 */
class UserAuthManager(
    customAuth: FirebaseAuth? = null
) {
    private val auth: FirebaseAuth? by lazy {
        customAuth ?: try {
            FirebaseAuth.getInstance()
        } catch (_: Exception) {
            null
        }
    }

    private val _currentUser = MutableStateFlow<AuthUser?>(auth?.currentUser?.toAuthUser())
    val currentUser: StateFlow<AuthUser?> = _currentUser.asStateFlow()

    private val authListener = FirebaseAuth.AuthStateListener { fbAuth ->
        _currentUser.value = fbAuth.currentUser?.toAuthUser()
    }

    init {
        try {
            auth?.addAuthStateListener(authListener)
        } catch (_: Exception) {}
    }

    /**
     * Check if Firebase is available/initialized in this environment.
     */
    fun isFirebaseAvailable(): Boolean = auth != null

    /**
     * Check if a user is currently signed in.
     */
    fun isUserSignedIn(): Boolean = auth?.currentUser != null

    /**
     * Get the current Firebase User.
     */
    fun getFirebaseUser(): FirebaseUser? = auth?.currentUser

    /**
     * Get current user as AuthUser model.
     */
    fun getCurrentAuthUser(): AuthUser? = auth?.currentUser?.toAuthUser()

    /**
     * Create a new account with email, password, and optional display name.
     * Saves displayName to Firebase profile and dispatches a verification email.
     */
    suspend fun createAccountWithEmail(
        email: String,
        password: String,
        displayName: String? = null
    ): AuthResult = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim()
        val cleanName = displayName?.trim()?.takeIf { it.isNotBlank() }
        if (cleanEmail.isBlank() || !isValidEmailFormat(cleanEmail)) {
            val appErr = ErrorManager.mapError("invalid-email", "create_account")
            return@withContext AuthResult.Error(
                message = appErr.message,
                errorCode = appErr.originalCode,
                appError = appErr
            )
        }
        if (password.length < 8) {
            val appErr = ErrorManager.mapError("weak-password", "create_account")
            return@withContext AuthResult.Error(
                message = appErr.message,
                errorCode = appErr.originalCode,
                appError = appErr
            )
        }

        val fbAuth = auth ?: run {
            val appErr = ErrorManager.mapError("operation-not-allowed", "create_account")
            return@withContext AuthResult.Error(
                message = appErr.message,
                errorCode = appErr.originalCode,
                appError = appErr
            )
        }

        try {
            val result = fbAuth.createUserWithEmailAndPassword(cleanEmail, password).await()
            val firebaseUser = result.user
            if (firebaseUser != null) {
                if (cleanName != null) {
                    try {
                        val profileUpdates = UserProfileChangeRequest.Builder()
                            .setDisplayName(cleanName)
                            .build()
                        firebaseUser.updateProfile(profileUpdates).await()
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to update display name", e)
                    }
                }
                try {
                    firebaseUser.sendEmailVerification().await()
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to send email verification", e)
                }
                val authUser = firebaseUser.toAuthUser(
                    fallbackEmail = cleanEmail,
                    fallbackDisplayName = cleanName
                )
                _currentUser.value = authUser
                AuthResult.Success(
                    user = authUser,
                    message = "Successfully registered! Verification email sent.",
                    isNewUser = true
                )
            } else {
                val appErr = ErrorManager.mapError("unknown", "create_account")
                AuthResult.Error(
                    message = appErr.message,
                    errorCode = appErr.originalCode,
                    appError = appErr
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Create account error", e)
            val appErr = ErrorManager.mapError(e, "create_account")
            AuthResult.Error(message = appErr.message, errorCode = appErr.originalCode, rawException = e, appError = appErr)
        }
    }

    /**
     * Sign in with existing email and password.
     */
    suspend fun signInWithEmail(
        email: String,
        password: String
    ): AuthResult = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank()) {
            val appErr = ErrorManager.mapError("invalid-email", "sign_in")
            return@withContext AuthResult.Error(
                message = appErr.message,
                errorCode = appErr.originalCode,
                appError = appErr
            )
        }
        if (password.isBlank()) {
            val appErr = ErrorManager.mapError("invalid-credential", "sign_in")
            return@withContext AuthResult.Error(
                message = appErr.message,
                errorCode = appErr.originalCode,
                appError = appErr
            )
        }

        val fbAuth = auth ?: run {
            val appErr = ErrorManager.mapError("operation-not-allowed", "sign_in")
            return@withContext AuthResult.Error(
                message = appErr.message,
                errorCode = appErr.originalCode,
                appError = appErr
            )
        }

        try {
            val result = fbAuth.signInWithEmailAndPassword(cleanEmail, password).await()
            val firebaseUser = result.user
            if (firebaseUser != null) {
                val authUser = firebaseUser.toAuthUser(fallbackEmail = cleanEmail)
                _currentUser.value = authUser
                AuthResult.Success(
                    user = authUser,
                    message = "Successfully signed in!",
                    isNewUser = result.additionalUserInfo?.isNewUser == true
                )
            } else {
                val appErr = ErrorManager.mapError("unknown", "sign_in")
                AuthResult.Error(
                    message = appErr.message,
                    errorCode = appErr.originalCode,
                    appError = appErr
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Sign in error", e)
            val appErr = ErrorManager.mapError(e, "sign_in")
            AuthResult.Error(message = appErr.message, errorCode = appErr.originalCode, rawException = e, appError = appErr)
        }
    }

    /**
     * Send password reset email.
     */
    suspend fun sendPasswordReset(
        email: String
    ): AuthResult = withContext(Dispatchers.IO) {
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || !isValidEmailFormat(cleanEmail)) {
            val appErr = ErrorManager.mapError("invalid-email", "password_reset")
            return@withContext AuthResult.Error(
                message = appErr.message,
                errorCode = appErr.originalCode,
                appError = appErr
            )
        }

        val fbAuth = auth ?: run {
            val appErr = ErrorManager.mapError("operation-not-allowed", "password_reset")
            return@withContext AuthResult.Error(
                message = appErr.message,
                errorCode = appErr.originalCode,
                appError = appErr
            )
        }

        try {
            fbAuth.sendPasswordResetEmail(cleanEmail).await()
            AuthResult.Success(
                user = AuthUser(uid = "", email = cleanEmail, displayName = null),
                message = "Password reset instructions sent. Please check your inbox."
            )
        } catch (_: FirebaseAuthInvalidUserException) {
            // Never reveal whether an email has an account
            AuthResult.Success(
                user = AuthUser(uid = "", email = cleanEmail, displayName = null),
                message = "Password reset instructions sent. Please check your inbox."
            )
        } catch (e: Exception) {
            Log.e(TAG, "Password reset error", e)
            val appErr = ErrorManager.mapError(e, "password_reset")
            AuthResult.Error(message = appErr.message, errorCode = appErr.originalCode, rawException = e, appError = appErr)
        }
    }

    /**
     * Sign in with Google using Jetpack Credential Manager.
     */
    suspend fun signInWithGoogle(
        context: Context,
        serverClientId: String? = null
    ): AuthResult = withContext(Dispatchers.Main) {
        val activity = findActivity(context)
            ?: run {
                val appErr = ErrorManager.mapError("configuration-not-found", "google_sign_in_context")
                return@withContext AuthResult.Error(
                    message = appErr.message,
                    errorCode = appErr.originalCode,
                    appError = appErr
                )
            }

        val clientId = serverClientId ?: resolveWebClientId(context)
        if (clientId.isBlank()) {
            val appErr = ErrorManager.mapError("configuration-not-found", "google_sign_in")
            return@withContext AuthResult.Error(
                message = appErr.message,
                errorCode = appErr.originalCode,
                appError = appErr
            )
        }

        val credentialManager = CredentialManager.create(context)
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        try {
            val result = credentialManager.getCredential(activity, request)
            val credential = result.credential

            if (credential is CustomCredential && credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val googleCredential = GoogleIdTokenCredential.createFrom(credential.data)
                val googleIdToken = googleCredential.idToken
                val googlePictureUri = googleCredential.profilePictureUri
                val fbAuth = auth ?: run {
                    val appErr = ErrorManager.mapError("operation-not-allowed", "google_sign_in")
                    return@withContext AuthResult.Error(
                        message = appErr.message,
                        errorCode = appErr.originalCode,
                        appError = appErr
                    )
                }
                withContext(Dispatchers.IO) {
                    val authCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
                    val authResult = fbAuth.signInWithCredential(authCredential).await()
                    val fbUser = authResult.user
                        ?: throw IllegalStateException("FirebaseUser is null after Google sign-in")
                    if (fbUser.photoUrl == null && googlePictureUri != null) {
                        runCatching {
                            val photoReq = UserProfileChangeRequest.Builder()
                                .setPhotoUri(googlePictureUri)
                                .build()
                            fbUser.updateProfile(photoReq).await()
                        }
                    }
                    val isNewGoogleUser = authResult.additionalUserInfo?.isNewUser == true
                    val authUser = fbUser.toAuthUser(
                        fallbackEmail = googleCredential.id,
                        fallbackPhotoUrl = googlePictureUri?.toString()
                    )
                    _currentUser.value = authUser
                    AuthResult.Success(
                        user = authUser,
                        message = "Successfully signed in with Google!",
                        isNewUser = isNewGoogleUser
                    )
                }
            } else {
                val appErr = ErrorManager.mapError("credential-error", "google_sign_in")
                AuthResult.Error(
                    message = appErr.message,
                    errorCode = appErr.originalCode,
                    appError = appErr
                )
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Google Sign-In was cancelled by user")
            val appErr = ErrorManager.mapError(e, "google_sign_in")
            AuthResult.Error(
                message = appErr.message,
                errorCode = appErr.originalCode,
                rawException = e,
                appError = appErr
            )
        } catch (e: NoCredentialException) {
            Log.e(TAG, "No Google credentials available on device", e)
            val appErr = ErrorManager.mapError(e, "google_sign_in")
            AuthResult.Error(
                message = appErr.message,
                errorCode = appErr.originalCode,
                rawException = e,
                appError = appErr
            )
        } catch (e: GetCredentialException) {
            Log.e(TAG, "GetCredentialException during Google sign-in", e)
            val appErr = ErrorManager.mapError(e, "google_sign_in")
            AuthResult.Error(
                message = appErr.message,
                errorCode = appErr.originalCode,
                rawException = e,
                appError = appErr
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Google sign-in failed", e)
            val appErr = ErrorManager.mapError(e, "google_sign_in")
            AuthResult.Error(
                message = appErr.message,
                errorCode = appErr.originalCode,
                rawException = e,
                appError = appErr
            )
        }
    }

    /**
     * Check whether the current Firebase user has an email/password sign-in provider linked.
     */
    fun hasPasswordProvider(): Boolean {
        val fbUser = auth?.currentUser ?: return false
        return fbUser.providerData.any { it.providerId == EmailAuthProvider.PROVIDER_ID }
    }

    /**
     * Reload the signed-in Firebase user from the server so verified email updates and
     * newly linked providers reflect immediately.
     */
    suspend fun reloadCurrentUser(): AuthUser? = withContext(Dispatchers.IO) {
        val fbUser = auth?.currentUser ?: return@withContext _currentUser.value
        try {
            fbUser.reload().await()
            val refreshed = fbUser.toAuthUser()
            _currentUser.value = refreshed
            refreshed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Reload current user failed", e)
            _currentUser.value
        }
    }

    /**
     * Update the signed-in user's display name in Firebase Auth.
     */
    suspend fun updateDisplayName(fullName: String): AuthResult = withContext(Dispatchers.IO) {
        val cleanName = fullName.trim()
        if (cleanName.isBlank()) {
            return@withContext AuthResult.Error("Please enter your name.")
        }
        val fbUser = auth?.currentUser
        if (fbUser == null) {
            val current = _currentUser.value
            val updated = current?.copy(displayName = cleanName)
                ?: AuthUser(uid = "", email = null, displayName = cleanName)
            _currentUser.value = updated
            return@withContext AuthResult.Success(updated, "Name updated.")
        }
        try {
            val request = UserProfileChangeRequest.Builder()
                .setDisplayName(cleanName)
                .build()
            fbUser.updateProfile(request).await()
            val updated = fbUser.toAuthUser(fallbackDisplayName = cleanName)
            _currentUser.value = updated
            AuthResult.Success(updated, "Name updated successfully.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Update display name failed", e)
            val appErr = ErrorManager.mapError(e, "update_display_name")
            AuthResult.Error(message = appErr.message, errorCode = appErr.originalCode, rawException = e, appError = appErr)
        }
    }

    /**
     * Update or clear the signed-in user's email address in Firebase Auth.
     * Uses verifyBeforeUpdateEmail so Firebase sends a secure confirmation link to the new address.
     */
    suspend fun updateEmailAddress(
        newEmail: String,
        currentPassword: String?
    ): AuthResult = withContext(Dispatchers.IO) {
        val cleanNewEmail = newEmail.trim()
        if (cleanNewEmail.isBlank() || !isValidEmailFormat(cleanNewEmail)) {
            return@withContext AuthResult.Error("Please enter a valid email address.")
        }
        val fbUser = auth?.currentUser
            ?: return@withContext AuthResult.Error("Please sign in again to change your email.")

        val currentEmail = fbUser.email?.trim().orEmpty()
        if (cleanNewEmail.equals(currentEmail, ignoreCase = true)) {
            return@withContext AuthResult.Error("That is already your current email address.")
        }

        try {
            val hasPwdProvider = fbUser.providerData.any { it.providerId == EmailAuthProvider.PROVIDER_ID }
            if (hasPwdProvider) {
                val pwd = currentPassword.orEmpty()
                if (pwd.isBlank()) {
                    return@withContext AuthResult.Error("Please enter your current password to confirm this change.")
                }
                if (currentEmail.isNotBlank()) {
                    val credential = EmailAuthProvider.getCredential(currentEmail, pwd)
                    fbUser.reauthenticate(credential).await()
                }
            }

            fbUser.verifyBeforeUpdateEmail(cleanNewEmail).await()
            val authUser = fbUser.toAuthUser()
            AuthResult.Success(
                user = authUser,
                message = "Verification link sent to $cleanNewEmail. Open it to finish changing your email."
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseAuthRecentLoginRequiredException) {
            AuthResult.Error(
                message = "For your security, please sign out and sign in again before changing your email.",
                errorCode = "requires-recent-login",
                rawException = e
            )
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            AuthResult.Error(
                message = "Your current password is incorrect. Please check and try again.",
                errorCode = "wrong-password",
                rawException = e
            )
        } catch (e: FirebaseAuthUserCollisionException) {
            AuthResult.Error(
                message = "This email address is already linked to another account.",
                errorCode = "email-already-in-use",
                rawException = e
            )
        } catch (e: Exception) {
            Log.e(TAG, "Update email failed", e)
            val appErr = ErrorManager.mapError(e, "update_email")
            AuthResult.Error(message = appErr.message, errorCode = appErr.originalCode, rawException = e, appError = appErr)
        }
    }

    /**
     * Update the signed-in user's password in Firebase Auth (re-authenticating first when needed).
     */
    suspend fun updateAccountPassword(
        currentPassword: String?,
        newPassword: String
    ): AuthResult = withContext(Dispatchers.IO) {
        if (newPassword.length < 8) {
            return@withContext AuthResult.Error("New password must be at least 8 characters.")
        }
        val fbUser = auth?.currentUser
            ?: return@withContext AuthResult.Error("Please sign in again to change your password.")

        val currentEmail = fbUser.email?.trim().orEmpty()
        val hasPwdProvider = fbUser.providerData.any { it.providerId == EmailAuthProvider.PROVIDER_ID }

        try {
            if (hasPwdProvider) {
                val pwd = currentPassword.orEmpty()
                if (pwd.isBlank()) {
                    return@withContext AuthResult.Error("Please enter your current password.")
                }
                if (pwd == newPassword) {
                    return@withContext AuthResult.Error("New password must be different from your current password.")
                }
                if (currentEmail.isNotBlank()) {
                    val credential = EmailAuthProvider.getCredential(currentEmail, pwd)
                    fbUser.reauthenticate(credential).await()
                }
                fbUser.updatePassword(newPassword).await()
            } else {
                // OAuth account (e.g. Google): link an email/password credential if email exists, else updatePassword
                if (currentEmail.isNotBlank()) {
                    val credential = EmailAuthProvider.getCredential(currentEmail, newPassword)
                    fbUser.linkWithCredential(credential).await()
                    runCatching { fbUser.reload().await() }
                } else {
                    fbUser.updatePassword(newPassword).await()
                }
            }

            val updatedUser = fbUser.toAuthUser()
            _currentUser.value = updatedUser
            AuthResult.Success(
                user = updatedUser,
                message = "Password updated successfully."
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: FirebaseAuthRecentLoginRequiredException) {
            AuthResult.Error(
                message = "For your security, please sign out and sign in again before changing your password.",
                errorCode = "requires-recent-login",
                rawException = e
            )
        } catch (e: FirebaseAuthInvalidCredentialsException) {
            AuthResult.Error(
                message = "Your current password is incorrect. Please check and try again.",
                errorCode = "wrong-password",
                rawException = e
            )
        } catch (e: FirebaseAuthWeakPasswordException) {
            AuthResult.Error(
                message = "Please choose a stronger password with at least 8 characters.",
                errorCode = "weak-password",
                rawException = e
            )
        } catch (e: Exception) {
            Log.e(TAG, "Update password failed", e)
            val appErr = ErrorManager.mapError(e, "update_password")
            val rawCode = (e as? FirebaseAuthException)?.errorCode?.lowercase().orEmpty()
            val friendly = if (rawCode.contains("provider_already_linked")) {
                "Password login is already enabled. Please sign out and sign back in to update it."
            } else {
                appErr.message
            }
            AuthResult.Error(message = friendly, errorCode = appErr.originalCode, rawException = e, appError = appErr)
        }
    }

    /**
     * Sign out current user.
     */
    fun signOut() {
        try {
            auth?.signOut()
        } catch (e: Exception) {
            Log.e(TAG, "Error signing out", e)
        }
        _currentUser.value = null
    }

    /**
     * Permanently delete the currently signed-in Firebase user account.
     * Errors (such as requires-recent-login) are mapped via the central ErrorManager.
     */
    suspend fun deleteCurrentAccount(): AuthResult = withContext(Dispatchers.IO) {
        val fbUser = auth?.currentUser
        if (fbUser == null) {
            _currentUser.value = null
            return@withContext AuthResult.Success(
                user = AuthUser(uid = "", email = null, displayName = null),
                message = "Account deleted."
            )
        }
        try {
            fbUser.delete().await()
            _currentUser.value = null
            AuthResult.Success(
                user = AuthUser(uid = "", email = null, displayName = null),
                message = "Account deleted."
            )
        } catch (e: Exception) {
            Log.e(TAG, "Delete account error", e)
            val appErr = ErrorManager.mapError(e, "delete_account")
            AuthResult.Error(
                message = appErr.message,
                errorCode = appErr.originalCode,
                rawException = e,
                appError = appErr
            )
        }
    }

    /**
     * Convenient callback wrapper for UI buttons.
     */
    fun onGoogleSignInClicked(
        context: Context,
        onSuccess: (AuthUser) -> Unit,
        onError: (errorCode: String?, message: String) -> Unit,
        scope: CoroutineScope
    ) {
        scope.launch {
            when (val result = signInWithGoogle(context)) {
                is AuthResult.Success -> onSuccess(result.user)
                is AuthResult.Error -> onError(result.errorCode, result.message)
            }
        }
    }

    private fun resolveWebClientId(context: Context): String {
        return try {
            context.getString(R.string.default_web_client_id)
        } catch (_: Exception) {
            DEFAULT_FALLBACK_CLIENT_ID
        }
    }

    companion object {
        private const val TAG = "UserAuthManager"
        const val DEFAULT_FALLBACK_CLIENT_ID = "285656176496-oecd98kdrf4ls066hcgmp9sdtdkj4tqm.apps.googleusercontent.com"
        private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

        fun isValidEmailFormat(email: String): Boolean {
            return EMAIL_REGEX.matches(email.trim())
        }

        fun findActivity(context: Context): Activity? {
            var current: Context? = context
            while (current is ContextWrapper) {
                if (current is Activity) return current
                current = current.baseContext
            }
            return current as? Activity
        }

        @Volatile
        private var INSTANCE: UserAuthManager? = null

        fun getInstance(): UserAuthManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: UserAuthManager().also { INSTANCE = it }
            }
        }

        /**
         * Extension to convert FirebaseUser to AuthUser model.
         */
        fun FirebaseUser.toAuthUser(
            fallbackEmail: String? = null,
            fallbackDisplayName: String? = null,
            fallbackPhotoUrl: String? = null
        ): AuthUser {
            val mail = this.email ?: fallbackEmail
            val defaultName = mail?.substringBefore("@")?.replace(".", " ")
                ?.split(" ")?.joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
            val isGoogle = this.providerData.any { it.providerId == "google.com" }
            val resolvedName = this.displayName?.trim()?.takeIf { it.isNotBlank() }
                ?: fallbackDisplayName?.trim()?.takeIf { it.isNotBlank() }
                ?: defaultName
            val resolvedPhoto = this.photoUrl?.toString()?.takeIf { it.isNotBlank() }
                ?: this.providerData.firstOrNull { it.providerId == "google.com" && it.photoUrl != null }
                    ?.photoUrl?.toString()?.takeIf { it.isNotBlank() }
                ?: this.providerData.firstNotNullOfOrNull { info ->
                    info.photoUrl?.toString()?.takeIf { it.isNotBlank() }
                }
                ?: fallbackPhotoUrl?.takeIf { it.isNotBlank() }
            return AuthUser(
                uid = this.uid,
                email = mail,
                displayName = resolvedName,
                photoUrl = resolvedPhoto,
                isGoogleAccount = isGoogle
            )
        }

        /**
         * Diagnostic parser that maps exceptions to standard error codes and readable messages.
         */
        fun parseAuthException(e: Throwable): Pair<String, String> {
            val appError = ErrorManager.mapError(e, "auth")
            return Pair(appError.originalCode ?: "unknown", appError.message)
        }

        private fun parseCredentialManagerException(e: GetCredentialException): Pair<String, String> {
            val appError = ErrorManager.mapError(e, "credential_manager")
            return Pair(appError.originalCode ?: "unknown", appError.message)
        }
    }
}
