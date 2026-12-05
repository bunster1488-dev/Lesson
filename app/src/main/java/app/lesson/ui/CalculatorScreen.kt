package app.lesson.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.lesson.data.Calculator

private val keypad = listOf(
    listOf("AC", "(", ")", "⌫"),
    listOf("7", "8", "9", "÷"),
    listOf("4", "5", "6", "×"),
    listOf("1", "2", "3", "−"),
    listOf("%", "0", ".", "+")
)

@Composable
internal fun CalculatorScreen(prefs: Preferences, history: List<String>, onCalculation: (String) -> Unit, onSolveProblem: ((String) -> Unit)? = null) {
    val w = LocalWords.current
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current
    var expression by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue()) }
    var result by rememberSaveable { mutableStateOf("") }
    var invalid by rememberSaveable { mutableStateOf(false) }
    fun replace(value: String) {
        val start = expression.selection.min
        val end = expression.selection.max
        val from = if (value.isEmpty() && start == end) (start - 1).coerceAtLeast(0) else start
        val updated = expression.text.replaceRange(from, end, value)
        if (updated.length <= Calculator.MAX_INPUT_LENGTH) {
            expression = TextFieldValue(updated, TextRange(from + value.length))
            result = ""
            invalid = false
        }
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
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (onSolveProblem != null) LessonOutlinedButton(onClick = { onSolveProblem(expression.text) }, modifier = Modifier.fillMaxWidth()) {
            Text(w.t("Solve a problem", "Решить задачу", "Rezolvă o problemă"))
        }
        LessonTextField(
            value = expression,
            onValueChange = {
                if (it.text.length <= Calculator.MAX_INPUT_LENGTH) {
                    if (it.text != expression.text) {
                        result = ""
                        invalid = false
                    }
                    expression = it
                }
            },
            label = { Text(w.t("Expression", "Выражение", "Expresie")) },
            textStyle = MaterialTheme.typography.headlineMedium,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { calculate() }),
            singleLine = true,
            isError = invalid,
            supportingText = if (invalid) {
                { Text(w.t("Check the expression and divisors.", "Проверьте выражение и делители.", "Verifică expresia și divizorii.")) }
            } else null,
            modifier = Modifier.fillMaxWidth()
        )
        AnimatedVisibility(result.isNotEmpty() && !prefs.reducedMotion) {
            CalculatorResult(result) { clipboard.setText(AnnotatedString(result)) }
        }
        if (prefs.reducedMotion && result.isNotEmpty()) {
            CalculatorResult(result) { clipboard.setText(AnnotatedString(result)) }
        }
        keypad.forEach { keys ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                keys.forEach { key ->
                    val name = when (key) {
                        "AC" -> w.t("Clear", "Очистить", "Șterge tot")
                        "⌫" -> w.t("Delete character", "Удалить символ", "Șterge caracterul")
                        else -> key
                    }
                    LessonOutlinedButton(
                        onClick = {
                            if (prefs.haptics) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            when (key) {
                                "AC" -> {
                                    expression = TextFieldValue()
                                    result = ""
                                    invalid = false
                                }
                                "⌫" -> replace("")
                                else -> replace(key)
                            }
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 52.dp).semantics {
                            contentDescription = name
                        },
                        contentPadding = PaddingValues(4.dp)
                    ) { Text(key, style = MaterialTheme.typography.titleLarge) }
                }
            }
        }
        LessonButton(onClick = { calculate() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("=") }
        if (history.isNotEmpty()) {
            SectionTitle(w.t("History", "История", "Istoric"))
            history.forEach { entry ->
                LessonTextButton(onClick = {
                    val text = entry.substringBeforeLast(" = ")
                    expression = TextFieldValue(text, TextRange(text.length))
                    result = entry.substringAfterLast(" = ")
                    invalid = false
                }) { Text(entry) }
            }
        }
    }
}

@Composable
private fun CalculatorResult(result: String, onCopy: () -> Unit) {
    val w = LocalWords.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(result, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
        LessonTextButton(onClick = onCopy) { Text(w.t("Copy", "Копировать", "Copiază")) }
    }
}
