package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.LockReset
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.auth.UserAuthManager
import com.example.error.ErrorManager
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.viewmodel.TimetableViewModel
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForgotPasswordScreen(
    viewModel: TimetableViewModel,
    initialEmail: String,
    onBack: () -> Unit,
    onResetComplete: (email: String, message: String) -> Unit
) {
    val colors = AppTheme.colors

    var emailInput by remember { mutableStateOf(initialEmail.trim()) }
    var emailError by remember { mutableStateOf<String?>(null) }
    var serverError by remember { mutableStateOf<String?>(null) }
    var isSending by remember { mutableStateOf(false) }

    var sentEmail by remember { mutableStateOf<String?>(null) }
    var sentMessage by remember { mutableStateOf<String?>(null) }
    var resendCooldownSeconds by remember { mutableStateOf(0) }
    var resendSuccessNote by remember { mutableStateOf<String?>(null) }

    BackHandler(enabled = !isSending) {
        if (sentEmail != null) {
            onResetComplete(sentEmail!!, sentMessage ?: "Password reset instructions sent. Please check your inbox.")
        } else {
            onBack()
        }
    }

    LaunchedEffect(resendCooldownSeconds) {
        if (resendCooldownSeconds > 0) {
            delay(1000L)
            resendCooldownSeconds -= 1
        }
    }

    fun submitResetRequest(isResend: Boolean = false) {
        if (isSending) return
        val trimmed = emailInput.trim()
        if (trimmed.isBlank()) {
            emailError = "Please enter your email"
            return
        }
        if (!UserAuthManager.isValidEmailFormat(trimmed)) {
            emailError = ErrorManager.mapError("invalid-email", "password_reset").message
            return
        }

        emailError = null
        serverError = null
        resendSuccessNote = null
        isSending = true

        viewModel.sendPasswordReset(trimmed) { success, message ->
            isSending = false
            if (success) {
                sentEmail = trimmed
                sentMessage = message
                resendCooldownSeconds = 30
                if (isResend) {
                    resendSuccessNote = "A new reset link has been sent."
                }
            } else {
                serverError = message
            }
        }
    }

    Scaffold(
        containerColor = colors.bg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Reset password",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.text
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (isSending) return@IconButton
                            if (sentEmail != null) {
                                onResetComplete(
                                    sentEmail!!,
                                    sentMessage ?: "Password reset instructions sent. Please check your inbox."
                                )
                            } else {
                                onBack()
                            }
                        },
                        enabled = !isSending,
                        modifier = Modifier.testTag("forgot_password_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back to sign in",
                            tint = colors.text,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.bg)
            )
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .consumeWindowInsets(paddingValues)
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter
        ) {
            AnimatedContent(
                targetState = sentEmail != null,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "forgot_password_step",
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .padding(horizontal = 16.dp, vertical = 20.dp)
            ) { isSent ->
                if (!isSent) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(colors.surface2),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.LockReset,
                                contentDescription = null,
                                tint = colors.iconTileIcon,
                                modifier = Modifier.size(30.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Text(
                            text = "Forgot your password?",
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.text,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = "Enter the email address associated with your Ordin account and we will send you a link to set a new password.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )

                        Spacer(modifier = Modifier.height(24.dp))

                        Surface(
                            shape = RoundedCornerShape(AppRadius.card),
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.line),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                if (serverError != null) {
                                    Surface(
                                        shape = RoundedCornerShape(AppRadius.input),
                                        color = colors.dangerSoft,
                                        border = BorderStroke(1.dp, colors.danger.copy(alpha = 0.3f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .semantics { liveRegion = LiveRegionMode.Polite }
                                            .testTag("forgot_password_error_banner")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.ErrorOutline,
                                                contentDescription = "Error",
                                                tint = colors.danger,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Text(
                                                text = serverError!!,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = colors.danger,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = emailInput,
                                    onValueChange = {
                                        emailInput = it
                                        emailError = null
                                        serverError = null
                                    },
                                    label = { Text("Email address") },
                                    placeholder = { Text("name@example.com", color = colors.muted) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Outlined.Email,
                                            contentDescription = null,
                                            tint = colors.muted,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    },
                                    singleLine = true,
                                    enabled = !isSending,
                                    isError = emailError != null,
                                    supportingText = emailError?.let { err ->
                                        {
                                            Text(
                                                text = err,
                                                color = colors.danger,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                    },
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Email,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onDone = { submitResetRequest(isResend = false) }
                                    ),
                                    shape = RoundedCornerShape(AppRadius.input),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = colors.primary,
                                        unfocusedBorderColor = colors.outlineBorder,
                                        focusedLabelColor = colors.primary,
                                        unfocusedLabelColor = colors.muted,
                                        cursorColor = colors.primary,
                                        errorBorderColor = colors.danger,
                                        errorLabelColor = colors.danger,
                                        errorCursorColor = colors.danger,
                                        focusedTextColor = colors.text,
                                        unfocusedTextColor = colors.text
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("reset_password_email_input")
                                )

                                Button(
                                    onClick = { submitResetRequest(isResend = false) },
                                    enabled = !isSending,
                                    shape = RoundedCornerShape(AppRadius.input),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.primary,
                                        contentColor = colors.onPrimary,
                                        disabledContainerColor = colors.surface2,
                                        disabledContentColor = colors.disabled
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .testTag("reset_password_submit_button")
                                ) {
                                    if (isSending) {
                                        CircularProgressIndicator(
                                            color = colors.onPrimary,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    } else {
                                        Text(
                                            text = "Send reset link",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "Remember your password?",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.muted
                            )
                            TextButton(
                                onClick = onBack,
                                enabled = !isSending,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("forgot_password_return_sign_in")
                            ) {
                                Text(
                                    text = "Sign in",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.linkText
                                )
                            }
                        }
                    }
                } else {
                    val targetEmail = sentEmail.orEmpty()
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(colors.accentSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MarkEmailRead,
                                contentDescription = null,
                                tint = colors.iconTileIcon,
                                modifier = Modifier.size(32.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Text(
                            text = "Check your inbox",
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.text,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("reset_password_sent_title")
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Text(
                            text = "We sent a password reset link to",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Surface(
                            shape = RoundedCornerShape(AppRadius.chip),
                            color = colors.surface2,
                            border = BorderStroke(1.dp, colors.line)
                        ) {
                            Text(
                                text = targetEmail,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        if (serverError != null) {
                            Surface(
                                shape = RoundedCornerShape(AppRadius.input),
                                color = colors.dangerSoft,
                                border = BorderStroke(1.dp, colors.danger.copy(alpha = 0.3f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 12.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ErrorOutline,
                                        contentDescription = "Error",
                                        tint = colors.danger,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = serverError!!,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.danger,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        if (resendSuccessNote != null) {
                            Surface(
                                shape = RoundedCornerShape(AppRadius.input),
                                color = colors.successSoft,
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 12.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.CheckCircle,
                                        contentDescription = null,
                                        tint = colors.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = resendSuccessNote!!,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.text,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(AppRadius.card),
                            color = colors.surface,
                            border = BorderStroke(1.dp, colors.line),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Next steps",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.text
                                )
                                Text(
                                    text = "1. Open the email from Ordin and tap the reset link.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.muted
                                )
                                Text(
                                    text = "2. Choose a new password with at least 8 characters.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.muted
                                )
                                Text(
                                    text = "3. Return here and sign in with your new password. If you do not see the email, check your spam or junk folder.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.muted
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        Button(
                            onClick = {
                                onResetComplete(
                                    targetEmail,
                                    sentMessage ?: "Password reset instructions sent. Please check your inbox."
                                )
                            },
                            shape = RoundedCornerShape(AppRadius.input),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primary,
                                contentColor = colors.onPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("reset_password_done_button")
                        ) {
                            Text(
                                text = "Back to sign in",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedButton(
                            onClick = { submitResetRequest(isResend = true) },
                            enabled = !isSending && resendCooldownSeconds == 0,
                            shape = RoundedCornerShape(AppRadius.input),
                            border = BorderStroke(1.dp, colors.outlineBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = Color.Transparent,
                                contentColor = colors.text,
                                disabledContentColor = colors.disabled
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("reset_password_resend_button")
                        ) {
                            if (isSending) {
                                CircularProgressIndicator(
                                    color = colors.indicator,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                            } else {
                                Text(
                                    text = if (resendCooldownSeconds > 0) {
                                        "Resend link in ${resendCooldownSeconds}s"
                                    } else {
                                        "Resend link"
                                    },
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        TextButton(
                            onClick = {
                                sentEmail = null
                                resendSuccessNote = null
                                serverError = null
                            },
                            enabled = !isSending,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("reset_password_change_email_button")
                        ) {
                            Text(
                                text = "Use a different email",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.linkText
                            )
                        }
                    }
                }
            }
        }
    }
}
