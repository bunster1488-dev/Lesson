package app.lesson.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateOffsetAsState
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.LocalDensity
import android.view.HapticFeedbackConstants
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.exp

/**
 * Native click and focus handling remain in charge of taps and keyboard actions.
 * A drag that starts on the control owns its movement until the finger lifts.
 */
@Composable
fun Modifier.lessonElastic(
    interactionSource: MutableInteractionSource,
    reducedMotion: Boolean = false,
    enabled: Boolean = true,
    faceShape: Shape = RoundedCornerShape(20.dp),
    neighborGap: Dp = 0.dp,
): Modifier {
    val active = enabled && !reducedMotion
    val pressed by interactionSource.collectIsPressedAsState()
    val hapticsEnabled by rememberUpdatedState(LocalLessonHaptics.current)
    val view = LocalView.current
    val words = LocalWords.current
    val density = LocalDensity.current
    val viewConfiguration = LocalViewConfiguration.current
    val contact = remember(interactionSource, active) { mutableStateOf<Offset?>(null) }
    val drag = remember(interactionSource, active) { mutableStateOf(Offset.Zero) }
    val dragging = remember(interactionSource, active) { mutableStateOf(false) }
    val release = remember(interactionSource, active) { mutableStateOf<JellyRelease?>(null) }
    val ghost = remember(interactionSource, active) { Animatable(0f) }
    val held = active && (pressed || contact.value != null)
    val follow = remember { spring<Offset>(dampingRatio = .6f, stiffness = Spring.StiffnessMedium) }
    val returnMotion = remember { spring<Offset>(dampingRatio = .35f, stiffness = Spring.StiffnessMedium) }
    val delta = animateOffsetAsState(
        targetValue = drag.value,
        animationSpec = if (!active) snap() else if (held) follow else returnMotion,
        label = "lesson-jelly-follow",
    )
    val pressure = animateFloatAsState(
        targetValue = if (held) 1f else 0f,
        animationSpec = if (!active) snap() else if (held) spring(.78f, 420f)
            else spring(.35f, Spring.StiffnessMedium),
        label = "lesson-jelly-pressure",
    )
    val highlight = animateFloatAsState(
        targetValue = if (held) 1f else 0f,
        animationSpec = if (!active || !held) snap() else tween(95),
        label = "lesson-jelly-light",
    )
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val maxFollow = with(density) { 8.dp.toPx() }
    val allowance = with(density) { (neighborGap / 2).coerceIn(0.dp, 64.dp).toPx() }

    fun lightImpact() {
        if (hapticsEnabled) {
            view.performHapticFeedback(
                if (android.os.Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
                else HapticFeedbackConstants.CLOCK_TICK
            )
        }
    }

    LaunchedEffect(interactionSource, active, enabled, view) {
        if (!active && enabled) {
            interactionSource.interactions.collect { interaction ->
                if (interaction is PressInteraction.Press) lightImpact()
            }
        }
    }
    val released = release.value
    LaunchedEffect(ghost, released) {
        ghost.snapTo(0f)
        if (released != null) {
            ghost.snapTo(1f)
            ghost.animateTo(0f, tween(120))
        }
    }

    val detector = Modifier.pointerInput(interactionSource, active, maxFollow, viewConfiguration, view) {
        if (!active) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val origin = down.position
            val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, origin) }
            release.value = null
            contact.value = origin
            lightImpact()
            try {
                while (true) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                        ?: break
                    if (change.isConsumed) break
                    tracker.addPosition(change.uptimeMillis, change.position)
                    if (!change.pressed) {
                        if (change.changedToUpIgnoreConsumed()) {
                            val velocity = tracker.calculateVelocity()
                            release.value = JellyRelease(
                                Offset(
                                    (velocity.x / 950f).coerceIn(-maxFollow, maxFollow),
                                    (velocity.y / 950f).coerceIn(-maxFollow, maxFollow),
                                ),
                                change.uptimeMillis,
                            )
                            if (dragging.value) change.consume()
                        }
                        break
                    }

                    val movement = change.position - origin
                    val distance = movement.getDistance()
                    val slop = viewConfiguration.touchSlop
                    contact.value = change.position
                    if (dragging.value || distance > slop) {
                        // Claim motion before the scrollable's Main pass, even after leaving the face.
                        dragging.value = true
                        change.consume()
                        drag.value = if (distance > slop) movement * (1f - slop / distance) else Offset.Zero
                    } else if (awaitPointerEvent(PointerEventPass.Final).changes.any {
                            it.id == down.id && it.isConsumed
                        }) break
                }
            } finally {
                contact.value = null
                dragging.value = false
                drag.value = Offset.Zero
            }
        }
    }
    return this.then(detector)
        .semantics {
            stateDescription = when {
                !enabled -> words.t("Disabled", "Отключено", "Dezactivat")
                dragging.value -> words.t("Dragged", "Перетаскивается", "Mutat")
                pressed || contact.value != null -> words.t("Pressed", "Нажато", "Apăsat")
                active && ghost.value > 0f -> words.t("Released", "Отпущено", "Eliberat")
                else -> words.t("Ready", "Готово", "Pregătit")
            }
        }
        .drawWithCache {
            val halo = if (allowance > 0f) Brush.radialGradient(
                colors = listOf(primary.copy(alpha = .54f), primary.copy(alpha = .18f), Color.Transparent),
                center = Offset.Zero,
                radius = allowance,
            ) else null
            val face = faceShape.createOutline(size, layoutDirection, this)
            onDrawWithContent {
                val point = contact.value
                if (active && point != null && halo != null && highlight.value > 0f) {
                    translate(point.x.coerceIn(0f, size.width), point.y.coerceIn(0f, size.height)) {
                        drawCircle(halo, allowance, Offset.Zero, alpha = highlight.value)
                    }
                }
                val direction = release.value?.direction
                if (active && point == null && ghost.value > 0f && direction != null && direction != Offset.Zero) {
                    val fade = ghost.value
                    val shift = direction * fade
                    val fitX = minOf(1f, 1f - 2f * (abs(shift.x) - allowance) / size.width.coerceAtLeast(1f))
                    val fitY = minOf(1f, 1f - 2f * (abs(shift.y) - allowance) / size.height.coerceAtLeast(1f))
                    if (fitX > 0f && fitY > 0f) {
                        translate(shift.x, shift.y) {
                            scale(fitX, fitY) {
                                drawOutline(face, primary, alpha = .40f * fade)
                            }
                        }
                    }
                }
                drawContent()
            }
        }
        .drawWithCache {
            val face = faceShape.createOutline(size, layoutDirection, this)
            val outline = Path().apply { addOutline(face) }
            val contactRadius = minOf(24.dp.toPx(), size.minDimension / 2f).coerceAtLeast(1f)
            val contactLight = Brush.radialGradient(
                colors = listOf(primary.copy(alpha = .22f), Color.Transparent),
                center = Offset.Zero,
                radius = contactRadius,
            )
            val width = size.width.coerceAtLeast(1f)
            val height = size.height.coerceAtLeast(1f)
            val reachX = minOf(maxFollow, jellyTravel(width, .85f, allowance))
            val reachY = minOf(maxFollow, jellyTravel(height, .85f, allowance))
            onDrawWithContent faceDraw@{
                val amount = if (active) pressure.value.coerceIn(-.5f, 1f) else 0f
                val offset = if (active) delta.value else Offset.Zero
                val light = if (active && held) highlight.value else 0f
                if (amount == 0f && offset == Offset.Zero && light == 0f) {
                    drawContent()
                } else {
                    val desiredX = 1f + rubberBandDelta(offset.x / width * .56f - .08f * amount)
                    val desiredY = 1f + rubberBandDelta(-offset.y / height * .56f + .055f * amount)
                    val targetX = (offset.x * .34f).coerceIn(-reachX, reachX)
                    val targetY = (offset.y * .34f).coerceIn(-reachY, reachY)
                    val fit = jellyScaleFit(width, height, desiredX, desiredY, allowance, targetX, targetY)
                    val scaleX = (desiredX * fit).coerceAtLeast(.85f)
                    val scaleY = (desiredY * fit).coerceAtLeast(.85f)
                    val pivot = center
                    // Transform only the drawing so Material's hit region stays in layout coordinates.
                    withTransform({
                        translate(targetX, targetY)
                        scale(scaleX, scaleY, pivot)
                    }) {
                        this@faceDraw.drawContent()
                        if (light > 0f) {
                            drawOutline(face, onSurface, alpha = .10f * light)
                            val point = contact.value ?: pivot
                            clipPath(outline) {
                                // Keep the contact light at the finger and at its original size.
                                withTransform({
                                    scale(1f / scaleX, 1f / scaleY, pivot)
                                    translate(-targetX, -targetY)
                                }) {
                                    translate(point.x.coerceIn(0f, size.width), point.y.coerceIn(0f, size.height)) {
                                        drawCircle(contactLight, contactRadius, Offset.Zero, alpha = light)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
}

/** The upper tenth of travel approaches the limit with a continuous exponential curve. */
internal fun rubberBandDelta(raw: Float): Float {
    val limit = if (raw >= 0f) .25f else .15f
    val magnitude = abs(raw)
    val knee = limit * .9f
    if (magnitude <= knee) return raw
    val remaining = limit - knee
    val resisted = knee + remaining * (1f - exp(-(magnitude - knee) / remaining))
    return if (raw >= 0f) resisted else -resisted
}

private data class JellyRelease(val direction: Offset, val uptimeMillis: Long)

internal fun jellyScaleFit(
    width: Float,
    height: Float,
    scaleX: Float,
    scaleY: Float,
    allowance: Float,
    offsetX: Float,
    offsetY: Float,
): Float = minOf(
    1f,
    (1f + 2f * (allowance - abs(offsetX)) / width) / scaleX,
    (1f + 2f * (allowance - abs(offsetY)) / height) / scaleY,
)

internal fun jellyTravel(dimension: Float, scale: Float, allowance: Float): Float =
    (allowance + dimension * (1f - scale) / 2f).coerceAtLeast(0f)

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
            .lessonElastic(interactions, reducedMotion, faceShape = shape)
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
