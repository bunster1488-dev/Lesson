package app.lesson.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
fun LessonCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val alpha = if (enabled) 1f else .45f
    val touch = if (onCheckedChange == null) Modifier.size(24.dp) else Modifier.size(48.dp)
        .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onCheckedChange)
    Box(modifier.then(touch), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(23.dp).background(
            if (checked) colors.primary.copy(alpha = alpha) else colors.surfaceContainerHighest,
            RoundedCornerShape(8.dp),
        )) {
            val stroke = 2.dp.toPx()
            if (checked) {
                val bend = Offset(size.width * .43f, size.height * .68f)
                val ink = colors.onPrimary.copy(alpha = alpha)
                drawLine(ink, Offset(size.width * .27f, size.height * .51f), bend, stroke, StrokeCap.Round)
                drawLine(ink, bend, Offset(size.width * .74f, size.height * .34f), stroke, StrokeCap.Round)
            } else drawCircle(colors.onSurfaceVariant.copy(alpha = alpha), radius = 2.dp.toPx())
        }
    }
}

@Composable
fun LessonRadioButton(
    selected: Boolean,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val alpha = if (enabled) 1f else .45f
    val touch = if (onClick == null) Modifier.size(24.dp) else Modifier.size(48.dp)
        .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
    Box(modifier.then(touch), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(22.dp).background(
                if (selected) colors.primary.copy(alpha = alpha) else colors.surfaceContainerHighest, CircleShape,
            ),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(if (selected) 8.dp else 4.dp).background(
                (if (selected) colors.onPrimary else colors.onSurfaceVariant).copy(alpha = alpha), CircleShape,
            ))
        }
    }
}

@Composable
fun LessonFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val shape = lessonTabShape(12.dp)
    val ink = when {
        !enabled -> colors.onSurfaceVariant.copy(alpha = .53f)
        selected -> colors.onPrimary
        else -> colors.onSurfaceVariant
    }
    Box(modifier.heightIn(min = 44.dp).clip(shape).selectable(selected, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Row(
            Modifier.heightIn(min = 34.dp).background(if (selected && enabled) colors.primary else colors.surfaceContainer, shape)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            CompositionLocalProvider(LocalContentColor provides ink) {
                leadingIcon?.invoke()
                ProvideTextStyle(MaterialTheme.typography.labelLarge, label)
                trailingIcon?.invoke()
            }
        }
    }
}
