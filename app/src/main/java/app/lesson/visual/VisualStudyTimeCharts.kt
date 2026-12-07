package app.lesson.visual

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.lesson.ui.LocalLessonReducedMotion

/** Chart marks have visible Compose labels in their callers for font scaling and accessibility. */
@Composable
internal fun VisualStudyTimeRing(
    minutes: List<Int>,
    colors: List<Color>,
    modifier: Modifier,
) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val total = minutes.sum().coerceAtLeast(1)
    val lessonShare by animateFloatAsState(
        minutes[0].toFloat() / total,
        animationSpec = if (LocalLessonReducedMotion.current) snap() else tween(230),
        label = "lesson time share",
    )
    val breakEnd by animateFloatAsState(
        (minutes[0] + minutes[1]).toFloat() / total,
        animationSpec = if (LocalLessonReducedMotion.current) snap() else tween(230),
        label = "break time share",
    )
    val ringEnd by animateFloatAsState(
        if (minutes.sum() > 0) 1f else 0f,
        animationSpec = if (LocalLessonReducedMotion.current) snap() else tween(230),
        label = "school time ring",
    )
    Canvas(modifier) {
        val strokeWidth = 12.dp.toPx()
        val diameter = (size.minDimension - strokeWidth).coerceAtLeast(0f)
        val origin = center - Offset(diameter / 2, diameter / 2)
        val bounds = Size(diameter, diameter)
        val stroke = Stroke(strokeWidth)
        drawArc(track, -90f, 360f, false, origin, bounds, style = stroke)
        val ends = listOf(lessonShare, breakEnd, ringEnd)
        var startAngle = -90f
        ends.forEachIndexed { index, end ->
            val endAngle = -90f + 360f * end
            if (endAngle > startAngle) {
                drawArc(colors[index], startAngle, endAngle - startAngle, false, origin, bounds, style = stroke)
            }
            startAngle = endAngle
        }
    }
}

@Composable
internal fun VisualStudyTimeColumn(
    minutes: Int?,
    scale: Int,
    selected: Boolean,
    modifier: Modifier,
) {
    val palette = MaterialTheme.colorScheme
    val fraction by animateFloatAsState(
        targetValue = (minutes ?: 0).toFloat() / scale.coerceAtLeast(1),
        animationSpec = if (LocalLessonReducedMotion.current) snap() else tween(230),
        label = "daily study time",
    )
    Canvas(modifier) {
        val corner = CornerRadius(4.dp.toPx())
        val track = if (selected) palette.primaryContainer else palette.surfaceVariant
        drawRoundRect(track, cornerRadius = corner)
        val h = size.height * fraction
        if (h > 0f) {
            drawRoundRect(
                if (selected) palette.onPrimaryContainer else palette.primary,
                topLeft = Offset(0f, size.height - h),
                size = Size(size.width, h),
                cornerRadius = corner,
            )
        }
        if (minutes == null) {
            val dashWidth = size.width / 3
            drawLine(
                palette.onSurfaceVariant, center - Offset(dashWidth / 2, 0f),
                center + Offset(dashWidth / 2, 0f), strokeWidth = 2.dp.toPx(),
            )
        }
    }
}

@Composable
internal fun VisualStudyTimeBar(minutes: Int, scale: Int, color: Color, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val fraction by animateFloatAsState(
        targetValue = minutes.toFloat() / scale.coerceAtLeast(1),
        animationSpec = if (LocalLessonReducedMotion.current) snap() else tween(230),
        label = "study time bar",
    )
    Canvas(modifier.fillMaxWidth().height(8.dp)) {
        val corner = CornerRadius(4.dp.toPx())
        drawRoundRect(track, cornerRadius = corner)
        if (fraction > 0f) drawRoundRect(color, size = Size(size.width * fraction, size.height), cornerRadius = corner)
    }
}
