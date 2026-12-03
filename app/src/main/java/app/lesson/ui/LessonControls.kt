package app.lesson.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.IconButton as MaterialIconButton
import androidx.compose.material3.Button as MaterialButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.OutlinedButton as MaterialOutlinedButton
import androidx.compose.material3.TextButton as MaterialTextButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

/** Shared Material icon control with a subtle press shape change and rim highlight. */
@Composable
fun LessonIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val motion = LocalLessonReducedMotion.current
    val colors = MaterialTheme.colorScheme
    val corner = lessonPressedCornerRadius(source, 24.dp, motion)
    val shape = RoundedCornerShape(corner)
    val framed = modifier
        .lessonPressFeedback(source, reducedMotion = motion, enabled = enabled)
        .clip(shape)
        .background(colors.surfaceContainer)
        .lessonControlOutline(colors.outlineVariant.copy(alpha = 0.88f), cornerRadiusDp = corner.value)
        .lessonReflectiveEdge(source, reducedMotion = motion, cornerRadiusDp = corner.value, enabled = enabled)
    MaterialIconButton(
        onClick = onClick,
        modifier = framed,
        enabled = enabled,
        interactionSource = source,
        content = content,
    )
}

/** Primary actions use an elevated charcoal surface and a compact pressed shape. */
@Composable
fun LessonButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors? = null,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    val motion = LocalLessonReducedMotion.current
    val corner = lessonPressedCornerRadius(source, 20.dp, motion)
    val shape = RoundedCornerShape(corner)
    MaterialButton(
        onClick = onClick,
        modifier = modifier.padding(3.dp)
            .lessonPressFeedback(source, motion, enabled)
            .lessonReflectiveEdge(source, motion, cornerRadiusDp = corner.value, enabled = enabled, edgeInsetDp = 3.5f),
        enabled = enabled,
        shape = shape,
        colors = colors ?: ButtonDefaults.buttonColors(containerColor = scheme.primary, contentColor = scheme.onPrimary),
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.88f)),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
        interactionSource = source,
        content = content,
    )
}

/** Secondary actions keep the outlined hierarchy and the same press response. */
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
    val shape = RoundedCornerShape(corner)
    MaterialOutlinedButton(
        onClick = onClick,
        modifier = modifier.padding(3.dp)
            .lessonPressFeedback(source, motion, enabled)
            .lessonReflectiveEdge(source, motion, cornerRadiusDp = corner.value, enabled = enabled, edgeInsetDp = 3.5f),
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.outlinedButtonColors(containerColor = scheme.surfaceContainerHigh),
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.88f)),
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
    val scheme = MaterialTheme.colorScheme
    val motion = LocalLessonReducedMotion.current
    val corner = lessonPressedCornerRadius(source, 14.dp, motion)
    val shape = RoundedCornerShape(corner)
    MaterialTextButton(
        onClick = onClick,
        modifier = modifier.padding(3.dp)
            .lessonPressFeedback(source, motion, enabled)
            .lessonReflectiveEdge(source, motion, cornerRadiusDp = corner.value, enabled = enabled, edgeInsetDp = 3.5f),
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.textButtonColors(containerColor = scheme.surfaceContainerLow),
        border = BorderStroke(0.75.dp, scheme.outlineVariant.copy(alpha = 0.72f)),
        contentPadding = contentPadding,
        interactionSource = source,
        content = content,
    )
}
