package com.example.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.error.ErrorManager
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.viewmodel.TimetableViewModel
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

// Pronounced Slow In, Slow Out curve: eases gently out of rest, accelerates smoothly across the middle,
// and decelerates softly into the destination state.
private val SlowInSlowOutEasing = CubicBezierEasing(0.68f, 0.0f, 0.32f, 1.0f)
private const val SLOW_IN_OUT_DURATION_MS = 440

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationSettingsScreen(
    viewModel: TimetableViewModel,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val colors = AppTheme.colors
    val reducedMotion = AppTheme.reducedMotion
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val windowInfo = LocalWindowInfo.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val settings by viewModel.notificationSettings.collectAsState()

    var hasSystemPermission by remember {
        mutableStateOf(areNotificationsAllowed(context))
    }

    // Refresh notification status in real time whenever the user returns from phone settings
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME || event == Lifecycle.Event.ON_START) {
                hasSystemPermission = areNotificationsAllowed(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Also refresh when window regains focus (e.g., split-screen or system dialog dismissal)
    LaunchedEffect(windowInfo.isWindowFocused) {
        if (windowInfo.isWindowFocused) {
            hasSystemPermission = areNotificationsAllowed(context)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        hasSystemPermission = isGranted && areNotificationsAllowed(context)
        if (hasSystemPermission) {
            viewModel.updateNotificationSettings(settings.copy(enabled = true, hasAskedPermission = true))
        } else {
            val friendly = ErrorManager.mapError("notification-permission-denied", "notification_settings")
            scope.launch {
                snackbarHostState.showSnackbar(friendly.message, duration = SnackbarDuration.Short)
            }
        }
    }

    Scaffold(
        containerColor = colors.bg,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = colors.inverseSurface,
                    contentColor = colors.onInverseSurface,
                    actionColor = colors.inverseAccent
                )
            }
        },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Lecture reminders",
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.text
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("notif_settings_back")) {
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            AnimatedVisibility(
                visible = !hasSystemPermission,
                enter = expandVertically(tween(if (reducedMotion) 0 else 220)) + fadeIn(tween(if (reducedMotion) 0 else 180)),
                exit = shrinkVertically(tween(if (reducedMotion) 0 else 220)) + fadeOut(tween(if (reducedMotion) 0 else 160))
            ) {
                Surface(
                    shape = RoundedCornerShape(AppRadius.card),
                    color = colors.warningSoft,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("notif_permission_warning_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.NotificationsOff,
                                contentDescription = null,
                                tint = colors.warning,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Notifications are turned off",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.warning
                            )
                        }
                        Text(
                            text = "You can turn notifications on in your phone settings to get lecture reminders.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.warning
                        )
                        OutlinedButton(
                            onClick = {
                                val notifIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                }
                                val appDetailsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.fromParts("package", context.packageName, null)
                                }
                                try {
                                    context.startActivity(notifIntent)
                                } catch (_: Exception) {
                                    try {
                                        context.startActivity(appDetailsIntent)
                                    } catch (_: Exception) {}
                                }
                            },
                            shape = RoundedCornerShape(AppRadius.input),
                            border = BorderStroke(1.dp, colors.warning),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Open phone settings", color = colors.warning)
                        }
                    }
                }
            }

            // Main reminder toggle card
            Surface(
                shape = RoundedCornerShape(AppRadius.card),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Before each lecture",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.text
                            )
                            Text(
                                text = "Get notified before class starts",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted
                            )
                        }
                        SlowInSlowOutSwitch(
                            checked = settings.enabled,
                            onCheckedChange = { enable ->
                                if (enable && !hasSystemPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    viewModel.updateNotificationSettings(settings.copy(enabled = enable))
                                }
                            },
                            reducedMotion = reducedMotion,
                            modifier = Modifier.testTag("notif_enabled_switch")
                        )
                    }

                    HorizontalDivider(thickness = 1.dp, color = colors.line)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Remind me before class",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.text
                        )
                        val leadOptions = listOf(5, 10, 15, 30)
                        val chipColorSpec = if (reducedMotion) {
                            tween<Color>(durationMillis = 0)
                        } else {
                            tween<Color>(durationMillis = 360, easing = SlowInSlowOutEasing)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            leadOptions.forEach { mins ->
                                val isSel = settings.leadMinutes == mins
                                val chipBg by animateColorAsState(
                                    targetValue = if (isSel) colors.primary else colors.surface,
                                    animationSpec = chipColorSpec,
                                    label = "lead_chip_bg_$mins"
                                )
                                val chipText by animateColorAsState(
                                    targetValue = if (isSel) colors.onPrimary else colors.text,
                                    animationSpec = chipColorSpec,
                                    label = "lead_chip_text_$mins"
                                )
                                Surface(
                                    shape = RoundedCornerShape(AppRadius.chip),
                                    color = chipBg,
                                    border = if (isSel) null else BorderStroke(1.dp, colors.line),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(AppRadius.chip))
                                        .clickable(role = Role.RadioButton) {
                                            viewModel.updateNotificationSettings(settings.copy(leadMinutes = mins))
                                        }
                                        .semantics { selected = isSel }
                                        .testTag("lead_minutes_$mins")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "$mins min",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Medium,
                                            color = chipText
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(thickness = 1.dp, color = colors.line)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Timetable update alerts",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.text
                            )
                            Text(
                                text = "Notify when a new timetable version is published",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted
                            )
                        }
                        SlowInSlowOutSwitch(
                            checked = settings.timetableUpdatesAlert,
                            onCheckedChange = { enabled ->
                                viewModel.updateNotificationSettings(settings.copy(timetableUpdatesAlert = enabled))
                            },
                            reducedMotion = reducedMotion,
                            modifier = Modifier.testTag("notif_timetable_updates_switch")
                        )
                    }

                    HorizontalDivider(thickness = 1.dp, color = colors.line)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Morning summary",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.text
                            )
                            Text(
                                text = "Daily overview at ${settings.morningSummaryTime}",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted
                            )
                        }
                        SlowInSlowOutSwitch(
                            checked = settings.morningSummaryEnabled,
                            onCheckedChange = { enabled ->
                                viewModel.updateNotificationSettings(settings.copy(morningSummaryEnabled = enabled))
                            },
                            reducedMotion = reducedMotion,
                            modifier = Modifier.testTag("notif_morning_summary_switch")
                        )
                    }
                }
            }
        }
    }
}

/**
 * Custom Material 3 styled toggle switch driven by a pronounced Slow In, Slow Out
 * (ease-in-out cubic bezier) motion curve for thumb glide, size transition, and track/thumb colors.
 */
@Composable
private fun SlowInSlowOutSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val duration = if (reducedMotion) 0 else SLOW_IN_OUT_DURATION_MS
    val floatSpec = tween<Float>(durationMillis = duration, easing = SlowInSlowOutEasing)
    val colorSpec = tween<Color>(durationMillis = duration, easing = SlowInSlowOutEasing)

    val progress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = floatSpec,
        label = "slow_in_out_switch_progress"
    )
    val trackColor by animateColorAsState(
        targetValue = if (checked) colors.primary else colors.switchOffTrack,
        animationSpec = colorSpec,
        label = "slow_in_out_switch_track_color"
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) colors.onPrimary else colors.surface,
        animationSpec = colorSpec,
        label = "slow_in_out_switch_thumb_color"
    )
    val borderColor by animateColorAsState(
        targetValue = if (checked) colors.primary else colors.outlineBorder,
        animationSpec = colorSpec,
        label = "slow_in_out_switch_border_color"
    )

    val trackWidth = 52.dp
    val trackHeight = 32.dp
    val thumbHeight = lerp(18.dp, 24.dp, progress)
    // Gentle mid-glide elongation peaks at 50% progress where velocity is highest
    val velocityStretch = if (reducedMotion) 0.dp else 5.dp * sin(progress * PI).toFloat()
    val thumbWidth = thumbHeight + velocityStretch

    // Center-aligned travel path from left resting padding to right resting padding
    val startCenterX = 16.dp
    val endCenterX = trackWidth - 16.dp
    val thumbCenterX = lerp(startCenterX, endCenterX, progress)
    val thumbOffsetX = thumbCenterX - (thumbWidth / 2)

    val interactionSource = remember { MutableInteractionSource() }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .toggleable(
                value = checked,
                interactionSource = interactionSource,
                indication = ripple(bounded = false, radius = 24.dp),
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
    ) {
        Box(
            modifier = Modifier
                .size(width = trackWidth, height = trackHeight)
                .clip(CircleShape)
                .background(trackColor)
                .border(width = 1.5.dp, color = borderColor, shape = CircleShape),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = thumbOffsetX)
                    .size(width = thumbWidth, height = thumbHeight)
                    .shadow(elevation = 2.dp, shape = CircleShape, clip = false)
                    .clip(CircleShape)
                    .background(thumbColor)
            )
        }
    }
}

private fun areNotificationsAllowed(context: Context): Boolean {
    val hasRuntimePermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    } else {
        true
    }
    return hasRuntimePermission && NotificationManagerCompat.from(context).areNotificationsEnabled()
}
