package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.auth.AuthResult
import com.example.error.ErrorManager
import com.example.ui.components.GoogleLogoIcon
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.viewmodel.TimetableViewModel
import kotlinx.coroutines.launch

@Composable
fun SignInScreen(
    viewModel: TimetableViewModel,
    onContinueSuccess: () -> Unit
) {
    val colors = AppTheme.colors
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var isSignUpMode by remember { mutableStateOf(false) }
    var fullName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var confirmPasswordVisible by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }

    var nameError by remember { mutableStateOf<String?>(null) }
    var emailError by remember { mutableStateOf<String?>(null) }
    var passwordError by remember { mutableStateOf<String?>(null) }
    var confirmPasswordError by remember { mutableStateOf<String?>(null) }
    var nameShakeTrigger by remember { mutableIntStateOf(0) }
    var emailShakeTrigger by remember { mutableIntStateOf(0) }
    var passwordShakeTrigger by remember { mutableIntStateOf(0) }
    var confirmPasswordShakeTrigger by remember { mutableIntStateOf(0) }
    var bannerShakeTrigger by remember { mutableIntStateOf(0) }
    var passwordWasFocused by remember { mutableStateOf(false) }
    var confirmWasFocused by remember { mutableStateOf(false) }
    var serverErrorBanner by remember { mutableStateOf<String?>(null) }
    var infoBanner by remember { mutableStateOf<String?>(null) }

    var showForgotPasswordScreen by remember { mutableStateOf(false) }

    if (showForgotPasswordScreen) {
        ForgotPasswordScreen(
            viewModel = viewModel,
            initialEmail = email.trim(),
            onBack = { showForgotPasswordScreen = false },
            onResetComplete = { resetEmailUsed, message ->
                if (resetEmailUsed.isNotBlank()) {
                    email = resetEmailUsed
                    emailError = null
                }
                serverErrorBanner = null
                infoBanner = message
                showForgotPasswordScreen = false
            }
        )
        return
    }

    BackHandler(enabled = isSignUpMode) {
        isSignUpMode = false
        nameError = null
        emailError = null
        passwordError = null
        confirmPasswordError = null
        passwordWasFocused = false
        confirmWasFocused = false
        confirmPassword = ""
        serverErrorBanner = null
        infoBanner = null
    }

    fun submitEmailForm() {
        if (isLoading) return
        val validation = validateAuthForm(
            isSignUpMode = isSignUpMode,
            fullName = fullName,
            email = email,
            password = password,
            confirmPassword = confirmPassword
        )
        nameError = validation.nameError
        emailError = validation.emailError
        passwordError = validation.passwordError
        confirmPasswordError = validation.confirmPasswordError

        if (!validation.isValid) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            if (validation.nameError != null) nameShakeTrigger++
            if (validation.emailError != null) emailShakeTrigger++
            if (validation.passwordError != null) passwordShakeTrigger++
            if (validation.confirmPasswordError != null) confirmPasswordShakeTrigger++
            return
        }

        isLoading = true
        serverErrorBanner = null
        infoBanner = null

        viewModel.authenticateWithEmail(
            email = email.trim(),
            pword = password,
            isSignUp = isSignUpMode,
            displayName = if (isSignUpMode) fullName.trim() else null
        ) { success, message ->
            isLoading = false
            if (success) {
                onContinueSuccess()
            } else {
                serverErrorBanner = message
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                bannerShakeTrigger++
                val lowerMsg = message.lowercase()
                when {
                    lowerMsg.contains("email") && lowerMsg.contains("password") -> {
                        emailShakeTrigger++
                        passwordShakeTrigger++
                    }
                    lowerMsg.contains("email") || lowerMsg.contains("account") -> {
                        emailShakeTrigger++
                    }
                    lowerMsg.contains("password") -> {
                        passwordShakeTrigger++
                    }
                    lowerMsg.contains("name") -> {
                        nameShakeTrigger++
                    }
                }
            }
        }
    }

    Scaffold(
        containerColor = colors.bg,
        contentWindowInsets = WindowInsets.safeDrawing
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .consumeWindowInsets(paddingValues)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 520.dp)
                        .padding(horizontal = 16.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Brand logo tinted with theme primary text color, no background circle
                    Image(
                        painter = painterResource(id = R.drawable.logo_white_transparent),
                        contentDescription = "Ordin logo",
                        colorFilter = ColorFilter.tint(colors.text),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .height(72.dp)
                            .testTag("sign_in_brand_logo")
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    Text(
                        text = "Ordin",
                        style = MaterialTheme.typography.headlineMedium,
                        color = colors.text,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Your class timetable, always up to date.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.text,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(20.dp))

                // Main form card (1px border, no shadow)
                Surface(
                    shape = RoundedCornerShape(AppRadius.card),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        // Segmented control: Sign in | Create account
                        Surface(
                            shape = RoundedCornerShape(AppRadius.input),
                            color = colors.surface2,
                            border = BorderStroke(1.dp, colors.line),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(4.dp)
                            ) {
                                SegmentedTab(
                                    label = "Sign in",
                                    selected = !isSignUpMode,
                                    onClick = {
                                        if (isSignUpMode) {
                                            isSignUpMode = false
                                            nameError = null
                                            emailError = null
                                            passwordError = null
                                            confirmPasswordError = null
                                            passwordWasFocused = false
                                            confirmWasFocused = false
                                            confirmPassword = ""
                                            serverErrorBanner = null
                                            infoBanner = null
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("tab_sign_in")
                                )
                                SegmentedTab(
                                    label = "Sign up",
                                    selected = isSignUpMode,
                                    onClick = {
                                        if (!isSignUpMode) {
                                            isSignUpMode = true
                                            nameError = null
                                            emailError = null
                                            passwordError = null
                                            confirmPasswordError = null
                                            passwordWasFocused = false
                                            confirmWasFocused = false
                                            serverErrorBanner = null
                                            infoBanner = null
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("tab_create_account")
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // Calm inline error banner above form
                        if (serverErrorBanner != null) {
                            Surface(
                                shape = RoundedCornerShape(AppRadius.input),
                                color = colors.dangerSoft,
                                border = BorderStroke(1.dp, colors.danger.copy(alpha = 0.3f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .exaggeratedErrorShake(bannerShakeTrigger)
                                    .semantics { liveRegion = LiveRegionMode.Polite }
                                    .testTag("auth_error_banner")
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
                                        text = serverErrorBanner!!,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.danger,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                        }

                        if (infoBanner != null) {
                            Surface(
                                shape = RoundedCornerShape(AppRadius.input),
                                color = colors.successSoft,
                                border = BorderStroke(1.dp, colors.line),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics { liveRegion = LiveRegionMode.Polite }
                                    .testTag("auth_info_banner")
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
                                        contentDescription = "Success",
                                        tint = colors.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = infoBanner!!,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.text,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                        }

                        // Name field (Sign up only)
                        if (isSignUpMode) {
                            OutlinedTextField(
                                value = fullName,
                                onValueChange = {
                                    fullName = it
                                    nameError = null
                                    serverErrorBanner = null
                                },
                                label = { Text("Name") },
                                singleLine = true,
                                isError = nameError != null,
                                enabled = !isLoading,
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Words,
                                    keyboardType = KeyboardType.Text,
                                    imeAction = ImeAction.Next
                                ),
                                supportingText = nameError?.let { err ->
                                    { Text(err, color = colors.danger, style = MaterialTheme.typography.bodySmall) }
                                },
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
                                    .exaggeratedErrorShake(nameShakeTrigger)
                                    .testTag("name_input")
                            )

                            Spacer(modifier = Modifier.height(8.dp))
                        }

                        // Email field with label
                        OutlinedTextField(
                            value = email,
                            onValueChange = {
                                email = it
                                emailError = null
                                serverErrorBanner = null
                            },
                            label = { Text("Email") },
                            singleLine = true,
                            isError = emailError != null,
                            enabled = !isLoading,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                imeAction = ImeAction.Next
                            ),
                            supportingText = emailError?.let { err ->
                                { Text(err, color = colors.danger, style = MaterialTheme.typography.bodySmall) }
                            },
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
                                .exaggeratedErrorShake(emailShakeTrigger)
                                .testTag("email_input")
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        // Password field with label, show/hide eye, and blur-only error validation
                        OutlinedTextField(
                            value = password,
                            onValueChange = {
                                password = it
                                // Do not turn field red while the user is actively typing
                                passwordError = null
                                if (confirmPasswordError != null && confirmPassword == it) {
                                    confirmPasswordError = null
                                }
                                serverErrorBanner = null
                            },
                            label = { Text("Password") },
                            singleLine = true,
                            isError = passwordError != null,
                            enabled = !isLoading,
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = if (isSignUpMode) ImeAction.Next else ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = { if (!isSignUpMode) submitEmailForm() }
                            ),
                            trailingIcon = {
                                IconButton(
                                    onClick = { passwordVisible = !passwordVisible },
                                    modifier = Modifier.testTag("toggle_password_visibility")
                                ) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = if (passwordVisible) "Hide password" else "Show password",
                                        tint = colors.muted,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            },
                            supportingText = passwordError?.let { err ->
                                { Text(err, color = colors.danger, style = MaterialTheme.typography.bodySmall) }
                            },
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
                                .exaggeratedErrorShake(passwordShakeTrigger)
                                .onFocusChanged { focusState ->
                                    if (focusState.isFocused) {
                                        passwordWasFocused = true
                                        passwordError = null
                                    } else if (passwordWasFocused && isSignUpMode) {
                                        if (password.isNotEmpty()) {
                                            passwordError = validateSignUpPassword(password)
                                        }
                                        if (confirmWasFocused && confirmPassword.isNotEmpty()) {
                                            confirmPasswordError = if (confirmPassword != password) {
                                                "Passwords do not match"
                                            } else {
                                                null
                                            }
                                        }
                                    }
                                }
                                .testTag("password_input")
                        )

                        // Confirm Password field (Sign up only) with blur-only mismatch check
                        if (isSignUpMode) {
                            Spacer(modifier = Modifier.height(8.dp))

                            OutlinedTextField(
                                value = confirmPassword,
                                onValueChange = {
                                    confirmPassword = it
                                    // Never show mismatch error while actively typing
                                    confirmPasswordError = null
                                    serverErrorBanner = null
                                },
                                label = { Text("Confirm password") },
                                singleLine = true,
                                isError = confirmPasswordError != null,
                                enabled = !isLoading,
                                visualTransformation = if (confirmPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(onDone = { submitEmailForm() }),
                                trailingIcon = {
                                    IconButton(
                                        onClick = { confirmPasswordVisible = !confirmPasswordVisible },
                                        modifier = Modifier.testTag("toggle_confirm_password_visibility")
                                    ) {
                                        Icon(
                                            imageVector = if (confirmPasswordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                            contentDescription = if (confirmPasswordVisible) "Hide confirm password" else "Show confirm password",
                                            tint = colors.muted,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                },
                                supportingText = confirmPasswordError?.let { err ->
                                    { Text(err, color = colors.danger, style = MaterialTheme.typography.bodySmall) }
                                },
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
                                    .exaggeratedErrorShake(confirmPasswordShakeTrigger)
                                    .onFocusChanged { focusState ->
                                        if (focusState.isFocused) {
                                            confirmWasFocused = true
                                            confirmPasswordError = null
                                        } else if (confirmWasFocused && confirmPassword.isNotEmpty()) {
                                            confirmPasswordError = if (confirmPassword != password) {
                                                "Passwords do not match"
                                            } else {
                                                null
                                            }
                                        }
                                    }
                                    .testTag("confirm_password_input")
                            )
                        }

                        // "Forgot password?" only on Sign in
                        if (!isSignUpMode) {
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                TextButton(
                                    onClick = {
                                        serverErrorBanner = null
                                        infoBanner = null
                                        showForgotPasswordScreen = true
                                    },
                                    enabled = !isLoading,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("forgot_password_button")
                                ) {
                                    Text(
                                        text = "Forgot password?",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.linkText
                                    )
                                }
                            }
                        } else {
                            Spacer(modifier = Modifier.height(12.dp))
                        }

                        // Primary button: Sign in or Create account (full width, 52dp tall)
                        Button(
                            onClick = { submitEmailForm() },
                            enabled = !isLoading,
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
                                .testTag("email_auth_submit_button")
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    color = colors.onPrimary,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else {
                                Text(
                                    text = if (isSignUpMode) "Sign up" else "Sign in",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // Divider with "or"
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            HorizontalDivider(modifier = Modifier.weight(1f), thickness = 1.dp, color = colors.line)
                            Text(
                                text = "or",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                            HorizontalDivider(modifier = Modifier.weight(1f), thickness = 1.dp, color = colors.line)
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        // Continue with Google button: white with border and real Google "G" logo
                        OutlinedButton(
                            onClick = {
                                if (isLoading) return@OutlinedButton
                                isLoading = true
                                serverErrorBanner = null
                                infoBanner = null
                                scope.launch {
                                    when (val res = viewModel.signInWithGoogle(context)) {
                                        is AuthResult.Success -> {
                                            isLoading = false
                                            onContinueSuccess()
                                        }
                                        is AuthResult.Error -> {
                                            isLoading = false
                                            val wasCancelled = res.errorCode?.contains("cancel", ignoreCase = true) == true ||
                                                res.errorCode == "12501" ||
                                                res.displayMessage.contains("cancelled", ignoreCase = true)
                                            if (wasCancelled) {
                                                serverErrorBanner = null
                                            } else {
                                                serverErrorBanner = res.displayMessage
                                            }
                                        }
                                    }
                                }
                            },
                            enabled = !isLoading,
                            shape = RoundedCornerShape(AppRadius.input),
                            border = BorderStroke(1.dp, colors.outlineBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = colors.googleButtonBg,
                                contentColor = colors.text
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("google_sign_in_button")
                        ) {
                            GoogleLogoIcon(size = 20.dp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Continue with Google",
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.text
                            )
                        }
                    }
                }
            }
            }

            IconButton(
                onClick = {
                    if (isLoading) return@IconButton
                    viewModel.continueWithoutAccount()
                    onContinueSuccess()
                },
                enabled = !isLoading,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp)
                    .testTag("skip_sign_in_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Skip sign in",
                    tint = colors.muted,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
internal fun Modifier.exaggeratedErrorShake(
    trigger: Int
): Modifier {
    val reducedMotion = AppTheme.reducedMotion
    val density = LocalDensity.current
    val shakeOffsetX = remember { Animatable(0f) }
    val shakeScale = remember { Animatable(1f) }
    val shakeRotation = remember { Animatable(0f) }

    LaunchedEffect(trigger) {
        if (trigger == 0 || reducedMotion) return@LaunchedEffect
        val maxShiftPx = with(density) { 18.dp.toPx() }
        launch {
            shakeOffsetX.snapTo(0f)
            shakeOffsetX.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 480
                    -maxShiftPx at 45
                    maxShiftPx at 95
                    -maxShiftPx * 0.85f at 150
                    maxShiftPx * 0.8f at 205
                    -maxShiftPx * 0.55f at 265
                    maxShiftPx * 0.45f at 325
                    -maxShiftPx * 0.22f at 385
                    maxShiftPx * 0.12f at 435
                    0f at 480
                }
            )
        }
        launch {
            shakeScale.snapTo(1f)
            shakeScale.animateTo(
                targetValue = 1f,
                animationSpec = keyframes {
                    durationMillis = 360
                    1.035f at 70
                    0.985f at 180
                    1.015f at 270
                    1f at 360
                }
            )
        }
        launch {
            shakeRotation.snapTo(0f)
            shakeRotation.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 440
                    -1.6f at 55
                    1.6f at 120
                    -1.1f at 195
                    0.9f at 270
                    -0.4f at 350
                    0f at 440
                }
            )
        }
    }

    return this.graphicsLayer {
        translationX = shakeOffsetX.value
        scaleX = shakeScale.value
        scaleY = shakeScale.value
        rotationZ = shakeRotation.value
    }
}

@Composable
private fun SegmentedTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) colors.segmentActive else colors.surface2)
            .clickable(role = Role.Tab, onClick = onClick)
            .semantics { this.selected = selected },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = if (selected) colors.segmentActiveText else colors.muted
        )
    }
}

internal fun validateSignUpPassword(password: String): String? {
    if (password.isBlank()) return "Please enter your password"
    if (password.length < 8) return "Password must be at least 8 characters"
    return null
}

internal data class AuthFormValidation(
    val nameError: String? = null,
    val emailError: String? = null,
    val passwordError: String? = null,
    val confirmPasswordError: String? = null
) {
    val isValid: Boolean
        get() = nameError == null && emailError == null && passwordError == null && confirmPasswordError == null
}

internal fun validateAuthForm(
    isSignUpMode: Boolean,
    fullName: String,
    email: String,
    password: String,
    confirmPassword: String
): AuthFormValidation {
    val trimmedName = fullName.trim()
    val trimmedEmail = email.trim()

    val nameErr = if (isSignUpMode) {
        when {
            trimmedName.isBlank() -> "Please enter your name"
            trimmedName.length < 2 -> "Name must be at least 2 characters"
            !trimmedName.any { it.isLetter() } -> "Please enter a valid name"
            else -> null
        }
    } else null

    val emailErr = when {
        trimmedEmail.isBlank() -> "Please enter your email"
        !com.example.auth.UserAuthManager.isValidEmailFormat(trimmedEmail) -> "Please enter a valid email address."
        else -> null
    }

    val passErr = when {
        password.isBlank() -> "Please enter your password"
        isSignUpMode -> validateSignUpPassword(password)
        else -> null
    }

    val confirmErr = if (isSignUpMode) {
        when {
            confirmPassword.isBlank() -> "Please confirm your password"
            confirmPassword != password -> "Passwords do not match"
            else -> null
        }
    } else null

    return AuthFormValidation(
        nameError = nameErr,
        emailError = emailErr,
        passwordError = passErr,
        confirmPasswordError = confirmErr
    )
}
