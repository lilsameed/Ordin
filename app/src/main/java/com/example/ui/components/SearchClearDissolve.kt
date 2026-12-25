package com.example.ui.components

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

private const val DISSOLVE_DURATION_MS = 320

private data class DissolveParticle(
    val xFraction: Float,
    val yFraction: Float,
    val driftX: Float,
    val driftY: Float,
    val radiusDp: Float,
    val startDelay: Float,
    val seed: Int
)

/**
 * Coordinates the dissolve animation played when the user taps a search bar's clear button.
 * The real query is cleared right away for snappy list updates while the ghost text smoothly
 * blurs, fades, and drifts away into soft dissolving particles.
 */
@Stable
class DissolveClearState(
    private val scope: CoroutineScope,
    private val onQueryChange: (String) -> Unit
) {
    private val progressAnim = Animatable(0f)
    private var dissolveJob: Job? = null

    var dissolvingText by mutableStateOf<String?>(null)
        private set

    val progress: Float
        get() = progressAnim.value

    val isDissolving: Boolean
        get() = dissolvingText != null

    val placeholderAlpha: Float
        get() = if (isDissolving) {
            ((progress - 0.15f) / 0.85f).coerceIn(0f, 1f)
        } else {
            1f
        }

    fun clearWithDissolve(currentQuery: String, onAfterTrigger: () -> Unit = {}) {
        if (currentQuery.isEmpty() || isDissolving) return

        dissolveJob?.cancel()
        dissolvingText = currentQuery
        onQueryChange("")
        onAfterTrigger()

        dissolveJob = scope.launch {
            try {
                progressAnim.snapTo(0f)
                progressAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = DISSOLVE_DURATION_MS,
                        easing = FastOutSlowInEasing
                    )
                )
            } finally {
                dissolvingText = null
                progressAnim.snapTo(0f)
            }
        }
    }

    fun cancelDissolve() {
        if (!isDissolving) return
        dissolveJob?.cancel()
        dissolveJob = null
        dissolvingText = null
    }
}

@Composable
fun rememberDissolveClearState(
    query: String,
    onQueryChange: (String) -> Unit
): DissolveClearState {
    val scope = rememberCoroutineScope()
    val state = remember(scope, onQueryChange) {
        DissolveClearState(scope = scope, onQueryChange = onQueryChange)
    }
    LaunchedEffect(query) {
        if (query.isNotEmpty() && state.isDissolving) {
            state.cancelDissolve()
        }
    }
    return state
}

/**
 * Renders the fading, softening, drifting text and subtle floating particles over the
 * exact bounds of the search input while clearing.
 */
@Composable
fun DissolvingTextOverlay(
    text: String,
    progress: Float,
    textStyle: TextStyle,
    textColor: Color,
    modifier: Modifier = Modifier
) {
    var textWidthPx by remember(text) { mutableFloatStateOf(0f) }
    var textHeightPx by remember(text) { mutableFloatStateOf(0f) }

    val particles = remember(text) {
        val rng = Random(text.hashCode())
        val count = (text.length * 3).coerceIn(14, 34)
        List(count) { idx ->
            DissolveParticle(
                xFraction = rng.nextFloat(),
                yFraction = 0.2f + rng.nextFloat() * 0.6f,
                driftX = (rng.nextFloat() - 0.35f) * 18f,
                driftY = -(4f + rng.nextFloat() * 14f),
                radiusDp = 1.0f + rng.nextFloat() * 1.4f,
                startDelay = rng.nextFloat() * 0.25f,
                seed = idx
            )
        }
    }

    val clamped = progress.coerceIn(0f, 1f)

    Box(modifier = modifier) {
        Text(
            text = text,
            style = textStyle,
            color = textColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            onTextLayout = { layout ->
                textWidthPx = layout.size.width.toFloat()
                textHeightPx = layout.size.height.toFloat()
            },
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val fade = (1f - clamped * 1.25f).coerceIn(0f, 1f)
                    alpha = fade
                    scaleX = 1f - 0.03f * clamped
                    scaleY = 1f - 0.08f * clamped
                    translationY = -2.dp.toPx() * clamped
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && clamped > 0.02f) {
                        val blurPx = (7f * clamped).dp.toPx().coerceAtLeast(0.5f)
                        renderEffect = RenderEffect.createBlurEffect(
                            blurPx,
                            blurPx,
                            Shader.TileMode.DECAL
                        ).asComposeRenderEffect()
                    }
                }
        )

        if (textWidthPx > 0f && textHeightPx > 0f && clamped > 0.02f) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val maxX = textWidthPx.coerceAtMost(size.width)
                val baseY = (size.height - textHeightPx) / 2f
                particles.forEach { p ->
                    val localT = ((clamped - p.startDelay) / (1f - p.startDelay)).coerceIn(0f, 1f)
                    if (localT <= 0f || localT >= 1f) return@forEach
                    val particleAlpha = (sin(localT * PI).toFloat() * 0.65f * (1f - localT * 0.35f))
                        .coerceIn(0f, 1f)
                    val cx = p.xFraction * maxX + p.driftX.dp.toPx() * localT
                    val cy = baseY + p.yFraction * textHeightPx + p.driftY.dp.toPx() * localT
                    val radius = (p.radiusDp * (1f - localT * 0.45f)).dp.toPx()
                    drawCircle(
                        color = textColor.copy(alpha = particleAlpha),
                        radius = radius,
                        center = Offset(cx, cy)
                    )
                }
            }
        }
    }
}

/**
 * Animated clear (`×`) button that gracefully scales and fades in/out with search input.
 */
@Composable
fun SearchClearButton(
    visible: Boolean,
    iconSize: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppTheme.colors
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.75f),
        exit = fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.65f)
    ) {
        IconButton(
            onClick = onClick,
            modifier = modifier
        ) {
            Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = "Clear search",
                tint = colors.muted,
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

/**
 * Reusable Material 3 search bar with a dissolve-on-clear animation when tapping the cross button.
 */
@Composable
fun DissolveSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    inputTestTag: String? = null,
    clearTestTag: String? = null,
    clearFocusOnClear: Boolean = false
) {
    val colors = AppTheme.colors
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val interactionSource = remember { MutableInteractionSource() }
    var isFocused by remember { mutableStateOf(false) }

    val dissolveState = rememberDissolveClearState(
        query = value,
        onQueryChange = onValueChange
    )
    val textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.text)

    Surface(
        shape = RoundedCornerShape(AppRadius.input),
        color = colors.surface,
        border = BorderStroke(
            width = if (isFocused) 1.5.dp else 1.dp,
            color = if (isFocused) colors.primary else colors.outlineBorder
        ),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                focusRequester.requestFocus()
                keyboardController?.show()
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = colors.muted,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = textStyle,
                        color = colors.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer {
                            alpha = dissolveState.placeholderAlpha
                        }
                    )
                }

                dissolveState.dissolvingText?.let { dissolving ->
                    DissolvingTextOverlay(
                        text = dissolving,
                        progress = dissolveState.progress,
                        textStyle = textStyle,
                        textColor = colors.text,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                BasicTextField(
                    value = value,
                    onValueChange = { next ->
                        if (next.isNotEmpty() && dissolveState.isDissolving) {
                            dissolveState.cancelDissolve()
                        }
                        onValueChange(next)
                    },
                    singleLine = true,
                    textStyle = textStyle,
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { isFocused = it.isFocused }
                        .then(
                            if (inputTestTag != null) Modifier.testTag(inputTestTag) else Modifier
                        )
                        .semantics { contentDescription = placeholder }
                )
            }

            SearchClearButton(
                visible = value.isNotEmpty(),
                iconSize = 20.dp,
                onClick = {
                    dissolveState.clearWithDissolve(value) {
                        if (clearFocusOnClear) {
                            keyboardController?.hide()
                            focusManager.clearFocus()
                        }
                    }
                },
                modifier = if (clearTestTag != null) Modifier.testTag(clearTestTag) else Modifier
            )
        }
    }
}
