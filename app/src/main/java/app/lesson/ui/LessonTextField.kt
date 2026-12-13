package app.lesson.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun LessonTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    label: (@Composable () -> Unit)? = null,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    prefix: (@Composable () -> Unit)? = null,
    suffix: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    shape: Shape = RoundedCornerShape(16.dp),
) {
    val source = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val semantics = lessonFieldSemantics(isError, label != null)
    BasicTextField(
        value, onValueChange, modifier.then(semantics), enabled = enabled, readOnly = readOnly,
        textStyle = textStyle.copy(color = if (enabled) colors.onSurface else colors.onSurfaceVariant),
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, singleLine = singleLine,
        maxLines = maxLines, minLines = minLines, visualTransformation = visualTransformation,
        interactionSource = source, cursorBrush = SolidColor(colors.primary),
        decorationBox = { editor ->
            LessonFieldDecoration(source, value.isEmpty(), enabled, isError, shape, textStyle, label,
                placeholder, leadingIcon, trailingIcon, prefix, suffix, supportingText, editor)
        },
    )
}

@Composable
fun LessonTextField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    isError: Boolean = false,
    supportingText: (@Composable () -> Unit)? = null,
) {
    val source = remember { MutableInteractionSource() }
    val colors = MaterialTheme.colorScheme
    val semantics = lessonFieldSemantics(isError, label != null)
    BasicTextField(
        value, onValueChange, modifier.then(semantics), textStyle = textStyle.copy(color = colors.onSurface),
        keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, singleLine = singleLine,
        interactionSource = source, cursorBrush = SolidColor(colors.primary),
        decorationBox = { editor ->
            LessonFieldDecoration(source, value.text.isEmpty(), true, isError, RoundedCornerShape(16.dp), textStyle,
                label, supportingText = supportingText, editor = editor)
        },
    )
}

@Composable
private fun lessonFieldSemantics(isError: Boolean, hasLabel: Boolean): Modifier {
    val w = LocalWords.current
    val errorMessage = w.t("Check the entered value", "Проверьте введённое значение", "Verifică valoarea introdusă")
    return Modifier.semantics(mergeDescendants = hasLabel) { if (isError) error(errorMessage) }
}

@Composable
private fun LessonFieldDecoration(
    source: MutableInteractionSource,
    empty: Boolean,
    enabled: Boolean,
    error: Boolean,
    shape: Shape,
    textStyle: TextStyle,
    label: (@Composable () -> Unit)?,
    placeholder: (@Composable () -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    prefix: (@Composable () -> Unit)? = null,
    suffix: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null,
    editor: @Composable () -> Unit,
) {
    val focused by source.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    val stateInk = when {
        error -> colors.error
        focused -> colors.primary
        else -> colors.onSurfaceVariant
    }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (label != null) Row(Modifier.padding(horizontal = 12.dp)) {
            CompositionLocalProvider(LocalContentColor provides stateInk) {
                ProvideTextStyle(MaterialTheme.typography.labelMedium, label)
            }
        }
        Row(
            Modifier.heightIn(min = 50.dp).clip(shape).background(
                when {
                    !enabled -> colors.surfaceContainerLow
                    focused -> colors.surfaceContainerHigh
                    else -> colors.surfaceContainer
                },
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (focused || error) {
                val markerInk = if (error) stateInk else lerp(colors.primary, colors.onSurface, .25f)
                Spacer(Modifier.width(2.dp).height(26.dp).background(markerInk, RoundedCornerShape(2.dp)))
            }
            Spacer(Modifier.width(if (focused || error) 10.dp else 12.dp))
            CompositionLocalProvider(LocalContentColor provides colors.onSurfaceVariant) {
                if (leadingIcon != null) {
                    leadingIcon()
                    Spacer(Modifier.width(8.dp))
                }
                prefix?.invoke()
                Box(Modifier.weight(1f).padding(vertical = 11.dp), contentAlignment = Alignment.CenterStart) {
                    if (empty && placeholder != null) ProvideTextStyle(textStyle, placeholder)
                    editor()
                }
                suffix?.invoke()
                if (trailingIcon != null) trailingIcon() else Spacer(Modifier.width(12.dp))
            }
        }
        if (supportingText != null) Row(Modifier.padding(horizontal = 12.dp)) {
            CompositionLocalProvider(LocalContentColor provides if (error) colors.error else colors.onSurfaceVariant) {
                ProvideTextStyle(MaterialTheme.typography.bodySmall, supportingText)
            }
        }
    }
}
