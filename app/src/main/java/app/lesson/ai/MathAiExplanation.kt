package app.lesson.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lesson.math.MathResult
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import org.json.JSONArray
import org.json.JSONObject

internal object MathExplanationContract {
    fun request(input: String, result: MathResult): String = JSONObject()
        .put("problem", input.take(500)).put("verifiedAnswer", result.answer)
        .put("domain", JSONArray(result.conditions)).put("steps", JSONArray(result.steps.take(8).mapIndexed { index, step ->
            JSONObject().put("stepIndex", index).put("before", step.before).put("after", step.after)
                .put("rule", step.rule.name).put("conditions", JSONArray(step.conditions))
        })).toString()

    /** Optional AI prose cannot introduce numeric formulas into the verified derivation. */
    fun comments(output: AiStructuredResult, rules: List<String>): Map<Int, String>? {
        if (output.proposals.isNotEmpty() || rules.size !in 1..8 || output.blocks.size != rules.size) return null
        val comments = output.blocks.map {
            it.content as? AiBlockContent.MathComment ?: return null
        }
        if (comments.map { it.stepIndex }.toSet() != rules.indices.toSet()) return null
        if (comments.any { rules[it.stepIndex] != it.rule }) return null
        if (comments.any { item -> item.text.any { it.isDigit() || it in "=<>≤≥^∫√≠±\\$" } }) return null
        return comments.associate { it.stepIndex to it.text }
    }
}

@Composable
internal fun MathAiExplanation(input: String, result: MathResult, schoolClass: String = "", onProvider: (() -> Unit)? = null) {
    if (!result.verified || result.steps.isEmpty()) return
    val words = LocalWords.current
    val ai: AiViewModel = viewModel(key = "lesscalc-explain")
    val state by ai.state.collectAsStateWithLifecycle()
    var remote by rememberSaveable { mutableStateOf(false) }
    var open by remember(input, result) { mutableStateOf(false) }
    var requested by remember(input, result) { mutableStateOf(false) }
    var invalid by remember(input, result) { mutableStateOf(false) }
    var comments by remember(input, result) { mutableStateOf(emptyMap<Int, String>()) }
    LaunchedEffect(ai) { ai.refreshChatProvider() }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LessonTextButton(onClick = { open = !open }) {
            Text(words.t("AI explanation", "Объяснение с ИИ", "Explicație cu AI"))
        }
        if (!open) return@Column
        if (state.remoteEnabled) {
            FilterChip(selected = remote, onClick = { remote = !remote }, enabled = !state.busy,
                label = { Text(words.t("Share this problem and its steps with my provider",
                    "Отправить задачу и шаги моему провайдеру", "Trimite problema și pașii furnizorului meu")) })
        }
        if (state.busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            LessonTextButton(onClick = ai::cancel) { Text(words.cancel) }
        } else if (remote || state.modelBytes > 0) {
            LessonOutlinedButton(onClick = {
                invalid = false
                requested = true
                comments = emptyMap()
                ai.generate(MathExplanationContract.request(input, result), gpu = false,
                    allowRemote = remote, requireRemote = remote, mode = AiMode.MATH_EXPLANATION,
                    context = AiStudyContext(schoolClass = schoolClass, language = words.language),
                    saveStructured = { response ->
                        val checked = MathExplanationContract.comments(response, result.steps.take(8).map { it.rule.name })
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate) {
                            comments = checked.orEmpty()
                            invalid = checked == null
                        }
                    })
            }) { Text(words.t("Explain verified steps", "Объяснить проверенные шаги", "Explică pașii verificați")) }
        } else if (onProvider != null) {
            LessonTextButton(onClick = onProvider) { Text(words.t("AI settings", "Настройки ИИ", "Setări AI")) }
        }
        if (requested && !state.busy && (invalid || state.problem != null)) Text(
            words.t("Could not match the AI explanation to the verified steps.", "Не удалось сопоставить пояснение ИИ с проверенными шагами.",
                "Explicația AI nu a putut fi asociată cu pașii verificați."),
            color = MaterialTheme.colorScheme.error,
        )
        if (comments.isNotEmpty()) Text(words.t("AI comments · the calculation above was verified separately",
            "Комментарии ИИ · вычисление выше проверено отдельно", "Comentarii AI · calculul de mai sus a fost verificat separat"),
            style = MaterialTheme.typography.labelMedium)
        comments.toSortedMap().forEach { (index, text) ->
            LessonMarkdown("${index + 1}. $text", style = MaterialTheme.typography.bodyMedium)
        }
    }
}
