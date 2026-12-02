package app.lesson.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateValueAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.platform.LocalView
import android.view.HapticFeedbackConstants
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.exp

/** Spring deformation is entirely visual. The center and the touch target stay in place. */
@Composable
fun Modifier.lessonElastic(
    interactionSource: MutableInteractionSource,
    reducedMotion: Boolean = false,
    enabled: Boolean = true,
): Modifier {
    val haptics = LocalLessonHaptics.current
    val view = LocalView.current
    val words = LocalWords.current
    var down by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var pull by remember { mutableStateOf(Offset.Zero) }
    val press = animateFloatAsState(
        if (down && enabled && !reducedMotion) .975f else 1f,
        if (down || reducedMotion) snap() else spring(dampingRatio = .90f, stiffness = 480f),
        label = "button-press",
    )
    // Keep a small, perceptible spring lag while the finger moves. The old
    // 1800 stiffness made the outline follow almost instantly, hiding the
    // elastic feel. Retargeting keeps the current value and velocity.
    val deformation = animateValueAsState(
        targetValue = if (enabled && !reducedMotion) pull else Offset.Zero,
        typeConverter = Offset.VectorConverter,
        animationSpec = when {
            reducedMotion || !enabled -> snap()
            dragging -> spring(dampingRatio = .80f, stiffness = 650f, visibilityThreshold = Offset(.002f, .002f))
            else -> spring(dampingRatio = .80f, stiffness = 520f, visibilityThreshold = Offset(.002f, .002f))
        },
        label = "button-elastic-form",
    )

    return pointerInput(interactionSource, enabled, reducedMotion, haptics) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (first.isConsumed) return@awaitEachGesture
            val start = first.position
            down = true
            if (haptics) view.performHapticFeedback(
                if (android.os.Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK
                else HapticFeedbackConstants.KEYBOARD_TAP
            )
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == first.id } ?: break
                    if (event.changes.any { it.id != first.id && it.pressed }) break
                    if (!change.pressed) {
                        if (dragging) change.consume()
                        break
                    }
                    val delta = change.position - start
                    if (!dragging && maxOf(abs(delta.x), abs(delta.y)) >= viewConfiguration.touchSlop) {
                        if (reducedMotion || abs(delta.y) >= abs(delta.x)) break
                        dragging = true
                    }
                    if (dragging) {
                        val stretchDistance = maxOf(viewConfiguration.touchSlop * 2f, size.height * .48f)
                        pull = Offset(
                            rubberButtonPull(delta.x, stretchDistance),
                            rubberButtonPull(delta.y, stretchDistance),
                        )
                        change.consume()
                    } else if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.id == first.id && it.isConsumed }) {
                        break
                    }
                }
            } finally {
                pull = Offset.Zero
                dragging = false
                down = false
            }
        }
    }.semantics {
        if (dragging) stateDescription = words.t("Dragging", "Растягивается", "Se întinde")
    }.graphicsLayer {
        val pressure = if (down && enabled && !reducedMotion) .975f else press.value
        val squeeze = deformation.value
        // Stretch the face around its center: each edge yields by at most 10 dp,
        // while the perpendicular axis gently compresses. Layout bounds and
        // hit target do not move or resize.
        val x = buttonAxisScale(pressure, squeeze.x, squeeze.y, size.width, 10.dp.toPx())
        val y = buttonAxisScale(pressure, squeeze.y, squeeze.x, size.height, 10.dp.toPx())
        scaleX = x
        scaleY = y
        transformOrigin = TransformOrigin.Center
    }
}

internal fun rubberButtonPull(delta: Float, distance: Float): Float {
    if (distance <= 0f || delta == 0f) return 0f
    val magnitude = 1f - exp(-abs(delta) / distance)
    return if (delta < 0f) -magnitude else magnitude
}

internal fun buttonAxisScale(press: Float, along: Float, across: Float, extent: Float, maxEdgeStretch: Float): Float {
    if (extent <= 0f) return 1f
    val extension = minOf(.25f, 2f * maxEdgeStretch / extent)
    return (press + extension * abs(along).coerceAtMost(1f) - .15f * abs(across).coerceAtMost(1f))
        .coerceIn(.85f, minOf(1.25f, 1f + extension))
}

/**
 * A bounded local highlight for the same shared press source as lessonElastic. The brush, stroke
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
fun Modifier.lessonControlOutline(color: Color, widthDp: Float = 0.9f): Modifier = drawWithCache {
    val strokeWidth = widthDp.dp.toPx()
    val inset = strokeWidth / 2f
    val drawSize = Size((size.width - strokeWidth).coerceAtLeast(0f), (size.height - strokeWidth).coerceAtLeast(0f))
    val radius = CornerRadius(drawSize.minDimension / 2f)
    onDrawWithContent {
        drawContent()
        drawRoundRect(color, Offset(inset, inset), drawSize, radius, style = Stroke(strokeWidth))
    }
}

/**
 * An opaque, readable surface with a local reflective edge, not a backdrop blur. All APIs work
 * on Lesson's API26 baseline. The edge brush is cached until dimensions/theme change.
 */
@Composable
fun ElasticSurface(
    modifier: Modifier = Modifier,
    reducedMotion: Boolean = false,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val interactions = remember { MutableInteractionSource() }
    val color = MaterialTheme.colorScheme.surface
    val contentColor = MaterialTheme.colorScheme.onSurface
    val shape = remember { RoundedCornerShape(24.dp) }
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .lessonElastic(interactions, reducedMotion)
            .clip(shape)
            .background(color)
            .lessonReflectiveEdge(interactions, reducedMotion)
            .clickable(
                interactionSource = interactions,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
    }
}
