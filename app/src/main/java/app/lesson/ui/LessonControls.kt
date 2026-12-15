package app.lesson.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.IconButton as MaterialIconButton
import androidx.compose.material3.Button as MaterialButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.OutlinedButton as MaterialOutlinedButton
import androidx.compose.material3.TextButton as MaterialTextButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

/** Compact toolbar action with the standard Material touch target. */
@Composable
fun LessonIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val motion = LocalLessonReducedMotion.current
    val corner = lessonPressedCornerRadius(source, 24.dp, motion)
    val shape = RoundedCornerShape(corner)
    val framed = modifier
        .lessonPressFeedback(source, reducedMotion = motion, enabled = enabled)
        .clip(shape)
    MaterialIconButton(
        onClick = onClick,
        modifier = framed,
        enabled = enabled,
        interactionSource = source,
        content = content,
    )
}

/** Filled primary action. */
@Composable
fun LessonButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors? = null,
    hapticOnPress: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    val motion = LocalLessonReducedMotion.current
    val corner = lessonPressedCornerRadius(source, 20.dp, motion)
    val shape = lessonTabShape(corner)
    MaterialButton(
        onClick = onClick,
        modifier = modifier.lessonPressFeedback(source, motion, enabled, hapticOnPress),
        enabled = enabled,
        shape = shape,
        colors = colors ?: ButtonDefaults.buttonColors(containerColor = scheme.primary, contentColor = scheme.onPrimary),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
        interactionSource = source,
        content = content,
    )
}

/** Tonal secondary action. */
@Composable
fun LessonOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    val motion = LocalLessonReducedMotion.current
    val corner = lessonPressedCornerRadius(source, 20.dp, motion)
    val shape = lessonTabShape(corner)
    MaterialOutlinedButton(
        onClick = onClick,
        modifier = modifier.lessonPressFeedback(source, motion, enabled),
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = scheme.surfaceContainerHigh,
            contentColor = scheme.onSurface,
        ),
        border = null,
        contentPadding = contentPadding,
        interactionSource = source,
        content = content,
    )
}

/** Tertiary actions stay compact, with a short press and subtle corner change. */
@Composable
fun LessonTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val motion = LocalLessonReducedMotion.current
    val corner = lessonPressedCornerRadius(source, 14.dp, motion)
    val shape = RoundedCornerShape(corner)
    MaterialTextButton(
        onClick = onClick,
        modifier = modifier.lessonPressFeedback(source, motion, enabled),
        enabled = enabled,
        shape = shape,
        contentPadding = contentPadding,
        interactionSource = source,
        content = content,
    )
}
