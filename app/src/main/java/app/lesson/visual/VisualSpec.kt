package app.lesson.visual

import app.lesson.math.MathEngine
import app.lesson.math.MathGraph
import java.math.BigDecimal
import org.json.JSONArray
import org.json.JSONObject

internal enum class VisualKind {
    POINT, LINE, SEGMENT, ANGLE, TRIANGLE, CIRCLE, POLYGON, PYTHAGORAS,
    CUBE, BOX, PRISM, PYRAMID, CYLINDER, CONE, SPHERE, GRAPH, SQUARE, RECTANGLE, RHOMBUS, TRAPEZOID;

    val solid get() = this in CUBE..SPHERE
    val rectangularPlane get() = this == SQUARE || this == RECTANGLE
    val quadrilateral get() = rectangularPlane || this == RHOMBUS || this == TRAPEZOID
    val supportsDiagonal get() = quadrilateral || this == CUBE || this == BOX || this == POLYGON
    val controls: List<VisualControl> get() = when (this) {
        POINT -> listOf(x, y)
        LINE -> listOf(angle, y)
        SEGMENT, SQUARE -> listOf(a)
        ANGLE -> listOf(angle)
        TRIANGLE -> listOf(a, b, angle)
        CIRCLE, SPHERE -> listOf(radius)
        POLYGON -> listOf(radius, sides)
        PYTHAGORAS, RECTANGLE -> listOf(a, b)
        RHOMBUS -> listOf(a, angle)
        TRAPEZOID -> listOf(a, b, height, x)
        CUBE -> listOf(a)
        BOX -> listOf(a, b, height)
        PRISM, PYRAMID -> listOf(radius, sides, height)
        CYLINDER, CONE -> listOf(radius, height)
        GRAPH -> listOf(coefficientA, coefficientB, coefficientC)
    }
}

internal data class VisualControl(val id: String, val min: Double, val max: Double, val initial: Double) {
    fun accepts(value: Double) = value.isFinite() && value in min..max && (id != "n" || value == value.toInt().toDouble())
}

private val a = VisualControl("a", .5, 16.0, 4.0)
private val b = VisualControl("b", .5, 16.0, 3.0)
private val height = VisualControl("h", .5, 16.0, 5.0)
private val radius = VisualControl("r", .5, 12.0, 3.0)
private val sides = VisualControl("n", 3.0, 12.0, 5.0)
private val angle = VisualControl("θ", 5.0, 175.0, 60.0)
private val x = VisualControl("x", -12.0, 12.0, 2.0)
private val y = VisualControl("y", -12.0, 12.0, 1.0)
private val coefficientA = VisualControl("a", -10.0, 10.0, 1.0)
private val coefficientB = VisualControl("b", -10.0, 10.0, 0.0)
private val coefficientC = VisualControl("c", -10.0, 10.0, 0.0)
private val variable = Regex("(?<![A-Za-z])[abc](?![A-Za-z])")
private val formula = Regex("[0-9a-zA-Z.x×÷*+−/^()= %²³-]{1,140}")
private val unsafeTitle = Regex("(?i)[<>]|javascript:")
private val lengthUnits = setOf("mm", "cm", "dm", "m")

/** V1 describes closed scene types. Construction, ranges and stage order are local to each type. */
@ConsistentCopyVisibility
internal data class VisualSpec private constructor(
    val kind: VisualKind,
    val title: String,
    val parameters: Map<String, Double>,
    val expression: String?,
    val section: Boolean,
    val enabledControls: Set<String>? = null,
    val stageLabels: List<String> = emptyList(),
    val unit: String? = null,
    val diagonals: Boolean = false,
) {
    val controls get() = kind.controls.filter { control ->
        shows(control.id) && (kind != VisualKind.GRAPH || variable.findAll(expression.orEmpty()).any { it.value == control.id })
    }
    fun shows(id: String) = enabledControls?.contains(id) != false
    fun value(id: String) = parameters[id] ?: kind.controls.first { it.id == id }.initial

    fun withSection(): VisualSpec? =
        if (kind.solid) copy(section = true, enabledControls = enabledControls?.plus("section")) else null

    fun withDiagonals(): VisualSpec? =
        if (kind.quadrilateral) copy(diagonals = true, enabledControls = enabledControls?.plus("diagonal")) else null

    fun update(id: String, value: Double): VisualSpec {
        val control = controls.firstOrNull { it.id == id } ?: return this
        if (!value.isFinite()) return this
        val clamped = value.coerceIn(control.min, control.max)
        val candidate = if (id == "n") kotlin.math.round(clamped) else kotlin.math.round(clamped * 100) / 100
        val updated = copy(parameters = parameters + (id to candidate))
        return if (kind != VisualKind.GRAPH || updated.graph() != null) updated else this
    }

    fun graph(): MathGraph? {
        val input = expression ?: return null
        val replaced = input.replace(variable) { match ->
            "(" + BigDecimal.valueOf(value(match.value)).stripTrailingZeros().toPlainString() + ")"
        }
        return MathEngine.graph(if ('=' in replaced) replaced else "y=" + replaced)
    }

    fun json(): JSONObject = JSONObject().put("version", 1).put("kind", kind.name).put("title", title)
        .put("parameters", JSONObject(parameters)).put("section", section).apply {
            expression?.let { put("expression", it) }
            enabledControls?.let { put("controls", JSONArray(it.sorted())) }
            if (stageLabels.isNotEmpty()) put("steps", JSONArray(stageLabels))
            unit?.let { put("unit", it) }
            if (diagonals) put("diagonals", true)
        }

    fun reference(showDiagonals: Boolean = diagonals) = json().apply {
        remove("title")
        remove("controls")
        remove("steps")
        if (kind.quadrilateral) {
            if (showDiagonals) put("diagonals", true) else remove("diagonals")
        }
    }.toString()

    companion object {
        val contract = """
            VISUAL: spec object with version:1, kind, optional title, optional parameters object, optional section boolean.
            Kinds and editable parameters: POINT(x,y); LINE(θ,y); SEGMENT(a); ANGLE(θ); TRIANGLE(a,b,θ);
            CIRCLE(r); POLYGON(r,n) regular; SQUARE(a) exact side length; RECTANGLE(a,b) two side lengths;
            RHOMBUS(a,θ) equal sides; TRAPEZOID(a,b,h,x) parallel bases a and b, height h and top-base offset x.
            PYTHAGORAS(a,b) right legs; CUBE(a); BOX(a,b,h);
            PRISM(r,n,h) and PYRAMID(r,n,h) regular base circumradius; CYLINDER(r,h); CONE(r,h); SPHERE(r); GRAPH(a,b,c).
            For GRAPH add expression "y=a*x^2+b*x+c" or another linear/quadratic expression using x, with optional coefficients a,b,c.
            All parameters are numbers; lengths 0.5–16, r 0.5–12, θ 5–175 degrees, n integer 3–12,
            point coordinates/intercept -12–12, graph coefficients -10–10. Omit parameters to use defaults.
            section is only for solids, true to show an interactive horizontal section. Use one scene per VISUAL block.
            SQUARE, RECTANGLE, RHOMBUS and TRAPEZOID allow unit ("mm", "cm", "dm", "m") and diagonals:true.
            Example for a square with a 5 cm side: {"version":1,"kind":"SQUARE","parameters":{"a":5},"unit":"cm"}.
            Optional controls: array of editable parameter IDs and/or vertices, hidden, section, diagonal.
            hidden and section only for solids; diagonal only for CUBE, BOX, POLYGON, SQUARE, RECTANGLE, RHOMBUS and TRAPEZOID. Omit to give standard controls.
            Optional steps: up to three short construction captions in order. Captions follow the app's base, build,
            explore stages (PYTHAGORAS: leg, two squares, compare areas). The engine computes all measurements.
            Never include other coordinates, executable code, markup or invented measurements.
        """.trimIndent()

        fun parse(raw: JSONObject): VisualSpec {
            require(raw.keys().asSequence().all { it in setOf("version", "kind", "title", "parameters", "expression", "section", "controls", "steps", "unit", "diagonals") })
            require(raw.get("version") == 1)
            val kind = VisualKind.valueOf(raw.get("kind") as String)
            val title = if (raw.has("title")) raw.get("title") as String else ""
            require(title.length <= 100 && !unsafeTitle.containsMatchIn(title) && title.none(Char::isISOControl))
            val values = if (raw.has("parameters")) raw.getJSONObject("parameters") else JSONObject()
            val parameters = values.keys().asSequence().associateWith { id ->
                val control = kind.controls.firstOrNull { it.id == id } ?: error("Unknown visual parameter")
                (values.get(id) as Number).toDouble().also { require(control.accepts(it)) }
            }
            val section = if (raw.has("section")) raw.get("section") as Boolean else false
            require(kind.solid || !section)
            val unit = if (raw.has("unit")) (raw.get("unit") as String).also {
                require(kind.quadrilateral && it in lengthUnits)
            } else null
            val diagonals = if (raw.has("diagonals")) (raw.get("diagonals") as Boolean).also {
                require(kind.quadrilateral)
            } else false
            val expression = if (raw.has("expression")) raw.get("expression") as String else null
            require((kind == VisualKind.GRAPH) == (expression != null))
            if (expression != null) {
                require(formula.matches(expression))
                require('=' !in expression || (expression.count { it == '=' } == 1 && expression.substringBefore('=').trim() == "y"))
            }
            val allowed = kind.controls.mapTo(mutableSetOf()) { it.id }
            if (kind != VisualKind.GRAPH) allowed += "vertices"
            if (kind.solid) allowed += listOf("hidden", "section")
            if (kind.supportsDiagonal) allowed += "diagonal"
            if (expression != null) {
                val used = variable.findAll(expression).map { it.value }.toSet()
                require(parameters.keys.all { it in used })
                allowed.retainAll(used)
            }
            val controls = if (raw.has("controls")) {
                val values = raw.getJSONArray("controls")
                require(values.length() <= allowed.size)
                List(values.length()) { index -> (values.get(index) as String).also { require(it in allowed) } }
                    .toSet().also { require(it.size == values.length()) }
            } else null
            val steps = if (raw.has("steps")) {
                val values = raw.getJSONArray("steps")
                require(kind != VisualKind.GRAPH && values.length() in 1..3)
                List(values.length()) { index ->
                    (values.get(index) as String).also {
                        require(it.isNotBlank() && it.length <= 110 && !unsafeTitle.containsMatchIn(it) && it.none(Char::isISOControl))
                    }
                }
            } else emptyList()
            return VisualSpec(kind, title.trim(), parameters, expression, section, controls, steps, unit, diagonals).also { spec ->
                if (kind == VisualKind.GRAPH) require(spec.graph() != null)
            }
        }

        fun localGraph(expression: String): VisualSpec? = runCatching {
            parse(JSONObject().put("version", 1).put("kind", "GRAPH").put("expression", expression))
        }.getOrNull()
    }
}
