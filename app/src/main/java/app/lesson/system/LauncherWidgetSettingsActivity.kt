package app.lesson.system

import app.lesson.ui.LessonIconButton
import app.lesson.ui.LessonFilterChip
import app.lesson.ui.LessonCheckbox
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lesson.ai.AiViewModel
import app.lesson.ui.*
import org.json.JSONObject
import java.util.Locale

internal enum class LauncherAccent(val color: String) {
    SILVER("#D0D0DA"), BLUE("#B1CDFE"), AMBER("#FFCD91");
}

internal enum class LauncherWidgetBlock {
    DETAILS, TIMER, COUNT, UPCOMING;

    fun label(w: Words) = when (this) {
        DETAILS -> w.t("Time, room and teacher", "Время, кабинет и преподаватель", "Oră, sală și profesor")
        TIMER -> w.t("Countdown", "Таймер", "Cronometru")
        COUNT -> w.t("Lesson number and count", "Номер урока и сколько осталось", "Numărul lecției și câte rămân")
        UPCOMING -> w.t("Upcoming subjects", "Следующие предметы", "Disciplinele următoare")
    }
}

internal data class LauncherWidgetStyle(
    val title: String = "",
    val compact: Boolean = false,
    val timer: Boolean = true,
    val remaining: Boolean = true,
    val upcoming: Boolean = true,
    val accent: LauncherAccent = LauncherAccent.SILVER,
    val details: Boolean = true,
    val order: List<LauncherWidgetBlock> = LauncherWidgetBlock.entries.toList(),
    val subjectLimit: Int = 3,
    val largeText: Boolean = false,
) {
    fun toJson() = JSONObject().put("title", title).put("compact", compact).put("timer", timer)
        .put("remaining", remaining).put("upcoming", upcoming).put("accent", accent.name)
        .put("details", details).put("subjectLimit", subjectLimit).put("largeText", largeText)
        .put("order", org.json.JSONArray(order.map { it.name }))

    fun includes(block: LauncherWidgetBlock) = when (block) {
        LauncherWidgetBlock.DETAILS -> details
        LauncherWidgetBlock.TIMER -> timer
        LauncherWidgetBlock.COUNT -> remaining
        LauncherWidgetBlock.UPCOMING -> upcoming
    }

    fun show(block: LauncherWidgetBlock, visible: Boolean) = when (block) {
        LauncherWidgetBlock.DETAILS -> copy(details = visible)
        LauncherWidgetBlock.TIMER -> copy(timer = visible)
        LauncherWidgetBlock.COUNT -> copy(remaining = visible)
        LauncherWidgetBlock.UPCOMING -> copy(upcoming = visible)
    }

    fun move(index: Int, by: Int): LauncherWidgetStyle {
        val target = index + by
        if (index !in order.indices || target !in order.indices) return this
        return copy(order = order.toMutableList().apply { add(target, removeAt(index)) })
    }

    fun save(context: Context, id: Int) {
        storage(context).edit().putString(id.toString(), toJson().toString()).apply()
    }

    companion object {
        fun fromJson(item: JSONObject, defaults: LauncherWidgetStyle = LauncherWidgetStyle()) = LauncherWidgetStyle(
            item.optString("title", defaults.title).trim().take(44),
            item.optBoolean("compact", defaults.compact),
            item.optBoolean("timer", defaults.timer),
            item.optBoolean("remaining", defaults.remaining),
            item.optBoolean("upcoming", defaults.upcoming),
            LauncherAccent.entries.firstOrNull { it.name.equals(item.optString("accent"), true) } ?: defaults.accent,
            item.optBoolean("details", defaults.details),
            item.optJSONArray("order")?.let { array ->
                val chosen = (0 until minOf(array.length(), LauncherWidgetBlock.entries.size)).mapNotNull { i ->
                    LauncherWidgetBlock.entries.firstOrNull { it.name.equals(array.optString(i), true) }
                }
                (chosen + defaults.order).distinct()
            } ?: defaults.order,
            item.optInt("subjectLimit", defaults.subjectLimit).coerceIn(1, 5),
            item.optBoolean("largeText", defaults.largeText),
        )

        fun load(context: Context, id: Int): LauncherWidgetStyle = runCatching {
            fromJson(JSONObject(storage(context).getString(id.toString(), null) ?: "{}"))
        }.getOrDefault(LauncherWidgetStyle())

        fun delete(context: Context, id: Int) {
            storage(context).edit().remove(id.toString()).apply()
        }

        private fun storage(context: Context) = context.getSharedPreferences("lesson-launcher-widgets", Context.MODE_PRIVATE)
    }
}

class LauncherWidgetSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val data = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, data)
        val info = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)
        if (info?.provider?.className != LessonCustomWidget::class.java.name ||
            info.provider.packageName != packageName
        ) {
            finish()
            return
        }
        enableEdgeToEdge()
        val preferences = PreferencesStore(applicationContext)
        setContent {
            val prefs by preferences.flow.collectAsStateWithLifecycle(Preferences())
            val language = if (prefs.language == "system") Locale.getDefault().language else prefs.language
            CompositionLocalProvider(LocalWords provides Words(language)) {
                LessonTheme(prefs) {
                    LauncherWidgetSettings(LauncherWidgetStyle.load(this, id), onCancel = ::finish) { style ->
                        style.save(this, id)
                        LessonWidget.refresh(this)
                        setResult(RESULT_OK, data)
                        finish()
                    }
                }
            }
        }
    }

}

@Composable
private fun LauncherWidgetSettings(initial: LauncherWidgetStyle, onCancel: () -> Unit, onSave: (LauncherWidgetStyle) -> Unit) {
    val w = LocalWords.current
    val vm: AiViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    var raw by rememberSaveable { mutableStateOf(initial.toJson().toString()) }
    val style = remember(raw) { LauncherWidgetStyle.fromJson(JSONObject(raw)) }
    fun update(new: LauncherWidgetStyle) { raw = new.toJson().toString() }
    var prompt by rememberSaveable { mutableStateOf("") }
    var remote by rememberSaveable { mutableStateOf(false) }
    var pending by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(pending, state.busy) {
        if (pending && !state.busy) {
            val answer = state.answer
            val next = runCatching {
                require(state.problem == null && state.phase == app.lesson.ai.AiSessionPhase.COMPLETED)
                val candidate = JSONObject(answer.substring(answer.indexOf('{'), answer.lastIndexOf('}') + 1))
                require(candidate.keys().asSequence().any { it in setOf("title", "compact", "timer", "remaining", "upcoming", "accent", "details", "order", "subjectLimit", "largeText") })
                LauncherWidgetStyle.fromJson(candidate, style)
            }.getOrNull()
            if (next != null) {
                update(next)
                message = w.t("Preview updated. Save to apply.", "Превью обновлено. Сохрани, чтобы применить.", "Previzualizare actualizată. Salvează pentru a aplica.")
            } else {
                message = w.t("Could not generate settings. Check the model or try another request.",
                    "Не удалось подобрать настройки. Проверь модель или измени запрос.",
                    "Setările nu au putut fi generate. Verifică modelul sau schimbă cererea.")
            }
            pending = false
        }
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        bottomBar = {
            Surface {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LessonOutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text(w.cancel) }
                    LessonButton(onClick = { onSave(style) }, modifier = Modifier.weight(1f)) { Text(w.save) }
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(w.t("Your widget", "Твой виджет", "Widgetul tău"), style = MaterialTheme.typography.headlineMedium)
            Surface(shape = MaterialTheme.shapes.extraLarge, color = Color(0xFF151518), contentColor = Color(0xFFF2F2F4)) {
                Column(Modifier.fillMaxWidth().padding(if (style.compact) 12.dp else 16.dp),
                    verticalArrangement = Arrangement.spacedBy(if (style.compact) 3.dp else 6.dp)) {
                    val ink = Color(android.graphics.Color.parseColor(style.accent.color))
                    Text(style.title.ifBlank { w.t("In class", "Сейчас урок", "Lecție în curs") }, color = ink)
                    Text(w.t("Mathematics", "Математика", "Matematică"), style = MaterialTheme.typography.titleLarge)
                    style.order.filter(style::includes).forEach { block ->
                        val sample = when (block) {
                            LauncherWidgetBlock.DETAILS -> "09:25–10:10"
                            LauncherWidgetBlock.TIMER -> "18:42"
                            LauncherWidgetBlock.COUNT -> w.t("3/7 · Lessons left: 4", "3/7 · Осталось уроков: 4", "3/7 · Lecții rămase: 4")
                            LauncherWidgetBlock.UPCOMING -> w.t("Then: Biology", "Дальше: Биология", "Urmează: Biologie")
                        }
                        Text(sample, color = ink, style = if (style.largeText) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Text(w.t("Resize on the home screen by holding the widget and dragging its handles.",
                "Размер на рабочем столе меняется удержанием виджета и перетаскиванием его краёв.",
                "Pe ecranul principal, ține apăsat widgetul și trage marginile pentru redimensionare."),
                style = MaterialTheme.typography.bodySmall)
            LessonTextField(style.title, { update(style.copy(title = it.take(44))) }, Modifier.fillMaxWidth(),
                singleLine = true, label = { Text(w.t("Heading", "Заголовок", "Titlu")) })
            WidgetToggle(w.t("Compact layout", "Компактный вид", "Aspect compact"), style.compact) { update(style.copy(compact = it)) }
            WidgetToggle(w.t("Large text", "Крупный текст", "Text mare"), style.largeText) { update(style.copy(largeText = it)) }
            Text(w.t("Widget blocks", "Блоки виджета", "Blocurile widgetului"), style = MaterialTheme.typography.titleMedium)
            style.order.forEachIndexed { index, block ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        WidgetToggle(block.label(w), style.includes(block)) { update(style.show(block, it)) }
                    }
                    LessonIconButton(enabled = index > 0, onClick = { update(style.move(index, -1)) }) {
                        Text("↑", Modifier.semantics { contentDescription = w.t("Move up", "Выше", "Mută în sus") + " · " + block.label(w) })
                    }
                    LessonIconButton(enabled = index < style.order.lastIndex, onClick = { update(style.move(index, 1)) }) {
                        Text("↓", Modifier.semantics { contentDescription = w.t("Move down", "Ниже", "Mută în jos") + " · " + block.label(w) })
                    }
                }
            }
            if (style.upcoming) {
                Text(w.t("How many upcoming subjects to show", "Сколько следующих предметов показать", "Câte discipline următoare se afișează"))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (limit in 1..5) LessonFilterChip(style.subjectLimit == limit, { update(style.copy(subjectLimit = limit)) }, { Text(limit.toString()) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val accents = listOf(w.t("Silver", "Серый", "Argintiu"), w.t("Blue", "Синий", "Albastru"), w.t("Amber", "Янтарный", "Chihlimbar"))
                LauncherAccent.entries.forEachIndexed { i, option ->
                    LessonFilterChip(style.accent == option, { update(style.copy(accent = option)) }, { Text(accents[i]) })
                }
            }
            HorizontalDivider()
            Text(w.t("Set up with AI", "Настроить с ИИ", "Configurează cu AI"), style = MaterialTheme.typography.titleMedium)
            LessonTextField(prompt, { prompt = it.take(500) }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 4,
                label = { Text(w.t("Describe the layout", "Опиши виджет", "Descrie widgetul")) })
            if (state.remoteEnabled) WidgetToggle(w.t("Use my cloud provider for this request",
                "Отправить запрос моему облачному провайдеру", "Folosește furnizorul meu online pentru această cerere"), remote) { remote = it }
            if (!state.remoteEnabled && state.modelBytes == 0L) Text(w.t("Connect a provider or install a local model in Lesson’s AI settings.",
                "Подключи провайдера или установи локальную модель в настройках ИИ Lesson.",
                "Conectează un furnizor sau instalează un model local în setările AI Lesson."))
            LessonButton(
                enabled = prompt.isNotBlank() && !state.busy && (state.modelBytes > 0 || remote && state.remoteEnabled),
                onClick = {
                    pending = true
                    message = null
                    vm.generate(
                        prompt = """
                            Configure a launcher widget for school. Return only a JSON object.
                            Allowed fields: title (string up to 44 characters), compact (boolean), timer (boolean),
                            remaining (boolean), upcoming (boolean), details (boolean), largeText (boolean), subjectLimit (1–5),
                            order (array of DETAILS, TIMER, COUNT, UPCOMING), accent ("SILVER", "BLUE", or "AMBER").
                            Change only the options the user wants. Current settings: $raw.
                            User request: ${prompt.trim()}
                        """.trimIndent(),
                        gpu = false, allowRemote = remote, requireRemote = remote,
                    )
                },
            ) { Text(if (pending) w.t("Generating…", "Подбираю…", "Se generează…") else w.t("Generate layout", "Подобрать оформление", "Generează aspectul")) }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun WidgetToggle(label: String, selected: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(selected, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LessonCheckbox(selected, onCheckedChange = null)
        Text(label)
    }
}
