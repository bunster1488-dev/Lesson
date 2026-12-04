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

internal data class BookStudyPosition(val page: Int?, val topic: String)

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

    if (open) AlertDialog(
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
