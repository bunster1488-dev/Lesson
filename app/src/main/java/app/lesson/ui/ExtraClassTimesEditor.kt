package app.lesson.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

internal data class ExtraClassDayDraft(
    val selected: Boolean,
    val start: String,
    val end: String,
    val approximateStart: Boolean,
    val approximateEnd: Boolean,
) {
    fun toTime() = ExtraClassTime(
        requireNotNull(parseTime(start)), requireNotNull(parseTime(end, allowEndOfDay = true)),
        approximateStart, approximateEnd,
    )

    fun encode() = listOf(selected, start, end, approximateStart, approximateEnd).joinToString("|")

    companion object {
        fun decode(value: String): ExtraClassDayDraft {
            val (selected, start, end, approximateStart, approximateEnd) = value.split('|')
            return ExtraClassDayDraft(selected.toBoolean(), start, end, approximateStart.toBoolean(), approximateEnd.toBoolean())
        }
    }
}

@Composable
internal fun ExtraClassTimesEditor(value: ExtraClassDayDraft, onChange: (ExtraClassDayDraft) -> Unit) {
    val w = LocalWords.current
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LessonTextField(
            value.start.filter(Char::isDigit),
            { onChange(value.copy(start = it.filter(Char::isDigit).take(4))) },
            Modifier.weight(1f),
            label = { Text(w.t("Start", "Начало", "Început")) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            visualTransformation = AutoColonTimeTransformation,
            singleLine = true,
        )
        LessonTextField(
            value.end.filter(Char::isDigit),
            { onChange(value.copy(end = it.filter(Char::isDigit).take(4))) },
            Modifier.weight(1f),
            label = { Text(w.t("End", "Окончание", "Sfârșit")) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            visualTransformation = AutoColonTimeTransformation,
            singleLine = true,
        )
    }
    ApproximateTime(w.t("Approximate start", "Примерное начало", "Început aproximativ"),
        value.approximateStart) { onChange(value.copy(approximateStart = it)) }
    ApproximateTime(w.t("Approximate end", "Примерное окончание", "Sfârșit aproximativ"),
        value.approximateEnd) { onChange(value.copy(approximateEnd = it)) }
}

@Composable
private fun ApproximateTime(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Checkbox(checked, onCheckedChange = null)
        Text(label)
    }
}
