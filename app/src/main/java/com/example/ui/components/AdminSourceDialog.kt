package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.config.AppConfig
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme

@Composable
fun AdminSourceDialog(
    initialUrl: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    val colors = AppTheme.colors
    var urlInput by remember { mutableStateOf(initialUrl) }
    val convertedUrl = remember(urlInput) { AppConfig.normalizeSourceUrl(urlInput) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("admin_source_dialog"),
            shape = RoundedCornerShape(AppRadius.card),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.AdminPanelSettings,
                            contentDescription = null,
                            tint = colors.iconTileIcon,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Timetable source link",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.text
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Close",
                            tint = colors.muted,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Paste a new Google Sheet or Google Drive link when the university publishes an updated timetable.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted
                )

                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("Sheet or Drive link") },
                    placeholder = { Text("https://docs.google.com/spreadsheets/d/...", color = colors.muted) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_url_input"),
                    shape = RoundedCornerShape(AppRadius.input),
                    singleLine = false,
                    maxLines = 3,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.primary,
                        unfocusedBorderColor = colors.outlineBorder,
                        focusedLabelColor = colors.primary,
                        unfocusedLabelColor = colors.muted,
                        cursorColor = colors.primary,
                        focusedTextColor = colors.text,
                        unfocusedTextColor = colors.text
                    )
                )

                if (convertedUrl.isNotBlank() && convertedUrl != urlInput) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        color = colors.surface2,
                        border = BorderStroke(1.dp, colors.line),
                        shape = RoundedCornerShape(AppRadius.input),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "Converted download link",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.accentText
                            )
                            Text(
                                text = convertedUrl,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            urlInput = ""
                            onSave("")
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Reset to default", color = colors.primary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { onSave(urlInput) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("save_admin_url_button"),
                        shape = RoundedCornerShape(AppRadius.input),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        )
                    ) {
                        Text("Save and sync", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}
