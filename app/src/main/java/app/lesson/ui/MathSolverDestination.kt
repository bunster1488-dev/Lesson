package app.lesson.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lesson.ai.MathStudyExports
import app.lesson.data.LessonDatabase
import app.lesson.math.MathResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun MathSolverDestination(
    initial: String, schoolClass: String, onBack: () -> Unit, onManageProvider: () -> Unit,
    onAsk: (String) -> Unit, onOpenStudyPack: () -> Unit,
    startWithCamera: Boolean = false,
) {
    val words = LocalWords.current
    val context = LocalContext.current
    val dao = remember(context) { LessonDatabase.get(context).lessCardsDao() }
    val decks by dao.observeDecks().collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var card by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pack by remember { mutableStateOf<Pair<String, MathResult>?>(null) }
    var deckId by remember { mutableStateOf<Long?>(null) }
    var saving by remember { mutableStateOf(false) }
    val failure = words.t("Could not save. Try again.", "Не удалось сохранить. Попробуй снова.", "Salvarea a eșuat. Încearcă din nou.")
    fun save(task: suspend () -> Unit) {
        if (saving) return
        saving = true
        scope.launch {
            try { task() }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { snackbar.showSnackbar(failure) }
            finally { saving = false }
        }
    }
    Box(Modifier.fillMaxSize()) {
        LessCalcSolverScreen(
            initial, onBack = onBack, onAsk = onAsk,
            onStudyPack = { input, result -> if (result.verified) pack = input to result },
            onSaveCard = { front, back -> deckId = null; card = front to back },
            schoolClass = schoolClass, onManageProvider = onManageProvider,
            startWithCamera = startWithCamera,
        )
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp))
    }
    card?.let { (front, back) ->
        LessonDialog(
            scrollBody = false,
            onDismissRequest = { if (!saving) card = null },
            title = { Text(words.t("Save to LessCards", "Сохранить в LessCards", "Salvează în LessCards")) },
            text = {
                Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(front, style = MaterialTheme.typography.titleSmall)
                    Text(back, style = MaterialTheme.typography.bodySmall)
                    LessonFilterChip(deckId == null, onClick = { deckId = null }, enabled = !saving,
                        label = { Text("LessCalc") })
                    decks.forEach { deck ->
                        LessonFilterChip(deckId == deck.id, onClick = { deckId = deck.id }, enabled = !saving, label = { Text(deck.name) })
                    }
                }
            },
            confirmButton = {
                LessonTextButton(enabled = !saving, onClick = { save {
                    val inserted = MathStudyExports.saveCard(context, front, back, deckId, "LessCalc")
                    card = null
                    snackbar.showSnackbar(if (inserted)
                        words.t("Card saved", "Карточка сохранена", "Fișa a fost salvată")
                    else words.t("This card already exists", "Такая карточка уже есть", "Fișa există deja"))
                } }) { Text(words.save) }
            },
            dismissButton = { LessonTextButton(enabled = !saving, onClick = { card = null }) { Text(words.cancel) } },
        )
    }
    pack?.let { (problem, result) ->
        LessonDialog(
            onDismissRequest = { if (!saving) pack = null },
            title = { Text(words.t("Save worked problem", "Сохранить разобранную задачу", "Salvează problema rezolvată")) },
            text = { Text(words.t("Save a reviewable solution and exercise in Study Pack.",
                "В Study Pack сохранятся решение и задание для повторения.",
                "Study Pack va păstra soluția și un exercițiu de recapitulare.")) },
            confirmButton = {
                LessonTextButton(enabled = !saving, onClick = { save {
                    MathStudyExports.saveWorkedProblem(context, problem, result,
                        words.t("Mathematics", "Математика", "Matematică"), words.language)
                    pack = null
                    onOpenStudyPack()
                } }) { Text(words.save) }
            },
            dismissButton = { LessonTextButton(enabled = !saving, onClick = { pack = null }) { Text(words.cancel) } },
        )
    }
}
