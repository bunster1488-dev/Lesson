package app.lesson.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

@Composable
internal fun GradeScalePicker(scale: Int, onChange: (Int) -> Unit) {
    val w = LocalWords.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(w.t("Grading scale", "Шкала оценок", "Scara notelor"), style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(scale == 5, { onChange(5) }, { Text(w.t("5-point", "5-балльная", "5 puncte")) })
            FilterChip(scale == 10, { onChange(10) }, { Text(w.t("10-point", "10-балльная", "10 puncte")) })
        }
        Text(w.t("Default maximum for new grades", "Максимум по умолчанию для новых оценок",
            "Maximul implicit pentru notele noi"), style = MaterialTheme.typography.bodySmall)
    }
}
