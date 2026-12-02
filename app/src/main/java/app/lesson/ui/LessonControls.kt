package app.lesson.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton as MaterialIconButton
import androidx.compose.material3.Button as MaterialButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton as MaterialOutlinedButton
import androidx.compose.material3.TextButton as MaterialTextButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.RippleConfiguration
import androidx.compose.ui.graphics.Shape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

/** Shared tactile icon control: dark charcoal surface, visible rim and a small release spring. */
@Composable
fun LessonIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    neighborGap: Dp = 0.dp,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val motion = LocalLessonReducedMotion.current
    val colors = MaterialTheme.colorScheme
    val framed = modifier
        .lessonElastic(source, reducedMotion = motion, enabled = enabled, faceShape = CircleShape, neighborGap = neighborGap)
        .clip(CircleShape)
        .background(colors.surfaceContainer)
        .lessonControlOutline(colors.outlineVariant.copy(alpha = 0.88f))
    LessonButtonIndication {
        MaterialIconButton(
            onClick = onClick,
            modifier = framed,
            enabled = enabled,
            interactionSource = source,
            content = content,
        )
    }
}

/** Primary actions use an elevated charcoal surface and an outlined edge across the app. */
@Composable
fun LessonButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    val shape: Shape = RoundedCornerShape(20.dp)
    LessonButtonIndication {
        MaterialButton(
            onClick = onClick,
            modifier = modifier.lessonElastic(source, LocalLessonReducedMotion.current, enabled, faceShape = shape),
            enabled = enabled,
            shape = shape,
            colors = ButtonDefaults.buttonColors(containerColor = scheme.primary, contentColor = scheme.onPrimary),
            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.88f)),
            contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
            interactionSource = source,
            content = content,
        )
    }
}

/** Secondary actions retain their outlined hierarchy, with matching fill and press response. */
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
    val shape: Shape = RoundedCornerShape(20.dp)
    LessonButtonIndication {
        MaterialOutlinedButton(
            onClick = onClick,
            modifier = modifier.lessonElastic(source, LocalLessonReducedMotion.current, enabled, faceShape = shape),
            enabled = enabled,
            shape = shape,
            colors = ButtonDefaults.outlinedButtonColors(containerColor = scheme.surfaceContainerHigh),
            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.88f)),
            contentPadding = contentPadding,
            interactionSource = source,
            content = content,
        )
    }
}

/** Tertiary actions stay compact but still get a small rim and tactile spring. */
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
    val shape: Shape = RoundedCornerShape(14.dp)
    LessonButtonIndication {
        MaterialTextButton(
            onClick = onClick,
            modifier = modifier.lessonElastic(source, LocalLessonReducedMotion.current, enabled, faceShape = shape),
            enabled = enabled,
            shape = shape,
            colors = ButtonDefaults.textButtonColors(containerColor = scheme.surfaceContainerLow),
            border = BorderStroke(0.75.dp, scheme.outlineVariant.copy(alpha = 0.72f)),
            contentPadding = contentPadding,
            interactionSource = source,
            content = content,
        )
    }
}

/** The jelly layers handle press feedback while Material retains focus, hover and reduced-motion cues. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LessonButtonIndication(content: @Composable () -> Unit) {
    val defaultRipple = LocalRippleConfiguration.current
    val jellyRipple = remember(defaultRipple) {
        defaultRipple?.let {
            val alpha = it.rippleAlpha
            RippleConfiguration(
                color = it.color,
                rippleAlpha = RippleAlpha(
                    draggedAlpha = 0f,
                    focusedAlpha = alpha?.focusedAlpha ?: .12f,
                    hoveredAlpha = alpha?.hoveredAlpha ?: .08f,
                    pressedAlpha = 0f,
                ),
            )
        }
    }
    CompositionLocalProvider(
        LocalRippleConfiguration provides if (LocalLessonReducedMotion.current) defaultRipple else jellyRipple,
        content = content,
    )
}
