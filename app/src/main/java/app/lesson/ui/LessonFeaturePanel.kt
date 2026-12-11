package app.lesson.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

internal enum class LessonFeature { Alarm, Reminder, DiaryScan, Calculator, Timetable, Devices, Models, Study }

/** Groups the first useful action or current state, with a quiet drawing specific to the tool. */
@Composable
internal fun LessonFeaturePanel(
    feature: LessonFeature,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = lessonTabShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            Modifier.fillMaxWidth().lessonFeatureDrawing(feature).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
internal fun Modifier.lessonFeatureDrawing(feature: LessonFeature): Modifier {
    val ink = LocalLessonMarkColor.current.copy(alpha = .23f)
    return drawWithCache {
        val width = minOf(124.dp.toPx(), size.width * .52f, size.height * 1.15f)
        val left = if (layoutDirection == LayoutDirection.Ltr) size.width - width + 4.dp.toPx() else -4.dp.toPx()
        val top = (size.height - width).coerceAtLeast(0f) / 2f
        fun x(point: Int) = left + point * width / 100f
        fun y(point: Int) = top + point * width / 100f
        val drawing = Path()
        fun line(x1: Int, y1: Int, x2: Int, y2: Int) {
            drawing.moveTo(x(x1), y(y1))
            drawing.lineTo(x(x2), y(y2))
        }
        fun frame(x1: Int, y1: Int, x2: Int, y2: Int, radius: Int = 5) {
            drawing.addRoundRect(RoundRect(Rect(x(x1), y(y1), x(x2), y(y2)), CornerRadius(radius * width / 100f)))
        }
        fun circle(cx: Int, cy: Int, radius: Int) {
            drawing.addOval(Rect(x(cx - radius), y(cy - radius), x(cx + radius), y(cy + radius)))
        }
        when (feature) {
            LessonFeature.Alarm -> {
                circle(52, 53, 33)
                line(52, 31, 52, 54)
                line(52, 54, 66, 61)
                line(18, 28, 33, 14)
                line(71, 14, 86, 28)
                line(31, 79, 25, 88)
                line(73, 79, 79, 88)
            }
            LessonFeature.Reminder -> {
                frame(22, 21, 85, 72)
                frame(12, 31, 75, 82)
                line(25, 46, 36, 56)
                line(36, 56, 54, 41)
                line(26, 68, 59, 68)
            }
            LessonFeature.DiaryScan -> {
                frame(29, 22, 75, 83)
                for (row in listOf(39, 51, 63, 72)) line(38, row, 64, row)
                line(18, 33, 18, 14)
                line(18, 14, 32, 14)
                line(71, 90, 86, 90)
                line(86, 90, 86, 74)
            }
            LessonFeature.Calculator -> {
                frame(19, 19, 84, 83)
                line(30, 40, 71, 40)
                line(34, 60, 51, 60)
                line(42, 51, 42, 69)
                line(61, 57, 73, 57)
                line(61, 64, 73, 64)
            }
            LessonFeature.Timetable -> {
                frame(18, 23, 84, 81)
                line(18, 40, 84, 40)
                line(34, 16, 34, 29)
                line(68, 16, 68, 29)
                line(40, 47, 40, 74)
                line(62, 47, 62, 74)
                line(25, 60, 77, 60)
            }
            LessonFeature.Devices -> {
                frame(12, 19, 47, 78, 7)
                frame(66, 35, 87, 65, 7)
                line(74, 24, 82, 24)
                line(74, 76, 82, 76)
                line(52, 52, 61, 52)
                line(23, 69, 36, 69)
            }
            LessonFeature.Models -> {
                frame(31, 31, 72, 72)
                frame(42, 42, 61, 61)
                for (coordinate in listOf(41, 52, 63)) {
                    line(coordinate, 21, coordinate, 31)
                    line(coordinate, 72, coordinate, 82)
                    line(21, coordinate, 31, coordinate)
                    line(72, coordinate, 82, coordinate)
                }
            }
            LessonFeature.Study -> {
                frame(18, 25, 84, 77)
                line(51, 25, 51, 77)
                line(28, 42, 43, 42)
                line(28, 55, 43, 55)
                line(60, 42, 75, 42)
                line(60, 55, 75, 55)
            }
        }
        val stroke = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        onDrawBehind { drawPath(drawing, ink, style = stroke) }
    }
}
