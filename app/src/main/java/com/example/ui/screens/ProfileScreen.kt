package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.ui.components.HoldToDeleteButton
import com.example.ui.components.ProfilePhotoCropDialog
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.viewmodel.TimetableViewModel
import kotlinx.coroutines.delay

private enum class ProfileDestination {
    MAIN,
    CHANGE_EMAIL,
    CHANGE_PASSWORD
}

private enum class NameSaveStatus {
    IDLE,
    SAVING,
    SAVED
}

/**
 * Account Settings screen with automatic name saving (optional last name),
 * full-screen interactive photo crop/zoom editor, separate full-screen pages for
 * email & password changes, and Delete Account button with confirmation dialog.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    viewModel: TimetableViewModel,
    onBack: () -> Unit,
    onAccountDeleted: () -> Unit
) {
    val colors = AppTheme.colors
    val focusManager = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    var firstNameShakeTrigger by remember { mutableIntStateOf(0) }
    val currentUser by viewModel.currentUser.collectAsState()
    val customName by viewModel.customUserName.collectAsState()
    val customImage by viewModel.customProfileImage.collectAsState()

    var destination by remember { mutableStateOf(ProfileDestination.MAIN) }
    var pendingCropPhotoUri by remember { mutableStateOf<Uri?>(null) }
    var isUpdatingPhoto by remember { mutableStateOf(false) }
    var hasPasswordProvider by remember(currentUser) { mutableStateOf(viewModel.hasPasswordProvider()) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var feedbackIsError by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshCurrentAccountProfile {
            hasPasswordProvider = viewModel.hasPasswordProvider()
        }
    }

    LaunchedEffect(feedbackMessage, feedbackIsError) {
        if (feedbackMessage != null && !feedbackIsError) {
            delay(1800L)
            feedbackMessage = null
        }
    }

    // Full-screen photo adjustment screen (rendered directly so system bar insets never clip buttons)
    val cropUri = pendingCropPhotoUri
    if (cropUri != null) {
        ProfilePhotoCropDialog(
            sourceUri = cropUri,
            onCancel = { pendingCropPhotoUri = null },
            onCropped = { croppedUri ->
                pendingCropPhotoUri = null
                isUpdatingPhoto = true
                feedbackMessage = null
                viewModel.updateAccountProfilePhoto(croppedUri) { success, msg ->
                    isUpdatingPhoto = false
                    feedbackIsError = !success
                    feedbackMessage = msg
                }
            }
        )
        return
    }

    when (destination) {
        ProfileDestination.CHANGE_EMAIL -> {
            ChangeEmailScreen(
                viewModel = viewModel,
                hasPasswordProvider = hasPasswordProvider,
                onBack = { destination = ProfileDestination.MAIN },
                onEmailUpdated = { msg ->
                    destination = ProfileDestination.MAIN
                    feedbackIsError = false
                    feedbackMessage = msg
                }
            )
            return
        }
        ProfileDestination.CHANGE_PASSWORD -> {
            ChangePasswordScreen(
                viewModel = viewModel,
                hasPasswordProvider = hasPasswordProvider,
                onBack = { destination = ProfileDestination.MAIN },
                onPasswordUpdated = { msg ->
                    hasPasswordProvider = viewModel.hasPasswordProvider()
                    destination = ProfileDestination.MAIN
                    feedbackIsError = false
                    feedbackMessage = msg
                }
            )
            return
        }
        ProfileDestination.MAIN -> Unit
    }

    BackHandler { onBack() }

    val storedFullName = customName.ifBlank {
        currentUser?.displayName?.ifBlank { null }
            ?: currentUser?.email?.substringBefore("@")
            ?: "Account"
    }
    val photoUrl = customImage.ifBlank { currentUser?.photoUrl.orEmpty() }

    val initialSplit = remember(currentUser?.uid) { splitFullName(storedFullName) }
    var firstName by remember(currentUser?.uid) { mutableStateOf(initialSplit.first) }
    var lastName by remember(currentUser?.uid) { mutableStateOf(initialSplit.second) }
    var lastSavedFirst by remember(currentUser?.uid) { mutableStateOf(initialSplit.first) }
    var lastSavedLast by remember(currentUser?.uid) { mutableStateOf(initialSplit.second) }
    var nameError by remember { mutableStateOf<String?>(null) }
    var nameSaveStatus by remember { mutableStateOf(NameSaveStatus.IDLE) }

    val displayedFullName = remember(firstName, lastName, storedFullName) {
        val combined = listOf(firstName.trim(), lastName.trim())
            .filter { it.isNotBlank() }
            .joinToString(" ")
        combined.ifBlank { storedFullName }
    }

    val initials = remember(displayedFullName) {
        displayedFullName.trim()
            .split(" ", ".", "@")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifBlank { "U" }
    }

    fun persistNameNow(first: String, last: String) {
        val cleanFirst = first.trim()
        val cleanLast = last.trim()
        if (cleanFirst == lastSavedFirst && cleanLast == lastSavedLast) {
            return
        }
        if (cleanFirst.isBlank() || !cleanFirst.any { it.isLetter() }) {
            nameError = "First name is required."
            nameSaveStatus = NameSaveStatus.IDLE
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            firstNameShakeTrigger++
            return
        }
        nameError = null
        nameSaveStatus = NameSaveStatus.SAVING
        viewModel.updateAccountName(cleanFirst, cleanLast) { success, msg ->
            if (success) {
                lastSavedFirst = cleanFirst
                lastSavedLast = cleanLast
                nameError = null
                nameSaveStatus = NameSaveStatus.SAVED
            } else {
                nameError = msg
                nameSaveStatus = NameSaveStatus.IDLE
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                firstNameShakeTrigger++
            }
        }
    }

    // Auto-save whenever First name or Last name changes (short debounce)
    LaunchedEffect(firstName, lastName) {
        val cleanFirst = firstName.trim()
        val cleanLast = lastName.trim()
        if (cleanFirst == lastSavedFirst && cleanLast == lastSavedLast) {
            return@LaunchedEffect
        }
        if (cleanFirst.isBlank() || !cleanFirst.any { it.isLetter() }) {
            if (nameError == null) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                firstNameShakeTrigger++
            }
            nameError = "First name is required."
            nameSaveStatus = NameSaveStatus.IDLE
            return@LaunchedEffect
        }
        nameError = null
        delay(450L)
        persistNameNow(firstName, lastName)
    }

    LaunchedEffect(nameSaveStatus) {
        if (nameSaveStatus == NameSaveStatus.SAVED) {
            delay(2000L)
            nameSaveStatus = NameSaveStatus.IDLE
        }
    }

    // Flush pending valid name edits when navigating away
    val latestFirst by rememberUpdatedState(firstName)
    val latestLast by rememberUpdatedState(lastName)
    DisposableEffect(Unit) {
        onDispose {
            val cleanFirst = latestFirst.trim()
            val cleanLast = latestLast.trim()
            if ((cleanFirst != lastSavedFirst || cleanLast != lastSavedLast) &&
                cleanFirst.isNotBlank() && cleanFirst.any { it.isLetter() }
            ) {
                viewModel.updateAccountName(cleanFirst, cleanLast) { _, _ -> }
            }
        }
    }

    var isDeleting by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showSignOutConfirm by remember { mutableStateOf(false) }
    var showPhotoOptionsDialog by remember { mutableStateOf(false) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { selectedUri ->
        if (selectedUri != null) {
            pendingCropPhotoUri = selectedUri
        }
    }

    Scaffold(
        containerColor = colors.bg,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Account",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.text
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("account_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back",
                            tint = colors.text,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { showSignOutConfirm = true },
                        modifier = Modifier.testTag("account_sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Logout,
                            contentDescription = "Sign out",
                            tint = colors.text,
                            modifier = Modifier.size(22.dp)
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
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Profile photo header with camera badge
            Box(
                contentAlignment = Alignment.BottomEnd,
                modifier = Modifier
                    .size(96.dp)
                    .clickable(
                        role = Role.Button,
                        enabled = !isUpdatingPhoto
                    ) {
                        showPhotoOptionsDialog = true
                    }
                    .testTag("account_avatar_picker")
            ) {
                Box(
                    modifier = Modifier
                        .size(92.dp)
                        .align(Alignment.Center)
                        .clip(CircleShape)
                        .background(colors.accentSoft)
                        .border(1.5.dp, colors.line, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (isUpdatingPhoto) {
                        CircularProgressIndicator(
                            color = colors.primary,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(28.dp)
                        )
                    } else if (photoUrl.isNotBlank()) {
                        AsyncImage(
                            model = photoUrl,
                            contentDescription = displayedFullName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(
                            text = initials,
                            style = MaterialTheme.typography.headlineMedium,
                            color = colors.text
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(colors.primary)
                        .border(2.dp, colors.bg, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.PhotoCamera,
                        contentDescription = "Change profile photo",
                        tint = colors.onPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = displayedFullName,
                style = MaterialTheme.typography.titleLarge,
                color = colors.text,
                textAlign = TextAlign.Center
            )

            if (feedbackMessage != null) {
                Spacer(modifier = Modifier.height(14.dp))
                Surface(
                    shape = RoundedCornerShape(AppRadius.input),
                    color = if (feedbackIsError) colors.dangerSoft else colors.successSoft,
                    border = BorderStroke(
                        1.dp,
                        if (feedbackIsError) colors.danger.copy(alpha = 0.35f) else colors.line
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("account_feedback_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (feedbackIsError) Icons.Outlined.ErrorOutline else Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = if (feedbackIsError) colors.danger else colors.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = feedbackMessage!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (feedbackIsError) colors.danger else colors.text,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Profile name header with automatic save status indicator
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Profile name",
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = colors.muted
                )
                when (nameSaveStatus) {
                    NameSaveStatus.SAVING -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.testTag("account_autosave_saving")
                        ) {
                            CircularProgressIndicator(
                                color = colors.muted,
                                strokeWidth = 1.8.dp,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "Saving...",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.muted
                            )
                        }
                    }
                    NameSaveStatus.SAVED -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.testTag("account_autosave_saved")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Saved",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                color = colors.primary
                            )
                        }
                    }
                    NameSaveStatus.IDLE -> Unit
                }
            }

            Surface(
                shape = RoundedCornerShape(AppRadius.card),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("account_name_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = firstName,
                        onValueChange = {
                            if (it.length <= 40) {
                                firstName = it
                                nameError = null
                            }
                        },
                        label = { Text("First name") },
                        singleLine = true,
                        isError = nameError != null,
                        supportingText = nameError?.let { err ->
                            { Text(err, color = colors.danger, style = MaterialTheme.typography.bodySmall) }
                        },
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Next
                        ),
                        shape = RoundedCornerShape(AppRadius.input),
                        colors = accountTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .exaggeratedErrorShake(firstNameShakeTrigger)
                            .onFocusChanged { focusState ->
                                if (!focusState.isFocused) {
                                    persistNameNow(firstName, lastName)
                                }
                            }
                            .testTag("account_first_name_input")
                    )

                    OutlinedTextField(
                        value = lastName,
                        onValueChange = {
                            if (it.length <= 40) {
                                lastName = it
                            }
                        },
                        label = { Text("Last name (optional)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Words,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                focusManager.clearFocus()
                                persistNameNow(firstName, lastName)
                            }
                        ),
                        shape = RoundedCornerShape(AppRadius.input),
                        colors = accountTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focusState ->
                                if (!focusState.isFocused) {
                                    persistNameNow(firstName, lastName)
                                }
                            }
                            .testTag("account_last_name_input")
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Security navigation card: separate full-screen pages (no dropdowns, no email exposed)
            Text(
                text = "Security",
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = colors.muted,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, bottom = 8.dp)
            )

            Surface(
                shape = RoundedCornerShape(AppRadius.card),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("account_security_card")
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    AccountNavigationRow(
                        icon = Icons.Outlined.MailOutline,
                        title = "Change email",
                        subtitle = "Update your account email address",
                        onClick = {
                            feedbackMessage = null
                            destination = ProfileDestination.CHANGE_EMAIL
                        },
                        modifier = Modifier.testTag("account_change_email_row")
                    )

                    HorizontalDivider(
                        thickness = 1.dp,
                        color = colors.line,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )

                    AccountNavigationRow(
                        icon = Icons.Outlined.LockReset,
                        title = if (hasPasswordProvider) "Change password" else "Set password",
                        subtitle = if (hasPasswordProvider) {
                            "Update your sign-in password"
                        } else {
                            "Create a password for your account"
                        },
                        onClick = {
                            feedbackMessage = null
                            destination = ProfileDestination.CHANGE_PASSWORD
                        },
                        modifier = Modifier.testTag("account_change_password_row")
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f, fill = true))
            Spacer(modifier = Modifier.height(28.dp))

            HoldToDeleteButton(
                enabled = !isDeleting,
                isLoading = isDeleting,
                onHoldConfirmed = { showDeleteConfirm = true }
            )

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (showPhotoOptionsDialog) {
        AlertDialog(
            onDismissRequest = { showPhotoOptionsDialog = false },
            containerColor = colors.surface,
            shape = RoundedCornerShape(AppRadius.card),
            title = {
                Text(
                    text = "Profile photo",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.text
                )
            },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(AppRadius.input))
                            .clickable(role = Role.Button) {
                                showPhotoOptionsDialog = false
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                            .padding(horizontal = 8.dp, vertical = 12.dp)
                            .testTag("account_dialog_change_image_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.PhotoLibrary,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = "Change image",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = colors.text
                        )
                    }

                    if (customImage.isNotBlank()) {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = colors.line,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(AppRadius.input))
                                .clickable(role = Role.Button) {
                                    showPhotoOptionsDialog = false
                                    isUpdatingPhoto = true
                                    feedbackMessage = null
                                    viewModel.removeAccountProfilePhoto { success, msg ->
                                        isUpdatingPhoto = false
                                        feedbackIsError = !success
                                        feedbackMessage = msg
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 12.dp)
                                .testTag("account_dialog_remove_image_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                tint = colors.danger,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = "Remove image",
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                color = colors.danger
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = { showPhotoOptionsDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = colors.primary)
                }
            }
        )
    }

    if (showSignOutConfirm) {
        AlertDialog(
            onDismissRequest = { showSignOutConfirm = false },
            containerColor = colors.surface,
            shape = RoundedCornerShape(AppRadius.card),
            title = {
                Text(
                    text = "Sign out of Ordin?",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.text
                )
            },
            text = {
                Text(
                    text = "Your class stays saved on this phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSignOutConfirm = false
                        viewModel.signOutUser()
                        onBack()
                    },
                    shape = RoundedCornerShape(AppRadius.input),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("account_confirm_sign_out_button")
                ) {
                    Text("Sign out", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSignOutConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = colors.primary)
                }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = colors.surface,
            shape = RoundedCornerShape(AppRadius.card),
            title = {
                Text(
                    text = "Are you sure you want to delete your account?",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.text
                )
            },
            text = {
                Text(
                    text = "This permanently deletes your Ordin account, your cloud-synced class preference, and your saved profile on this phone. This action cannot be undone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        isDeleting = true
                        feedbackMessage = null
                        viewModel.deleteAccount { success, message ->
                            isDeleting = false
                            if (success) {
                                onAccountDeleted()
                            } else {
                                feedbackIsError = true
                                feedbackMessage = message
                            }
                        }
                    },
                    shape = RoundedCornerShape(AppRadius.input),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.danger,
                        contentColor = colors.onPrimary
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_delete_account_button")
                ) {
                    Text("Delete Account", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = colors.primary)
                }
            }
        )
    }
}

@Composable
private fun AccountNavigationRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MenuIconTile(icon = icon)

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = "Open $title",
            tint = colors.muted,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun accountTextFieldColors(): TextFieldColors {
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

internal fun splitFullName(fullName: String): Pair<String, String> {
    val cleaned = fullName.trim()
    if (cleaned.isBlank() || cleaned.equals("Account", ignoreCase = true)) {
        return "" to ""
    }
    val parts = cleaned.split(Regex("\\s+"), limit = 2)
    val first = parts.firstOrNull().orEmpty()
    val last = parts.getOrNull(1).orEmpty()
    return first to last
}
