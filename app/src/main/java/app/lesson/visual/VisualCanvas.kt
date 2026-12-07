package app.lesson.visual

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

private data class Projected(val x: Double, val y: Double, val depth: Double)

private fun project(point: VisualPoint, view: VisualPosition): Projected {
    val x = point.x * cos(view.yaw.toDouble()) - point.y * sin(view.yaw.toDouble())
    val y = point.x * sin(view.yaw.toDouble()) + point.y * cos(view.yaw.toDouble())
    val vertical = point.z * cos(view.pitch.toDouble()) - y * sin(view.pitch.toDouble())
    val depth = y * cos(view.pitch.toDouble()) + point.z * sin(view.pitch.toDouble())
    return Projected(x, vertical, depth)
}

private class CanvasMapping(points: List<Projected>, width: Float, height: Float, view: VisualPosition) {
    private val minX = points.minOf(Projected::x)
    private val maxX = points.maxOf(Projected::x)
    private val minY = points.minOf(Projected::y)
    private val maxY = points.maxOf(Projected::y)
    // Keep a margin in scene units so changing a size changes both the measurements and its visible footprint.
    private val scale = view.zoom * min(width / (2.3 + .77 * (maxX - minX)),
        height / (2.3 + .77 * (maxY - minY))) * .72
    private val centerX = width * (.5f + view.panX)
    private val centerY = height * (.5f + view.panY)

    fun xy(point: Projected) = Offset(
        (centerX + (point.x - (minX + maxX) / 2) * scale).toFloat(),
        (centerY - (point.y - (minY + maxY) / 2) * scale).toFloat(),
    )
}

private fun List<Offset>.containsPoint(p: Offset): Boolean {
    var inside = false
    for (i in indices) {
        val a = this[i]
        val b = this[(i + 1) % size]
        if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) inside = !inside
    }
    return inside
}

private fun DrawScope.visualPath(points: List<Offset>, color: Color, closed: Boolean, fill: Color? = null) {
    if (points.size < 2) return
    val path = Path().apply {
        moveTo(points.first().x, points.first().y)
        points.drop(1).forEach { lineTo(it.x, it.y) }
        if (closed) close()
    }
    fill?.let { drawPath(path, it) }
    drawPath(path, color, style = Stroke(2.dp.toPx()))
}

private class SolidProjection(val mesh: VisualMesh, val view: VisualPosition, width: Float, height: Float) {
    private val points = mesh.vertices.map { project(it, view) }
    private val extent = sqrt(mesh.vertices.maxOf(VisualPoint::lengthSquared))
    private val mapping = CanvasMapping(listOf(Projected(-extent, -extent, 0.0), Projected(extent, extent, 0.0)), width, height, view)
    val pixels = points.map(mapping::xy)
    private val centroidDepth = points.map(Projected::depth).average()
    val faces = mesh.faces.indices.sortedBy { i -> mesh.faces[i].map { points[it].depth }.average() }
    fun front(index: Int): Boolean {
        val face = mesh.faces[index]
        val a = points[face[0]]
        val b = points[face[1]]
        val c = points[face[2]]
        val signed = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
        val faceDepth = face.map { points[it].depth }.average()
        // The projected winding follows the outward-facing mesh winding.
        return signed < -1e-9 || (abs(signed) <= 1e-9 && faceDepth > centroidDepth)
    }
    val section = mesh.section.map { mapping.xy(project(it, view)) }
    fun hit(point: Offset) = faces.lastOrNull { f -> front(f) && mesh.faces[f].map { pixels[it] }.containsPoint(point) } ?: -1
}

@Composable
internal fun VisualGeometryCanvas(
    scene: VisualSpec, view: VisualPosition, description: String, modifier: Modifier, onChange: (VisualPosition) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = colors.onSurface, fontSize = 11.sp)
    val measurer = rememberTextMeasurer()
    val mesh = remember(scene, view.level) { if (scene.kind.solid) scene.mesh(view.level.toDouble()) else null }
    val plane = remember(scene, view.stage) { if (!scene.kind.solid) scene.plane(view.stage) else null }
    val liveView by rememberUpdatedState(view)
    val liveMesh by rememberUpdatedState(mesh)
    val change by rememberUpdatedState(onChange)
    Canvas(modifier.semantics { contentDescription = description }
        .pointerInput(scene.kind) {
            detectTapGestures { point ->
                val solid = liveMesh ?: return@detectTapGestures
                if (!solid.labelVertices) return@detectTapGestures
                val face = SolidProjection(solid, liveView, size.width.toFloat(), size.height.toFloat()).hit(point)
                change(liveView.copy(face = if (liveView.face == face) -1 else face))
            }
        }
        .pointerInput(scene.kind) {
            detectTransformGestures { _, pan, zoom, _ ->
                val current = liveView
                val nextZoom = (current.zoom * zoom).coerceIn(.5f, 4f)
                change(if (scene.kind.solid) current.copy(
                    yaw = (current.yaw + pan.x / 135f) % 6.2831855f,
                    pitch = (current.pitch + pan.y / 135f).coerceIn(-1.56f, 1.56f), zoom = nextZoom,
                ) else current.copy(
                    panX = (current.panX + pan.x / size.width.coerceAtLeast(1)).coerceIn(-2f, 2f),
                    panY = (current.panY + pan.y / size.height.coerceAtLeast(1)).coerceIn(-2f, 2f), zoom = nextZoom,
                ))
            }
        }) {
        if (size.width <= 0 || size.height <= 0) return@Canvas
        fun label(text: String, pixel: Offset) {
            val measured = measurer.measure(text, labelStyle)
            drawText(measured, topLeft = Offset(
                (pixel.x + 4.dp.toPx()).coerceIn(0f, (size.width - measured.size.width).coerceAtLeast(0f)),
                (pixel.y - measured.size.height).coerceIn(0f, (size.height - measured.size.height).coerceAtLeast(0f)),
            ))
        }
        clipRect {
            if (mesh != null) {
                val projection = SolidProjection(mesh, view, size.width, size.height)
                val pixels = projection.pixels
                val edges = LinkedHashMap<Pair<Int, Int>, Boolean>()
                for (index in projection.faces) {
                    val face = mesh.faces[index]
                    val front = projection.front(index)
                    if (view.stage == 0 && index != 0 && scene.kind != VisualKind.SPHERE) continue
                    if (front || view.stage == 0) visualPath(face.map { pixels[it] },
                        Color.Transparent, true, if (index == view.face) colors.tertiary.copy(alpha = .60f) else colors.primary.copy(alpha = .18f))
                    for (i in face.indices) {
                        val u = face[i]; val v = face[(i + 1) % face.size]
                        val pair = min(u,v) to max(u,v)
                        edges[pair] = front || edges[pair] == true || view.stage == 0
                    }
                }
                for ((edge, visible) in edges) {
                    if (visible || view.hidden) drawLine(
                        if (visible) colors.primary else colors.onSurfaceVariant.copy(alpha = .48f),
                        pixels[edge.first], pixels[edge.second], if (visible) 1.35.dp.toPx() else 1.dp.toPx(),
                        pathEffect = if (visible) null else PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
                    )
                }
                if (view.stage > 0 && view.section) visualPath(projection.section, colors.tertiary, true, colors.tertiary.copy(alpha = .28f))
                if (view.stage > 0 && view.diagonal && scene.kind in listOf(VisualKind.CUBE, VisualKind.BOX)) {
                    drawLine(colors.tertiary, pixels[0], pixels[6], 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx())))
                }
                if (view.labels && mesh.labelVertices) {
                    val visibleVertices = edges.filterValues { it }.keys.flatMap { listOf(it.first, it.second) }.toSet()
                    for (index in visibleVertices) label(('A' + index).toString(), pixels[index])
                }
            } else if (plane != null) {
                fun xy(point: VisualPoint) = Projected(point.x, point.y, 0.0)
                val all = if (scene.kind == VisualKind.POINT) plane.outline + listOf(VisualPoint(-12.0,-12.0),VisualPoint(12.0,12.0))
                    else plane.outline + plane.paths.flatMap(VisualPath::points)
                val mapping = CanvasMapping(all.map(::xy), size.width, size.height, view)
                fun pixel(point: VisualPoint) = mapping.xy(xy(point))
                if (scene.kind == VisualKind.POINT || scene.kind == VisualKind.LINE) {
                    drawLine(colors.outlineVariant, pixel(VisualPoint(-40.0,0.0)), pixel(VisualPoint(40.0,0.0)), 1.dp.toPx())
                    drawLine(colors.outlineVariant, pixel(VisualPoint(0.0,-40.0)), pixel(VisualPoint(0.0,40.0)), 1.dp.toPx())
                }
                val accents = listOf(colors.primary, colors.primary, colors.tertiary, colors.secondary)
                for (path in plane.paths) {
                    val color = accents[path.accent]
                    visualPath(path.points.map(::pixel), color, path.closed, if (path.closed) color.copy(alpha = .25f) else null)
                }
                if (view.diagonal) for (diagonal in plane.diagonals) {
                    drawLine(colors.tertiary, pixel(diagonal.points.first()), pixel(diagonal.points.last()),
                        strokeWidth = 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx())))
                }
                if (scene.kind == VisualKind.POINT) drawCircle(colors.tertiary, 5.dp.toPx(), pixel(plane.outline.single()))
                if (scene.kind == VisualKind.POLYGON && view.diagonal) {
                    drawLine(colors.tertiary, pixel(plane.outline[0]), pixel(plane.outline[2]), 2.dp.toPx())
                }
                if (view.labels) plane.outline.forEachIndexed { i, point -> label(('A' + i).toString(), pixel(point)) }
            }
        }
    }
}
