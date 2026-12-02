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
import androidx.compose.ui.platform.LocalView
import android.view.HapticFeedbackConstants
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import java.util.ArrayDeque

/** Drag the visual control on a spring while leaving its measured position and hit area fixed. */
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
    var dragging by remember { mutableStateOf(false) }
    val translation = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val host = LocalButtonLiftHost.current?.takeIf { it.windowView === view }
    val liftId = remember { Any() }
    val anchor = remember { ButtonLayoutAnchor() }
    var follower by remember { mutableStateOf<Job?>(null) }
    var returning by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(host, liftId, enabled) {
        onDispose {
            follower?.cancel()
            returning?.cancel()
            host?.release(liftId)
        }
    }

    return pointerInput(interactionSource, enabled, reducedMotion, haptics, host) {
        if (!enabled) return@pointerInput
        val followSpring = spring<Offset>(
            dampingRatio = .72f,
            stiffness = 260f,
            visibilityThreshold = Offset(.35f, .35f),
        )
        val returnSpring = spring<Offset>(
            dampingRatio = .72f,
            stiffness = 280f,
            visibilityThreshold = Offset(.35f, .35f),
        )
        awaitEachGesture {
            val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val bounds = anchor.bounds() ?: return@awaitEachGesture
            returning?.cancel()
            follower?.cancel()
            val grabOffset = first.position
            val startTranslation = translation.value
            if (haptics) view.performHapticFeedback(
                if (android.os.Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK
                else HapticFeedbackConstants.KEYBOARD_TAP
            )
            val samples = ArrayDeque<ButtonPointerSample>(5)
            samples.addLast(ButtonPointerSample(first.position, first.uptimeMillis))
            var released = false
            var releaseVelocity = Offset.Zero
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == first.id } ?: break
                    if (event.changes.any { it.id != first.id && it.pressed }) break
                    addButtonPointerSample(samples, ButtonPointerSample(change.position, change.uptimeMillis))
                    if (!change.pressed) {
                        released = change.changedToUpIgnoreConsumed()
                        if (released && dragging) releaseVelocity = buttonPointerVelocity(samples)
                        if (dragging) change.consume()
                        break
                    }
                    val delta = change.position - grabOffset
                    if (!dragging && maxOf(abs(delta.x), abs(delta.y)) >= viewConfiguration.touchSlop) {
                        if (reducedMotion || abs(delta.y) >= abs(delta.x)) break
                        dragging = true
                        host?.lift(liftId) { bounds.origin + translation.value }
                    }
                    if (dragging) {
                        val target = bounds.clamp(buttonDragTarget(startTranslation, change.position, grabOffset, bounds.size))
                        val inheritedVelocity = translation.velocity
                        follower?.cancel()
                        follower = scope.launch {
                            translation.animateTo(target, followSpring, initialVelocity = inheritedVelocity)
                        }
                        change.consume()
                    } else if (awaitPointerEvent(PointerEventPass.Final).changes.any { it.id == first.id && it.isConsumed }) {
                        break
                    }
                }
            } finally {
                val current = translation.value
                dragging = false
                follower?.cancel()
                val safeVelocity = if (released) boundedReleaseVelocity(releaseVelocity) else Offset.Zero
                if (current != Offset.Zero) {
                    returning = scope.launch {
                        if (reducedMotion) translation.snapTo(Offset.Zero)
                        else {
                            translation.animateTo(Offset.Zero, returnSpring, initialVelocity = safeVelocity)
                            translation.snapTo(Offset.Zero)
                        }
                        host?.release(liftId)
                    }
                } else {
                    host?.release(liftId)
                }
            }
        }
    }.semantics {
        if (dragging) stateDescription = words.t("Moving", "Перемещается", "Se mută")
    }.graphicsLayer {
        val liftedToRoot = host?.owner === liftId
        translationX = if (liftedToRoot) 0f else translation.value.x
        translationY = if (liftedToRoot) 0f else translation.value.y
    }.drawWithContent {
        if (host?.owner === liftId) host.layer.record { this@drawWithContent.drawContent() }
        else drawContent()
    }.fallbackDragDepth(host == null, dragging).onPlaced { anchor.coordinates = it }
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
        val minimumInViewport = (8f - start).coerceAtMost(0f).coerceAtLeast(-maximum)
        val maximumInViewport = (screenExtent - extent - 8f - start).coerceAtLeast(0f).coerceAtMost(maximum)
        return delta.coerceIn(minimumInViewport, maximumInViewport)
    }
}

internal fun rubberButtonTranslation(rawOffset: Float, extent: Float): Float {
    val maximum = minOf(60f, extent.coerceAtLeast(0f) * .5f)
    if (maximum <= 0f || rawOffset == 0f) return 0f
    val magnitude = maximum * (1f - kotlin.math.exp(-abs(rawOffset) / maximum))
    return if (rawOffset < 0f) -magnitude else magnitude
}

internal fun buttonDragTarget(start: Offset, pointer: Offset, grabOffset: Offset, size: IntSize): Offset = Offset(
    resistedDragAxis(start.x, pointer.x - grabOffset.x, size.width.toFloat()),
    resistedDragAxis(start.y, pointer.y - grabOffset.y, size.height.toFloat()),
)

private fun resistedDragAxis(start: Float, delta: Float, extent: Float): Float {
    val maximum = minOf(60f, extent.coerceAtLeast(0f) * .5f)
    if (maximum <= 0f || delta == 0f) return start.coerceIn(-maximum, maximum)
    val base = start.coerceIn(-maximum, maximum)
    val headroom = (maximum - abs(base)).coerceAtLeast(.001f)
    val movement = headroom * (1f - kotlin.math.exp(-abs(delta) / headroom))
    return (base + if (delta < 0f) -movement else movement).coerceIn(-maximum, maximum)
}

private data class ButtonPointerSample(val position: Offset, val uptimeMillis: Long)

private fun addButtonPointerSample(samples: ArrayDeque<ButtonPointerSample>, sample: ButtonPointerSample) {
    if (samples.peekLast()?.uptimeMillis == sample.uptimeMillis) return
    samples.addLast(sample)
    while (samples.size > 5) samples.removeFirst()
}

private fun buttonPointerVelocity(samples: ArrayDeque<ButtonPointerSample>): Offset {
    if (samples.size < 2) return Offset.Zero
    val first = samples.peekFirst() ?: return Offset.Zero
    val last = samples.peekLast() ?: return Offset.Zero
    val elapsed = (last.uptimeMillis - first.uptimeMillis).coerceAtLeast(1L).toFloat()
    return (last.position - first.position) * (1000f / elapsed)
}

internal fun boundedReleaseVelocity(velocity: Offset, maxOvershootPx: Float = 8f): Offset {
    // For k=280 and damping ratio .72, 100 px/s stays below the 8 px rebound budget.
    val maxVelocity = (maxOvershootPx.coerceAtLeast(0f) * 12.7f).coerceAtMost(101.6f)
    return Offset(velocity.x.coerceIn(-maxVelocity, maxVelocity), velocity.y.coerceIn(-maxVelocity, maxVelocity))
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
