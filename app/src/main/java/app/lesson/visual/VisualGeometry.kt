package app.lesson.visual

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

internal data class VisualPoint(val x: Double, val y: Double, val z: Double = 0.0) {
    operator fun plus(other: VisualPoint) = VisualPoint(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: VisualPoint) = VisualPoint(x - other.x, y - other.y, z - other.z)
    operator fun times(scale: Double) = VisualPoint(x * scale, y * scale, z * scale)
    fun lengthSquared() = x * x + y * y + z * z
}

internal data class VisualPath(val points: List<VisualPoint>, val closed: Boolean = false, val accent: Int = 0)
internal data class VisualPlane(
    val outline: List<VisualPoint>,
    val paths: List<VisualPath>,
    val area: Double? = null,
    val length: Double? = null,
    val perimeter: Double? = null,
    val diagonals: List<VisualPath> = emptyList(),
)

internal fun VisualSpec.plane(stage: Int): VisualPlane {
    fun point(x: Double, y: Double) = VisualPoint(x, y)
    fun line(vararg points: VisualPoint) = VisualPath(points.toList())
    val zero = point(0.0, 0.0)
    return when (kind) {
        VisualKind.POINT -> VisualPlane(listOf(point(value("x"), value("y"))), emptyList())
        VisualKind.LINE -> {
            val radians = value("θ") * PI / 180
            val center = point(0.0, value("y"))
            val direction = point(cos(radians), sin(radians))
            val points = listOf(center - direction * 20.0, center + direction * 20.0)
            VisualPlane(points, listOf(VisualPath(points)))
        }
        VisualKind.SEGMENT -> {
            val end = point(value("a"), 0.0)
            VisualPlane(listOf(zero, end), listOf(line(zero, end)), length = value("a"))
        }
        VisualKind.SQUARE, VisualKind.RECTANGLE, VisualKind.RHOMBUS, VisualKind.TRAPEZOID -> {
            val bottomBase = value("a")
            val topBase = if (kind == VisualKind.TRAPEZOID) value("b") else bottomBase
            val radians = if (kind == VisualKind.RHOMBUS) value("θ") * PI / 180 else PI / 2
            val height = when (kind) {
                VisualKind.RECTANGLE -> value("b")
                VisualKind.RHOMBUS -> bottomBase * sin(radians)
                VisualKind.TRAPEZOID -> value("h")
                else -> bottomBase
            }
            val offset = when (kind) {
                VisualKind.RHOMBUS -> bottomBase * cos(radians)
                VisualKind.TRAPEZOID -> value("x")
                else -> 0.0
            }
            val vertices = listOf(zero, point(bottomBase, 0.0), point(offset + topBase, height), point(offset, height))
            val paths = if (stage == 0) listOf(line(vertices[0], vertices[1])) else listOf(VisualPath(vertices, true))
            val diagonals = if (stage == 0) emptyList() else listOf(line(vertices[0], vertices[2]), line(vertices[1], vertices[3]))
            VisualPlane(
                outline = if (stage == 0) vertices.take(2) else vertices,
                paths = paths,
                area = (bottomBase + topBase) * height / 2,
                length = hypot(bottomBase, height).takeIf { kind.rectangularPlane },
                perimeter = bottomBase + topBase + hypot(offset, height) + hypot(offset + topBase - bottomBase, height),
                diagonals = diagonals,
            )
        }
        VisualKind.ANGLE, VisualKind.TRIANGLE, VisualKind.PYTHAGORAS -> {
            val proof = kind == VisualKind.PYTHAGORAS
            val angleOnly = kind == VisualKind.ANGLE
            val a = if (angleOnly) 4.0 else value("a")
            val b = if (angleOnly) 4.0 else value("b")
            val radians = if (proof) PI / 2 else value("θ") * PI / 180
            val endA = point(a, 0.0)
            val endB = point(b * cos(radians), b * sin(radians))
            val vertices = listOf(zero, endA, endB)
            val paths = mutableListOf(line(zero, endA, endB).takeIf { !angleOnly && stage > 0 }
                ?: line(zero, endA))
            if (stage > 0) paths += line(zero, endB)
            if (stage > 0) {
                val radius = minOf(a,b) * .22
                paths += VisualPath(List(21) { index -> point(radius * cos(radians * index / 20), radius * sin(radians * index / 20)) }, accent = 2)
            }
            if (proof && stage > 0) {
                for (edge in 0 until if (stage > 1) 3 else 2) {
                    val (p, q) = when (edge) { 0 -> zero to endA; 1 -> endB to zero; else -> endA to endB }
                    val delta = q - p
                    val outward = point(delta.y, -delta.x)
                    paths += VisualPath(listOf(p, q, q + outward, p + outward), true, edge + 1)
                }
            }
            VisualPlane(vertices, paths,
                area = (a * b * sin(radians) / 2).takeUnless { angleOnly },
                length = hypot(endA.x - endB.x, endA.y - endB.y).takeIf { proof })
        }
        VisualKind.CIRCLE, VisualKind.POLYGON -> {
            val r = value("r")
            val circle = kind == VisualKind.CIRCLE
            val count = if (circle) 64 else value("n").toInt()
            val points = ring(count, r, 0.0)
            val area = if (circle) PI * r * r else count * r * r * sin(2 * PI / count) / 2
            val paths = mutableListOf(VisualPath(points, true))
            if (stage > 0) paths += VisualPath(listOf(zero, points.first()), accent = 2)
            VisualPlane(if (circle) listOf(zero) else points, paths, area)
        }
        else -> error("Expected planar scene")
    }
}

internal data class VisualMesh(
    val vertices: List<VisualPoint>,
    val faces: List<List<Int>>,
    val section: List<VisualPoint>,
    val surfaceArea: Double,
    val volume: Double,
    val labelVertices: Boolean,
)

private fun ring(count: Int, radius: Double, z: Double) = List(count) { index ->
    val angle = 2 * PI * index / count
    VisualPoint(radius * cos(angle), radius * sin(angle), z)
}

internal fun VisualSpec.mesh(fraction: Double): VisualMesh {
    val level = fraction.coerceIn(.02, .98)
    if (kind == VisualKind.SPHERE) {
        val radius = value("r")
        val width = 24
        val bands = 12
        val vertices = (1 until bands).flatMap { latitude ->
            val theta = PI * latitude / bands
            ring(width, radius * sin(theta), radius * cos(theta))
        } + listOf(VisualPoint(0.0, 0.0, radius), VisualPoint(0.0, 0.0, -radius))
        val rows = bands - 1
        val faces = buildList {
            for (row in 0 until rows - 1) for (column in 0 until width) {
                val next = (column + 1) % width
                add(listOf(row * width + column, (row + 1) * width + column, (row + 1) * width + next, row * width + next))
            }
            for (column in 0 until width) {
                val next = (column + 1) % width
                add(listOf(vertices.lastIndex - 1, column, next))
                add(listOf(vertices.lastIndex, (rows - 1) * width + next, (rows - 1) * width + column))
            }
        }
        val z = radius * (2 * level - 1)
        return VisualMesh(vertices, faces, ring(48, sqrt(radius * radius - z * z), z),
            4 * PI * radius * radius, 4 * PI * radius * radius * radius / 3, false)
    }
    val rectangular = kind == VisualKind.CUBE || kind == VisualKind.BOX
    val round = kind == VisualKind.CYLINDER || kind == VisualKind.CONE
    val pointed = kind == VisualKind.PYRAMID || kind == VisualKind.CONE
    val h = if (kind == VisualKind.CUBE) value("a") else value("h")
    val bottom = -h / 2
    val radius = if (rectangular) 0.0 else value("r")
    val base = if (rectangular) {
        val halfA = value("a") / 2
        val halfB = if (kind == VisualKind.CUBE) halfA else value("b") / 2
        listOf(VisualPoint(-halfA, -halfB, bottom), VisualPoint(halfA, -halfB, bottom),
            VisualPoint(halfA, halfB, bottom), VisualPoint(-halfA, halfB, bottom))
    } else ring(if (round) 32 else value("n").toInt(), radius, bottom)
    val n = base.size
    val vertices = base + if (pointed) listOf(VisualPoint(0.0, 0.0, h / 2)) else base.map { it.copy(z = h / 2) }
    val faces = buildList {
        add((n - 1 downTo 0).toList())
        if (!pointed) add((n until 2 * n).toList())
        for (i in base.indices) {
            val next = (i + 1) % n
            add(if (pointed) listOf(i, next, n) else listOf(i, next, n + next, n + i))
        }
    }
    val baseArea = when {
        round -> PI * radius * radius
        rectangular -> value("a") * (if (kind == VisualKind.CUBE) value("a") else value("b"))
        else -> n * radius * radius * sin(2 * PI / n) / 2
    }
    val perimeter = if (round) 2 * PI * radius else base.indices.sumOf { index ->
        sqrt((base[index] - base[(index + 1) % n]).lengthSquared())
    }
    val apothem = if (round) radius else radius * cos(PI / n)
    val lateral = if (pointed) perimeter * hypot(apothem, h) / 2 else perimeter * h
    val scale = if (pointed) 1 - level else 1.0
    val crossSection = base.map { VisualPoint(it.x * scale, it.y * scale, bottom + h * level) }
    return VisualMesh(vertices, faces, crossSection, lateral + baseArea * if (pointed) 1 else 2,
        baseArea * h / if (pointed) 3 else 1, !round)
}

internal fun triangleLegSquares(a: Double, b: Double): String? =
    app.lesson.math.MathEngine.solve(java.math.BigDecimal.valueOf(a).toPlainString() + "^2+" +
        java.math.BigDecimal.valueOf(b).toPlainString() + "^2").takeIf { it.verified }?.answer
