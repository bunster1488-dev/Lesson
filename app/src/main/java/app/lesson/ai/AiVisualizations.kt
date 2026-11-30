package app.lesson.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

internal data class VisualBar(val label: String, val value: Double)
internal data class AnswerVisualization(val title: String, val bars: List<VisualBar> = emptyList(), val flow: List<String> = emptyList())

internal object AiVisualizationParser {
    fun parse(answer: String): AnswerVisualization? {
        val lines = answer.lines()
        val table = lines.filter { it.trim().startsWith("|") }.map { row ->
            row.trim().trim('|').split('|').map(String::trim)
        }.filter { cells -> cells.size >= 2 && cells.none { it.matches(Regex(":?-{2,}:?")) } }
        if (table.size >= 3) {
            val bars = table.drop(1).mapNotNull { cells ->
                val value = cells.lastOrNull()?.replace(',', '.')?.replace(Regex("[^0-9.+-]"), "")?.toDoubleOrNull()
                val label = cells.firstOrNull().orEmpty()
                if (label.isNotBlank() && value != null && value.isFinite()) VisualBar(label.take(48), value) else null
            }.take(10)
            if (bars.size >= 2) return AnswerVisualization(table.first().firstOrNull().orEmpty(), bars = bars)
        }
        val flow = lines.flatMap { line ->
            val candidate = line.trim().removePrefix("-").removePrefix("*").trim()
            if (candidate.contains("->") || candidate.contains("→") || candidate.contains("⇒")) {
                candidate.split(Regex("(?:--?>|→|⇒)")).map { it.trim().trim { c -> c == 96.toChar() || c == '*' } }.filter(String::isNotBlank)
            } else emptyList()
        }.distinct().take(7)
        return flow.takeIf { it.size >= 2 }?.let { AnswerVisualization("", flow = it) }
    }
}

@Composable internal fun AiAnswerVisualization(visualization: AnswerVisualization) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (visualization.title.isNotBlank()) Text(visualization.title, style = MaterialTheme.typography.titleSmall)
            if (visualization.bars.isNotEmpty()) {
                val max = visualization.bars.maxOf { kotlin.math.abs(it.value) }.coerceAtLeast(.001)
                visualization.bars.forEach { bar ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(bar.label, modifier = Modifier.widthIn(max = 130.dp).weight(.42f), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                        Box(Modifier.weight(1f).height(22.dp).clip(RoundedCornerShape(7.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth((kotlin.math.abs(bar.value) / max).toFloat().coerceIn(.03f, 1f)).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(7.dp)))
                        }
                        Text(if (bar.value % 1.0 == 0.0) bar.value.toLong().toString() else "%.2f".format(bar.value), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            if (visualization.flow.isNotEmpty()) visualization.flow.forEachIndexed { index, node ->
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                    Text(node, Modifier.fillMaxWidth().padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                }
                if (index < visualization.flow.lastIndex) Text("↓", color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp))
            }
        }
    }
}
