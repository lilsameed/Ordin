package com.example.auth

import android.content.Context
import androidx.credentials.CredentialManager
import kotlinx.coroutines.CoroutineScope

/**
 * Legacy delegate object pointing to UserAuthManager.
 */
object AuthManager {
    fun onGoogleSignInClicked(
        context: Context,
        credentialManager: CredentialManager,
        onAuthSuccess: () -> Unit,
        onAuthError: (String) -> Unit,
        scope: CoroutineScope
    ) {
        UserAuthManager.getInstance().onGoogleSignInClicked(
            context = context,
            onSuccess = { onAuthSuccess() },
            onError = { _, msg ->
                onAuthError(msg)
            },
            scope = scope
        )
    }
}
