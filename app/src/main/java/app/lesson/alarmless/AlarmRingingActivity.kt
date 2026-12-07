@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.lesson.alarmless

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.lesson.lesscards.LessCardsRating
import app.lesson.ui.LessonTheme
import app.lesson.ui.LocalWords
import app.lesson.ui.Preferences
import app.lesson.ui.PreferencesStore
import app.lesson.ui.Words
import java.time.LocalTime
import java.util.Locale
import kotlinx.coroutines.launch

class AlarmRingingActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val occurrenceId = intent?.getStringExtra(AlarmLessSystem.EXTRA_OCCURRENCE)?.takeIf(::isAlarmId)
        if (occurrenceId == null) {
            finish()
            return
        }
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        enableEdgeToEdge()
        val prefs = PreferencesStore(applicationContext)
        val store = AlarmLessStore.get(this)
        setContent {
            val state by prefs.flow.collectAsStateWithLifecycle(Preferences())
            val language = if (state.language == "system") Locale.getDefault().language else state.language
            CompositionLocalProvider(LocalWords provides Words(language)) {
                LessonTheme(state) {
                    AlarmRingingScreen(store, occurrenceId, onClose = ::finish, onEmergencyStop = {
                        AlarmPlaybackService.stop(occurrenceId)
                        AlarmLessSystem(this).hide(occurrenceId)
                    })
                }
            }
        }
    }

    companion object {
        internal fun open(context: Context, id: String) = Intent(context, AlarmRingingActivity::class.java)
            .putExtra(AlarmLessSystem.EXTRA_OCCURRENCE, id)
    }
}

@Composable
private fun AlarmRingingScreen(
    store: AlarmLessStore, occurrenceId: String, onClose: () -> Unit, onEmergencyStop: () -> Unit,
) {
    val w = AlarmWords(LocalWords.current)
    val scope = rememberCoroutineScope()
    val occurrences by store.openOccurrences.collectAsStateWithLifecycle(null)
    val entry = occurrences?.firstOrNull { it.id == occurrenceId }
    var payload by remember { mutableStateOf<AlarmRinging?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }
    LaunchedEffect(entry, refresh) {
        payload = runCatching { store.ringing(occurrenceId) }.getOrNull()
        loaded = true
    }
    val active = payload?.takeIf { entry?.state == AlarmOccurrenceEntity.ACTIVE || occurrences == null }
    val nextCard = active?.cards?.firstOrNull { !it.completed }
    val now = LocalTime.now()
    val title = active?.alarm?.title?.ifBlank { w.alarm } ?: w.alarm
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(Icons.Outlined.Alarm, null, tint = MaterialTheme.colorScheme.primary)
                val shown = entry?.scheduledAt?.let { shownDate(it, w) } ?: shownTime(now.hour * 60 + now.minute)
                Text(shown, style = MaterialTheme.typography.headlineMedium)
                Text(title, style = MaterialTheme.typography.titleLarge)
                when {
                    entry?.state == AlarmOccurrenceEntity.PENDING -> Text(w.t("Scheduled", "Запланирован", "Programată"))
                    active?.alarm?.mode == AlarmMode.REMINDER.name -> Text(
                        active.occurrence.reminderText.ifBlank { w.t("Study material is unavailable.", "Учебный материал недоступен.", "Materialul de studiu nu este disponibil.") },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    active?.alarm?.mode == AlarmMode.CARDS.name && nextCard != null -> {
                        val completed = active.cards.count { it.completed }
                        Text(w.t("Reviewed $completed of ${active.requiredCount}", "Повторено $completed из ${active.requiredCount}", "Recapitulate $completed din ${active.requiredCount}"),
                            style = MaterialTheme.typography.labelLarge)
                        AlarmReviewCard(nextCard, active.alarm.requireCorrect, submitting, w) { rating, answer ->
                            submitting = true
                            error = null
                            scope.launch {
                                val outcome = runCatching {
                                    store.submitReview(active.alarm.id, occurrenceId, nextCard.card.id, nextCard.expectedReviews, rating, answer)
                                }.getOrDefault(AlarmReviewOutcome.UNAVAILABLE)
                                when (outcome) {
                                    AlarmReviewOutcome.COMPLETED -> onClose()
                                    AlarmReviewOutcome.UNAVAILABLE -> { error = w.unavailable; refresh++ }
                                    else -> refresh++
                                }
                                submitting = false
                            }
                        }
                    }
                    active?.alarm?.mode == AlarmMode.CARDS.name -> Text(w.t(
                        "No cards are available. You can stop or snooze this alarm.",
                        "Карточки недоступны. Будильник можно остановить или отложить.",
                        "Nu sunt carduri disponibile. Poți opri sau amâna alarma.",
                    ))
                    active != null -> Text(w.ringing)
                    loaded -> Text(w.unavailable)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
            if (entry?.state == AlarmOccurrenceEntity.ACTIVE || !loaded || (occurrences == null && entry == null)) {
                if (entry != null) OutlinedButton(onClick = {
                    scope.launch {
                        if (runCatching { store.snooze(entry.alarmId, occurrenceId) }.getOrDefault(false)) onClose()
                        else error = w.t("Could not schedule the snooze. Check Android alarm access.", "Не удалось отложить. Проверьте разрешения на будильники.", "Amânarea nu a putut fi programată. Verifică accesul pentru alarme.")
                    }
                }, modifier = Modifier.fillMaxWidth().testTag("alarmless-ringing-snooze")) { Text(w.snooze) }
                Button(onClick = {
                    onEmergencyStop()
                    scope.launch {
                        runCatching { store.dismissFromRingingScreen(occurrenceId) }
                        onClose()
                    }
                }, modifier = Modifier.fillMaxWidth().testTag("alarmless-ringing-stop")) { Text(w.stop) }
            } else {
                Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(w.t("Close", "Закрыть", "Închide")) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun AlarmReviewCard(
    review: AlarmRingingCard, correctRequired: Boolean, submitting: Boolean, w: AlarmWords,
    onRating: (LessCardsRating, String?) -> Unit,
) {
    var answer by remember(review.card.id, review.expectedReviews) { mutableStateOf("") }
    var revealed by remember(review.card.id, review.expectedReviews) { mutableStateOf(false) }
    val isCorrect = matchesAlarmAnswer(answer, review.card.back)
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(review.card.front, style = MaterialTheme.typography.headlineSmall)
            if (correctRequired && !revealed) OutlinedTextField(answer, { if (it.length <= 4_000) answer = it }, Modifier.fillMaxWidth(),
                label = { Text(w.t("Your answer", "Ваш ответ", "Răspunsul tău")) }, minLines = 1, maxLines = 4)
            if (!revealed) {
                OutlinedButton(onClick = { revealed = true }) { Text(w.t("Show answer", "Показать ответ", "Arată răspunsul")) }
            } else {
                Text(review.card.back, style = MaterialTheme.typography.titleLarge)
                if (correctRequired && !isCorrect) Text(w.t(
                    "Try this card again to complete the review.", "Для завершения повторите эту карточку ещё раз.", "Încearcă din nou acest card pentru a finaliza recapitularea.",
                ), style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LessCardsRating.entries.forEach { rating ->
                        val label = when (rating) {
                            LessCardsRating.AGAIN -> w.t("Again", "Ещё раз", "Din nou")
                            LessCardsRating.HARD -> w.t("Hard", "Трудно", "Greu")
                            LessCardsRating.GOOD -> w.t("Good", "Хорошо", "Bine")
                            LessCardsRating.EASY -> w.t("Easy", "Легко", "Ușor")
                        }
                        if (!correctRequired || isCorrect || rating == LessCardsRating.AGAIN) {
                            OutlinedButton(onClick = { onRating(rating, answer.takeIf { correctRequired }) }, enabled = !submitting) { Text(label) }
                        }
                    }
                }
            }
        }
    }
}
