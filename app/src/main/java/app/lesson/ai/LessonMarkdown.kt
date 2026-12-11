package app.lesson.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.CollectionInfo
import androidx.compose.ui.semantics.CollectionItemInfo
import androidx.compose.ui.semantics.collectionInfo
import androidx.compose.ui.semantics.collectionItemInfo
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lesson.ui.LessonCodeFont
import app.lesson.ui.LessonFormulaFont
import app.lesson.ui.LessonMathNotation
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.Image as MarkdownImageNode
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListBlock
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text as MarkdownTextNode
import org.commonmark.node.ThematicBreak

@Composable
internal fun LessonMarkdown(
    source: String,
    modifier: Modifier = Modifier,
    preview: Boolean = false,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
) {
    val document = remember(source, preview) {
        LessonMarkdownSyntax.parse(if (preview) LessonMarkdownSyntax.streamingPreview(source) else source)
    }
    SelectionContainer(modifier) {
        MarkdownBlocks(document, style)
    }
}

@Composable
private fun MarkdownBlocks(parent: Node, style: TextStyle) {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        parent.children.forEach { node ->
            when (node) {
                is Paragraph -> MarkdownParagraph(node, style)
                is Heading -> {
                    val headingStyle = when (node.level) {
                        1 -> MaterialTheme.typography.headlineSmall
                        2 -> MaterialTheme.typography.titleLarge
                        3 -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.titleSmall
                    }
                    MarkdownInline(
                        node,
                        headingStyle.copy(fontWeight = FontWeight.SemiBold),
                        Modifier.padding(top = if (node.previous == null) 0.dp else 5.dp).semantics { heading() },
                    )
                }
                is BlockQuote -> MarkdownQuote(node, style)
                is ListBlock -> MarkdownList(node, style)
                is ThematicBreak -> HorizontalDivider()
                is FencedCodeBlock -> {
                    if (node.info.lowercase() in setOf("math", "latex", "tex"))
                        LessonMathNotation(markdownMathExpression(node.literal.trim()))
                    else MarkdownCode(node.literal, node.info)
                }
                is IndentedCodeBlock -> MarkdownCode(node.literal, "")
                is TableBlock -> MarkdownTable(node)
            }
        }
    }
}

@Composable
private fun MarkdownQuote(node: BlockQuote, style: TextStyle) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
        shape = MaterialTheme.shapes.small,
    ) {
        Column(
            Modifier.drawBehind {
                val inset = 6.dp.toPx()
                val x = if (layoutDirection == LayoutDirection.Ltr) inset else size.width - inset
                val bottom = size.height - inset
                if (bottom > inset) {
                    drawLine(colors.primary, Offset(x, inset), Offset(x, bottom), 2.dp.toPx(), StrokeCap.Round)
                }
            }.padding(start = 16.dp, top = 10.dp, end = 12.dp, bottom = 10.dp),
        ) { MarkdownBlocks(node, style) }
    }
}

@Composable
private fun MarkdownParagraph(node: Paragraph, style: TextStyle) {
    val children = node.children.toList()
    val standaloneImage = children.singleOrNull() as? MarkdownImageNode
    if (standaloneImage != null) {
        MarkdownImageSearch(standaloneImage)
        return
    }
    val displayMath = children.filterIsInstance<MarkdownMath>().any { it.display }
    if (displayMath) {
        var start = 0
        children.forEachIndexed { index, child ->
            if (child is MarkdownMath && child.display) {
                if (index > start) MarkdownInline(children.subList(start, index), style)
                LessonMathNotation(markdownMathExpression(child.expression))
                start = index + 1
            }
        }
        if (start < children.size) MarkdownInline(children.subList(start, children.size), style)
    } else {
        MarkdownInline(children, style)
    }
    children.filterIsInstance<MarkdownImageNode>().forEach { MarkdownImageSearch(it) }
}

@Composable
private fun MarkdownList(list: ListBlock, style: TextStyle) {
    val start = (list as? OrderedList)?.markerStartNumber ?: 1
    Column(verticalArrangement = Arrangement.spacedBy(if (list.isTight) 4.dp else 8.dp)) {
        list.children.forEachIndexed { index, item ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (list is BulletList) "•" else "${start + index}.",
                    style = style,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(Modifier.weight(1f)) { MarkdownBlocks(item, style) }
            }
        }
    }
}

@Composable
private fun MarkdownCode(code: String, language: String) {
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (language.isNotBlank()) Text(language.substringBefore(' ').take(36),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(code.trimEnd('\n'), Modifier.horizontalScroll(rememberScrollState()), softWrap = false,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = LessonCodeFont))
        }
    }
}

@Composable
private fun MarkdownTable(table: TableBlock) {
    val rows = remember(table) {
        table.children.flatMap { it.children }.map { row ->
            row.children.filterIsInstance<TableCell>().toList()
        }.toList()
    }
    val columnCount = rows.maxOfOrNull { it.size } ?: return
    if (columnCount == 0) return

    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    val cellStyle = MaterialTheme.typography.bodyMedium.copy(lineBreak = LineBreak.Paragraph)
    val headerStyle = cellStyle.copy(fontWeight = FontWeight.SemiBold)
    val fontUnit = with(LocalDensity.current) { cellStyle.fontSize.toDp() }.coerceAtLeast(14.dp)
    val minColumnWidth = 24.dp + fontUnit * 6
    BoxWithConstraints {
        val columnWidth = if (columnCount == 1) {
            minOf(maxWidth, 440.dp)
        } else {
            (maxWidth / columnCount).coerceIn(minColumnWidth, maxOf(minColumnWidth, 240.dp))
        }
        Column(
            Modifier.clip(shape)
                .border(1.dp, colors.outlineVariant, shape)
                .horizontalScroll(rememberScrollState())
                .semantics { collectionInfo = CollectionInfo(rows.size, columnCount) },
        ) {
            rows.forEachIndexed { rowIndex, cells ->
                val isHeader = cells.firstOrNull()?.isHeader == true
                val rowColor = when {
                    isHeader -> colors.surfaceContainerHighest
                    rowIndex % 2 == 0 -> colors.surfaceContainerLow
                    else -> colors.surface
                }
                if (rowIndex > 0) {
                    HorizontalDivider(Modifier.width(columnWidth * columnCount), color = colors.outlineVariant)
                }
                Row(Modifier.background(rowColor)) {
                    cells.forEachIndexed { columnIndex, cell ->
                        val align = when (cell.alignment) {
                            TableCell.Alignment.CENTER -> TextAlign.Center
                            TableCell.Alignment.RIGHT -> TextAlign.Right
                            TableCell.Alignment.LEFT -> TextAlign.Left
                            else -> TextAlign.Start
                        }
                        Box(
                            Modifier.width(columnWidth)
                                .semantics {
                                    collectionItemInfo = CollectionItemInfo(rowIndex, 1, columnIndex, 1)
                                    if (cell.isHeader) heading()
                                }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                        ) {
                            MarkdownInline(
                                cell,
                                (if (cell.isHeader) headerStyle else cellStyle).copy(textAlign = align),
                                Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownInline(parent: Node, style: TextStyle, modifier: Modifier = Modifier) =
    MarkdownInline(parent.children.toList(), style, modifier)

@Composable
private fun MarkdownInline(nodes: List<Node>, style: TextStyle, modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    val colors = MaterialTheme.colorScheme
    val equations = remember(nodes) {
        inlineEquations(nodes).map { it to markdownMathExpression(it.expression) }
            .filter { (_, expression) ->
                expression.length in 1..96 && (expression.any { it in "/^√" } || "sqrt(" in expression)
            }
            .take(16).toList()
    }
    val equationIds = remember(equations) {
        equations.mapIndexed { index, (math, _) -> math to "math-$index" }.toMap()
    }
    val text = remember(nodes, colors, uriHandler, equationIds) {
        buildAnnotatedString {
            appendInline(nodes, colors.primary, colors.surfaceContainerHigh, equationIds) {
                runCatching { uriHandler.openUri(it) }
            }
        }
    }
    if (text.isBlank()) return
    if (equations.isEmpty()) {
        Text(text, modifier, style = style)
        return
    }
    val mathStyle = style.copy(fontFamily = LessonFormulaFont)
    SubcomposeLayout(modifier) { constraints ->
        val inline = equations.associate { (math, expression) ->
            val id = equationIds.getValue(math)
            val natural = subcompose(id) {
                LessonMathNotation(expression, style = mathStyle, scrollable = false)
            }.single().measure(Constraints())
            val width = natural.width.coerceIn(1, constraints.maxWidth.coerceAtLeast(1))
            val height = natural.height.coerceAtLeast(1)
            id to InlineTextContent(
                Placeholder(width.toSp(), height.toSp(), PlaceholderVerticalAlign.TextCenter),
            ) { LessonMathNotation(expression, style = mathStyle) }
        }
        val paragraph = subcompose("text") {
            Text(text, style = style, inlineContent = inline)
        }.single().measure(constraints)
        layout(paragraph.width, paragraph.height) { paragraph.placeRelative(0, 0) }
    }
}

private fun inlineEquations(nodes: List<Node>): Sequence<MarkdownMath> = nodes.asSequence().flatMap { node ->
    if (node is MarkdownMath) sequenceOf(node) else inlineEquations(node.children.toList())
}

private fun AnnotatedString.Builder.appendInline(
    nodes: List<Node>, linkColor: Color, codeColor: Color, equationIds: Map<MarkdownMath, String>,
    onLink: (String) -> Unit,
) {
    nodes.forEach { node ->
        val nested = node.children.toList()
        when (node) {
            is MarkdownTextNode -> append(node.literal)
            is SoftLineBreak -> append(' ')
            is HardLineBreak -> append('\n')
            is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendInline(nested, linkColor, codeColor, equationIds, onLink) }
            is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendInline(nested, linkColor, codeColor, equationIds, onLink) }
            is Strikethrough -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { appendInline(nested, linkColor, codeColor, equationIds, onLink) }
            is Code -> withStyle(SpanStyle(fontFamily = LessonCodeFont, background = codeColor)) { append(node.literal) }
            is MarkdownMath -> {
                val expression = markdownMathExpression(node.expression)
                val id = equationIds[node]
                if (id != null) appendInlineContent(id, expression)
                else withStyle(SpanStyle(fontFamily = LessonFormulaFont, fontStyle = FontStyle.Italic)) { append(expression) }
            }
            is MarkdownImageNode -> appendInline(nested, linkColor, codeColor, equationIds, onLink)
            is Link -> {
                val url = LessonMarkdownSyntax.safeLink(node.destination)
                val start = length
                appendInline(nested, linkColor, codeColor, equationIds, onLink)
                if (url != null && length > start) addLink(LinkAnnotation.Url(url,
                    TextLinkStyles(style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                ) { onLink(url) }, start, length)
            }
        }
    }
}

@Composable
private fun MarkdownImageSearch(node: MarkdownImageNode) {
    val query = remember(node) { node.children.filterIsInstance<MarkdownTextNode>().joinToString(" ") { it.literal }.trim().take(120) }
    if (query.isBlank()) return
    val scope = rememberCoroutineScope()
    val words = LocalWords.current
    var busy by remember(query) { mutableStateOf(false) }
    var attempted by remember(query) { mutableStateOf(false) }
    var images by remember(query) { mutableStateOf(emptyList<ChatImageAttachment>()) }
    if (images.isEmpty()) {
        LessonTextButton(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                try {
                    images = LessonImageSearch.search(query)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    images = emptyList()
                } finally {
                    busy = false
                    attempted = true
                }
            }
        }) {
            Text(when {
                busy -> words.t("Searching Wikimedia Commons…", "Поиск на Викискладе…", "Se caută în Wikimedia Commons…")
                attempted -> words.t("Retry image search", "Повторить поиск изображения", "Reîncearcă căutarea imaginii")
                else -> words.t("Find image on Wikimedia Commons · ", "Найти изображение на Викискладе · ",
                    "Caută imaginea în Wikimedia Commons · ") + query
            })
        }
    } else {
        ChatImageGallery(images)
    }
}
