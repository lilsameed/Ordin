package com.example.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.storage.AppUpdateInfo
import com.example.storage.AppUpdateUiState
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme

/**
 * Compact Home screen card that displays:
 * - Background APK download progress when downloading
 * - Persistent "Update available" card with an Update button after choosing "Later"
 * - Download failure card with a Retry button if the download fails
 */
@Composable
fun AppUpdateHomeCard(
    state: AppUpdateUiState,
    onUpdateClick: () -> Unit,
    onRetryClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors

    when (state) {
        is AppUpdateUiState.Downloading -> {
            Surface(
                shape = RoundedCornerShape(AppRadius.card),
                color = colors.surface,
                border = BorderStroke(1.dp, colors.line),
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("home_update_downloading_card")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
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
                            Text(
                                text = "${stringResource(R.string.update_downloading_title)} (${state.info.tagName})",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        state.progressPercent?.let { pct ->
                            Text(
                                text = "$pct%",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.muted
                            )
                        }
                    }

                    val progress = state.progressPercent?.let { (it / 100f).coerceIn(0f, 1f) }
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            color = colors.primary,
                            trackColor = colors.line,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .testTag("home_update_progress_bar")
                        )
                    } else {
                        LinearProgressIndicator(
                            color = colors.primary,
                            trackColor = colors.line,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .testTag("home_update_progress_bar")
                        )
                    }
                }
            }
        }

        is AppUpdateUiState.Ready -> {
            if (!state.showDialog) {
                Surface(
                    shape = RoundedCornerShape(AppRadius.card),
                    color = colors.highlightBg,
                    border = BorderStroke(1.dp, colors.highlightBorder),
                    modifier = modifier
                        .fillMaxWidth()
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
                            imageVector = Icons.Outlined.SystemUpdate,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.update_card_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = state.info.notes.lineSequence().firstOrNull { it.isNotBlank() }?.trim()
                                    ?: "Ordin ${state.info.tagName} is ready to install.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = onUpdateClick,
                            shape = RoundedCornerShape(AppRadius.input),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primary,
                                contentColor = colors.onPrimary
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("home_update_button")
                        ) {
                            Text(
                                text = stringResource(R.string.update_card_action),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }

        is AppUpdateUiState.Failed -> {
            if (state.info != null) {
                Surface(
                    shape = RoundedCornerShape(AppRadius.card),
                    color = colors.surface,
                    border = BorderStroke(1.dp, colors.line),
                    modifier = modifier
                        .fillMaxWidth()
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

@Composable
fun AppUpdateReadyDialog(
    info: AppUpdateInfo,
    onUpdateNow: () -> Unit,
    onLater: () -> Unit
) {
    val colors = AppTheme.colors
    AlertDialog(
        onDismissRequest = onLater,
        containerColor = colors.surface,
        shape = RoundedCornerShape(AppRadius.card),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.update_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.text
                )
                Text(
                    text = info.tagName,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.muted
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = info.notes.ifBlank {
                        stringResource(R.string.update_dialog_default_notes)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )
            }
        },
        confirmButton = {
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
                    text = stringResource(R.string.update_dialog_confirm),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        },
        dismissButton = {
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
        }
    )
}
