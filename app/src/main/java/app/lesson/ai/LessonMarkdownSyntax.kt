package app.lesson.ai

import org.commonmark.ext.autolink.AutolinkExtension
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.node.CustomNode
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.Text
import org.commonmark.parser.Parser
import org.commonmark.parser.beta.InlineContentParser
import org.commonmark.parser.beta.InlineContentParserFactory
import org.commonmark.parser.beta.ParsedInline
import org.commonmark.renderer.text.TextContentRenderer
import java.net.URI

internal class MarkdownMath(val expression: String, val display: Boolean) : CustomNode()

internal object LessonMarkdownSyntax {
    private val extensions = listOf(
        TablesExtension.create(),
        StrikethroughExtension.builder().requireTwoTildes(true).build(),
        AutolinkExtension.create(),
    )
    private val parser = Parser.builder().extensions(extensions).customInlineContentParserFactory(MarkdownMathParser).build()
    private val textRenderer = TextContentRenderer.builder().extensions(extensions).build()

    fun parse(source: String): Node = parser.parse(source)

    fun plainText(source: String): String {
        val document = parse(source)
        fun replaceRichNodes(parent: Node) {
            parent.children.toList().forEach { child ->
                when {
                    child is MarkdownMath -> {
                        child.insertBefore(Text(markdownMathExpression(child.expression)))
                        child.unlink()
                    }
                    child is Image || child is Strikethrough || (child is Link && safeLink(child.destination) == null) -> {
                        replaceRichNodes(child)
                        child.children.toList().forEach { child.insertBefore(it) }
                        child.unlink()
                    }
                    else -> replaceRichNodes(child)
                }
            }
        }
        replaceRichNodes(document)
        return textRenderer.render(document).trim()
    }

    fun safeLink(destination: String): String? {
        val url = runCatching { URI(destination) }.getOrNull() ?: return null
        return destination.takeIf {
            (url.scheme.equals("https", true) || url.scheme.equals("http", true)) &&
                !url.host.isNullOrBlank() && url.rawUserInfo == null
        }
    }

    /**
     * Hold an unfinished inline construct until its delimiter arrives. CommonMark parses the rest, including
     * completed spans, block structure and code fences. The persisted answer always keeps the original Markdown.
     */
    fun streamingPreview(source: String): String {
        var fence: String? = null
        var prefixEnd = 0
        var position = 0
        val lines = source.lineSequence().iterator()
        while (lines.hasNext()) {
            val line = lines.next()
            val completeLine = lines.hasNext()
            val end = position + line.length + if (completeLine) 1 else 0
            val marker = line.trimStart().takeWhile { it == '`' || it == '~' }
                .takeIf { it.length >= 3 && it.all { character -> character == it.first() } }
            if (marker != null) {
                val openFence = fence
                if (openFence == null) fence = marker
                else if (marker.first() == openFence.first() && marker.length >= openFence.length) {
                    fence = null
                    prefixEnd = end
                }
            } else if (fence == null && completeLine && line.isBlank()) {
                prefixEnd = end
            }
            position = end
        }
        if (fence != null || prefixEnd >= source.length) return source
        val current = source.substring(prefixEnd)
        val line = current.trim()
        if (line.all { it in "#>-+*~`_ \t" } || line.matches(Regex("""\d+[.)]?""")) ||
            (line.startsWith('|') && !line.contains('\n'))) return source.take(prefixEnd)
        return source.take(prefixEnd + pendingInlineStart(current))
    }

    private fun pendingInlineStart(line: String): Int {
        val tokens = mutableListOf<Pair<String, Int>>()
        var cursor = 0
        while (cursor < line.length) {
            val start = cursor
            val character = line[cursor++]
            val top = tokens.lastOrNull()?.first
            when {
                character == '\\' && line.getOrNull(cursor) in listOf('(', '[', ')', ']') -> {
                    val next = line[cursor++]
                    if ((next == ')' && top == "\\(") || (next == ']' && top == "\\[")) tokens.removeAt(tokens.lastIndex)
                    else if (next == '(' || next == '[') tokens += "\\$next" to start
                }
                character == '\\' -> cursor++
                top?.startsWith('`') == true && character != '`' -> Unit
                character == '[' -> tokens += "[" to start
                character == ']' && top == "[" -> {
                    val opening = tokens.removeAt(tokens.lastIndex).second
                    if (line.getOrNull(cursor) == '(') {
                        tokens += "(" to opening
                        cursor++
                    } else if (cursor == line.length) tokens += "[" to opening
                }
                character == ')' && top == "(" -> tokens.removeAt(tokens.lastIndex)
                character in "`*_~$" -> {
                    while (line.getOrNull(cursor) == character) cursor++
                    val marker = line.substring(start, cursor)
                    val after = line.getOrNull(cursor)
                    val before = line.getOrNull(start - 1)
                    if (top == marker && (character == '`' || before?.isWhitespace() != true)) tokens.removeAt(tokens.lastIndex)
                    else if (character == '`' || (top?.startsWith('`') != true &&
                            (character != '~' || marker.length == 2) && (character != '_' || before?.isLetterOrDigit() != true) &&
                            after?.isWhitespace() != true)) tokens += marker to start
                }
            }
        }
        return tokens.firstOrNull()?.second ?: line.length
    }
}

internal val Node.children: Sequence<Node> get() = generateSequence(firstChild) { it.next }

private object MarkdownMathParser : InlineContentParserFactory {
    override fun getTriggerCharacters(): Set<Char> = setOf('$', '\\')
    override fun create(): InlineContentParser = InlineContentParser { state ->
        val scanner = state.scanner()
        val delimiter = when {
            scanner.next("$$") -> "$$"
            scanner.next('$') -> "$"
            scanner.next("\\(") -> "\\)"
            scanner.next("\\[") -> "\\]"
            else -> return@InlineContentParser ParsedInline.none()
        }
        val display = delimiter == "$$" || delimiter == "\\]"
        if (delimiter == "$" && scanner.peek().isWhitespace()) return@InlineContentParser ParsedInline.none()
        val output = StringBuilder()
        while (scanner.hasNext() && output.length < 1200) {
            val closed = if (delimiter == "$") scanner.next('$') else scanner.next(delimiter)
            if (closed) {
                if (output.isBlank() || (delimiter == "$" && (output.last().isWhitespace() || scanner.peek().isDigit())))
                    return@InlineContentParser ParsedInline.none()
                return@InlineContentParser ParsedInline.of(MarkdownMath(output.toString().trim(), display), scanner.position())
            }
            if (scanner.peek() == '\n' && !display) break
            val character = scanner.peek()
            output.append(character)
            scanner.next()
            if (character == '\\' && scanner.hasNext()) {
                output.append(scanner.peek())
                scanner.next()
            }
        }
        ParsedInline.none()
    }
}

/** Convert common classroom LaTeX to the editable notation accepted by the native math renderer. */
internal fun markdownMathExpression(value: String): String = expandMath(value, 0)
    .replace(Regex("""\^\{([^{}]+)\}"""), "^($1)")
    .replace(Regex("""_\{([^{}]+)\}"""), "_($1)")

private val mathSymbols = mapOf(
    "times" to "×", "cdot" to "·", "div" to "÷", "pm" to "±", "le" to "≤", "leq" to "≤",
    "ge" to "≥", "geq" to "≥", "neq" to "≠", "approx" to "≈", "pi" to "π", "theta" to "θ",
    "alpha" to "α", "beta" to "β", "gamma" to "γ", "Delta" to "Δ", "infty" to "∞",
    "rightarrow" to "→", "sum" to "∑", "int" to "∫", "left" to "", "right" to "",
)

private fun expandMath(value: String, depth: Int): String {
    if (depth >= 6) return value
    return buildString {
        var cursor = 0
        fun group(): String? {
            val start = cursor
            while (value.getOrNull(cursor)?.isWhitespace() == true) cursor++
            if (value.getOrNull(cursor) != '{') { cursor = start; return null }
            val contentStart = ++cursor
            var nesting = 1
            while (cursor < value.length) {
                when (value[cursor]) {
                    '{' -> nesting++
                    '}' -> if (--nesting == 0) return expandMath(value.substring(contentStart, cursor++), depth + 1)
                }
                cursor++
            }
            cursor = start
            return null
        }
        while (cursor < value.length) {
            val character = value[cursor++]
            if (character != '\\') { append(character); continue }
            val start = cursor
            while (value.getOrNull(cursor)?.isLetter() == true) cursor++
            val command = value.substring(start, cursor)
            val symbol = mathSymbols[command]
            val replacement = when {
                symbol != null -> symbol
                command == "frac" || command == "dfrac" -> {
                    val original = cursor
                    val numerator = group()
                    val denominator = group()
                    if (numerator != null && denominator != null) "($numerator)/($denominator)"
                    else null.also { cursor = original }
                }
                command == "sqrt" -> group()?.let { "sqrt($it)" }
                command in setOf("text", "mathrm", "mathbf") -> group()
                else -> null
            }
            append(replacement ?: "\\$command")
        }
    }
}
