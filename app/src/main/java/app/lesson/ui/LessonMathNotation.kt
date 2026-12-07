package app.lesson.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import app.lesson.math.MathEngine
import app.lesson.math.MathFailure
import app.lesson.math.MathNode
import app.lesson.math.MathOperator
import app.lesson.math.MathParser
import app.lesson.math.MathRelation
import app.lesson.math.MathStatement
import kotlin.math.max

/** Formats the editable linear expression using native text and alignment lines. */
@Composable
internal fun LessonMathNotation(
    expression: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    scrollable: Boolean = true,
) {
    val notation = remember(expression) { mathNotation(expression) }
    val scroll = if (scrollable) Modifier.horizontalScroll(rememberScrollState()) else Modifier
    Row(modifier.clearAndSetSemantics { text = AnnotatedString(expression) }.then(scroll)) {
        MathNotationNode(notation, style)
    }
}

private sealed interface MathNotation {
    data class Glyphs(val text: String) : MathNotation
    data class Line(val terms: List<MathNotation>) : MathNotation
    data class Fraction(val numerator: MathNotation, val denominator: MathNotation) : MathNotation
    data class Power(val base: MathNotation, val exponent: MathNotation) : MathNotation
    data class Radical(val operand: MathNotation) : MathNotation
    data class System(val rows: List<MathNotation>) : MathNotation
}

private val namedFunction = Regex("""^(?:f|g|h)\(x\)\s*=""", RegexOption.IGNORE_CASE)
private val listSeparator = Regex(""",\s+""")

private fun mathNotation(source: String, depth: Int = 0): MathNotation {
    val value = source.trim()
    if (depth >= 5 || value.length > 512 || value.isEmpty()) return MathNotation.Glyphs(value)
    fun part(text: String) = mathNotation(text, depth + 1)

    namedFunction.find(value)?.let { prefix ->
        return MathNotation.Line(listOf(MathNotation.Glyphs(prefix.value + " "), part(value.substring(prefix.range.last + 1))))
    }
    try {
        val statements = MathParser(value).parse()
        if (statements.size == 1) return statements.single().notation()
        if (statements.all { it.relation == MathRelation.EQUAL } && MathEngine.variablesIn(statements).size >= 2) {
            return MathNotation.System(statements.map { it.notation() })
        }
        return statements.map { it.notation() }.notationList("; ")
    } catch (_: MathFailure) {
        // Incomplete input and solver output such as sets can contain symbols outside the parser grammar.
    }

    val startSet = value.indexOf('{')
    if (startSet > 0 && value.endsWith('}')) {
        val members = value.substring(startSet + 1, value.lastIndex).split(listSeparator).map(::part)
        return MathNotation.Line(listOf(MathNotation.Glyphs(value.take(startSet + 1)), members.notationList(", "), MathNotation.Glyphs("}")))
    }
    val items = value.split(listSeparator)
    if (items.size > 1) return items.map(::part).notationList(", ")
    val relation = value.indexOfFirst { it in "=≠<>≤≥" }
    if (relation > 0 && relation < value.lastIndex) {
        return MathNotation.Line(listOf(part(value.take(relation)), MathNotation.Glyphs(" ${value[relation]} "), part(value.drop(relation + 1))))
    }
    return MathNotation.Glyphs(value)
}

private fun List<MathNotation>.notationList(separator: String): MathNotation =
    MathNotation.Line(flatMapIndexed { index, item ->
        if (index == 0) listOf(item) else listOf(MathNotation.Glyphs(separator), item)
    })

private fun MathStatement.notation(): MathNotation {
    val other = right ?: return left.notation()
    return MathNotation.Line(listOf(left.notation(), MathNotation.Glyphs(" ${relation?.symbol.orEmpty()} "), other.notation()))
}

private fun MathNode.notation(): MathNotation = when (this) {
    is MathNode.Number, is MathNode.Variable -> MathNotation.Glyphs(display())
    is MathNode.Group -> MathNotation.Line(listOf(MathNotation.Glyphs("("), inner.notation(), MathNotation.Glyphs(")")))
    is MathNode.Negative -> MathNotation.Line(listOf(MathNotation.Glyphs("−"), inner.notation()))
    is MathNode.Percent -> MathNotation.Line(listOf(inner.notation(), MathNotation.Glyphs("%")))
    is MathNode.Root -> {
        val radical = MathNotation.Radical(inner.notation())
        if (degree == 2) radical else {
            val index = degree.toString().map { "⁰¹²³⁴⁵⁶⁷⁸⁹"[it.digitToInt()] }.joinToString("")
            MathNotation.Line(listOf(MathNotation.Glyphs(index), radical))
        }
    }
    is MathNode.Binary -> when (operator) {
        MathOperator.DIVIDE -> MathNotation.Fraction(left.withoutGroup(), right.withoutGroup())
        MathOperator.POWER -> MathNotation.Power(left.notation(), right.withoutGroup())
        else -> MathNotation.Line(listOf(left.notation(), MathNotation.Glyphs(" ${operator.symbol} "), right.notation()))
    }
}

private fun MathNode.withoutGroup(): MathNotation = (if (this is MathNode.Group) inner else this).notation()

@Composable
private fun MathNotationNode(node: MathNotation, style: TextStyle, modifier: Modifier = Modifier) {
    when (node) {
        is MathNotation.Glyphs -> Text(node.text, modifier, style = style, softWrap = false)
        is MathNotation.Line -> Row(modifier) {
            node.terms.forEach { MathNotationNode(it, style, Modifier.alignByBaseline()) }
        }
        is MathNotation.Fraction -> MathFraction(node, style, modifier)
        is MathNotation.Power -> MathPower(node, style, modifier)
        is MathNotation.Radical -> MathRadical(node, style, modifier)
        is MathNotation.System -> MathSystem(node, style, modifier)
    }
}

private fun TextStyle.mathScript(scale: Float) = copy(
    fontSize = fontSize * scale, lineHeight = lineHeight * scale, letterSpacing = letterSpacing * scale,
)

@Composable
private fun MathFraction(node: MathNotation.Fraction, style: TextStyle, modifier: Modifier) {
    val color = LocalContentColor.current
    Layout(
        modifier = modifier,
        content = {
            MathNotationNode(node.numerator, style.mathScript(.84f))
            MathNotationNode(node.denominator, style.mathScript(.84f))
            Canvas(Modifier) { drawLine(color, Offset(0f, center.y), Offset(size.width, center.y), size.height) }
        },
    ) { children, constraints ->
        val loose = Constraints()
        val numerator = children[0].measure(loose)
        val denominator = children[1].measure(loose)
        val inset = 4.dp.roundToPx()
        val width = max(numerator.width, denominator.width) + inset * 2
        val line = max(1, 1.dp.roundToPx())
        val rule = children[2].measure(Constraints.fixed(width, line))
        val ruleTop = numerator.height
        val height = numerator.height + line + denominator.height
        val baseline = ruleTop + line + (style.fontSize.toPx() * .29f).toInt()
        layout(width.coerceIn(constraints.minWidth, constraints.maxWidth), height, mapOf(FirstBaseline to baseline)) {
            numerator.placeRelative((width - numerator.width) / 2, 0)
            rule.placeRelative(0, ruleTop)
            denominator.placeRelative((width - denominator.width) / 2, ruleTop + line)
        }
    }
}

@Composable
private fun MathPower(node: MathNotation.Power, style: TextStyle, modifier: Modifier) {
    Layout(
        modifier = modifier,
        content = {
            MathNotationNode(node.base, style)
            MathNotationNode(node.exponent, style.mathScript(.68f))
        },
    ) { children, _ ->
        val base = children[0].measure(Constraints())
        val exponent = children[1].measure(Constraints())
        val baseLine = base[FirstBaseline]
        val desiredTop = baseLine - (style.fontSize.toPx() * .55f).toInt() - exponent.height / 2
        val baseTop = max(0, -desiredTop)
        val scriptTop = max(0, desiredTop)
        val spacing = 1.dp.roundToPx()
        layout(base.width + spacing + exponent.width, max(baseTop + base.height, scriptTop + exponent.height),
            mapOf(FirstBaseline to baseTop + baseLine)) {
            base.placeRelative(0, baseTop)
            exponent.placeRelative(base.width + spacing, scriptTop)
        }
    }
}

@Composable
private fun MathRadical(node: MathNotation.Radical, style: TextStyle, modifier: Modifier) {
    val color = LocalContentColor.current
    Layout(
        modifier = modifier,
        content = {
            MathNotationNode(node.operand, style)
            Canvas(Modifier) {
                val corner = (style.fontSize.toPx() * .56f).coerceAtMost(size.width)
                val stroke = 1.25.dp.toPx()
                val line = Path().apply {
                    moveTo(stroke, size.height * .64f)
                    lineTo(corner * .34f, size.height * .64f)
                    lineTo(corner * .57f, size.height - stroke)
                    lineTo(corner, stroke)
                    lineTo(size.width - stroke, stroke)
                }
                drawPath(line, color, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        },
    ) { children, _ ->
        val operand = children[0].measure(Constraints())
        val left = (style.fontSize.toPx() * .64f).toInt()
        val top = 2.dp.roundToPx()
        val width = left + operand.width + 3.dp.roundToPx()
        val height = top + operand.height
        val radical = children[1].measure(Constraints.fixed(width, height))
        layout(width, height, mapOf(FirstBaseline to top + operand[FirstBaseline])) {
            radical.placeRelative(0, 0)
            operand.placeRelative(left, top)
        }
    }
}

@Composable
private fun MathSystem(node: MathNotation.System, style: TextStyle, modifier: Modifier) {
    val color = LocalContentColor.current
    Layout(
        modifier = modifier,
        content = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                node.rows.forEach { MathNotationNode(it, style) }
            }
            Canvas(Modifier) {
                val stroke = 1.25.dp.toPx()
                val edge = size.width - stroke
                val center = size.height / 2
                val inner = size.width * .54f
                val brace = Path().apply {
                    moveTo(edge, stroke)
                    cubicTo(inner, stroke, inner, center * .22f, inner, center * .58f)
                    cubicTo(inner, center * .83f, inner, center, stroke, center)
                    cubicTo(inner, center, inner, center * 1.17f, inner, center * 1.42f)
                    cubicTo(inner, center * 1.78f, inner, size.height - stroke, edge, size.height - stroke)
                }
                drawPath(brace, color, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        },
    ) { children, _ ->
        val equations = children[0].measure(Constraints())
        val width = (style.fontSize.toPx() * .56f).toInt().coerceAtLeast(1)
        val brace = children[1].measure(Constraints.fixed(width, equations.height))
        val gap = 5.dp.roundToPx()
        layout(width + gap + equations.width, equations.height, mapOf(FirstBaseline to equations.height / 2)) {
            brace.placeRelative(0, 0)
            equations.placeRelative(width + gap, 0)
        }
    }
}
