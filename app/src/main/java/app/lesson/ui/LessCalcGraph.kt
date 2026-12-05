package app.lesson.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.lesson.math.MathGraph
import java.text.NumberFormat
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow

internal data class GraphViewport(val x: Double = 0.0, val y: Double = 0.0, val span: Double = 10.0)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LessCalcGraph(
    graph: MathGraph, modifier: Modifier = Modifier, viewport: GraphViewport? = null,
    onViewportChanged: ((GraphViewport) -> Unit)? = null,
) {
    val w = LocalWords.current
    val colors = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelSmall
    val textMeasurer = rememberTextMeasurer()
    val tickFormatter = remember(w.language) {
        NumberFormat.getNumberInstance(w.locale).apply {
            maximumFractionDigits = 4
            isGroupingUsed = false
        }
    }
    var savedX by rememberSaveable(graph.label) { mutableStateOf(0.0) }
    var savedY by rememberSaveable(graph.label) { mutableStateOf(0.0) }
    var savedSpan by rememberSaveable(graph.label) { mutableStateOf(10.0) }
    val liveChange by rememberUpdatedState(onViewportChanged)
    fun update(next: GraphViewport) {
        val change = liveChange
        if (change != null) change(next) else {
            savedX = next.x
            savedY = next.y
            savedSpan = next.span
        }
    }
    val liveViewport by rememberUpdatedState(viewport)
    fun current() = liveViewport ?: GraphViewport(savedX, savedY, savedSpan)
    val (centerX, centerY, span) = current()
    fun changeSpan(factor: Double) = update(current().let { it.copy(span = (it.span * factor).coerceIn(.08, 10_000.0)) })

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(w.t("Graph", "График", "Grafic"), style = MaterialTheme.typography.titleMedium)
        LessonMathNotation(graph.label, style = MaterialTheme.typography.bodyMedium)
        val label = w.t("Graph of ${graph.label}", "График ${graph.label}", "Graficul funcției ${graph.label}")
        Canvas(
            Modifier.fillMaxWidth().height(244.dp).testTag("lesscalc_graph")
                .clip(RoundedCornerShape(16.dp))
                .background(colors.surfaceContainerLowest)
                .semantics { contentDescription = label }
                .pointerInput(graph.label) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        val width = size.width.toDouble()
                        if (width <= 0.0 || !zoom.isFinite() || zoom <= 0f) return@detectTransformGestures
                        val center = current()
                        val previous = center.span / width
                        val nextSpan = (center.span / zoom).coerceIn(.08, 10_000.0)
                        val updated = nextSpan / width
                        val offsetX = centroid.x - width / 2
                        val offsetY = centroid.y - size.height / 2.0
                        update(GraphViewport(
                            (center.x + offsetX * (previous - updated) - pan.x * updated).coerceIn(-1_000_000.0, 1_000_000.0),
                            (center.y - offsetY * (previous - updated) + pan.y * updated).coerceIn(-1_000_000.0, 1_000_000.0),
                            nextSpan,
                        ))
                    }
                }
        ) {
            if (size.width <= 0f || size.height <= 0f) return@Canvas
            val scale = size.width / span
            val left = centerX - size.width / (2 * scale)
            val right = centerX + size.width / (2 * scale)
            val bottom = centerY - size.height / (2 * scale)
            val top = centerY + size.height / (2 * scale)
            fun px(world: Double) = ((world - left) * scale).toFloat()
            fun py(world: Double) = ((top - world) * scale).toFloat()
            val tick = graphTick(maxOf(48.dp.toPx(), labelStyle.fontSize.toPx() * 5) / scale)
            val xAxis = py(0.0)
            val yAxis = px(0.0)
            val grid = colors.outlineVariant.copy(alpha = .63f)
            val axis = colors.onSurfaceVariant.copy(alpha = .75f)
            val axisStroke = 1.25.dp.toPx()

            clipRect {
                for (i in ceil(left / tick).toInt()..floor(right / tick).toInt()) {
                    val x = px(i * tick)
                    drawLine(if (i == 0) axis else grid, Offset(x, 0f), Offset(x, size.height),
                        if (i == 0) axisStroke else 1.dp.toPx())
                    val text = tickFormatter.format(i * tick)
                    val measured = textMeasurer.measure(text, labelStyle.copy(color = colors.onSurfaceVariant))
                    val labelX = (x + 4.dp.toPx()).coerceIn(0f, (size.width - measured.size.width).coerceAtLeast(0f))
                    val labelY = (xAxis + 4.dp.toPx()).coerceIn(0f, (size.height - measured.size.height).coerceAtLeast(0f))
                    drawText(measured, topLeft = Offset(labelX, labelY))
                }
                for (i in ceil(bottom / tick).toInt()..floor(top / tick).toInt()) {
                    val y = py(i * tick)
                    drawLine(if (i == 0) axis else grid, Offset(0f, y), Offset(size.width, y),
                        if (i == 0) axisStroke else 1.dp.toPx())
                    if (i == 0) continue
                    val text = tickFormatter.format(i * tick)
                    val measured = textMeasurer.measure(text, labelStyle.copy(color = colors.onSurfaceVariant))
                    val labelX = (yAxis + 4.dp.toPx()).coerceIn(0f, (size.width - measured.size.width).coerceAtLeast(0f))
                    val labelY = (y + 3.dp.toPx()).coerceIn(0f, (size.height - measured.size.height).coerceAtLeast(0f))
                    drawText(measured, topLeft = Offset(labelX, labelY))
                }
                val curve = Path()
                val samples = (size.width / 2.dp.toPx()).toInt().coerceIn(100, 512)
                var currentSegment = false
                for (i in 0..samples) {
                    val x = left + (right - left) * i / samples
                    val y = graph.evaluate(x)?.takeIf { it.isFinite() }
                    if (y == null) {
                        currentSegment = false
                        continue
                    }
                    val point = Offset(px(x), py(y.coerceIn(bottom - 2 * span, top + 2 * span)))
                    if (currentSegment) curve.lineTo(point.x, point.y) else curve.moveTo(point.x, point.y)
                    currentSegment = true
                }
                drawPath(curve, colors.primary, style = Stroke(2.25.dp.toPx(), cap = StrokeCap.Round))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            LessonTextButton(onClick = { changeSpan(.7) }) {
                Text(w.t("Zoom in", "Приблизить", "Mărește"))
            }
            LessonTextButton(onClick = { changeSpan(1 / .7) }) {
                Text(w.t("Zoom out", "Отдалить", "Micșorează"))
            }
            LessonTextButton(onClick = {
                update(GraphViewport())
            }) {
                Text(w.t("Reset view", "Сбросить вид", "Resetează"))
            }
        }
    }
}

private fun graphTick(target: Double): Double {
    val base = 10.0.pow(floor(log10(target)))
    return sequenceOf(1.0, 2.0, 5.0, 10.0).first { it * base >= target } * base
}
