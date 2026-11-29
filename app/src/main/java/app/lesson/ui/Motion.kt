package app.lesson.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Decorative, individually animated tab glyphs. The parent owns the navigation semantics and
 * 48dp touch target. Animation state is read in the draw phase; no per-frame layout is needed.
 * Compose's finite animation clock observes the platform animator-duration scale automatically.
 */
@Composable
fun LessonNavIcon(
    index: Int,
    selected: Boolean,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val activation = animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else spring(
            dampingRatio = 0.78f,
            stiffness = 450f,
            visibilityThreshold = 0.001f,
        ),
        label = "lesson-tab-$index",
    )
    val color = LocalContentColor.current
    Canvas(modifier.size(26.dp).clearAndSetSemantics { }) {
        val p = activation.value.coerceIn(-0.06f, 1.06f)
        val u = size.minDimension / 26f
        val stroke = Stroke(width = 1.8f * u, cap = StrokeCap.Round)
        fun point(x: Float, y: Float) = Offset(x * u, y * u)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, alpha: Float = 1f) =
            drawLine(color, point(x1, y1), point(x2, y2), strokeWidth = stroke.width,
                cap = StrokeCap.Round, alpha = alpha)
        withTransform({ translate((size.width - 26f * u) / 2f, (size.height - 26f * u) / 2f) }) {
            when (index) {
                0 -> {
                    // The minute hand advances while the face stays anchored.
                    drawCircle(color, 9f * u, point(13f, 13f), style = stroke)
                    val angle = (-90f + 55f * p) * PI.toFloat() / 180f
                    line(13f, 13f, 13f + 5.4f * cos(angle), 13f + 5.4f * sin(angle))
                    line(13f, 13f, 16.7f, 15.2f)
                    drawCircle(color, 1.05f * u, point(13f, 13f))
                }
                1 -> {
                    // Calendar rings flex a little, agenda marks settle in a short cascade.
                    drawRoundRect(color, point(4.5f, 5.8f), Size(17f * u, 16f * u),
                        CornerRadius(3f * u), style = stroke)
                    line(4.8f, 10.5f, 21.2f, 10.5f)
                    line(9f, 3.8f - p * 0.5f, 9f, 7.7f)
                    line(17f, 3.8f - p * 0.5f, 17f, 7.7f)
                    line(8.5f, 14.5f, 11f + p * 1.8f, 14.5f)
                    line(8.5f, 18f, 15.5f + p * 1.4f, 18f)
                    drawCircle(color, 0.9f * u, point(17.5f, 14.5f))
                }
                2 -> {
                    // The chart grows from its baseline, never scaling the whole icon.
                    line(4.5f, 21f, 21.5f, 21f)
                    val tops = floatArrayOf(14.5f - p, 10.5f - p * 2.3f, 7.5f - p * 2.8f)
                    tops.forEachIndexed { i, top ->
                        drawRoundRect(color, point(6f + 5.6f * i, top),
                            Size(2.8f * u, (19f - top) * u), CornerRadius(1.1f * u))
                    }
                }
                else -> {
                    // The open book lifts its outer pages without a decorative spin.
                    val lift = p * 1.6f
                    val left = Path().apply {
                        moveTo(13f * u, 7.2f * u)
                        cubicTo(10f * u, 4.4f * u, 6f * u, (5.1f - lift) * u, 3.7f * u, (5.6f - lift) * u)
                        lineTo(3.7f * u, (20.1f - lift * 0.3f) * u)
                        cubicTo(7f * u, 19.5f * u, 10f * u, 19.9f * u, 13f * u, 22f * u)
                        close()
                    }
                    val right = Path().apply {
                        moveTo(13f * u, 7.2f * u)
                        cubicTo(16f * u, 4.4f * u, 20f * u, (5.1f - lift) * u, 22.3f * u, (5.6f - lift) * u)
                        lineTo(22.3f * u, (20.1f - lift * 0.3f) * u)
                        cubicTo(19f * u, 19.5f * u, 16f * u, 19.9f * u, 13f * u, 22f * u)
                        close()
                    }
                    drawPath(left, color, style = stroke)
                    drawPath(right, color, style = stroke)
                    line(7f, 10f - lift * 0.5f, 10f, 10.8f)
                    line(16f, 10.8f, 19f, 10f - lift * 0.5f)
                }
            }
        }
    }
}
