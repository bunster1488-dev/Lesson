package app.lesson.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import android.view.HapticFeedbackConstants
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collect

/** Material-style tactile press: brief compression, rounded-corner change, and one light haptic. */
@Composable
fun Modifier.lessonPressFeedback(
    interactionSource: MutableInteractionSource,
    reducedMotion: Boolean = false,
    enabled: Boolean = true,
): Modifier {
    val haptics = LocalLessonHaptics.current
    val view = LocalView.current
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (enabled && pressed && !reducedMotion) 0.98f else 1f,
        animationSpec = if (reducedMotion) snap() else tween(
            durationMillis = if (pressed) 100 else 150,
            easing = FastOutSlowInEasing,
        ),
        label = "lesson-button-press",
    )
    LaunchedEffect(interactionSource, enabled, haptics) {
        if (!enabled || !haptics) return@LaunchedEffect
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Press) {
                view.performHapticFeedback(
                    if (android.os.Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK
                    else HapticFeedbackConstants.KEYBOARD_TAP,
                )
            }
        }
    }
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

@Composable
fun lessonPressedCornerRadius(
    interactionSource: MutableInteractionSource,
    resting: Dp,
    reducedMotion: Boolean = false,
    pressReduction: Dp = 3.dp,
): Dp {
    val pressed by interactionSource.collectIsPressedAsState()
    val radius by animateDpAsState(
        targetValue = if (pressed && !reducedMotion) (resting - pressReduction).coerceAtLeast(6.dp) else resting,
        animationSpec = if (reducedMotion) snap() else tween(
            durationMillis = if (pressed) 100 else 150,
            easing = FastOutSlowInEasing,
        ),
        label = "lesson-button-corner-press",
    )
    return radius
}

/**
 * A bounded local highlight for the same shared press source as lessonPressFeedback. The brush, stroke
 * and rounded geometry are size/theme cached. Only alpha is read during draw; pressing never
 * invalidates the brush cache or requires a shader/backdrop buffer. Reduced motion keeps the
 * static material edge while disabling press-driven light variation.
 */
@Composable
fun Modifier.lessonReflectiveEdge(
    interactionSource: MutableInteractionSource,
    reducedMotion: Boolean = false,
    cornerRadiusDp: Float = 24f,
    enabled: Boolean = true,
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val light = animateFloatAsState(
        targetValue = when {
            !enabled -> 0f
            pressed && !reducedMotion -> 1f
            else -> 0.68f
        },
        animationSpec = if (reducedMotion || !enabled) snap() else spring(
            dampingRatio = 0.8f,
            stiffness = 700f,
            visibilityThreshold = 0.001f,
        ),
        label = "lesson-local-reflection",
    )
    val highlight = MaterialTheme.colorScheme.onSurface
    val edge = MaterialTheme.colorScheme.outlineVariant
    return drawWithCache {
        val width = 0.8.dp.toPx()
        val inset = width / 2f
        val stroke = Stroke(width)
        val extent = Size((size.width - width).coerceAtLeast(0f), (size.height - width).coerceAtLeast(0f))
        val radius = CornerRadius(
            (cornerRadiusDp.coerceAtLeast(0f).dp.toPx() - inset)
                .coerceAtLeast(0f).coerceAtMost(extent.minDimension / 2f),
        )
        val reflection = Brush.linearGradient(
            colors = listOf(highlight.copy(alpha = 0.19f), edge.copy(alpha = 0.24f), Color.Transparent),
            start = Offset.Zero,
            end = Offset(size.width * 0.65f, size.height),
        )
        onDrawWithContent {
            drawContent()
            drawRoundRect(
                brush = reflection,
                topLeft = Offset(inset, inset),
                size = extent,
                cornerRadius = radius,
                style = stroke,
                alpha = light.value.coerceIn(0f, 1f),
            )
        }
    }
}

/** A restrained outline for tactile controls; it stays visible on black AMOLED surfaces. */
fun Modifier.lessonControlOutline(
    color: Color,
    widthDp: Float = 0.9f,
    cornerRadiusDp: Float? = null,
): Modifier = drawWithCache {
    val strokeWidth = widthDp.dp.toPx()
    val inset = strokeWidth / 2f
    val drawSize = Size((size.width - strokeWidth).coerceAtLeast(0f), (size.height - strokeWidth).coerceAtLeast(0f))
    val radius = CornerRadius(
        ((cornerRadiusDp?.dp?.toPx() ?: drawSize.minDimension / 2f) - inset)
            .coerceAtLeast(0f).coerceAtMost(drawSize.minDimension / 2f),
    )
    onDrawWithContent {
        drawContent()
        drawRoundRect(color, Offset(inset, inset), drawSize, radius, style = Stroke(strokeWidth))
    }
}
