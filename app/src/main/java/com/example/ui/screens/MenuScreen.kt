package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.config.AppConfig
import com.example.model.UserProfile
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.util.FormatUtils
import com.example.viewmodel.TimetableViewModel

@Composable
fun MenuScreen(
    viewModel: TimetableViewModel,
    onOpenSwitchClass: () -> Unit,
    onOpenMyClass: () -> Unit,
    onSwitchToTeacher: () -> Unit,
    onSwitchToStudent: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenFeedback: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenProfile: () -> Unit,
    onSignInClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val context = LocalContext.current

    val userProfile by viewModel.userProfile.collectAsState()
    val currentUser by viewModel.currentUser.collectAsState()
    val customUserName by viewModel.customUserName.collectAsState()
    val customProfileImage by viewModel.customProfileImage.collectAsState()
    val notificationSettings by viewModel.notificationSettings.collectAsState()
    val themeOverride by viewModel.themeOverride.collectAsState()

    var showSignOutConfirm by remember { mutableStateOf(false) }
    var showSwitchRoleConfirm by remember { mutableStateOf(false) }
    var showAppearanceSheet by remember { mutableStateOf(false) }

    val appearanceLabel = when (themeOverride) {
        "light" -> "Light"
        "system" -> "System"
        else -> "Dark"
    }

    val remindersLabel = if (notificationSettings.enabled) "On" else "Off"

    val showShareRow = AppConfig.APP_SHARE_URL.isNotBlank()
    val showFeedbackRow = AppConfig.SUPPORT_EMAIL.isNotBlank()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("menu_screen_list"),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 36.dp)
    ) {
        // Screen title
        item(key = "menu_title") {
            Text(
                text = "Menu",
                style = MaterialTheme.typography.headlineMedium,
                color = colors.text
            )
        }

        // A. Profile card (one line only)
        item(key = "menu_profile_card") {
            val signedInUser = currentUser
            val photoUrl = customProfileImage.ifBlank { signedInUser?.photoUrl.orEmpty() }
            val displayTitle = if (signedInUser != null) {
                customUserName.ifBlank {
                    signedInUser.displayName?.ifBlank { null }
                        ?: signedInUser.email?.ifBlank { null }
                        ?: "Account"
                }
            } else {
                "Guest"
            }
            val initials = remember(displayTitle) {
                displayTitle.trim()
                    .split(" ", "@", ".")
                    .filter { it.isNotBlank() }
                    .take(2)
                    .joinToString("") { it.first().uppercase() }
                    .ifBlank { "U" }
            }

            MenuGroupCard(modifier = Modifier.testTag("menu_profile_card")) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Tappable avatar + name (opens Account screen when signed in)
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .then(
                                if (signedInUser != null) {
                                    Modifier
                                        .clickable(onClick = onOpenProfile)
                                        .testTag("menu_profile_open_account")
                                } else {
                                    Modifier
                                }
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(colors.accentSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            if (signedInUser == null) {
                                Icon(
                                    imageVector = Icons.Outlined.Person,
                                    contentDescription = "Guest",
                                    tint = colors.iconTileIcon,
                                    modifier = Modifier.size(20.dp)
                                )
                            } else if (photoUrl.isNotBlank()) {
                                AsyncImage(
                                    model = photoUrl,
                                    contentDescription = displayTitle,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Text(
                                    text = initials,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.text
                                )
                            }
                        }

                        Text(
                            text = displayTitle,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = colors.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Compact 36dp Sign in (filled) for Guest, or Sign out (outlined) for Signed in
                    if (signedInUser == null) {
                        CompactMenuFilledButton(
                            label = "Sign in",
                            onClick = onSignInClick,
                            modifier = Modifier.testTag("menu_profile_sign_in_button")
                        )
                    } else {
                        CompactMenuOutlinedButton(
                            label = "Sign out",
                            onClick = { showSignOutConfirm = true },
                            modifier = Modifier.testTag("menu_profile_sign_out_button")
                        )
                    }
                }
            }
        }

        // B. My class card
        item(key = "menu_my_class_card") {
            val student = userProfile as? UserProfile.Student
            val teacher = userProfile as? UserProfile.Teacher

            val rowOneIcon = if (teacher != null) Icons.Outlined.PersonOutline else Icons.Outlined.School
            val rowOneTitle = when {
                student != null -> {
                    val progLabel = FormatUtils.formatCompactProgramLabel(student.programCode, student.programName)
                    "$progLabel, ${student.semester}${FormatUtils.getOrdinal(student.semester)} semester"
                }
                teacher != null -> teacher.teacherName
                else -> "Choose your class"
            }
            val switchRoleTitle = if (teacher != null) "Switch to student view" else "Switch to teacher view"

            MenuGroupCard(modifier = Modifier.testTag("menu_my_class_card")) {
                // Row 1: class / teacher title + compact tonal Change button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable(onClick = onOpenMyClass)
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                        .testTag("menu_my_class_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MenuIconTile(icon = rowOneIcon)

                    Text(
                        text = rowOneTitle,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = colors.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )

                    CompactMenuTonalButton(
                        label = "Change",
                        onClick = if (teacher != null) onSwitchToTeacher else onOpenSwitchClass,
                        modifier = Modifier.testTag("menu_change_class_button")
                    )
                }

                MenuRowDivider()

                // Row 2: Switch role with chevron
                MenuOneLineRow(
                    icon = Icons.Outlined.SwapHoriz,
                    title = switchRoleTitle,
                    onClick = { showSwitchRoleConfirm = true },
                    modifier = Modifier.testTag("menu_switch_role_row")
                )
            }
        }

        // C. Group "Preferences"
        item(key = "menu_preferences_group") {
            MenuSectionGroup(caption = "Preferences") {
                MenuOneLineRow(
                    icon = Icons.Outlined.Notifications,
                    title = "Lecture reminders",
                    trailingValue = remindersLabel,
                    onClick = onOpenReminders,
                    modifier = Modifier.testTag("menu_reminders_row")
                )
                MenuRowDivider()
                MenuOneLineRow(
                    icon = Icons.Outlined.DarkMode,
                    title = "Appearance",
                    trailingValue = appearanceLabel,
                    onClick = { showAppearanceSheet = true },
                    modifier = Modifier.testTag("menu_appearance_row")
                )
            }
        }

        // D. Group "Support"
        item(key = "menu_support_group") {
            MenuSectionGroup(caption = "Support") {
                var needsDivider = false

                if (showShareRow) {
                    MenuOneLineRow(
                        icon = Icons.Outlined.Share,
                        title = "Share the app",
                        onClick = {
                            val shareText = """
                                *Ordin*
                                Your timetable, exams and reminders in one place.

                                • Daily lectures with room numbers
                                • Exam date sheet
                                • Lecture reminders
                                • Teacher schedules

                                *Download for Android*
                                https://github.com/lilsameed/Ordin/releases/latest

                                *Developed by Sameed*
                                https://github.com/lilsameed/Ordin
                            """.trimIndent()
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, shareText)
                            }
                            try {
                                context.startActivity(Intent.createChooser(intent, "Share Ordin"))
                            } catch (_: Exception) {}
                        },
                        modifier = Modifier.testTag("menu_share_app_row")
                    )
                    needsDivider = true
                }

                if (showFeedbackRow) {
                    if (needsDivider) MenuRowDivider()
                    MenuOneLineRow(
                        icon = Icons.Outlined.MailOutline,
                        title = "Send feedback",
                        onClick = onOpenFeedback,
                        modifier = Modifier.testTag("menu_send_feedback_row")
                    )
                    needsDivider = true
                }

                if (needsDivider) MenuRowDivider()
                MenuOneLineRow(
                    icon = Icons.Outlined.Info,
                    title = "About",
                    onClick = onOpenAbout,
                    modifier = Modifier.testTag("menu_about_row")
                )
            }
        }
    }

    // 3.4 Appearance bottom sheet
    if (showAppearanceSheet) {
        AppearanceBottomSheet(
            selectedTheme = themeOverride,
            onSelectTheme = { chosen ->
                viewModel.saveThemeOverride(chosen)
            },
            onDismiss = { showAppearanceSheet = false }
        )
    }

    // Sign out confirmation dialog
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
                    },
                    shape = RoundedCornerShape(AppRadius.input),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_sign_out_button")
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

    // Role switch confirmation dialog
    if (showSwitchRoleConfirm) {
        val isCurrentlyTeacher = userProfile is UserProfile.Teacher
        AlertDialog(
            onDismissRequest = { showSwitchRoleConfirm = false },
            containerColor = colors.surface,
            shape = RoundedCornerShape(AppRadius.card),
            title = {
                Text(
                    text = if (isCurrentlyTeacher) "Switch to student view?" else "Switch to teacher view?",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.text
                )
            },
            text = {
                Text(
                    text = if (isCurrentlyTeacher) {
                        "Your lecture reminders will update to match the class you choose."
                    } else {
                        "Your lecture reminders will update to match your teaching schedule."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSwitchRoleConfirm = false
                        if (isCurrentlyTeacher) onSwitchToStudent() else onSwitchToTeacher()
                    },
                    shape = RoundedCornerShape(AppRadius.input),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    ),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Continue", style = MaterialTheme.typography.labelLarge)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showSwitchRoleConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = colors.primary)
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppearanceBottomSheet(
    selectedTheme: String,
    onSelectTheme: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = AppTheme.colors
    val options = listOf(
        "dark" to "Dark",
        "light" to "Light",
        "system" to "System"
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        scrimColor = colors.text.copy(alpha = 0.28f),
        shape = RoundedCornerShape(topStart = AppRadius.sheet, topEnd = AppRadius.sheet),
        modifier = Modifier.testTag("appearance_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = "Appearance",
                style = MaterialTheme.typography.titleLarge,
                color = colors.text,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))

            MenuGroupCard {
                options.forEachIndexed { index, (key, label) ->
                    val isSelected = selectedTheme == key
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable(role = Role.RadioButton) {
                                onSelectTheme(key)
                            }
                            .semantics { selected = isSelected }
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .testTag("appearance_option_$key"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontSize = 15.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = colors.text
                        )
                        RadioButton(
                            selected = isSelected,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(
                                selectedColor = colors.primary,
                                unselectedColor = colors.muted
                            )
                        )
                    }
                    if (index < options.lastIndex) {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = colors.line,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun MenuSectionGroup(
    caption: String,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = AppTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = caption,
            style = MaterialTheme.typography.labelMedium.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = colors.muted,
            modifier = Modifier.padding(start = 4.dp)
        )
        MenuGroupCard(content = content)
    }
}

@Composable
internal fun MenuGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = AppTheme.colors
    Surface(
        shape = RoundedCornerShape(AppRadius.card),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
        shadowElevation = 0.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
internal fun MenuIconTile(
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surface2),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.iconTileIcon,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
internal fun MenuRowDivider() {
    val colors = AppTheme.colors
    HorizontalDivider(
        thickness = 1.dp,
        color = colors.line,
        modifier = Modifier.padding(start = 64.dp, end = 16.dp)
    )
}

@Composable
internal fun MenuOneLineRow(
    icon: ImageVector,
    title: String,
    trailingValue: String? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MenuIconTile(icon = icon)

        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            ),
            color = colors.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )

        if (!trailingValue.isNullOrBlank()) {
            Text(
                text = trailingValue,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                color = colors.muted,
                maxLines = 1
            )
        }

        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = colors.muted,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun CompactMenuFilledButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    Surface(
        shape = RoundedCornerShape(AppRadius.chip),
        color = colors.primary,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(36.dp)
            .clip(RoundedCornerShape(AppRadius.chip))
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 16.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = colors.onPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CompactMenuOutlinedButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    Surface(
        shape = RoundedCornerShape(AppRadius.chip),
        color = Color.Transparent,
        border = BorderStroke(1.dp, colors.outlineBorder),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(36.dp)
            .clip(RoundedCornerShape(AppRadius.chip))
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 14.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = colors.text,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun CompactMenuTonalButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    Surface(
        shape = RoundedCornerShape(AppRadius.chip),
        color = colors.surface2,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .height(36.dp)
            .clip(RoundedCornerShape(AppRadius.chip))
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 14.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = colors.text,
                maxLines = 1
            )
        }
    }
}

internal fun isDeviceOnline(context: Context): Boolean {
    return try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    } catch (_: Exception) {
        true
    }
}
