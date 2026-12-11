package app.lesson.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlin.math.abs

private data class ThumbMotion(val target: Float, val drag: Boolean, val velocity: Float = 0f)

@Composable
fun LessonSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val reduced = LocalLessonReducedMotion.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val direction = if (rtl) -1 else 1
    val progress = remember { Animatable(if (checked) 1f else 0f) }
    val requests = remember { Channel<ThumbMotion>(Channel.CONFLATED) }
    val currentChecked by rememberUpdatedState(checked)
    val changeChecked by rememberUpdatedState(onCheckedChange)
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val travel = with(LocalDensity.current) { 22.dp.toPx() }
    var dragging by remember { mutableStateOf(false) }
    val dragTarget = remember { mutableStateOf(0f) }
    var motionTarget by remember { mutableStateOf(if (checked) 1f else 0f) }

    LaunchedEffect(reduced, enabled) {
        requests.receiveAsFlow().collectLatest { motion ->
            if (reduced || !enabled) progress.snapTo(motion.target)
            else progress.animateTo(
                motion.target,
                spring(dampingRatio = if (motion.drag) 1f else .9f, stiffness = if (motion.drag) 800f else 470f),
                initialVelocity = if (motion.drag) progress.velocity else motion.velocity.coerceIn(-5f, 5f),
            )
        }
    }
    LaunchedEffect(checked, enabled, reduced) {
        val target = if (checked) 1f else 0f
        if (target != motionTarget) {
            motionTarget = target
            requests.trySend(ThumbMotion(target, false))
        }
    }
    val dragState = rememberDraggableState { delta ->
        dragTarget.value = (dragTarget.value + delta * direction / travel).coerceIn(0f, 1f)
        requests.trySend(ThumbMotion(dragTarget.value, true))
    }
    val thumbLift = animateFloatAsState(
        if (!reduced && enabled && (pressed || dragging || abs(progress.value - motionTarget) > .02f)) 1f else 0f,
        if (reduced) tween(100) else spring(dampingRatio = .9f, stiffness = 550f),
        label = "switch-thumb-lift",
    )
    val colors = MaterialTheme.colorScheme
    val selected = progress.value.coerceIn(0f, 1f)
    val track = lerp(colors.surfaceContainerHigh, colors.primary, selected)
    val thumb = lerp(colors.onSurfaceVariant, colors.onPrimary, selected)
    val toggle = if (onCheckedChange == null) Modifier else Modifier.toggleable(
        checked, enabled = enabled, role = Role.Switch, interactionSource = source, indication = null,
    ) { changeChecked?.invoke(it) }
    Box(
        modifier.size(width = 56.dp, height = 48.dp)
            .then(toggle)
            .draggable(
                state = dragState, orientation = Orientation.Horizontal, enabled = enabled && onCheckedChange != null,
                onDragStarted = {
                    dragging = true
                    dragTarget.value = progress.value.coerceIn(0f, 1f)
                },
                onDragStopped = { velocity ->
                    val target = dragTarget.value >= .5f
                    motionTarget = if (target) 1f else 0f
                    requests.trySend(ThumbMotion(motionTarget, false, velocity * direction / travel))
                    if (target != currentChecked) changeChecked?.invoke(target)
                    dragging = false
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(52.dp, 32.dp).background(track.copy(alpha = if (enabled) 1f else .48f), CircleShape)
            .border(1.dp, colors.outlineVariant, CircleShape))
        Box(Modifier.size(20.dp).graphicsLayer {
            translationX = (progress.value.coerceIn(0f, 1f) - .5f) * travel * direction
            scaleX = 1f + .18f * thumbLift.value
            scaleY = scaleX
        }.background(lerp(thumb, colors.surface, .13f * thumbLift.value).copy(alpha = if (enabled) 1f else .55f), CircleShape))
    }
}
