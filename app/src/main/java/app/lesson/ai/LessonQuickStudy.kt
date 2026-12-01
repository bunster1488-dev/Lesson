package app.lesson.ai

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import app.lesson.ui.LessonViewModel
import app.lesson.data.BookTextMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun LessonQuickAccessScreen(sessionKey: String, context: String, onStart: () -> Unit) {
    val w = LocalWords.current
    val vm: AiViewModel = viewModel()
    val state by vm.state.collectAsStateWithLifecycle()
    val canContinue = state.studyHistory.any { it.key == sessionKey && it.turns.isNotEmpty() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Text(w.t("Lesson quick access", "Быстрый доступ к уроку", "Acces rapid la lecție"), style = MaterialTheme.typography.headlineMedium)
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(w.t("CURRENT LESSON", "ТЕКУЩИЙ УРОК", "LECȚIA CURENTĂ"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(context, style = MaterialTheme.typography.titleLarge)
            }
        }
        Text(w.t("Open a focused study helper for this subject. Your lesson and conversation context are saved on this device.", "Откройте учебного помощника по этому предмету. Контекст урока и беседа сохраняются на устройстве.", "Deschide asistentul de studiu pentru această disciplină. Contextul lecției și conversația se salvează pe dispozitiv."), color = MaterialTheme.colorScheme.onSurfaceVariant)
        LessonButton(onClick = onStart, modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)) {
            Text(
                if (canContinue) w.t("Continue session", "Продолжить сессию", "Continuă sesiunea")
                else w.t("I’m taking a test now", "Сейчас контрольная", "Am un test acum"),
                style = MaterialTheme.typography.titleMedium
            )
        }
        Text(w.t("This is a normal Lesson screen; the regular AI chat remains available separately.", "Это обычный экран Lesson; обычный AI-чат доступен отдельно.", "Acesta este un ecran obișnuit Lesson; chatul AI normal rămâne disponibil separat."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
