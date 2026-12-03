package app.lesson.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp

internal enum class SettingsSymbol {
    Profile, Appearance, Touch, Home, Notifications, Calendar, Intelligence, Language, Backup, Access,
}

/** Each symbol has a moving detail that describes what its settings control. */
@Composable
internal fun SettingsGlyph(symbol: SettingsSymbol, tint: Color, progress: () -> Float) {
    Canvas(Modifier.size(22.dp)) {
        val unit = size.width / 24f
        val open = progress().coerceIn(0f, 1.12f)
        val ink = Stroke(width = 1.55f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun point(x: Float, y: Float) = Offset(x * unit, y * unit)
        fun circle(x: Float, y: Float, radius: Float, filled: Boolean = false) {
            if (filled) drawCircle(tint, radius * unit, point(x, y))
            else drawCircle(tint, radius * unit, point(x, y), style = ink)
        }
        fun line(x: Float, y: Float, toX: Float, toY: Float) =
            drawLine(tint, point(x, y), point(toX, toY), ink.width, StrokeCap.Round)
        fun box(x: Float, y: Float, width: Float, height: Float, radius: Float) =
            drawRoundRect(tint, point(x, y), Size(width * unit, height * unit), CornerRadius(radius * unit), style = ink)
        fun outline(path: Path.() -> Unit) = drawPath(Path().apply(path), tint, style = ink)
        fun Path.move(x: Float, y: Float) = moveTo(x * unit, y * unit)
        fun Path.edge(x: Float, y: Float) = lineTo(x * unit, y * unit)
        fun Path.curve(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) =
            cubicTo(x1 * unit, y1 * unit, x2 * unit, y2 * unit, x3 * unit, y3 * unit)

        when (symbol) {
            SettingsSymbol.Profile -> {
                circle(12f, 8f - open, 3.1f)
                val reach = 4.4f + open * 1.7f
                outline {
                    move(12f - reach, 20f); edge(12f - reach, 18.5f)
                    curve(12f - reach, 13.4f, 12f + reach, 13.4f, 12f + reach, 18.5f)
                    edge(12f + reach, 20f)
                }
            }
            SettingsSymbol.Appearance -> {
                rotate(open * 34f, pivot = point(12f, 12f)) {
                    outline {
                        move(12f, 3f); curve(6f, 3f, 3f, 7f, 3f, 12f)
                        curve(3f, 17f, 7f, 21f, 12f, 21f)
                        curve(15.7f, 21f, 16.8f, 17.4f, 14f, 15.9f)
                        curve(12f, 14.6f, 13.4f, 12f, 15.9f, 12f)
                        curve(20.5f, 12.7f, 22f, 11.5f, 20.4f, 7.5f)
                        curve(19f, 4.4f, 15f, 3f, 12f, 3f)
                    }
                    circle(8f, 13.5f, .9f, true); circle(8.8f, 8.5f, .9f, true)
                    circle(13f, 6.6f, .9f, true); circle(17f, 8f, .9f, true)
                }
            }
            SettingsSymbol.Touch -> {
                val shift = open * 2.2f
                val finger = 10.6f + shift
                outline {
                    move(4.8f + shift, 16.4f); edge(8.8f + shift, 20.5f); edge(16.8f + shift, 20.5f)
                    edge(18.6f + shift, 15f); curve(19.2f + shift, 12f, 16f + shift, 11.2f, 13.5f + shift, 11.2f)
                    edge(finger, 4.8f); curve(9f + shift, 3f, 7.4f + shift, 4.2f, 7.8f + shift, 6.1f)
                    edge(9.6f + shift, 15f); edge(6.4f + shift, 13.8f)
                    curve(4.4f + shift, 13f, 3.7f + shift, 15f, 4.8f + shift, 16.4f)
                }
            }
            SettingsSymbol.Home -> {
                val gap = open * 1.35f
                box(5f - gap, 5f - gap, 6f, 6f, 1.2f); box(13f + gap, 5f - gap, 6f, 6f, 1.2f)
                box(5f - gap, 13f + gap, 6f, 6f, 1.2f); box(13f + gap, 13f + gap, 6f, 6f, 1.2f)
            }
            SettingsSymbol.Notifications -> {
                rotate(20f * open, pivot = point(12f, 5f)) {
                    outline {
                        move(5f, 16f); edge(7f, 13f); edge(7f, 9.6f)
                        curve(7f, 2.9f, 17f, 2.9f, 17f, 9.6f)
                        edge(17f, 13f); edge(19f, 16f); close()
                        move(10f, 19f); curve(10.5f, 21.2f, 13.5f, 21.2f, 14f, 19f)
                    }
                }
            }
            SettingsSymbol.Calendar -> {
                box(4.2f, 6f, 15.6f, 14.5f, 2f)
                line(8f, 4f, 8f, 8f); line(16f, 4f, 16f, 8f); line(4.2f, 10.5f, 19.8f, 10.5f)
                val check = Path().apply {
                    move(8.2f, 15.7f); edge(10.8f, 18.1f); edge(15.7f, 13.1f)
                }
                drawPath(check, tint.copy(alpha = open.coerceAtMost(1f)), style = ink)
                drawCircle(tint.copy(alpha = (1f - open).coerceAtLeast(0f)), radius = 1.2f * unit, center = point(12f, 15.6f))
            }
            SettingsSymbol.Intelligence -> {
                fun spark(x: Float, y: Float, radius: Float) = outline {
                    move(x, y - radius); edge(x + radius * .29f, y - radius * .29f)
                    edge(x + radius, y); edge(x + radius * .29f, y + radius * .29f)
                    edge(x, y + radius); edge(x - radius * .29f, y + radius * .29f)
                    edge(x - radius, y); edge(x - radius * .29f, y - radius * .29f); close()
                }
                rotate(open * 15f, pivot = point(10.5f, 13.7f)) { spark(10.5f, 13.7f, 5.1f + open * .9f) }
                spark(17.7f + open, 6.5f - open, 2.2f + open * .45f)
            }
            SettingsSymbol.Language -> {
                circle(12f, 12f, 8f)
                line(4.3f, 12f, 19.7f, 12f)
                rotate(open * 22f, pivot = point(12f, 12f)) {
                    drawOval(tint, topLeft = point(8f, 4f), size = Size(8f * unit, 16f * unit), style = ink)
                }
            }
            SettingsSymbol.Backup -> {
                outline {
                    move(4f, 8f); edge(4f, 6.2f)
                    curve(4f, 5.3f, 4.8f, 5f, 5.6f, 5f)
                    edge(9.2f, 5f); edge(11.6f, 7f); edge(18.4f, 7f)
                    curve(19.4f, 7f, 20f, 7.6f, 20f, 8.6f)
                    edge(20f, 18.4f); curve(20f, 19.4f, 19.4f, 20f, 18.4f, 20f)
                    edge(5.6f, 20f); curve(4.6f, 20f, 4f, 19.4f, 4f, 18.4f); close()
                }
                val lift = 1.6f * open
                line(12f, 17f - lift, 12f, 11f - lift)
                line(9.2f, 13.8f - lift, 12f, 11f - lift); line(12f, 11f - lift, 14.8f, 13.8f - lift)
            }
            SettingsSymbol.Access -> {
                outline {
                    move(12f, 3.8f); edge(19.3f, 7f); edge(19.3f, 12.1f)
                    curve(19.3f, 16.2f, 15.1f, 19.7f, 12f, 21.1f)
                    curve(8.9f, 19.7f, 4.7f, 16.2f, 4.7f, 12.1f)
                    edge(4.7f, 7f); close()
                }
                rotate(-open * 13f, pivot = point(12f, 12.5f)) {
                    line(8.8f, 12.5f, 11.2f, 14.9f); line(11.2f, 14.9f, 15.3f, 10.6f)
                }
            }
        }
    }
}
