package app.lesson.math

internal enum class MathOperator(val symbol: String) {
    ADD("+"), SUBTRACT("−"), MULTIPLY("×"), DIVIDE("÷"), POWER("^")
}

internal enum class MathRelation(val symbol: String) {
    EQUAL("="), LESS("<"), AT_MOST("≤"), GREATER(">"), AT_LEAST("≥");

    fun accepts(sign: Int) = when (this) {
        EQUAL -> sign == 0
        LESS -> sign < 0
        AT_MOST -> sign <= 0
        GREATER -> sign > 0
        AT_LEAST -> sign >= 0
    }

    fun reversed() = when (this) {
        EQUAL -> EQUAL
        LESS -> GREATER
        AT_MOST -> AT_LEAST
        GREATER -> LESS
        AT_LEAST -> AT_MOST
    }
}

internal sealed interface MathNode {
    data class Number(val text: String) : MathNode
    data class Variable(val name: Char) : MathNode
    data class Group(val inner: MathNode) : MathNode
    data class Negative(val inner: MathNode) : MathNode
    data class Percent(val inner: MathNode) : MathNode
    data class Root(val degree: Int, val inner: MathNode) : MathNode
    data class Binary(val left: MathNode, val operator: MathOperator, val right: MathNode) : MathNode

    fun display(): String = when (this) {
        is Number -> text
        is Variable -> name.toString()
        is Group -> "(${inner.display()})"
        is Negative -> "−${inner.display()}"
        is Percent -> "${inner.display()}%"
        is Root -> when (degree) {
            2 -> "√(${inner.display()})"
            3 -> "∛(${inner.display()})"
            else -> "root($degree; ${inner.display()})"
        }
        is Binary -> if (operator == MathOperator.POWER) {
            "${left.display()}^${right.display()}"
        } else {
            "${left.display()} ${operator.symbol} ${right.display()}"
        }
    }

    fun collectVariables(into: MutableSet<Char>) {
        when (this) {
            is Number -> Unit
            is Variable -> into += name
            is Group -> inner.collectVariables(into)
            is Negative -> inner.collectVariables(into)
            is Percent -> inner.collectVariables(into)
            is Root -> inner.collectVariables(into)
            is Binary -> {
                left.collectVariables(into)
                right.collectVariables(into)
            }
        }
    }

    fun adjustFirstNumber(adjustment: Int): MathNode? = when (this) {
        is Number -> text.toBigDecimalOrNull()?.add(adjustment.toBigDecimal())?.let { Number(it.toPlainString()) }
        is Variable -> null
        is Group -> inner.adjustFirstNumber(adjustment)?.let { copy(inner = it) }
        is Negative -> inner.adjustFirstNumber(adjustment)?.let { copy(inner = it) }
        is Percent -> inner.adjustFirstNumber(adjustment)?.let { copy(inner = it) }
        is Root -> inner.adjustFirstNumber(adjustment)?.let { copy(inner = it) }
        is Binary -> left.adjustFirstNumber(adjustment)?.let { copy(left = it) }
            ?: right.takeUnless { operator == MathOperator.POWER }?.adjustFirstNumber(adjustment)?.let { copy(right = it) }
    }
}

internal data class MathStatement(val left: MathNode, val relation: MathRelation?, val right: MathNode?) {
    fun display() = right?.let { "${left.display()} ${relation?.symbol} ${it.display()}" } ?: left.display()

    fun collectVariables(into: MutableSet<Char>) {
        left.collectVariables(into)
        right?.collectVariables(into)
    }
}

internal class MathParser(text: String) {
    private enum class Kind {
        NUMBER, VARIABLE, PLUS, MINUS, MULTIPLY, DIVIDE, POWER, SUPERSCRIPT, PERCENT,
        OPEN, CLOSE, SQUARE_ROOT, CUBE_ROOT, INDEXED_ROOT, EQUAL, LESS, AT_MOST,
        GREATER, AT_LEAST, SEPARATOR, END
    }

    private data class Token(val kind: Kind, val text: String = "")

    private val tokens = tokenize(text)
    private var position = 0
    private var depth = 0
    private val next get() = tokens[position]

    fun parse(): List<MathStatement> {
        val result = mutableListOf(statement())
        if (take(Kind.SEPARATOR)) result += statement()
        if (next.kind == Kind.SEPARATOR || next.kind.toRelation() != null) fail(MathIssue.UNSUPPORTED_FORM)
        expect(Kind.END)
        return result
    }

    private fun statement(): MathStatement {
        val left = sum()
        val relation = next.kind.toRelation() ?: return MathStatement(left, null, null)
        position++
        return MathStatement(left, relation, sum())
    }

    private fun sum(): MathNode {
        var result = product()
        while (true) {
            val operation = when {
                take(Kind.PLUS) -> MathOperator.ADD
                take(Kind.MINUS) -> MathOperator.SUBTRACT
                else -> return result
            }
            result = MathNode.Binary(result, operation, product())
        }
    }

    private fun product(): MathNode {
        var result = unary()
        while (true) {
            val operation = when {
                take(Kind.MULTIPLY) -> MathOperator.MULTIPLY
                take(Kind.DIVIDE) -> MathOperator.DIVIDE
                next.kind in IMPLICIT_PRODUCT -> MathOperator.MULTIPLY
                else -> return result
            }
            result = MathNode.Binary(result, operation, unary())
        }
    }

    private fun unary(): MathNode = when {
        take(Kind.PLUS) -> nested { unary() }
        take(Kind.MINUS) -> MathNode.Negative(nested { unary() })
        else -> power()
    }

    private fun power(): MathNode {
        var result = primary()
        var processedPower = false
        while (true) {
            when {
                take(Kind.PERCENT) -> result = MathNode.Percent(result)
                next.kind == Kind.SUPERSCRIPT && !processedPower -> {
                    val exponent = MathNode.Number(next.text)
                    position++
                    result = MathNode.Binary(result, MathOperator.POWER, exponent)
                    processedPower = true
                }
                take(Kind.POWER) -> {
                    if (processedPower) fail(MathIssue.INVALID_SYNTAX)
                    return MathNode.Binary(result, MathOperator.POWER, nested { unary() })
                }
                else -> return result
            }
        }
    }

    private fun primary(): MathNode = when (next.kind) {
        Kind.NUMBER -> MathNode.Number(tokens[position++].text)
        Kind.VARIABLE -> MathNode.Variable(tokens[position++].text.single())
        Kind.OPEN -> {
            position++
            val inner = nested { sum() }
            expect(Kind.CLOSE)
            MathNode.Group(inner)
        }
        Kind.SQUARE_ROOT, Kind.CUBE_ROOT -> {
            val function = tokens[position++]
            val degree = if (function.kind == Kind.SQUARE_ROOT) 2 else 3
            val inner = if (take(Kind.OPEN)) {
                nested { sum() }.also { expect(Kind.CLOSE) }
            } else {
                if (function.text.isNotEmpty()) fail(MathIssue.INVALID_SYNTAX)
                nested { primary() }
            }
            MathNode.Root(degree, inner)
        }
        Kind.INDEXED_ROOT -> {
            position++
            expect(Kind.OPEN)
            if (next.kind != Kind.NUMBER) fail(MathIssue.INVALID_SYNTAX)
            val degree = tokens[position++].text.toIntOrNull() ?: fail(MathIssue.UNSUPPORTED_ROOT)
            if (degree !in 2..MAX_MATH_POWER) fail(MathIssue.UNSUPPORTED_ROOT)
            expect(Kind.SEPARATOR)
            val value = nested { sum() }
            expect(Kind.CLOSE)
            MathNode.Root(degree, value)
        }
        else -> fail(MathIssue.INVALID_SYNTAX)
    }

    private fun <T> nested(block: () -> T): T {
        if (++depth > 32) fail(MathIssue.COMPLEXITY_LIMIT)
        return block().also { depth-- }
    }

    private fun expect(kind: Kind) {
        if (!take(kind)) fail(MathIssue.INVALID_SYNTAX)
    }

    private fun take(kind: Kind): Boolean {
        if (next.kind != kind) return false
        position++
        return true
    }

    private fun Kind.toRelation(): MathRelation? = when (this) {
        Kind.EQUAL -> MathRelation.EQUAL
        Kind.LESS -> MathRelation.LESS
        Kind.AT_MOST -> MathRelation.AT_MOST
        Kind.GREATER -> MathRelation.GREATER
        Kind.AT_LEAST -> MathRelation.AT_LEAST
        else -> null
    }

    private companion object {
        val IMPLICIT_PRODUCT = setOf(Kind.VARIABLE, Kind.OPEN, Kind.SQUARE_ROOT, Kind.CUBE_ROOT, Kind.INDEXED_ROOT)
        const val SUPERSCRIPTS = "⁰¹²³⁴⁵⁶⁷⁸⁹"

        fun tokenize(text: String): List<Token> {
            if (text.length > 256) fail(MathIssue.COMPLEXITY_LIMIT)
            val trimmed = text.trim()
            val input = if (trimmed.startsWith('{') && trimmed.endsWith('}')) trimmed.substring(1, trimmed.lastIndex).trim() else trimmed
            if (input.isEmpty()) fail(MathIssue.INVALID_SYNTAX)

            val result = mutableListOf<Token>()
            var index = 0
            var parentheses = 0
            while (index < input.length) {
                val character = input[index++]
                val start = index - 1
                val token = when (character) {
                    '+' -> Token(Kind.PLUS)
                    '-', '−' -> Token(Kind.MINUS)
                    '×', '⋅', '·' -> Token(Kind.MULTIPLY)
                    '*' -> if (input.getOrNull(index) == '*') {
                        index++
                        Token(Kind.POWER)
                    } else Token(Kind.MULTIPLY)
                    '/', '÷' -> Token(Kind.DIVIDE)
                    '^' -> Token(Kind.POWER)
                    '%' -> Token(Kind.PERCENT)
                    '(' -> { parentheses++; Token(Kind.OPEN) }
                    ')' -> { parentheses--; Token(Kind.CLOSE) }
                    '√' -> Token(Kind.SQUARE_ROOT)
                    '∛' -> Token(Kind.CUBE_ROOT)
                    '=' -> Token(Kind.EQUAL)
                    '<' -> if (input.getOrNull(index) == '=') { index++; Token(Kind.AT_MOST) } else Token(Kind.LESS)
                    '>' -> if (input.getOrNull(index) == '=') { index++; Token(Kind.AT_LEAST) } else Token(Kind.GREATER)
                    '≤' -> Token(Kind.AT_MOST)
                    '≥' -> Token(Kind.AT_LEAST)
                    ';' -> Token(Kind.SEPARATOR)
                    '\r', '\n' -> if (parentheses == 0 && result.lastOrNull()?.kind != Kind.SEPARATOR) {
                        Token(Kind.SEPARATOR)
                    } else null
                    ',' -> if (result.endsWithRootIndex()) Token(Kind.SEPARATOR) else {
                        while (input.getOrNull(index)?.isAsciiDigit() == true) index++
                        Token(Kind.NUMBER, input.substring(start, index).replace(',', '.'))
                    }
                    in '0'..'9', '.' -> {
                        while (input.getOrNull(index)?.isAsciiDigit() == true) index++
                        val nextCharacter = input.getOrNull(index)
                        val rootIndex = result.getOrNull(result.lastIndex - 1)?.kind == Kind.INDEXED_ROOT &&
                            result.lastOrNull()?.kind == Kind.OPEN
                        if (character != '.' && (nextCharacter == '.' || (nextCharacter == ',' && !rootIndex))) {
                            index++
                            while (input.getOrNull(index)?.isAsciiDigit() == true) index++
                        }
                        Token(Kind.NUMBER, input.substring(start, index).replace(',', '.'))
                    }
                    in SUPERSCRIPTS, '⁻' -> {
                        while (input.getOrNull(index)?.let { it in SUPERSCRIPTS } == true) index++
                        val exponent = buildString {
                            input.substring(start, index).forEach {
                                if (it == '⁻') append('-') else append(SUPERSCRIPTS.indexOf(it))
                            }
                        }
                        if (exponent == "-") fail(MathIssue.INVALID_SYNTAX)
                        Token(Kind.SUPERSCRIPT, exponent)
                    }
                    else -> when {
                        character.isWhitespace() -> null
                        character.isAsciiLetter() -> {
                            while (input.getOrNull(index)?.isAsciiLetter() == true) index++
                            val identifier = input.substring(start, index).lowercase()
                            when (identifier) {
                                "sqrt" -> Token(Kind.SQUARE_ROOT, identifier)
                                "cbrt" -> Token(Kind.CUBE_ROOT, identifier)
                                "root" -> Token(Kind.INDEXED_ROOT, identifier)
                                else -> when {
                                    identifier.length == 1 -> Token(Kind.VARIABLE, identifier)
                                    identifier.all { it == 'x' || it == 'y' } -> {
                                        result += identifier.dropLast(1).map { Token(Kind.VARIABLE, it.toString()) }
                                        Token(Kind.VARIABLE, identifier.last().toString())
                                    }
                                    else -> fail(MathIssue.UNSUPPORTED_FORM)
                                }
                            }
                        }
                        else -> fail(MathIssue.INVALID_SYNTAX)
                    }
                }
                if (token != null) result += token
                if (result.size > 160) fail(MathIssue.COMPLEXITY_LIMIT)
            }
            return result + Token(Kind.END)
        }

        fun Char.isAsciiLetter() = this in 'a'..'z' || this in 'A'..'Z'
        fun Char.isAsciiDigit() = this in '0'..'9'

        fun List<Token>.endsWithRootIndex() =
            lastOrNull()?.kind == Kind.NUMBER && getOrNull(lastIndex - 1)?.kind == Kind.OPEN &&
                getOrNull(lastIndex - 2)?.kind == Kind.INDEXED_ROOT
    }
}
