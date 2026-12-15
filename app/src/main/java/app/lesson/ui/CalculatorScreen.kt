package app.lesson.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Functions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lesson.data.Calculator

private val keypad = listOf(
    listOf("AC", "(", ")", "÷"),
    listOf("7", "8", "9", "×"),
    listOf("4", "5", "6", "−"),
    listOf("1", "2", "3", "+"),
    listOf("%", "0", ".", "=")
)
private val operators = setOf("÷", "×", "−", "+")

@Composable
internal fun CalculatorScreen(
    prefs: Preferences,
    history: List<String>,
    onCalculation: (String) -> Unit,
    onSolveProblem: ((String) -> Unit)? = null,
    onScanProblem: (() -> Unit)? = null,
) {
    val w = LocalWords.current
    val colors = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    val view = LocalView.current
    var expression by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var result by rememberSaveable { mutableStateOf("") }
    var invalid by rememberSaveable { mutableStateOf(false) }
    fun updateExpression(value: TextFieldValue) {
        if (value.text.length > Calculator.MAX_INPUT_LENGTH) return
        if (value.text != expression.text) {
            result = ""
            invalid = false
        }
        expression = value
    }
    fun replace(value: String) {
        val start = expression.selection.min
        val end = expression.selection.max
        val from = if (value.isEmpty() && start == end) (start - 1).coerceAtLeast(0) else start
        updateExpression(TextFieldValue(
            expression.text.replaceRange(from, end, value),
            TextRange(from + value.length),
        ))
    }
    fun calculate() {
        result = try {
            Calculator.evaluate(expression.text)
        } catch (_: IllegalArgumentException) {
            ""
        } catch (_: ArithmeticException) {
            ""
        }
        invalid = result.isEmpty()
        if (!invalid) onCalculation("${expression.text} = $result")
        view.lessonOutcomeHaptic(enabled = prefs.haptics, succeeded = !invalid)
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            CalculatorDisplay(
                expression = expression,
                onExpressionChange = ::updateExpression,
                result = result,
                invalid = invalid,
                reducedMotion = prefs.reducedMotion,
                onDelete = {
                    if (prefs.haptics) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    replace("")
                },
                onCalculate = ::calculate,
                onCopy = { clipboard.setText(AnnotatedString(result)) },
            )
            if (onScanProblem != null) {
                LessonButton(onClick = onScanProblem, modifier = Modifier.fillMaxWidth().testTag("calculator_scan_problem")) {
                    Icon(Icons.Outlined.DocumentScanner, contentDescription = null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(w.t("Scan a problem", "Сканировать задачу", "Scanează o problemă"))
                }
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                keypad.forEach { keys ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        keys.forEach { key ->
                            CalculatorKey(
                                key = key,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    when (key) {
                                        "AC" -> {
                                            expression = TextFieldValue()
                                            result = ""
                                            invalid = false
                                        }
                                        "=" -> calculate()
                                        else -> replace(key)
                                    }
                                },
                            )
                        }
                    }
                }
            }
            if (onSolveProblem != null) {
                LessonOutlinedButton(onClick = { onSolveProblem(expression.text) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.Functions, contentDescription = null, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(w.t("Solve a problem", "Решить задачу", "Rezolvă o problemă"))
                }
            }
            if (history.isNotEmpty()) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        w.t("History", "История", "Istoric"),
                        modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurfaceVariant,
                    )
                    history.forEach { entry ->
                        Surface(
                            onClick = {
                                val text = entry.substringBeforeLast(" = ")
                                expression = TextFieldValue(text, TextRange(text.length))
                                result = entry.substringAfterLast(" = ")
                                invalid = false
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            shape = RoundedCornerShape(16.dp),
                            color = colors.surfaceContainer,
                        ) {
                            Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
                                Text(entry, style = MaterialTheme.typography.bodyLarge.copy(
                                    fontFeatureSettings = "tnum",
                                    textDirection = TextDirection.Ltr,
                                ))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalculatorDisplay(
    expression: TextFieldValue,
    onExpressionChange: (TextFieldValue) -> Unit,
    result: String,
    invalid: Boolean,
    reducedMotion: Boolean,
    onDelete: () -> Unit,
    onCalculate: () -> Unit,
    onCopy: () -> Unit,
) {
    val w = LocalWords.current
    val colors = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    val expressionLabel = w.t("Expression", "Выражение", "Expresie")
    val expressionStyle = MaterialTheme.typography.bodyLarge.copy(
        color = colors.onSurface,
        fontFeatureSettings = "tnum",
        fontSize = 24.sp,
        lineHeight = 30.sp,
        textAlign = TextAlign.End,
        textDirection = TextDirection.Ltr,
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = lessonTabShape(28.dp),
        color = colors.surfaceContainer,
        border = when {
            invalid -> BorderStroke(1.dp, colors.error)
            focused -> BorderStroke(1.dp, colors.primary)
            else -> null
        },
    ) {
        Column(Modifier.padding(start = 18.dp, top = 10.dp, end = 10.dp, bottom = 8.dp)) {
            Text(
                expressionLabel,
                modifier = Modifier.clearAndSetSemantics {},
                style = MaterialTheme.typography.labelLarge,
                color = if (focused) colors.primary else colors.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(
                    value = expression,
                    onValueChange = onExpressionChange,
                    modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused }
                        .semantics { contentDescription = expressionLabel },
                    singleLine = true,
                    textStyle = expressionStyle,
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { onCalculate() }),
                    decorationBox = { innerTextField ->
                        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterEnd) {
                            if (expression.text.isEmpty()) {
                                Text("0", Modifier.clearAndSetSemantics {}, color = colors.onSurfaceVariant, style = expressionStyle)
                            }
                            innerTextField()
                        }
                    },
                )
                LessonIconButton(onClick = onDelete, enabled = expression.text.isNotEmpty()) {
                    Icon(
                        Icons.AutoMirrored.Outlined.Backspace,
                        w.t("Delete character", "Удалить символ", "Șterge caracterul"),
                        modifier = Modifier.size(21.dp),
                    )
                }
            }
            HorizontalDivider(
                Modifier.padding(end = 8.dp),
                color = if (result.isNotEmpty() || invalid) colors.outlineVariant else Color.Transparent,
            )
            Row(
                Modifier.fillMaxWidth().heightIn(min = 62.dp).semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (invalid) {
                    Text(
                        w.t("Check the expression and divisors.", "Проверьте выражение и делители.", "Verifică expresia și divizorii."),
                        modifier = Modifier.weight(1f).padding(vertical = 8.dp, horizontal = 2.dp),
                        color = colors.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        if (reducedMotion) {
                            CalculatorResult(result)
                        } else {
                            Crossfade(result, animationSpec = tween(140), label = "Calculator result") {
                                CalculatorResult(it)
                            }
                        }
                    }
                }
                if (result.isNotEmpty()) {
                    LessonIconButton(onClick = onCopy) {
                        Icon(
                            Icons.Outlined.ContentCopy,
                            w.t("Copy", "Копировать", "Copiază"),
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                } else {
                    Spacer(Modifier.width(48.dp))
                }
            }
        }
    }
}

@Composable
private fun CalculatorResult(result: String) {
    if (result.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.displaySmall.copy(
        fontFeatureSettings = "tnum",
        textAlign = TextAlign.End,
        textDirection = TextDirection.Ltr,
    )
    // New results start at the sign and leading digits; a short answer still aligns to the end.
    key(result) {
        Box(
            Modifier.fillMaxWidth().horizontalScroll(
                rememberScrollState(),
                reverseScrolling = LocalLayoutDirection.current == LayoutDirection.Rtl,
            ),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Text(result, color = colors.onSurface, style = style, softWrap = false)
        }
    }
}

@Composable
private fun CalculatorKey(key: String, modifier: Modifier, onClick: () -> Unit) {
    val w = LocalWords.current
    val colors = MaterialTheme.colorScheme
    val motion = LocalLessonReducedMotion.current
    val source = remember { MutableInteractionSource() }
    val corner = lessonPressedCornerRadius(source, 19.dp, motion)
    val (container, content) = when {
        key == "=" -> colors.primary to colors.onPrimary
        key in operators -> colors.primaryContainer to colors.onPrimaryContainer
        key == "AC" -> colors.surfaceContainerHighest to colors.onSurface
        key in keypad.first() || key == "%" -> colors.surfaceContainerHighest to colors.onSurfaceVariant
        else -> colors.surfaceContainerHigh to colors.onSurface
    }
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 56.dp).lessonPressFeedback(source, motion, hapticOnPress = key != "=").semantics {
            contentDescription = if (key == "AC") w.t("Clear", "Очистить", "Șterge tot") else key
        },
        colors = ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
        shape = RoundedCornerShape(corner),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
        interactionSource = source,
    ) {
        Text(
            key,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontFeatureSettings = "tnum",
                fontSize = when (key) {
                    "AC" -> 17.sp
                    "=" -> 30.sp
                    else -> 25.sp
                },
                lineHeight = 32.sp,
            ),
            maxLines = 1,
            softWrap = false,
        )
    }
}
