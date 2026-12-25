package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import kotlinx.coroutines.launch

private const val HOLD_TO_DELETE_DURATION_MS = 1800

/**
 * Destructive Delete Account button with animated press-and-hold fill effect
 * and haptic feedback before triggering [onHoldConfirmed].
 */
@Composable
fun HoldToDeleteButton(
    enabled: Boolean,
    isLoading: Boolean,
    onHoldConfirmed: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val progress = remember { Animatable(0f) }
    var isHolding by remember { mutableStateOf(false) }

    val latestEnabled by rememberUpdatedState(enabled && !isLoading)
    val latestOnConfirmed by rememberUpdatedState(onHoldConfirmed)

    Surface(
        shape = RoundedCornerShape(AppRadius.input),
        color = colors.dangerSoft.copy(alpha = if (enabled && !isLoading) 1f else 0.5f),
        border = BorderStroke(
            width = 1.dp,
            color = colors.danger.copy(alpha = if (isHolding) 0.85f else 0.35f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(AppRadius.input))
            .semantics {
                role = Role.Button
                contentDescription = "Delete Account"
                customActions = listOf(
                    CustomAccessibilityAction("Delete Account") {
                        if (latestEnabled) latestOnConfirmed()
                        true
                    }
                )
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!latestEnabled) return@awaitEachGesture

                    isHolding = true
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)

                    val fillJob = scope.launch {
                        progress.snapTo(0f)
                        progress.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(
                                durationMillis = HOLD_TO_DELETE_DURATION_MS,
                                easing = LinearEasing
                            )
                        )
                        if (isHolding && progress.value >= 0.99f) {
                            isHolding = false
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            progress.snapTo(0f)
                            latestOnConfirmed()
                        }
                    }

                    val up = waitForUpOrCancellation()
                    down.consume()
                    if (up != null || fillJob.isActive) {
                        val wasIncomplete = progress.value < 0.99f
                        fillJob.cancel()
                        isHolding = false
                        if (wasIncomplete) {
                            scope.launch {
                                progress.animateTo(0f, tween(durationMillis = 180))
                            }
                        }
                    }
                }
            }
            .testTag("account_delete_button")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Animated left-to-right danger progress fill while holding
            if (progress.value > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(progress.value.coerceIn(0f, 1f))
                        .background(colors.danger)
                )
            }

            val contentColor = if (progress.value > 0.45f) colors.onPrimary else colors.danger

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        color = colors.danger,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Deleting account...",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.danger
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isHolding) "Keep holding..." else "Delete Account",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = contentColor
                    )
                }
            }
        }
    }
}
