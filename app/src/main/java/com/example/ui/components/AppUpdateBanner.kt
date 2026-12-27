package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.InstallMobile
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.storage.AppUpdateRepository
import com.example.storage.AppUpdateUiState
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme

/**
 * Compact Home screen card that displays:
 * - Background APK download progress (% + MB / MB + Cancel) when minimized or running
 * - Persistent "Update available" / "Update ready to install" card after choosing "Later"
 * - Download failure card with a Retry button if the download failed
 */
@Composable
fun AppUpdateHomeCard(
    state: AppUpdateUiState,
    onOpenDialog: () -> Unit,
    onUpdateClick: () -> Unit,
    onCancelDownloadClick: () -> Unit,
    onRetryClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors

    when (state) {
        is AppUpdateUiState.Downloading -> {
            val animatedProgress by animateFloatAsState(
                targetValue = (state.progressPercent / 100f).coerceIn(0f, 1f),
                animationSpec = tween(durationMillis = 220),
                label = "home_update_progress"
            )
            Surface(
                shape = RoundedCornerShape(AppRadius.card),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenDialog)
                    .testTag("home_update_downloading_card")
            ) {
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.SystemUpdate,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = if (state.verifying) {
                                        stringResource(R.string.update_verifying_title)
                                    } else {
                                        "${stringResource(R.string.update_downloading_title)} v${state.info.latestVersionName}"
                                    },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subtitle = if (state.verifying) {
                                    "Checking file integrity"
                                } else {
                                    val downMb = AppUpdateRepository.formatMegabytes(state.downloadedBytes)
                                    val totalMb = AppUpdateRepository.formatMegabytes(state.totalBytes)
                                    val speedLabel = AppUpdateRepository.formatSpeed(state.speedBytesPerSec)
                                    if (speedLabel.isNotBlank()) {
                                        "${state.progressPercent}% · $downMb / $totalMb · $speedLabel"
                                    } else {
                                        "${state.progressPercent}% · $downMb / $totalMb"
                                    }
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (!state.verifying) {
                            IconButton(
                                onClick = onCancelDownloadClick,
                                modifier = Modifier.testTag("home_update_cancel_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = stringResource(R.string.update_dialog_cancel),
                                    tint = colors.muted,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    if (state.verifying) {
                        LinearProgressIndicator(
                            color = colors.primary,
                            trackColor = colors.line,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 8.dp)
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .testTag("home_update_progress_bar")
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            color = colors.primary,
                            trackColor = colors.line,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 8.dp)
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .testTag("home_update_progress_bar")
                        )
                    }
                }
            }
        }

        is AppUpdateUiState.Available -> {
            if (!state.showDialog) {
                val isReadyToInstall = !state.verifiedApkPath.isNullOrBlank()
                val sizeLabel = AppUpdateRepository.formatMegabytes(state.info.fileSizeBytes)
                Surface(
                    shape = RoundedCornerShape(AppRadius.card),
                    color = colors.highlightBg,
                    border = BorderStroke(1.dp, colors.highlightBorder),
                    modifier = modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenDialog)
                        .testTag("home_update_available_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (isReadyToInstall) {
                                Icons.Outlined.InstallMobile
                            } else {
                                Icons.Outlined.SystemUpdate
                            },
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    if (isReadyToInstall) R.string.update_card_ready_title else R.string.update_card_title
                                ),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Ordin v${state.info.latestVersionName} · $sizeLabel",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = onUpdateClick,
                            shape = RoundedCornerShape(AppRadius.input),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primary,
                                contentColor = colors.onPrimary
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("home_update_button")
                        ) {
                            Text(
                                text = stringResource(
                                    if (isReadyToInstall) R.string.update_dialog_install else R.string.update_card_action
                                ),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }

        is AppUpdateUiState.Failed -> {
            if (state.info != null && !state.showDialog) {
                Surface(
                    shape = RoundedCornerShape(AppRadius.card),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenDialog)
                        .testTag("home_update_failed_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = colors.danger,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.update_download_failed_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onRetryClick,
                            shape = RoundedCornerShape(AppRadius.input),
                            border = BorderStroke(1.dp, colors.outlineBorder),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("home_update_retry_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Refresh,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.update_retry),
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.text
                            )
                        }
                    }
                }
            }
        }

        AppUpdateUiState.Idle,
        AppUpdateUiState.Checking -> Unit
    }
}

/**
 * Polished modal dialog that smoothly animates between:
 * - Available (current -> new version, file size, release notes, Update Now / Install + Later)
 * - Downloading (percentage, downloaded/total MB, linear progress bar, Cancel + Hide to background)
 * - Failed (clear explanation, Retry + Later)
 */
@Composable
fun AppUpdateModalDialog(
    state: AppUpdateUiState,
    currentVersionName: String,
    onUpdateNow: () -> Unit,
    onLater: () -> Unit,
    onCancelDownload: () -> Unit,
    onMinimizeDownloading: () -> Unit,
    onRetry: () -> Unit
) {
    val shouldDisplay = when (state) {
        is AppUpdateUiState.Available -> state.showDialog
        is AppUpdateUiState.Downloading -> state.showDialog
        is AppUpdateUiState.Failed -> state.showDialog && state.info != null
        else -> false
    }
    if (!shouldDisplay) return

    val colors = AppTheme.colors
    val dismissAction: () -> Unit = when (state) {
        is AppUpdateUiState.Downloading -> onMinimizeDownloading
        else -> onLater
    }

    Dialog(
        onDismissRequest = dismissAction,
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = state !is AppUpdateUiState.Downloading)
    ) {
        Surface(
            shape = RoundedCornerShape(AppRadius.card),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("app_update_modal_dialog")
        ) {
            AnimatedContent(
                targetState = state,
                transitionSpec = {
                    fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(160))
                },
                contentKey = { uiState ->
                    when (uiState) {
                        is AppUpdateUiState.Available -> "available_${!uiState.verifiedApkPath.isNullOrBlank()}"
                        is AppUpdateUiState.Downloading -> "downloading"
                        is AppUpdateUiState.Failed -> "failed"
                        else -> "other"
                    }
                },
                label = "app_update_dialog_transition"
            ) { currentState ->
                when (currentState) {
                    is AppUpdateUiState.Available -> {
                        val info = currentState.info
                        val isReady = !currentState.verifiedApkPath.isNullOrBlank()
                        val sizeLabel = AppUpdateRepository.formatMegabytes(info.fileSizeBytes)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = colors.highlightBg,
                                    border = BorderStroke(1.dp, colors.highlightBorder),
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = if (isReady) {
                                                Icons.Outlined.InstallMobile
                                            } else {
                                                Icons.Outlined.SystemUpdate
                                            },
                                            contentDescription = null,
                                            tint = colors.primary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = stringResource(
                                            if (isReady) R.string.update_card_ready_title else R.string.update_dialog_title
                                        ),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = colors.text
                                    )
                                    Text(
                                        text = sizeLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.muted
                                    )
                                }
                            }

                            // Current -> New version summary chip row
                            Surface(
                                shape = RoundedCornerShape(AppRadius.input),
                                color = colors.highlightBg,
                                border = BorderStroke(1.dp, colors.highlightBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "v$currentVersionName",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = colors.muted
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.ArrowForward,
                                        contentDescription = null,
                                        tint = colors.muted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "v${info.latestVersionName}",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.text
                                    )
                                }
                            }

                            // Release notes
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "What's new",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.text
                                )
                                Text(
                                    text = info.notes.ifBlank {
                                        stringResource(R.string.update_dialog_default_notes)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.muted
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = onLater,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("update_dialog_later_button")
                                ) {
                                    Text(
                                        text = stringResource(R.string.update_dialog_later),
                                        color = colors.primary
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Button(
                                    onClick = onUpdateNow,
                                    shape = RoundedCornerShape(AppRadius.input),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.primary,
                                        contentColor = colors.onPrimary
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("update_dialog_update_now_button")
                                ) {
                                    Text(
                                        text = stringResource(
                                            if (isReady) R.string.update_dialog_install else R.string.update_dialog_confirm
                                        ),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }
                    }

                    is AppUpdateUiState.Downloading -> {
                        val animatedProgress by animateFloatAsState(
                            targetValue = (currentState.progressPercent / 100f).coerceIn(0f, 1f),
                            animationSpec = tween(durationMillis = 220),
                            label = "dialog_update_progress"
                        )
                        val downMb = AppUpdateRepository.formatMegabytes(currentState.downloadedBytes)
                        val totalMb = AppUpdateRepository.formatMegabytes(currentState.totalBytes)
                        val speedLabel = AppUpdateRepository.formatSpeed(currentState.speedBytesPerSec)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = colors.highlightBg,
                                    border = BorderStroke(1.dp, colors.highlightBorder),
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.SystemUpdate,
                                            contentDescription = null,
                                            tint = colors.primary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = stringResource(
                                            if (currentState.verifying) {
                                                R.string.update_verifying_title
                                            } else {
                                                R.string.update_downloading_title
                                            }
                                        ),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = colors.text
                                    )
                                    Text(
                                        text = "Ordin v${currentState.info.latestVersionName}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.muted
                                    )
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val detailLabel = when {
                                        currentState.verifying -> "Verifying SHA-256 checksum"
                                        speedLabel.isNotBlank() -> "$downMb / $totalMb · $speedLabel"
                                        else -> "$downMb / $totalMb"
                                    }
                                    Text(
                                        text = detailLabel,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.text
                                    )
                                    Text(
                                        text = "${currentState.progressPercent}%",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.primary
                                    )
                                }

                                if (currentState.verifying) {
                                    LinearProgressIndicator(
                                        color = colors.primary,
                                        trackColor = colors.line,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .testTag("update_dialog_progress_bar")
                                    )
                                } else {
                                    LinearProgressIndicator(
                                        progress = { animatedProgress },
                                        color = colors.primary,
                                        trackColor = colors.line,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .testTag("update_dialog_progress_bar")
                                    )
                                }

                                Text(
                                    text = "The download continues in the background if you switch apps.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.muted
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = onMinimizeDownloading,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("update_dialog_hide_button")
                                ) {
                                    Text(
                                        text = "Hide",
                                        color = colors.muted
                                    )
                                }
                                if (!currentState.verifying) {
                                    Spacer(modifier = Modifier.width(8.dp))
                                    OutlinedButton(
                                        onClick = onCancelDownload,
                                        shape = RoundedCornerShape(AppRadius.input),
                                        border = BorderStroke(1.dp, colors.outlineBorder),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("update_dialog_cancel_button")
                                    ) {
                                        Text(
                                            text = stringResource(R.string.update_dialog_cancel),
                                            color = colors.text
                                        )
                                    }
                                }
                            }
                        }
                    }

                    is AppUpdateUiState.Failed -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ErrorOutline,
                                    contentDescription = null,
                                    tint = colors.danger,
                                    modifier = Modifier.size(28.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = stringResource(R.string.update_download_failed_title),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = colors.text
                                    )
                                    currentState.info?.let { info ->
                                        Text(
                                            text = "Ordin v${info.latestVersionName}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.muted
                                        )
                                    }
                                }
                            }

                            Text(
                                text = currentState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.muted
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = onLater,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("update_dialog_failed_later_button")
                                ) {
                                    Text(
                                        text = stringResource(R.string.update_dialog_later),
                                        color = colors.primary
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Button(
                                    onClick = onRetry,
                                    shape = RoundedCornerShape(AppRadius.input),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.primary,
                                        contentColor = colors.onPrimary
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("update_dialog_retry_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.update_retry),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }
                    }

                    else -> Unit
                }
            }
        }
    }
}

/**
 * Short explanation shown before redirecting the user to Android's
 * "Install unknown apps" settings screen for Ordin.
 */
@Composable
fun InstallPermissionExplanationDialog(
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = AppTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        shape = RoundedCornerShape(AppRadius.card),
        icon = {
            Icon(
                imageVector = Icons.Outlined.Security,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = stringResource(R.string.update_permission_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.text
            )
        },
        text = {
            Text(
                text = stringResource(R.string.update_permission_body),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted
            )
        },
        confirmButton = {
            Button(
                onClick = onOpenSettings,
                shape = RoundedCornerShape(AppRadius.input),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("install_permission_open_settings_button")
            ) {
                Text(
                    text = stringResource(R.string.update_permission_open_settings),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("install_permission_dismiss_button")
            ) {
                Text(
                    text = stringResource(R.string.update_dialog_later),
                    color = colors.primary
                )
            }
        }
    )
}

/**
 * Short explanation shown on Android 13+ before requesting POST_NOTIFICATIONS,
 * so users know notifications are used for new releases and download progress.
 */
@Composable
fun NotificationPermissionExplanationDialog(
    onAllow: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = AppTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        shape = RoundedCornerShape(AppRadius.card),
        icon = {
            Icon(
                imageVector = Icons.Outlined.Notifications,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = stringResource(R.string.update_notif_permission_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.text
            )
        },
        text = {
            Text(
                text = stringResource(R.string.update_notif_permission_body),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted
            )
        },
        confirmButton = {
            Button(
                onClick = onAllow,
                shape = RoundedCornerShape(AppRadius.input),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("notif_permission_allow_button")
            ) {
                Text(
                    text = stringResource(R.string.update_notif_permission_allow),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("notif_permission_not_now_button")
            ) {
                Text(
                    text = stringResource(R.string.update_notif_permission_not_now),
                    color = colors.primary
                )
            }
        }
    )
}
