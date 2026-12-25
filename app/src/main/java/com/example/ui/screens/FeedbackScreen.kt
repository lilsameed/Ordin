package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.storage.FeedbackCategory
import com.example.storage.FeedbackSendResult
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.viewmodel.TimetableViewModel

private const val MAX_FEEDBACK_LENGTH = 1000
private const val MAX_SUBJECT_LENGTH = 100

/**
 * Dedicated Send Feedback page.
 * Guests are prompted to sign in first. Signed-in users compose and send feedback
 * directly to the configured support Gmail address with their Ordin account email attached.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedbackScreen(
    viewModel: TimetableViewModel,
    onBack: () -> Unit,
    onSignInClick: () -> Unit
) {
    BackHandler { onBack() }

    val colors = AppTheme.colors
    val currentUser by viewModel.currentUser.collectAsState()

    var selectedCategory by remember { mutableStateOf(FeedbackCategory.SUGGESTION) }
    var subject by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var isSending by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var sentSuccessfully by remember { mutableStateOf(false) }
    var needsOwnerActivation by remember { mutableStateOf(false) }

    val senderEmail = currentUser?.email?.trim().orEmpty()

    Scaffold(
        containerColor = colors.bg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Send feedback",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.text
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("feedback_back_button")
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
        if (currentUser == null) {
            FeedbackSignInRequiredState(
                onSignInClick = onSignInClick,
                onBack = onBack,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            )
        } else {
            AnimatedContent(
                targetState = sentSuccessfully,
                transitionSpec = {
                    fadeIn(tween(220)) togetherWith fadeOut(tween(160))
                },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
                    .consumeWindowInsets(paddingValues),
                label = "feedback_screen_state"
            ) { isSent ->
                if (isSent) {
                    FeedbackSentConfirmation(
                        needsOwnerActivation = needsOwnerActivation,
                        onDone = onBack,
                        onSendAnother = {
                            subject = ""
                            message = ""
                            errorMessage = null
                            sentSuccessfully = false
                            needsOwnerActivation = false
                        }
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Intro header
                        Text(
                            text = "Share a bug report, timetable correction, or idea to improve Ordin.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.muted
                        )

                        // Topic selector (2x2 grid for clean alignment across screen sizes)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Topic",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = colors.muted,
                                modifier = Modifier.padding(start = 2.dp)
                            )

                            val rows = FeedbackCategory.entries.chunked(2)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                rows.forEach { rowCategories ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        rowCategories.forEach { category ->
                                            val isSelected = selectedCategory == category
                                            val chipBg by animateColorAsState(
                                                targetValue = if (isSelected) colors.primary else colors.surface,
                                                animationSpec = tween(180),
                                                label = "feedback_cat_bg_${category.name}"
                                            )
                                            val chipText by animateColorAsState(
                                                targetValue = if (isSelected) colors.onPrimary else colors.text,
                                                animationSpec = tween(180),
                                                label = "feedback_cat_text_${category.name}"
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(AppRadius.input),
                                                color = chipBg,
                                                border = if (isSelected) null else BorderStroke(1.dp, colors.line),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .clip(RoundedCornerShape(AppRadius.input))
                                                    .clickable(role = Role.RadioButton) {
                                                        selectedCategory = category
                                                    }
                                                    .semantics { selected = isSelected }
                                                    .testTag("feedback_category_${category.name.lowercase()}")
                                            ) {
                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                                ) {
                                                    Text(
                                                        text = category.label,
                                                        style = MaterialTheme.typography.labelLarge.copy(
                                                            fontSize = 13.sp,
                                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                                        ),
                                                        color = chipText,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Subject & Message fields card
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
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                OutlinedTextField(
                                    value = subject,
                                    onValueChange = {
                                        if (it.length <= MAX_SUBJECT_LENGTH) {
                                            subject = it
                                            errorMessage = null
                                        }
                                    },
                                    label = { Text("Subject (optional)") },
                                    placeholder = { Text("Short summary", color = colors.muted) },
                                    singleLine = true,
                                    enabled = !isSending,
                                    keyboardOptions = KeyboardOptions(
                                        capitalization = KeyboardCapitalization.Sentences,
                                        imeAction = ImeAction.Next
                                    ),
                                    shape = RoundedCornerShape(AppRadius.input),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = colors.primary,
                                        unfocusedBorderColor = colors.outlineBorder,
                                        focusedTextColor = colors.text,
                                        unfocusedTextColor = colors.text,
                                        focusedLabelColor = colors.primary,
                                        unfocusedLabelColor = colors.muted,
                                        cursorColor = colors.primary
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("feedback_subject_input")
                                )

                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedTextField(
                                        value = message,
                                        onValueChange = {
                                            if (it.length <= MAX_FEEDBACK_LENGTH) {
                                                message = it
                                                errorMessage = null
                                            }
                                        },
                                        label = { Text("Message") },
                                        placeholder = {
                                            Text(
                                                "Describe your feedback, issue, or suggestion in detail...",
                                                color = colors.muted
                                            )
                                        },
                                        minLines = 5,
                                        maxLines = 9,
                                        enabled = !isSending,
                                        keyboardOptions = KeyboardOptions(
                                            capitalization = KeyboardCapitalization.Sentences
                                        ),
                                        shape = RoundedCornerShape(AppRadius.input),
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedBorderColor = colors.primary,
                                            unfocusedBorderColor = colors.outlineBorder,
                                            focusedTextColor = colors.text,
                                            unfocusedTextColor = colors.text,
                                            focusedLabelColor = colors.primary,
                                            unfocusedLabelColor = colors.muted,
                                            cursorColor = colors.primary
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("feedback_message_input")
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "App version and device model are included automatically.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.muted,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "${message.length}/$MAX_FEEDBACK_LENGTH",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.muted
                                        )
                                    }
                                }
                            }
                        }

                        // Error banner
                        if (errorMessage != null) {
                            Surface(
                                shape = RoundedCornerShape(AppRadius.input),
                                color = colors.dangerSoft,
                                border = BorderStroke(1.dp, colors.danger.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("feedback_error_banner")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ErrorOutline,
                                        contentDescription = null,
                                        tint = colors.danger,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = errorMessage!!,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.danger,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        // Submit CTA
                        Button(
                            onClick = {
                                val trimmedMessage = message.trim()
                                if (trimmedMessage.length < 5) {
                                    errorMessage = "Please enter at least 5 characters for your message."
                                    return@Button
                                }
                                if (senderEmail.isBlank()) {
                                    errorMessage = "Your Ordin account does not have an email address set."
                                    return@Button
                                }
                                isSending = true
                                errorMessage = null
                                viewModel.sendUserFeedback(
                                    category = selectedCategory,
                                    subject = subject,
                                    message = trimmedMessage
                                ) { result ->
                                    isSending = false
                                    when (result) {
                                        is FeedbackSendResult.Success -> {
                                            needsOwnerActivation = result.needsOwnerActivation
                                            sentSuccessfully = true
                                        }
                                        is FeedbackSendResult.Error -> {
                                            errorMessage = result.message
                                        }
                                    }
                                }
                            },
                            enabled = !isSending && message.trim().isNotEmpty(),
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
                                .testTag("feedback_submit_button")
                        ) {
                            if (isSending) {
                                CircularProgressIndicator(
                                    color = colors.onPrimary,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Sending...",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.Send,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Send feedback",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun FeedbackSignInRequiredState(
    onSignInClick: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    Box(
        modifier = modifier.padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(AppRadius.card),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .testTag("feedback_sign_in_required_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(colors.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.MarkEmailRead,
                        contentDescription = null,
                        tint = colors.iconTileIcon,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = "Sign in to send feedback",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.text,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = "Please sign in with your Ordin account first to send your feedback directly to our team.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(8.dp))

                Button(
                    onClick = onSignInClick,
                    shape = RoundedCornerShape(AppRadius.input),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("feedback_sign_in_button")
                ) {
                    Text(
                        text = "Sign in",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                TextButton(
                    onClick = onBack,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("feedback_sign_in_cancel_button")
                ) {
                    Text(
                        text = "Back to Menu",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.muted
                    )
                }
            }
        }
    }
}

@Composable
private fun FeedbackSentConfirmation(
    needsOwnerActivation: Boolean,
    onDone: () -> Unit,
    onSendAnother: () -> Unit
) {
    val colors = AppTheme.colors
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(AppRadius.card),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .testTag("feedback_sent_confirmation")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(colors.accentSoft),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(32.dp)
                    )
                }

                Text(
                    text = "Feedback sent",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.text,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = "Thank you for helping improve Ordin. Your feedback has been sent to our team.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                    textAlign = TextAlign.Center
                )

                if (needsOwnerActivation) {
                    Surface(
                        shape = RoundedCornerShape(AppRadius.input),
                        color = colors.surface2,
                        border = BorderStroke(1.dp, colors.line),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "First-time setup note: Check the support inbox for a one-time FormSubmit activation email to confirm direct delivery.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                Button(
                    onClick = onDone,
                    shape = RoundedCornerShape(AppRadius.input),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("feedback_done_button")
                ) {
                    Text(
                        text = "Done",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                OutlinedButton(
                    onClick = onSendAnother,
                    shape = RoundedCornerShape(AppRadius.input),
                    border = BorderStroke(1.dp, colors.outlineBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color.Transparent,
                        contentColor = colors.text
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("feedback_send_another_button")
                ) {
                    Text(
                        text = "Send another message",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}
