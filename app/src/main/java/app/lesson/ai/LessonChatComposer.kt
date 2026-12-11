package app.lesson.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lesson.ui.LessonDropdownMenu
import app.lesson.ui.LessonDropdownMenuItem
import app.lesson.ui.LessonIconButton
import app.lesson.ui.LocalWords
import app.lesson.ui.lessonTabShape

@Composable
internal fun LessonChatComposer(
    draft: String,
    onDraft: (String) -> Unit,
    maxLines: Int,
    canAttach: Boolean,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onFile: () -> Unit,
    onTextbook: (() -> Unit)?,
    textbookSelected: Boolean,
    canSend: Boolean,
    onSend: () -> Unit,
    onStop: (() -> Unit)?,
    focusRequester: FocusRequester? = null,
) {
    val words = LocalWords.current
    val colors = MaterialTheme.colorScheme
    val inputLabel = words.t("Message", "Сообщение", "Mesaj")
    val inputInteraction = remember { MutableInteractionSource() }
    val focused by inputInteraction.collectIsFocusedAsState()
    var showAttachments by remember { mutableStateOf(false) }
    val composerShape = lessonTabShape(24.dp)

    Row(
        Modifier.fillMaxWidth().background(
            if (focused) lerp(colors.surfaceContainer, colors.primaryContainer, .30f) else colors.surfaceContainer,
            composerShape,
        ).then(if (focused) Modifier.border(1.dp, colors.primary, composerShape) else Modifier)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box {
            LessonIconButton(onClick = { showAttachments = true }, enabled = canAttach, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Add, words.t("Add an attachment", "Добавить вложение", "Adaugă un fișier"),
                    tint = if (canAttach) colors.primary else colors.onSurface.copy(alpha = .38f))
            }
            LessonDropdownMenu(expanded = showAttachments, onDismissRequest = { showAttachments = false }) {
                LessonDropdownMenuItem(
                    text = { Text(words.t("Take a photo", "Сфотографировать", "Fotografiază")) },
                    leadingIcon = { Icon(Icons.Outlined.CameraAlt, null) },
                    onClick = { showAttachments = false; onCamera() },
                )
                LessonDropdownMenuItem(
                    text = { Text(words.t("Choose a photo", "Выбрать фото", "Alege o fotografie")) },
                    leadingIcon = { Icon(Icons.Outlined.Image, null) },
                    onClick = { showAttachments = false; onGallery() },
                )
                LessonDropdownMenuItem(
                    text = { Text(words.t("Attach a file", "Прикрепить файл", "Atașează un fișier")) },
                    leadingIcon = { Icon(Icons.Outlined.Description, null) },
                    onClick = { showAttachments = false; onFile() },
                )
            }
        }
        BasicTextField(
            value = draft,
            onValueChange = onDraft,
            modifier = Modifier.weight(1f)
                .then(if (focusRequester == null) Modifier else Modifier.focusRequester(focusRequester))
                .testTag("lesson-chat-input").semantics {
                contentDescription = inputLabel
            },
            maxLines = maxLines,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            interactionSource = inputInteraction,
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    if (draft.isEmpty()) Text(inputLabel, color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            },
        )
        if (onTextbook != null) {
            LessonIconButton(onClick = onTextbook, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Outlined.MenuBook, words.t("Textbook", "Учебник", "Manual"),
                    tint = if (textbookSelected) colors.primary else colors.onSurfaceVariant)
            }
        }
        val actionEnabled = canSend || onStop != null
        val actionShape = lessonTabShape(14.dp)
        LessonIconButton(
            onClick = onStop ?: onSend,
            modifier = Modifier.size(48.dp).background(
                when {
                    onStop != null -> colors.errorContainer
                    actionEnabled -> colors.primary
                    else -> colors.surfaceContainerHighest
                }, actionShape,
            ),
            enabled = actionEnabled,
        ) {
            if (onStop != null) Icon(Icons.Outlined.Stop, words.t("Stop", "Стоп", "Oprește"),
                tint = colors.onErrorContainer)
            else Icon(Icons.Outlined.ArrowUpward, words.t("Send", "Отправить", "Trimite"),
                tint = if (actionEnabled) colors.onPrimary else colors.onSurfaceVariant)
        }
    }
}
