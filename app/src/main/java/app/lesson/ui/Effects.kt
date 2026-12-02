package app.lesson.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Animatable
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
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
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import kotlin.math.exp

/** Touch motion is applied after hit testing, keeping the clickable bounds in place. */
@Composable
fun Modifier.lessonElastic(
    interactionSource: MutableInteractionSource,
    reducedMotion: Boolean = false,
    enabled: Boolean = true,
): Modifier {
    val haptics = LocalLessonHaptics.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val words = LocalWords.current
    var down by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var pivot by remember { mutableStateOf(TransformOrigin.Center) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val host = LocalButtonLiftHost.current?.takeIf { it.windowView === view }
    val liftId = remember { Any() }
    val anchor = remember { ButtonLayoutAnchor() }
    var returning by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    DisposableEffect(host, liftId, enabled, reducedMotion) {
        onDispose {
            returning?.cancel()
            host?.release(liftId)
            offset = Offset.Zero
        }
    }
    val pressRelease = animateFloatAsState(
        if (down && enabled && !reducedMotion) .975f else 1f,
        if (down || reducedMotion) snap() else spring(dampingRatio = .94f, stiffness = 500f),
        label = "button-press",
    )
    return pointerInput(interactionSource, enabled, reducedMotion, haptics, host) {
        if (!enabled) return@pointerInput
        val allowance = 22.dp.toPx()
        val maxVelocity = 320.dp.toPx()
        awaitEachGesture {
            val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (first.isConsumed) return@awaitEachGesture
            returning?.cancel()
            val bounds = anchor.bounds() ?: return@awaitEachGesture
            val rest = bounds.clamp(offset)
            val start = first.position
            pivot = TransformOrigin(
                (start.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                (start.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f),
            )
            down = true
            if (haptics) view.performHapticFeedback(
                if (android.os.Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK
                else HapticFeedbackConstants.KEYBOARD_TAP
            )
            val tracker = VelocityTracker().apply { addPosition(first.uptimeMillis, start) }
            var released = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == first.id } ?: break
                    if (event.changes.any { it.id != first.id && it.pressed }) break
                    tracker.addPosition(change.uptimeMillis, change.position)
                    if (!change.pressed) {
                        released = change.changedToUpIgnoreConsumed()
                        if (dragging) change.consume()
                        break
                    }
                    val delta = change.position - start
                    if (!dragging && maxOf(kotlin.math.abs(delta.x), kotlin.math.abs(delta.y)) >= viewConfiguration.touchSlop) {
                        if (reducedMotion || kotlin.math.abs(delta.y) >= kotlin.math.abs(delta.x)) break
                        dragging = true
                        host?.lift(liftId) {
                            bounds.origin + offset
                        }
                    }
                    if (dragging) {
                        val movement = Offset(
                            boundedButtonOffset(change.position.x, start.x, bounds.size.width.toFloat(), allowance),
                            boundedButtonOffset(change.position.y, start.y, bounds.size.height.toFloat(), allowance),
                        )
                        offset = bounds.clamp(rest + movement)
                        change.consume()
                    } else if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.id == first.id && it.isConsumed }) {
                        break
                    }
                }
            } finally {
                val velocity = if (released && dragging) tracker.calculateVelocity() else androidx.compose.ui.unit.Velocity.Zero
                dragging = false
                down = false
                host?.release(liftId)
                val from = bounds.clamp(offset)
                if (from != Offset.Zero) {
                    returning = scope.launch {
                        if (reducedMotion) offset = Offset.Zero
                        else {
                            val returnMotion = Animatable(from, Offset.VectorConverter)
                            returnMotion.animateTo(
                                Offset.Zero, spring(dampingRatio = .87f, stiffness = 380f),
                                initialVelocity = Offset(
                                    velocity.x.coerceIn(-maxVelocity, maxVelocity),
                                    velocity.y.coerceIn(-maxVelocity, maxVelocity),
                                ),
                            ) { offset = bounds.clamp(value) }
                            offset = Offset.Zero
                        }
                    }
                } else {
                    offset = Offset.Zero
                }
            }
        }
    }.fallbackDragDepth(host == null, dragging).onPlaced { anchor.coordinates = it }
    // A layout boundary keeps the measured anchor outside the visual layer below.
    .layout { measurable, constraints ->
        val child = measurable.measure(constraints)
        layout(child.width, child.height) { child.place(0, 0) }
    }.semantics {
        if (dragging) stateDescription = words.t("Dragged", "Перетаскивается", "Mutat")
    }.graphicsLayer {
        if (enabled && !reducedMotion) {
            scaleX = if (down) .975f else pressRelease.value
            scaleY = scaleX
            transformOrigin = pivot
            val floated = host?.owner === liftId
            translationX = if (floated) 0f else offset.x
            translationY = if (floated) 0f else offset.y
        }
    }.drawWithContent {
        if (host?.owner === liftId) {
            host.layer.record { this@drawWithContent.drawContent() }
        } else drawContent()
    }
}

private fun Modifier.fallbackDragDepth(localOnly: Boolean, dragging: Boolean): Modifier =
    if (localOnly) zIndex(if (dragging) 1000f else 0f) else this

private class ButtonLayoutAnchor {
    var coordinates: LayoutCoordinates? = null

    fun bounds(): ButtonDragBounds? {
        val layout = coordinates?.takeIf { it.isAttached } ?: return null
        return ButtonDragBounds(layout.positionInRoot(), layout.size, layout.findRootCoordinates().size)
    }
}

internal data class ButtonDragBounds(val origin: Offset, val size: IntSize, val viewport: IntSize) {
    fun clamp(offset: Offset): Offset = Offset(
        clampAxis(offset.x, origin.x, size.width, viewport.width),
        clampAxis(offset.y, origin.y, size.height, viewport.height),
    )

    private fun clampAxis(delta: Float, start: Float, extent: Int, screenExtent: Int): Float {
        val maximum = minOf(60f, extent * .5f)
        // Never displace the resting button. A control already inside the 8 px
        // edge margin may move inward but may not move further toward that edge.
        val minimum = (8f - start).coerceAtMost(0f).coerceAtLeast(-maximum)
        val maximumInViewport = (screenExtent - extent - 8f - start).coerceAtLeast(0f).coerceAtMost(maximum)
        return delta.coerceIn(minimum, maximumInViewport)
    }
}

internal fun boundedButtonOffset(position: Float, start: Float, extent: Float, allowance: Float): Float {
    if (position in 0f..extent) return position - start
    if (allowance <= 0f) return position.coerceIn(0f, extent) - start
    val edge = if (position < 0f) 0f else extent
    val overshoot = position - edge
    val resistance = allowance * (1f - exp(-kotlin.math.abs(overshoot) / allowance))
    return edge - start + if (overshoot < 0f) -resistance else resistance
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
