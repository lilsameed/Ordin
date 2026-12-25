package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.auth.UserAuthManager
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.viewmodel.TimetableViewModel

/**
 * Dedicated full-screen page for changing the user's email address.
 * Never reveals the user's current email address.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangeEmailScreen(
    viewModel: TimetableViewModel,
    hasPasswordProvider: Boolean,
    onBack: () -> Unit,
    onEmailUpdated: (String) -> Unit
) {
    BackHandler { onBack() }

    val colors = AppTheme.colors
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val currentUser by viewModel.currentUser.collectAsState()
    val currentEmail = currentUser?.email.orEmpty()

    var newEmailInput by remember { mutableStateOf("") }
    var currentPasswordInput by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var isCheckingStatus by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var newEmailError by remember { mutableStateOf<String?>(null) }
    var currentPasswordError by remember { mutableStateOf<String?>(null) }
    var newEmailShakeTrigger by remember { mutableIntStateOf(0) }
    var currentPasswordShakeTrigger by remember { mutableIntStateOf(0) }
    var bannerShakeTrigger by remember { mutableIntStateOf(0) }
    var successMessage by remember { mutableStateOf<String?>(null) }
    var pendingNewEmail by remember { mutableStateOf<String?>(null) }

    fun submitEmailChange() {
        val cleanEmail = newEmailInput.trim()
        newEmailError = null
        currentPasswordError = null
        formError = null
        if (cleanEmail.isBlank() || !UserAuthManager.isValidEmailFormat(cleanEmail)) {
            newEmailError = "Please enter a valid new email address."
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            newEmailShakeTrigger++
            return
        }
        if (cleanEmail.equals(currentEmail.trim(), ignoreCase = true)) {
            newEmailError = "Please enter a different email address."
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            newEmailShakeTrigger++
            return
        }
        if (hasPasswordProvider && currentPasswordInput.isBlank()) {
            currentPasswordError = "Please enter your current password to confirm."
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            currentPasswordShakeTrigger++
            return
        }

        isSubmitting = true
        formError = null
        successMessage = null
        focusManager.clearFocus()

        viewModel.updateAccountEmail(
            newEmail = cleanEmail,
            currentPassword = currentPasswordInput.takeIf { hasPasswordProvider }
        ) { success, msg ->
            isSubmitting = false
            if (success) {
                if (msg.contains("Verification link", ignoreCase = true)) {
                    pendingNewEmail = cleanEmail
                    successMessage = "A verification link has been sent to $cleanEmail. Open it to finish switching your email."
                    currentPasswordInput = ""
                } else {
                    onEmailUpdated(msg)
                }
            } else {
                formError = msg
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                bannerShakeTrigger++
                val lower = msg.lowercase()
                when {
                    lower.contains("password") -> {
                        currentPasswordError = msg
                        currentPasswordShakeTrigger++
                    }
                    lower.contains("email") -> {
                        newEmailError = msg
                        newEmailShakeTrigger++
                    }
                }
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
                        text = "Change email",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.text
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("change_email_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                            tint = colors.text,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.bg)
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .consumeWindowInsets(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(colors.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MailOutline,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Update your email address",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.text
                    )
                    Text(
                        text = "We will send a verification link to your new email before the change takes effect.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted
                    )
                }
            }

            if (successMessage != null) {
                Surface(
                    shape = RoundedCornerShape(AppRadius.card),
                    color = colors.successSoft,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("change_email_pending_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.MarkEmailRead,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = successMessage!!,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.text,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (pendingNewEmail != null) {
                            OutlinedButton(
                                onClick = {
                                    isCheckingStatus = true
                                    viewModel.refreshCurrentAccountProfile { changed ->
                                        isCheckingStatus = false
                                        if (changed) {
                                            onEmailUpdated("Email address updated successfully.")
                                        } else {
                                            formError = "Verification is still pending. Please open the link sent to $pendingNewEmail first."
                                        }
                                    }
                                },
                                enabled = !isCheckingStatus,
                                shape = RoundedCornerShape(AppRadius.input),
                                border = BorderStroke(1.dp, colors.outlineBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("change_email_check_status_button")
                            ) {
                                if (isCheckingStatus) {
                                    CircularProgressIndicator(
                                        color = colors.primary,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Checking...", color = colors.text)
                                } else {
                                    Text("I've verified my new email", color = colors.text)
                                }
                            }
                        }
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
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = newEmailInput,
                        onValueChange = {
                            newEmailInput = it
                            newEmailError = null
                            formError = null
                        },
                        label = { Text("New email address") },
                        singleLine = true,
                        isError = newEmailError != null,
                        supportingText = newEmailError?.let { err ->
                            { Text(err, color = colors.danger, style = MaterialTheme.typography.bodySmall) }
                        },
                        enabled = !isSubmitting,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = if (hasPasswordProvider) ImeAction.Next else ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { if (!hasPasswordProvider) submitEmailChange() }
                        ),
                        shape = RoundedCornerShape(AppRadius.input),
                        colors = securityTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .exaggeratedErrorShake(newEmailShakeTrigger)
                            .testTag("change_email_new_input")
                    )

                    if (hasPasswordProvider) {
                        OutlinedTextField(
                            value = currentPasswordInput,
                            onValueChange = {
                                currentPasswordInput = it
                                currentPasswordError = null
                                formError = null
                            },
                            label = { Text("Current password") },
                            singleLine = true,
                            isError = currentPasswordError != null,
                            supportingText = currentPasswordError?.let { err ->
                                { Text(err, color = colors.danger, style = MaterialTheme.typography.bodySmall) }
                            },
                            enabled = !isSubmitting,
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = if (passwordVisible) "Hide password" else "Show password",
                                        tint = colors.muted
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(onDone = { submitEmailChange() }),
                            shape = RoundedCornerShape(AppRadius.input),
                            colors = securityTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .exaggeratedErrorShake(currentPasswordShakeTrigger)
                                .testTag("change_email_password_input")
                        )
                    }

                    if (formError != null) {
                        Box(modifier = Modifier.exaggeratedErrorShake(bannerShakeTrigger)) {
                            SecurityErrorBanner(message = formError!!)
                        }
                    }

                    Button(
                        onClick = ::submitEmailChange,
                        enabled = !isSubmitting,
                        shape = RoundedCornerShape(AppRadius.input),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("change_email_submit_button")
                    ) {
                        if (isSubmitting) {
                            CircularProgressIndicator(
                                color = colors.onPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Sending link...")
                        } else {
                            Text(
                                text = "Send verification link",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Dedicated full-screen page for updating or setting the account password.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangePasswordScreen(
    viewModel: TimetableViewModel,
    hasPasswordProvider: Boolean,
    onBack: () -> Unit,
    onPasswordUpdated: (String) -> Unit
) {
    BackHandler { onBack() }

    val colors = AppTheme.colors
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val currentUser by viewModel.currentUser.collectAsState()
    val accountEmail = currentUser?.email.orEmpty()

    var currentPasswordInput by remember { mutableStateOf("") }
    var newPasswordInput by remember { mutableStateOf("") }
    var confirmPasswordInput by remember { mutableStateOf("") }
    var currentVisible by remember { mutableStateOf(false) }
    var newVisible by remember { mutableStateOf(false) }
    var confirmVisible by remember { mutableStateOf(false) }

    var isSubmitting by remember { mutableStateOf(false) }
    var isSendingReset by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var currentPasswordError by remember { mutableStateOf<String?>(null) }
    var newPasswordError by remember { mutableStateOf<String?>(null) }
    var confirmPasswordError by remember { mutableStateOf<String?>(null) }
    var currentPasswordShakeTrigger by remember { mutableIntStateOf(0) }
    var newPasswordShakeTrigger by remember { mutableIntStateOf(0) }
    var confirmPasswordShakeTrigger by remember { mutableIntStateOf(0) }
    var bannerShakeTrigger by remember { mutableIntStateOf(0) }
    var resetSentMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(resetSentMessage) {
        if (resetSentMessage != null) {
            kotlinx.coroutines.delay(1800L)
            resetSentMessage = null
        }
    }

    fun submitPasswordChange() {
        currentPasswordError = null
        newPasswordError = null
        confirmPasswordError = null
        formError = null
        if (hasPasswordProvider && currentPasswordInput.isBlank()) {
            currentPasswordError = "Please enter your current password."
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            currentPasswordShakeTrigger++
            return
        }
        if (newPasswordInput.length < 8) {
            newPasswordError = "New password must be at least 8 characters."
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            newPasswordShakeTrigger++
            return
        }
        if (hasPasswordProvider && newPasswordInput == currentPasswordInput) {
            newPasswordError = "New password must be different from your current password."
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            newPasswordShakeTrigger++
            return
        }
        if (newPasswordInput != confirmPasswordInput) {
            confirmPasswordError = "New passwords do not match."
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            confirmPasswordShakeTrigger++
            return
        }

        isSubmitting = true
        formError = null
        resetSentMessage = null
        focusManager.clearFocus()

        viewModel.updateAccountPassword(
            currentPassword = currentPasswordInput.takeIf { hasPasswordProvider },
            newPassword = newPasswordInput
        ) { success, msg ->
            isSubmitting = false
            if (success) {
                onPasswordUpdated(msg)
            } else {
                formError = msg
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                bannerShakeTrigger++
                val lower = msg.lowercase()
                when {
                    lower.contains("current") || lower.contains("wrong") || lower.contains("incorrect") -> {
                        currentPasswordError = msg
                        currentPasswordShakeTrigger++
                    }
                    lower.contains("weak") || lower.contains("character") || lower.contains("different") -> {
                        newPasswordError = msg
                        newPasswordShakeTrigger++
                    }
                }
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
                        text = if (hasPasswordProvider) "Change password" else "Set password",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.text
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("change_password_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                            tint = colors.text,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.bg)
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .consumeWindowInsets(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(colors.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LockReset,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (hasPasswordProvider) "Update your password" else "Create an account password",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.text
                    )
                    Text(
                        text = "Choose a strong password with at least 8 characters.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted
                    )
                }
            }

            if (resetSentMessage != null) {
                Surface(
                    shape = RoundedCornerShape(AppRadius.input),
                    color = colors.successSoft,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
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
                            text = resetSentMessage!!,
                            style = MaterialTheme.typography.bodySmall,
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
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (hasPasswordProvider) {
                        OutlinedTextField(
                            value = currentPasswordInput,
                            onValueChange = {
                                currentPasswordInput = it
                                currentPasswordError = null
                                formError = null
                            },
                            label = { Text("Current password") },
                            singleLine = true,
                            isError = currentPasswordError != null,
                            supportingText = currentPasswordError?.let { err ->
                                { Text(err, color = colors.danger, style = MaterialTheme.typography.bodySmall) }
                            },
                            enabled = !isSubmitting && !isSendingReset,
                            visualTransformation = if (currentVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { currentVisible = !currentVisible }) {
                                    Icon(
                                        imageVector = if (currentVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = if (currentVisible) "Hide current password" else "Show current password",
                                        tint = colors.muted
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Next
                            ),
                            shape = RoundedCornerShape(AppRadius.input),
                            colors = securityTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .exaggeratedErrorShake(currentPasswordShakeTrigger)
                                .testTag("change_password_current_input")
                        )
                    }

                    OutlinedTextField(
                        value = newPasswordInput,
                        onValueChange = {
                            newPasswordInput = it
                            newPasswordError = null
                            formError = null
                        },
                        label = { Text("New password") },
                        singleLine = true,
                        isError = newPasswordError != null,
                        supportingText = newPasswordError?.let { err ->
                            { Text(err, color = colors.danger, style = MaterialTheme.typography.bodySmall) }
                        },
                        enabled = !isSubmitting && !isSendingReset,
                        visualTransformation = if (newVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { newVisible = !newVisible }) {
                                Icon(
                                    imageVector = if (newVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = if (newVisible) "Hide new password" else "Show new password",
                                    tint = colors.muted
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Next
                        ),
                        shape = RoundedCornerShape(AppRadius.input),
                        colors = securityTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .exaggeratedErrorShake(newPasswordShakeTrigger)
                            .testTag("change_password_new_input")
                    )

                    OutlinedTextField(
                        value = confirmPasswordInput,
                        onValueChange = {
                            confirmPasswordInput = it
                            confirmPasswordError = null
                            formError = null
                        },
                        label = { Text("Confirm new password") },
                        singleLine = true,
                        isError = confirmPasswordError != null,
                        supportingText = confirmPasswordError?.let { err ->
                            { Text(err, color = colors.danger, style = MaterialTheme.typography.bodySmall) }
                        },
                        enabled = !isSubmitting && !isSendingReset,
                        visualTransformation = if (confirmVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { confirmVisible = !confirmVisible }) {
                                Icon(
                                    imageVector = if (confirmVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                    contentDescription = if (confirmVisible) "Hide confirm password" else "Show confirm password",
                                    tint = colors.muted
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { submitPasswordChange() }),
                        shape = RoundedCornerShape(AppRadius.input),
                        colors = securityTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .exaggeratedErrorShake(confirmPasswordShakeTrigger)
                            .testTag("change_password_confirm_input")
                    )

                    if (formError != null) {
                        Box(modifier = Modifier.exaggeratedErrorShake(bannerShakeTrigger)) {
                            SecurityErrorBanner(message = formError!!)
                        }
                    }

                    Button(
                        onClick = ::submitPasswordChange,
                        enabled = !isSubmitting && !isSendingReset,
                        shape = RoundedCornerShape(AppRadius.input),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("change_password_submit_button")
                    ) {
                        if (isSubmitting) {
                            CircularProgressIndicator(
                                color = colors.onPrimary,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Updating...")
                        } else {
                            Text(
                                text = "Update password",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    if (accountEmail.isNotBlank()) {
                        TextButton(
                            onClick = {
                                isSendingReset = true
                                formError = null
                                resetSentMessage = null
                                viewModel.sendPasswordReset(accountEmail) { success, msg ->
                                    isSendingReset = false
                                    if (success) {
                                        resetSentMessage = "A password reset link has been sent to your account email."
                                    } else {
                                        formError = msg
                                    }
                                }
                            },
                            enabled = !isSubmitting && !isSendingReset,
                            modifier = Modifier
                                .align(Alignment.End)
                                .heightIn(min = 48.dp)
                                .testTag("change_password_reset_link_button")
                        ) {
                            Text(
                                text = if (isSendingReset) "Sending..." else "Forgot Password?",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                color = colors.linkText
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SecurityErrorBanner(message: String) {
    val colors = AppTheme.colors
    Surface(
        shape = RoundedCornerShape(AppRadius.input),
        color = colors.dangerSoft,
        border = BorderStroke(1.dp, colors.danger.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = colors.danger,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = colors.danger,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun securityTextFieldColors(): TextFieldColors {
    val colors = AppTheme.colors
    return OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.primary,
        unfocusedBorderColor = colors.outlineBorder,
        focusedTextColor = colors.text,
        unfocusedTextColor = colors.text,
        focusedLabelColor = colors.primary,
        unfocusedLabelColor = colors.muted,
        cursorColor = colors.primary,
        errorBorderColor = colors.danger,
        errorLabelColor = colors.danger,
        errorCursorColor = colors.danger,
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent
    )
}
