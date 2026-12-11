package app.lesson.ai

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.lesson.data.hasDeadline
import app.lesson.lesscards.LessCardsDeckEntity
import app.lesson.ui.LessonDialog
import app.lesson.ui.LessonDropdownMenu
import app.lesson.ui.LessonDropdownMenuItem
import app.lesson.ui.LessonOutlinedButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LessonTextField
import app.lesson.ui.LocalWords
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.CancellationException

@Composable
internal fun SmartHomeworkDialog(preview: SmartHomeworkPreview, saving: Boolean, onCancel: () -> Unit, onApply: () -> Unit) {
    val words = LocalWords.current
    val subject = preview.subject.name
    val day = preview.after.takeIf { it.hasDeadline }?.let {
        LocalDate.ofEpochDay(it.dueEpochDay).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(words.locale))
    }
    val title = when (preview.action) {
        AiHomeworkIntent.ADD -> words.t("Add homework?", "Добавить домашнее задание?", "Adaugi tema?")
        AiHomeworkIntent.UPDATE -> words.t("Update homework?", "Обновить домашнее задание?", "Actualizezi tema?")
        AiHomeworkIntent.PARTIAL -> words.t("Save exercise progress?", "Отметить упражнения?", "Salvezi progresul exercițiilor?")
        AiHomeworkIntent.COMPLETE -> words.t("Complete the assignment?", "Отметить всё задание выполненным?", "Marchezi tema ca finalizată?")
    }
    LessonDialog(
        scrollBody = false,
        onDismissRequest = { if (!saving) onCancel() },
        title = { Text(title) },
        text = {
            Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * .52f).dp)
                .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(listOfNotNull(subject, day).joinToString(" · "), style = MaterialTheme.typography.titleSmall)
                SmartDetail(preview.after.text)
                if (preview.exercises.isNotEmpty()) {
                    Text(words.t("Exercises", "Упражнения", "Exerciții"), style = MaterialTheme.typography.labelLarge)
                    SmartDetail(preview.exercises.joinToString(", "))
                }
                if (preview.allStepsDone && preview.action == AiHomeworkIntent.PARTIAL) SmartDetail(words.t(
                    "Every tracked exercise is covered. You can mark the whole assignment complete next.",
                    "Все упражнения будут отмечены. После сохранения можно завершить всё задание.",
                    "Toate exercițiile vor fi marcate. După salvare poți finaliza tema.",
                ))
            }
        },
        confirmButton = {
            LessonTextButton(onClick = onApply, enabled = !saving,
                modifier = Modifier.testTag("smart-today-homework-confirm")) {
                Text(words.t("Save to Planner", "Сохранить в плане", "Salvează în plan"))
            }
        },
        dismissButton = { LessonTextButton(onClick = onCancel, enabled = !saving) { Text(words.cancel) } },
    )
}

@Composable
internal fun SmartCardsDialog(
    actions: SmartTodayActions, decks: List<LessCardsDeckEntity>, proposed: List<StudyPackCardDraft>,
    suggestedDeckId: Long?, subject: String, saving: Boolean, onCancel: () -> Unit,
    onSave: (List<StudyPackCardDraft>, Long?, String) -> Unit,
) {
    val words = LocalWords.current
    var drafts by remember(proposed) { mutableStateOf(proposed) }
    var deckId by remember(suggestedDeckId) { mutableStateOf(suggestedDeckId?.takeIf { id -> decks.any { it.id == id } }) }
    var newDeck by remember(subject) { mutableStateOf(subject.take(100)) }
    var expanded by remember { mutableStateOf(false) }
    val checked by produceState<SmartCardPreview?>(null, drafts, deckId, newDeck, decks) {
        value = null
        value = try { actions.previewCards(drafts, deckId, newDeck) }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { null }
    }
    val targetDeck = decks.firstOrNull { it.id == deckId }
    LessonDialog(
        scrollBody = false,
        onDismissRequest = { if (!saving) onCancel() },
        title = { Text(words.t("Review flashcards", "Проверить карточки", "Verifică fișele")) },
        text = {
            Column(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * .56f).dp)
                .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Box {
                    LessonOutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth(), enabled = !saving) {
                        Text(targetDeck?.name ?: words.t("New deck", "Новая колода", "Set nou"))
                    }
                    LessonDropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                        LessonDropdownMenuItem(
                            text = { Text(words.t("New deck", "Новая колода", "Set nou")) },
                            onClick = { deckId = null; expanded = false },
                        )
                        decks.forEach { deck ->
                            LessonDropdownMenuItem(text = { Text(deck.name) }, onClick = { deckId = deck.id; expanded = false })
                        }
                    }
                }
                if (deckId == null) LessonTextField(newDeck, { newDeck = it.take(100) },
                    modifier = Modifier.fillMaxWidth(), enabled = !saving, singleLine = true,
                    label = { Text(words.t("Deck name", "Название колоды", "Numele setului")) })
                drafts.forEachIndexed { index, draft ->
                    val duplicate = checked?.duplicateIndexes?.contains(index) == true
                    val invalid = checked?.invalidIndexes?.contains(index) == true
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LessonTextField(draft.front, { text ->
                            drafts = drafts.mapIndexed { i, old -> if (i == index) old.copy(front = text.take(500)) else old }
                        }, modifier = Modifier.fillMaxWidth(), enabled = !saving, maxLines = 3,
                            label = { Text(words.t("Front", "Лицевая сторона", "Față")) })
                        LessonTextField(draft.back, { text ->
                            drafts = drafts.mapIndexed { i, old -> if (i == index) old.copy(back = text.take(500)) else old }
                        }, modifier = Modifier.fillMaxWidth(), enabled = !saving, maxLines = 4,
                            label = { Text(words.t("Back", "Обратная сторона", "Verso")) })
                        if (duplicate || invalid) SmartDetail(if (duplicate) words.t("Already in this deck or selection.",
                            "Такая карточка уже есть в колоде или в подборке.", "Fișa există deja în set sau în selecție.")
                        else words.t("Fill both sides.", "Заполни обе стороны.", "Completează ambele fețe."))
                        LessonTextButton(onClick = { drafts = drafts.filterIndexed { i, _ -> i != index } }, enabled = !saving) {
                            Text(words.t("Remove card", "Убрать карточку", "Elimină fișa"))
                        }
                    }
                }
            }
        },
        confirmButton = {
            LessonTextButton(onClick = { onSave(drafts, deckId, newDeck) }, enabled = !saving && checked?.canSave == true,
                modifier = Modifier.testTag("smart-today-cards-confirm")) {
                val count = checked?.drafts?.size ?: 0
                Text(words.t("Save $count", "Сохранить · $count", "Salvează · $count"))
            }
        },
        dismissButton = { LessonTextButton(onClick = onCancel, enabled = !saving) { Text(words.cancel) } },
    )
}
