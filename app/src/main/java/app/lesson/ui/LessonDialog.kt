package app.lesson.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Uses the system dialog window for focus and dismissal with Lesson's own content and actions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LessonDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
    scrollBody: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        Column(
            modifier.widthIn(max = 480.dp).fillMaxWidth().clip(lessonTabShape(28.dp))
                .background(colors.surfaceContainer).padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (title != null) {
                Box(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { heading() }) {
                    CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
                        ProvideTextStyle(MaterialTheme.typography.headlineSmall, title)
                    }
                }
            }
            if (text != null) {
                // Let specialist forms retain their own scroll state or bounded lazy list.
                val viewport = Modifier.weight(weight = 1f, fill = false).fillMaxWidth()
                val scroll = if (scrollBody) Modifier.verticalScroll(rememberScrollState()) else Modifier
                Box(viewport.then(scroll)) {
                    CompositionLocalProvider(LocalContentColor provides colors.onSurfaceVariant) {
                        ProvideTextStyle(MaterialTheme.typography.bodyMedium, text)
                    }
                }
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CompositionLocalProvider(LocalContentColor provides colors.primary) {
                    ProvideTextStyle(MaterialTheme.typography.labelLarge) {
                        dismissButton?.invoke()
                        confirmButton()
                    }
                }
            }
        }
    }
}
