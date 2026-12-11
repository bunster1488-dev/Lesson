package app.lesson.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider as MaterialSlider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LessonSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    onValueChangeFinished: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val pressed by source.collectIsPressedAsState()
    val dragging by source.collectIsDraggedAsState()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val minimum = valueRange.start
    val maximum = valueRange.endInclusive
    val range = maximum - minimum
    val step = range / (if (steps > 0) steps + 1 else 20)
    val active = if (enabled) scheme.primary else scheme.onSurface.copy(alpha = .28f)
    val inactive = if (enabled) scheme.outlineVariant else scheme.onSurface.copy(alpha = .10f)
    val thumbShape = RoundedCornerShape(7.dp)

    // Compose supplies focus, touch gestures and the accessible adjustable range.
    MaterialSlider(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).onPreviewKeyEvent { event ->
            if (!enabled || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val target = when (event.key) {
                Key.DirectionUp -> value + step
                Key.DirectionDown -> value - step
                Key.DirectionLeft -> value + if (rtl) step else -step
                Key.DirectionRight -> value + if (rtl) -step else step
                Key.MoveHome -> minimum
                Key.MoveEnd -> maximum
                else -> return@onPreviewKeyEvent false
            }.coerceIn(minimum, maximum)
            if (target != value) {
                onValueChange(target)
                onValueChangeFinished?.invoke()
            }
            true
        },
        enabled = enabled,
        valueRange = valueRange,
        steps = steps,
        onValueChangeFinished = onValueChangeFinished,
        interactionSource = source,
        thumb = {
            val handleFill = if (enabled && (pressed || dragging)) scheme.primaryContainer else active
            val grip = when {
                !enabled -> scheme.onSurface.copy(alpha = .44f)
                pressed || dragging -> scheme.onPrimaryContainer
                else -> scheme.onPrimary
            }
            val ring = if (enabled && focused) Modifier.border(2.dp, scheme.onSurface, thumbShape) else Modifier
            Box(Modifier.size(width = 18.dp, height = 24.dp).background(handleFill, thumbShape).then(ring),
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(width = 2.dp, height = 10.dp).background(grip, RoundedCornerShape(1.dp)))
            }
        },
        track = { state ->
            val fraction = if (range > 0f) ((state.value - minimum) / range).coerceIn(0f, 1f) else 0f
            Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                val radius = CornerRadius(size.height / 2f)
                drawRoundRect(inactive, cornerRadius = radius)
                if (fraction > 0f) {
                    val fill = size.width * fraction
                    clipRect(left = if (rtl) size.width - fill else 0f, right = if (rtl) size.width else fill) {
                        drawRoundRect(active, cornerRadius = radius)
                    }
                }
                for (tick in 1..steps) {
                    val point = tick.toFloat() / (steps + 1)
                    val ink: Color = if (point <= fraction && enabled) scheme.onPrimary else scheme.onSurfaceVariant
                    val x = size.width * (if (rtl) 1f - point else point)
                    drawCircle(ink.copy(alpha = if (enabled) .68f else .28f), 1.dp.toPx(), Offset(x, center.y))
                }
            }
        },
    )
}
