package app.lesson.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun LessonTimeDialog(initialMinute: Int, onDismiss: () -> Unit, onSelect: (Int) -> Unit) {
    val w = LocalWords.current
    var hours by rememberSaveable { mutableStateOf((initialMinute / 60).toString().padStart(2, '0')) }
    var minutes by rememberSaveable { mutableStateOf((initialMinute % 60).toString().padStart(2, '0')) }
    val hour = hours.toIntOrNull()?.takeIf { it in 0..23 }
    val minute = minutes.toIntOrNull()?.takeIf { it in 0..59 }
    LessonDialog(
        onDismissRequest = onDismiss,
        title = { Text(w.t("Choose a time", "Выбрать время", "Alege ora")) },
        text = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LessonTextField(hours, { hours = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f),
                    label = { Text(w.t("Hours · 00–23", "Часы · 00–23", "Ore · 00–23")) }, isError = hours.isNotEmpty() && hour == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                LessonTextField(minutes, { minutes = it.filter(Char::isDigit).take(2) }, Modifier.weight(1f),
                    label = { Text(w.t("Minutes", "Минуты", "Minute")) }, isError = minutes.isNotEmpty() && minute == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
            }
        },
        confirmButton = {
            LessonButton(enabled = hour != null && minute != null, onClick = {
                if (hour != null && minute != null) onSelect(hour * 60 + minute)
            }) { Text(w.save) }
        },
        dismissButton = { LessonTextButton(onClick = onDismiss) { Text(w.cancel) } },
    )
}
