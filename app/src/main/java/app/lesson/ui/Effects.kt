package app.lesson.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.LocalDensity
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
import kotlinx.coroutines.launch
import kotlin.math.exp
import kotlin.math.hypot

/**
 * Bounded jelly motion for existing native controls. Pointer movement is observed in the Initial
 * pass and never consumed, so scrolling, click, keyboard, and accessibility handling remain native.
 * The visual follows by spring while the original 48dp+ hit target stays fixed.
 */
@Composable
fun Modifier.lessonElastic(
    interactionSource: MutableInteractionSource,
    reducedMotion: Boolean = false,
    enabled: Boolean = true,
    faceShape: Shape = RoundedCornerShape(20.dp),
    neighborGap: Dp = 0.dp,
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val hapticsEnabled = LocalLessonHaptics.current
    val view = LocalView.current
    val words = LocalWords.current
    val density = LocalDensity.current
    val viewConfiguration = LocalViewConfiguration.current
    val pressPoint = remember(interactionSource) { mutableStateOf(Offset.Zero) }
    val releaseGhost = remember(interactionSource) { Animatable(0f) }
    val releaseVector = remember(interactionSource) { mutableStateOf(Offset.Zero) }
    val followerX = remember(interactionSource) { Animatable(0f) }
    val followerY = remember(interactionSource) { Animatable(0f) }
    val measuredSize = remember(interactionSource) { mutableStateOf(Size.Zero) }
    val isDragging = remember(interactionSource) { mutableStateOf(false) }
    val justReleased = remember(interactionSource) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val glowAlpha = animateFloatAsState(
        targetValue = if (pressed && enabled && !reducedMotion) 1f else 0f,
        animationSpec = if (reducedMotion || !enabled) snap() else spring(dampingRatio = 0.42f, stiffness = 240f),
        label = "lesson-jelly-glow",
    )
    val pressure = animateFloatAsState(
        targetValue = if (pressed && enabled && !reducedMotion) 1f else 0f,
        animationSpec = if (reducedMotion || !enabled) snap() else spring(
            dampingRatio = 0.35f,
            stiffness = 400f,
            visibilityThreshold = 0.001f,
        ),
        label = "lesson-elastic-pressure",
    )
    LaunchedEffect(interactionSource, enabled, reducedMotion, hapticsEnabled) {
        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    pressPoint.value = interaction.pressPosition
                    releaseGhost.snapTo(0f)
                    releaseVector.value = Offset.Zero
                    if (enabled && hapticsEnabled) {
                        view.performHapticFeedback(
                            if (android.os.Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK
                            else HapticFeedbackConstants.KEYBOARD_TAP
                        )
                    }
                }
                is PressInteraction.Cancel -> releaseGhost.snapTo(0f)
            }
        }
    }

    val matteOpacity = animateFloatAsState(
        targetValue = if (pressed && enabled && !reducedMotion) .10f else 0f,
        animationSpec = if (!enabled || reducedMotion) snap() else tween(if (pressed) 65 else 80),
        label = "button-matte",
    )
    val dragReturn = spring<Float>(dampingRatio = 0.6f, stiffness = 380f)
    val springReturn = spring<Float>(dampingRatio = 0.35f, stiffness = 400f)
    val maxFollowPx = with(density) { 4.dp.toPx() }
    val detector = Modifier.pointerInput(interactionSource, enabled, reducedMotion, measuredSize.value) {
        if (!enabled || reducedMotion) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val origin = down.position
            val velocity = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
            var dragged = false
            var released = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    velocity.addPosition(change.uptimeMillis, change.position)
                    if (!change.pressed) {
                        released = change.changedToUpIgnoreConsumed()
                        break
                    }
                    val dx = change.position.x - origin.x
                    val dy = change.position.y - origin.y
                    if (!dragged && hypot(dx, dy) > viewConfiguration.touchSlop) dragged = true
                    if (dragged) {
                        isDragging.value = true
                        pressPoint.value = change.position
                        val width = measuredSize.value.width.coerceAtLeast(1f)
                        val height = measuredSize.value.height.coerceAtLeast(1f)
                        val targetX = rubberBandDelta(dx, width, .78f) * width
                        val targetY = rubberBandDelta(dy, height, .78f) * height
                        scope.launch { followerX.animateTo(targetX, dragReturn) }
                        scope.launch { followerY.animateTo(targetY, dragReturn) }
                    }
                }
                if (dragged && released) {
                    val measuredVelocity = velocity.calculateVelocity()
                    releaseVector.value = Offset(
                        (measuredVelocity.x / 900f).coerceIn(-maxFollowPx * 1.5f, maxFollowPx * 1.5f),
                        (measuredVelocity.y / 900f).coerceIn(-maxFollowPx * 1.5f, maxFollowPx * 1.5f),
                    )
                    scope.launch {
                        releaseGhost.snapTo(1f)
                        releaseGhost.animateTo(0f, tween(120))
                    }
                }
                if (released) {
                    justReleased.value = true
                    scope.launch {
                        kotlinx.coroutines.delay(120)
                        justReleased.value = false
                    }
                }
            } finally {
                isDragging.value = false
                scope.launch { followerX.animateTo(0f, springReturn) }
                scope.launch { followerY.animateTo(0f, springReturn) }
            }
        }
    }
    return this.then(detector)
        .onSizeChanged { measuredSize.value = Size(it.width.toFloat(), it.height.toFloat()) }
        .semantics {
            stateDescription = when {
                !enabled -> words.t("Disabled", "Отключено", "Dezactivat")
                isDragging.value -> words.t("Dragged", "Перетаскивается", "Mutat")
                pressed -> words.t("Pressed", "Нажато", "Apăsat")
                justReleased.value -> words.t("Released", "Отпущено", "Eliberat")
                else -> words.t("Ready", "Готово", "Pregătit")
            }
        }
        // Keep the contact glow and release ghost outside the deformation layer, so the glow
        // keeps its fixed 64dp radius while only the button face follows the spring.
        .drawWithCache {
            val glowRadius = with(density) { (neighborGap / 2).coerceIn(0.dp, 64.dp).toPx() }
            val center = pressPoint.value
            val glow = Brush.radialGradient(
                colors = listOf(primary.copy(alpha = .24f), primary.copy(alpha = .08f), Color.Transparent),
                center = center,
                radius = glowRadius.coerceAtLeast(1f),
            )
            val ghostRadius = CornerRadius(size.minDimension * .42f)
            onDrawWithContent {
                drawContent()
                if (glowRadius > 0f && glowAlpha.value > .001f && enabled && !reducedMotion) {
                    clipRect { drawCircle(glow, glowRadius, center, alpha = glowAlpha.value) }
                }
                // A velocity-directed ghost is shown only after release, never during drag.
                if (releaseGhost.value > 0f && enabled && !reducedMotion) {
                    clipRect {
                        drawRoundRect(
                            color = onSurface.copy(alpha = .40f * releaseGhost.value),
                            topLeft = releaseVector.value * releaseGhost.value,
                            size = size,
                            cornerRadius = ghostRadius,
                        )
                    }
                }
            }
        }
        .clip(androidx.compose.ui.graphics.RectangleShape)
        .graphicsLayer {
            val pressureAmount = if (enabled && !reducedMotion) pressure.value.coerceIn(-.2f, 1f) else 0f
            val width = measuredSize.value.width.coerceAtLeast(1f)
            val height = measuredSize.value.height.coerceAtLeast(1f)
            val horizontal = (followerX.value / width).coerceIn(-.15f, .25f)
            val vertical = (followerY.value / height).coerceIn(-.15f, .25f)
            scaleX = (1f - .05f * pressureAmount + horizontal).coerceIn(.85f, 1.25f)
            scaleY = (1f + .05f * pressureAmount - vertical).coerceIn(.85f, 1.25f)
            translationX = followerX.value.coerceIn(-maxFollowPx, maxFollowPx)
            translationY = followerY.value.coerceIn(-maxFollowPx, maxFollowPx)
        }
        .drawWithCache {
            val face = faceShape.createOutline(size, layoutDirection, this)
            onDrawWithContent {
                drawContent()
                val matte = matteOpacity.value
                if (matte > 0f && enabled && !reducedMotion) {
                    drawOutline(face, onSurface.copy(alpha = matte))
                }
            }
        }
}


/** Bounded elastic response: the final tenth of travel gains exponential resistance. */
private fun rubberBandDelta(deltaPx: Float, dimensionPx: Float, factor: Float): Float {
    if (dimensionPx <= 0f) return 0f
    val raw = deltaPx / dimensionPx * factor
    val maximum = if (raw >= 0f) .25f else .15f
    val limit = if (raw >= 0f) maximum else -maximum
    val knee = limit * .9f
    if ((raw - knee) * limit <= 0f) return raw.coerceIn(-.15f, .25f)
    val excess = kotlin.math.abs(raw - knee)
    val resisted = (maximum - maximum * .9f) * (1f - exp(-excess / (maximum * .035f)))
    return if (limit > 0f) (knee + resisted).coerceAtMost(maximum) else (knee - resisted).coerceAtLeast(-maximum)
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
