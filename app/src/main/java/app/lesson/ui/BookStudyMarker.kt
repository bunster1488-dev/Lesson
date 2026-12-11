package app.lesson.ui

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.lesson.data.BookEntity
import app.lesson.ai.AiLibraryContext
import app.lesson.ai.currentTextbookHomework
import app.lesson.data.HomeworkEntity
import app.lesson.data.LessonDatabase
import app.lesson.system.WearLessonContext
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

internal data class BookStudyPosition(val page: Int?, val topic: String, val section: String? = null)

internal fun readStudyPosition(context: Context, book: BookEntity): BookStudyPosition? {
    val store = context.getSharedPreferences("book-study-position", Context.MODE_PRIVATE)
    val topic = store.getString("${book.id}-topic", null) ?: return null
    return BookStudyPosition(store.getInt("${book.id}-page", -1).takeIf { it > 0 }, topic)
}

internal fun lastReadPage(context: Context, book: BookEntity): Int? =
    context.getSharedPreferences("book-study-position", Context.MODE_PRIVATE)
        .getInt("${book.id}-last-read", -1).takeIf { it >= 0 }

internal fun saveLastReadPage(context: Context, book: BookEntity, page: Int) {
    context.getSharedPreferences("book-study-position", Context.MODE_PRIVATE).edit()
        .putInt("${book.id}-last-read", page).apply()
}

@Composable
internal fun StudyPositionButton(book: BookEntity, page: Int?, onAsk: ((BookStudyPosition) -> Unit)?) {
    val context = LocalContext.current
    val w = LocalWords.current
    var open by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    fun save(): BookStudyPosition {
        val position = BookStudyPosition(page, draft.trim())
        context.getSharedPreferences("book-study-position", Context.MODE_PRIVATE).edit()
            .putString("${book.id}-topic", position.topic)
            .putInt("${book.id}-page", page ?: -1).apply()
        open = false
        return position
    }
    LessonTextButton(onClick = {
        draft = readStudyPosition(context, book)?.topic.orEmpty()
        open = true
    }) { Text(w.t("Study marker", "Заметка к учебнику", "Loc în manual")) }

    if (open) LessonDialog(
        onDismissRequest = { open = false },
        title = { Text(w.t("Where are we now?", "Где мы сейчас?", "Unde am ajuns?")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(page?.let { w.t("Page $it", "Страница $it", "Pagina $it") } ?: book.title)
                LessonTextField(draft, { draft = it.take(240) }, modifier = Modifier.fillMaxWidth(), label = {
                    Text(w.t("Section or topic", "Параграф или тема", "Paragraf sau subiect"))
                })
                if (onAsk != null) LessonTextButton(enabled = page != null || draft.isNotBlank(), onClick = {
                    onAsk(save())
                }) { Text(w.t("Save and open AI", "Сохранить и открыть ИИ", "Salvează și deschide AI")) }
            }
        },
        confirmButton = {
            LessonTextButton(enabled = page != null || draft.isNotBlank(), onClick = { save() }) { Text(w.save) }
        },
        dismissButton = { LessonTextButton(onClick = { open = false }) { Text(w.cancel) } },
    )
}


@Composable
internal fun rememberHomeworkStudyPosition(
    book: BookEntity,
    assignments: List<HomeworkEntity>,
    database: LessonDatabase,
): BookStudyPosition? {
    var day by remember { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    LaunchedEffect(Unit) {
        while (true) {
            day = LocalDate.now().toEpochDay()
            delay(30_000)
        }
    }
    val task = remember(assignments, book.subjectId, day) {
        book.subjectId?.let { currentTextbookHomework(assignments, it, day) }
    }
    val context = LocalContext.current.applicationContext
    var position by remember(book, task) { mutableStateOf<BookStudyPosition?>(null) }
    LaunchedEffect(book, task, database) {
        if (task == null) return@LaunchedEffect
        val library = AiLibraryContext(context, database)
        database.invalidationTracker.createFlow("book_text_indexes", "book_text_pages", "books").collectLatest {
            try {
                position = library.homeworkPosition(book, task, WearLessonContext.sections(task.text))?.let { (ref, title) ->
                    BookStudyPosition(ref.page?.filePage, title, ref.section)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                position = null
            }
        }
    }
    return position
}

@Composable
internal fun HomeworkStudyPositionButton(position: BookStudyPosition, onOpen: () -> Unit, onAsk: (() -> Unit)?) {
    val w = LocalWords.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        LessonTextButton(modifier = Modifier.weight(1f), onClick = onOpen) {
            Text(w.t("From homework · ${position.topic}", "По домашнему заданию · ${position.topic}", "Din temă · ${position.topic}"), maxLines = 2)
        }
        onAsk?.let { ask ->
            LessonTextButton(onClick = ask) { Text(w.t("Ask AI", "Спросить ИИ", "Întreabă AI")) }
        }
    }
}
