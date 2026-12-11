package app.lesson.ui

import app.lesson.visual.VisualLessonCard
import app.lesson.visual.VisualSpec

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import app.lesson.ai.MathAiExplanation
import app.lesson.ai.MathImageInput
import app.lesson.math.MathEngine
import app.lesson.math.MathGraph
import app.lesson.math.MathResult
import app.lesson.math.MathRule
import app.lesson.math.MathStatus
import app.lesson.math.MathStep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_MANUAL_EXPRESSION_LENGTH = 4_000

private data class LessCalcOutput(
    val input: String,
    val result: MathResult,
    val graph: MathGraph?,
    val practice: String?,
)

private enum class ExplanationMode {
    ANSWER, SHORT, DETAILED, SIMPLE, NOTEBOOK, HINT, ALTERNATE, PRACTICE;

    fun label(w: Words) = when (this) {
        ANSWER -> w.t("Answer", "Ответ", "Răspuns")
        SHORT -> w.t("Short", "Кратко", "Pe scurt")
        DETAILED -> w.t("Detailed", "Подробно", "Detaliat")
        SIMPLE -> w.t("Simple", "Просто", "Simplu")
        NOTEBOOK -> w.t("Notebook", "Для тетради", "Pentru caiet")
        HINT -> w.t("Hint", "Подсказка", "Indiciu")
        ALTERNATE -> w.t("Another method", "Другой способ", "Altă metodă")
        PRACTICE -> w.t("Practice", "Тренировка", "Exersează")
    }
}

@Composable
internal fun LessCalcSolverScreen(
    initial: String,
    onBack: () -> Unit,
    onAsk: (String) -> Unit,
    onStudyPack: (String, MathResult) -> Unit,
    onSaveCard: (String, String) -> Unit,
    schoolClass: String = "",
    onManageProvider: (() -> Unit)? = null,
    startWithCamera: Boolean = false,
) {
    val words = LocalWords.current
    val context = LocalContext.current.applicationContext
    val historyFlow = remember(context) { LessCalcHistory.recent(context) }
    val history by historyFlow.collectAsState(initial = emptyList())
    val focus = LocalFocusManager.current
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    var expression by rememberSaveable(initial, stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial, TextRange(initial.length)))
    }
    var submitted by rememberSaveable(initial) { mutableStateOf("") }
    var lastRecorded by rememberSaveable(initial) { mutableStateOf("") }
    var mode by rememberSaveable(initial) { mutableStateOf(ExplanationMode.SHORT) }
    var openedScanner by rememberSaveable(initial) { mutableStateOf(false) }
    val openScanner = startWithCamera && !openedScanner
    LaunchedEffect(startWithCamera) { if (startWithCamera) openedScanner = true }
    val output by produceState<LessCalcOutput?>(null, submitted) {
        val problem = submitted
        value = null
        if (problem.isNotBlank()) value = withContext(Dispatchers.Default) {
            val result = MathEngine.solve(problem)
            val solved = result.status == MathStatus.SOLVED
            LessCalcOutput(
                problem, result,
                if (solved || result.status == MathStatus.UNSUPPORTED) MathEngine.graph(problem) else null,
                if (solved) MathEngine.practice(problem) else null,
            )
        }
    }
    val currentOutput = output?.takeIf { it.input == submitted }
    LaunchedEffect(currentOutput) {
        val solved = currentOutput ?: return@LaunchedEffect
        if ((solved.result.status == MathStatus.SOLVED || solved.graph != null) && solved.input != lastRecorded) {
            if (LessCalcHistory.record(context, solved.input)) lastRecorded = solved.input
        }
    }

    fun edit(input: String = expression.text) {
        expression = TextFieldValue(input, TextRange(input.length))
        submitted = ""
        lastRecorded = ""
        scope.launch { scrollState.scrollTo(0) }
    }

    fun solve(input: String = expression.text, reveal: ExplanationMode = ExplanationMode.SHORT) {
        if (input.isBlank()) return
        focus.clearFocus()
        mode = reveal
        submitted = input
        scope.launch { scrollState.scrollTo(0) }
    }

    BackHandler(enabled = LocalLessonPageActive.current, onBack = onBack)
    Scaffold(topBar = {
        LessonHeader(words.t("Math Solver", "Математический решатель", "Rezolvitor matematic")) {
            LessonIconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, words.t("Back", "Назад", "Înapoi"))
            }
        }
    }) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding()
                .verticalScroll(scrollState).padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when {
                submitted.isBlank() -> LessCalcInput(
                    expression = expression,
                    onExpressionChange = {
                        if (it.text.length <= MAX_MANUAL_EXPRESSION_LENGTH || it.text.length <= expression.text.length) {
                            expression = it
                        }
                    },
                    onRecognized = { input ->
                        expression = TextFieldValue(input, TextRange(input.length))
                        solve(input)
                    },
                    startWithCamera = openScanner,
                    onSolve = { solve() },
                    onHint = { solve(reveal = ExplanationMode.HINT) },
                    history = history,
                    onHistory = { input -> edit(input); solve(input) },
                    focus = focus,
                )
                currentOutput == null -> {
                    Text(words.t("Solving locally…", "Решаем на устройстве…", "Se rezolvă pe dispozitiv…"))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    LessonTextButton(onClick = { edit() }) {
                        Text(words.t("Edit problem", "Изменить задачу", "Editează problema"))
                    }
                }
                else -> LessCalcResult(
                    output = currentOutput, mode = mode, onMode = { mode = it },
                    onEdit = { edit() },
                    onPractice = ::edit,
                    onAsk = onAsk,
                    onStudyPack = { onStudyPack(currentOutput.input, currentOutput.result) },
                    onSaveCard = { onSaveCard(currentOutput.input, lessCalcCardBack(currentOutput, words)) },
                    schoolClass = schoolClass,
                    onManageProvider = onManageProvider,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LessCalcInput(
    expression: TextFieldValue,
    onExpressionChange: (TextFieldValue) -> Unit,
    onRecognized: (String) -> Unit,
    startWithCamera: Boolean,
    onSolve: () -> Unit,
    onHint: () -> Unit,
    history: List<String>,
    onHistory: (String) -> Unit,
    focus: FocusManager,
) {
    val w = LocalWords.current
    var keyboardVisible by rememberSaveable { mutableStateOf(true) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LessonTextField(
            value = expression,
            onValueChange = onExpressionChange,
            label = { Text(w.t("Enter an expression or equation", "Введите выражение или уравнение", "Introdu o expresie sau o ecuație")) },
            textStyle = MaterialTheme.typography.titleMedium,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSolve() }),
            modifier = Modifier.fillMaxWidth().heightIn(max = 150.dp).testTag("lesscalc_input"),
        )
        if (expression.text.isNotBlank() && expression.text.length <= 512) {
            LessonMathNotation(
                expression.text,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            LessonButton(onClick = onSolve, enabled = expression.text.isNotBlank(),
                modifier = Modifier.testTag("lesscalc_solve")) {
                Text(w.t("Solve", "Решить", "Rezolvă"))
            }
            LessonOutlinedButton(onClick = onHint, enabled = expression.text.isNotBlank()) {
                Text(w.t("Get a hint", "Получить подсказку", "Primește un indiciu"))
            }
        }
        MathImageInput(startWithCamera = startWithCamera, onRecognized = onRecognized)
        LessonTextButton(onClick = {
            focus.clearFocus()
            keyboardVisible = !keyboardVisible
        }) {
            Text(if (keyboardVisible) w.t("Hide math keyboard", "Скрыть матклавиатуру", "Ascunde tastatura matematică")
                else w.t("Show math keyboard", "Показать матклавиатуру", "Arată tastatura matematică"))
        }
        if (keyboardVisible) LessCalcKeypad(expression, onExpressionChange)
        if (history.isNotEmpty()) {
            Text(w.t("Recent problems", "Недавние задачи", "Probleme recente"),
                style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp))
            history.take(8).forEach { value ->
                LessonOutlinedButton(onClick = { onHistory(value) }, modifier = Modifier.fillMaxWidth()) {
                    LessonMathNotation(value, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}

private data class MathKey(val label: String, val insertion: String = label, val cursorBack: Int = 0)

private val numericKeys = listOf(
    listOf(MathKey("7"), MathKey("8"), MathKey("9"), MathKey("÷", "/"), MathKey("(")),
    listOf(MathKey("4"), MathKey("5"), MathKey("6"), MathKey("×", "*"), MathKey(")")),
    listOf(MathKey("1"), MathKey("2"), MathKey("3"), MathKey("−", "-"), MathKey("=")),
    listOf(MathKey("0"), MathKey("."), MathKey("%"), MathKey("+"), MathKey("x")),
)
private val functionKeys = listOf(
    listOf(MathKey("x"), MathKey("y"), MathKey("xⁿ", "^()", 1), MathKey("√", "sqrt()", 1), MathKey("a/b", "/")),
    listOf(MathKey("∛", "cbrt()", 1), MathKey("ⁿ√", "root(;)", 2), MathKey("<"), MathKey(">"), MathKey("=")),
    listOf(MathKey("≤", "<="), MathKey("≥", ">="), MathKey(";"), MathKey(","), MathKey("%")),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LessCalcKeypad(expression: TextFieldValue, onChange: (TextFieldValue) -> Unit) {
    val w = LocalWords.current
    val haptic = LocalHapticFeedback.current
    val hapticsEnabled = LocalLessonHaptics.current
    var functions by rememberSaveable { mutableStateOf(false) }
    fun tick() {
        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    fun type(key: MathKey) {
        tick()
        val start = expression.selection.min
        val value = expression.text.replaceRange(start, expression.selection.max, key.insertion)
        if (value.length <= MAX_MANUAL_EXPRESSION_LENGTH || value.length <= expression.text.length) {
            onChange(TextFieldValue(value, TextRange(start + key.insertion.length - key.cursorBack)))
        }
    }
    fun move(by: Int) {
        tick()
        val range = expression.selection
        val position = if (range.collapsed) range.start + by else if (by < 0) range.min else range.max
        onChange(expression.copy(selection = TextRange(position.coerceIn(0, expression.text.length)), composition = null))
    }
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            LessonFilterChip(selected = !functions, onClick = { functions = false },
                label = { Text(w.t("Numbers", "Числа", "Numere")) })
            LessonFilterChip(selected = functions, onClick = { functions = true },
                label = { Text(w.t("Functions", "Функции", "Funcții")) })
        }
        for (keys in if (functions) functionKeys else numericKeys) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                keys.forEach { key ->
                    val name = when (key.label) {
                        "xⁿ" -> w.t("Power", "Степень", "Putere")
                        "√" -> w.t("Square root", "Квадратный корень", "Rădăcină pătrată")
                        "a/b" -> w.t("Fraction", "Дробь", "Fracție")
                        "∛" -> w.t("Cube root", "Кубический корень", "Rădăcină cubică")
                        "ⁿ√" -> w.t("Nth root", "Корень степени n", "Rădăcină de ordinul n")
                        else -> key.label
                    }
                    LessonOutlinedButton(
                        onClick = { type(key) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { contentDescription = name },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 1.dp, vertical = 6.dp),
                    ) {
                        Text(key.label, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
            val controls = listOf(
                Triple("←", w.t("Move cursor left", "Курсор влево", "Mută cursorul la stânga"), { move(-1) }),
                Triple("→", w.t("Move cursor right", "Курсор вправо", "Mută cursorul la dreapta"), { move(1) }),
                Triple("⌫", w.t("Delete", "Удалить", "Șterge"), {
                    tick()
                    val selection = expression.selection
                    val start = if (selection.collapsed) (selection.start - 1).coerceAtLeast(0) else selection.min
                    onChange(TextFieldValue(expression.text.removeRange(start, selection.max), TextRange(start)))
                }),
            )
            controls.forEach { (symbol, name, action) ->
                LessonOutlinedButton(
                    onClick = action,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { contentDescription = name },
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 1.dp, vertical = 6.dp),
                ) { Text(symbol, style = MaterialTheme.typography.labelLarge) }
            }
            LessonOutlinedButton(
                onClick = { tick(); onChange(TextFieldValue()) },
                modifier = Modifier.weight(1.3f).heightIn(min = 48.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 1.dp, vertical = 6.dp),
            ) { Text(w.t("Clear", "Очистить", "Golește"), style = MaterialTheme.typography.labelMedium) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LessCalcResult(
    output: LessCalcOutput,
    mode: ExplanationMode,
    onMode: (ExplanationMode) -> Unit,
    onEdit: () -> Unit,
    onPractice: (String) -> Unit,
    onAsk: (String) -> Unit,
    onStudyPack: () -> Unit,
    onSaveCard: () -> Unit,
    schoolClass: String,
    onManageProvider: (() -> Unit)?,
) {
    val w = LocalWords.current
    val clipboard = LocalClipboardManager.current
    val result = output.result
    val solved = result.status == MathStatus.SOLVED
    LessCalcPanel {
        Text(w.t("Problem", "Задача", "Problemă"), style = MaterialTheme.typography.labelLarge)
        LessonMathNotation(output.input, style = MaterialTheme.typography.headlineSmall)
        LessonTextButton(onClick = onEdit) { Text(w.t("Edit problem", "Изменить задачу", "Editează problema")) }
    }

    if (!solved && output.graph != null) {
        SolverVisualGraph(output.input, output.graph)
        return
    }

    if (!solved) {
        LessCalcPanel {
            Text(
                if (result.status == MathStatus.INVALID)
                    w.t("Check the expression", "Проверьте выражение", "Verifică expresia")
                else w.t("No local solution for this problem", "Локального решения для этой задачи нет", "Problema nu are o rezolvare locală"),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(lessCalcIssue(result, w))
            if (result.status == MathStatus.UNSUPPORTED) Text(
                w.t("Check any answer you receive in AI Chat.",
                    "Проверяйте ответы из чата с ИИ.",
                    "Verifică orice răspuns primit în Chat cu AI."),
                style = MaterialTheme.typography.bodySmall,
            )
            if (result.status == MathStatus.UNSUPPORTED) LessonOutlinedButton(onClick = {
                val request = w.t("Help me solve this math problem and explain how to verify each step:",
                    "Помоги решить эту задачу и объясни, как проверить каждый шаг:",
                    "Ajută-mă să rezolv problema și explică-mi cum verific fiecare pas:")
                onAsk("$request\n${output.input}")
            }) { Text(w.t("Ask in AI Chat", "Спросить в чате с ИИ", "Întreabă în Chat cu AI")) }
        }
        return
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        ExplanationMode.entries.forEach { item ->
            LessonFilterChip(selected = mode == item, onClick = { onMode(item) }, label = { Text(item.label(w)) })
        }
    }

    if (mode !in listOf(ExplanationMode.HINT, ExplanationMode.PRACTICE)) {
        LessCalcPanel(Modifier.testTag("lesscalc_result")) {
            Text(ExplanationMode.ANSWER.label(w), style = MaterialTheme.typography.labelLarge)
            LessonMathNotation(lessCalcAnswer(result.answer, w), style = MaterialTheme.typography.headlineSmall)
            Text(
                if (result.verified) w.t("Verified locally", "Проверено на устройстве", "Verificat pe dispozitiv")
                else w.t("Verification unavailable", "Проверка недоступна", "Verificare indisponibilă"),
                color = if (result.verified) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            if (result.conditions.isNotEmpty()) {
                Text(w.t("Conditions", "Условия", "Condiții"), style = MaterialTheme.typography.labelLarge)
                result.conditions.forEach { LessonMathNotation(it, style = MaterialTheme.typography.bodyMedium) }
            }
            LessonTextButton(onClick = { clipboard.setText(AnnotatedString(lessCalcAnswer(result.answer, w))) }) {
                Text(w.t("Copy answer", "Копировать ответ", "Copiază răspunsul"))
            }
        }
    }

    when (mode) {
        ExplanationMode.ANSWER -> Unit
        ExplanationMode.SHORT -> LessCalcSteps(output.input, result.steps, onAsk, showBefore = false)
        ExplanationMode.DETAILED -> {
            LessCalcSteps(output.input, result.steps, onAsk, showBefore = true)
            MathAiExplanation(output.input, result, schoolClass, onManageProvider)
        }
        ExplanationMode.SIMPLE -> {
            LessCalcSteps(output.input, result.steps, onAsk, showBefore = false, simple = true)
            MathAiExplanation(output.input, result, schoolClass, onManageProvider)
        }
        ExplanationMode.NOTEBOOK -> LessCalcNotebook(output)
        ExplanationMode.HINT -> LessCalcPanel {
            Text(mode.label(w), style = MaterialTheme.typography.titleMedium)
            val step = result.steps.firstOrNull()
            Text(if (step == null) w.t("Break the problem into smaller steps and check the conditions.",
                "Разбейте задачу на небольшие шаги и проверьте условия.",
                "Împarte problema în pași mai mici și verifică condițiile.")
            else lessCalcRule(step, w, simple = true), style = MaterialTheme.typography.bodyLarge)
        }
        ExplanationMode.ALTERNATE -> {
            if (result.alternateSteps.isEmpty()) LessCalcPanel {
                Text(w.t("A second verified method is unavailable for this problem.",
                    "Для этой задачи нет второго проверенного способа.",
                    "Pentru această problemă nu este disponibilă o a doua metodă verificată."))
            } else LessCalcSteps(output.input, result.alternateSteps, onAsk, showBefore = true)
        }
        ExplanationMode.PRACTICE -> LessCalcPanel {
            Text(w.t("Similar problem", "Похожая задача", "Problemă asemănătoare"), style = MaterialTheme.typography.titleMedium)
            val practice = output.practice
            if (practice == null) Text(w.t("A locally checked practice problem is unavailable.",
                "Проверенная тренировочная задача недоступна.",
                "Un exercițiu verificat local nu este disponibil."))
            else {
                LessonMathNotation(practice, style = MaterialTheme.typography.headlineSmall)
                LessonButton(onClick = { onPractice(practice) }) {
                    Text(w.t("Try this problem", "Решить самостоятельно", "Încearcă problema"))
                }
            }
        }
    }

    if (mode != ExplanationMode.HINT && mode != ExplanationMode.PRACTICE) {
        output.graph?.let { SolverVisualGraph(output.input, it) }
        if (result.verified) FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            LessonOutlinedButton(onClick = onStudyPack) { Text(w.t("Create Study Pack", "Создать Study Pack", "Creează Study Pack")) }
            LessonOutlinedButton(onClick = onSaveCard) { Text(w.t("Save to LessCards", "Сохранить в LessCards", "Salvează în LessCards")) }
        }
    }
}

@Composable
private fun LessCalcSteps(
    problem: String,
    steps: List<MathStep>,
    onAsk: (String) -> Unit,
    showBefore: Boolean,
    simple: Boolean = false,
) {
    if (steps.isEmpty()) return
    val w = LocalWords.current
    val reducedMotion = LocalLessonReducedMotion.current
    Text(w.t("Solution steps", "Шаги решения", "Pașii rezolvării"), style = MaterialTheme.typography.titleMedium)
    steps.forEachIndexed { index, step ->
        var expanded by rememberSaveable(problem, showBefore, step.before, step.after, index) {
            mutableStateOf(showBefore && index == 0)
        }
        LessCalcPanel {
            Text(
                w.t("Step ${index + 1}", "Шаг ${index + 1}", "Pasul ${index + 1}"),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            AnimatedVisibility(
                visible = expanded && step.before.isNotBlank() && step.before != step.after,
                enter = if (reducedMotion) EnterTransition.None else expandVertically() + fadeIn(),
                exit = if (reducedMotion) ExitTransition.None else shrinkVertically() + fadeOut(),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(w.t("Before", "До", "Înainte"), style = MaterialTheme.typography.labelMedium)
                    LessonMathNotation(step.before)
                    Text(w.t("After", "После", "După"), style = MaterialTheme.typography.labelMedium)
                }
            }
            val resultColor = if (expanded) MaterialTheme.colorScheme.primary else LocalContentColor.current
            CompositionLocalProvider(LocalContentColor provides resultColor) {
                LessonMathNotation(lessCalcAnswer(step.after, w))
            }
            Text(lessCalcRule(step, w, simple), style = MaterialTheme.typography.bodyMedium)
            if (expanded) step.conditions.forEach { LessonMathNotation(it, style = MaterialTheme.typography.bodySmall) }
            if (showBefore && step.before != step.after) {
                LessonTextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) w.t("Hide before", "Скрыть исходную запись", "Ascunde expresia inițială")
                        else w.t("Show before", "Показать исходную запись", "Arată expresia inițială"))
                }
            }
            LessonTextButton(onClick = {
                val request = w.t("Explain step ${index + 1} in this math problem:",
                    "Объясни шаг ${index + 1} в этой математической задаче:",
                    "Explică pasul ${index + 1} din această problemă de matematică:")
                onAsk("$request\n$problem\n${step.before} → ${step.after}\n${lessCalcRule(step, w, simple)}")
            }) { Text(w.t("Ask about this step", "Спросить об этом шаге", "Întreabă despre acest pas")) }
        }
    }
}

@Composable
private fun LessCalcNotebook(output: LessCalcOutput) {
    val w = LocalWords.current
    val clipboard = LocalClipboardManager.current
    LessCalcPanel {
        Text(ExplanationMode.NOTEBOOK.label(w), style = MaterialTheme.typography.titleMedium)
        LessCalcNotebookLines(output).forEach { LessonMathNotation(it) }
        LessonTextButton(onClick = {
            clipboard.setText(AnnotatedString(LessCalcNotebookLines(output).joinToString("\n")))
        }) { Text(w.t("Copy solution", "Копировать решение", "Copiază rezolvarea")) }
    }
}

private fun LessCalcNotebookLines(output: LessCalcOutput): List<String> = buildList {
    add(output.input)
    output.result.steps.mapTo(this) { it.after }
    add(output.result.answer)
}.filter { it.isNotBlank() }.let { lines ->
    lines.filterIndexed { index, line -> line != lines.getOrNull(index - 1) }
}

private fun lessCalcCardBack(output: LessCalcOutput, w: Words): String = buildString {
    append(LessCalcNotebookLines(output).drop(1).joinToString("\n").ifBlank { output.result.answer })
    if (output.result.conditions.isNotEmpty()) {
        appendLine()
        append(w.t("Keep the original restrictions after simplifying: ", "При сокращении сохраняются исходные ограничения: ",
            "Păstrează restricțiile inițiale după simplificare: "))
        append(output.result.conditions.joinToString(", "))
    }
    if (output.result.steps.any { it.rule == MathRule.REVERSE_INEQUALITY }) {
        appendLine()
        append(w.t("A negative divisor reverses the inequality.", "При делении на отрицательное число знак неравенства меняется.",
            "Un divizor negativ inversează semnul inecuației."))
    }
    if (output.result.steps.any { it.rule == MathRule.QUADRATIC_FORMULA }) {
        appendLine()
        append(w.t("Check both signs of the square root.", "Проверь оба знака перед квадратным корнем.",
            "Verifică ambele semne din fața rădăcinii pătrate."))
    }
}

@Composable
private fun LessCalcPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surfaceContainerLow,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            content()
        }
    }
}


@Composable
private fun SolverVisualGraph(expression: String, graph: MathGraph) {
    val spec = remember(expression, graph.label) {
        VisualSpec.localGraph(expression) ?: VisualSpec.localGraph(graph.label)
    }
    if (spec == null) LessCalcGraph(graph) else VisualLessonCard(spec)
}
