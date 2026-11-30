package app.lesson.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.IconButton as MaterialIconButton
import androidx.compose.material3.Button as MaterialButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton as MaterialOutlinedButton
import androidx.compose.material3.TextButton as MaterialTextButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Shape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch

/** Shared tactile icon control: dark charcoal surface, visible rim and a small release spring. */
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
    val framed = modifier
        .lessonElastic(source, reducedMotion = motion, enabled = enabled)
        .lessonReleaseGlow(source, colors.primary, CircleShape, motion, enabled)
        .clip(CircleShape)
        .background(colors.surfaceContainer)
        .lessonControlOutline(colors.outlineVariant.copy(alpha = 0.88f))
    MaterialIconButton(
        onClick = onClick,
        modifier = framed,
        enabled = enabled,
        interactionSource = source,
        content = content,
    )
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
    val shape: Shape = RoundedCornerShape(18.dp)
    MaterialButton(
        onClick = onClick,
        modifier = modifier.lessonElastic(source, LocalLessonReducedMotion.current, enabled)
            .lessonReleaseGlow(source, scheme.primary, shape, LocalLessonReducedMotion.current, enabled),
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.buttonColors(containerColor = scheme.primary, contentColor = scheme.onPrimary),
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.88f)),
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
        interactionSource = source,
        content = content,
    )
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
    val shape: Shape = RoundedCornerShape(18.dp)
    MaterialOutlinedButton(
        onClick = onClick,
        modifier = modifier.lessonElastic(source, LocalLessonReducedMotion.current, enabled)
            .lessonReleaseGlow(source, scheme.primary, shape, LocalLessonReducedMotion.current, enabled),
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.outlinedButtonColors(containerColor = scheme.surfaceContainer),
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.88f)),
        contentPadding = contentPadding,
        interactionSource = source,
        content = content,
    )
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
    MaterialTextButton(
        onClick = onClick,
        modifier = modifier.lessonElastic(source, LocalLessonReducedMotion.current, enabled)
            .lessonReleaseGlow(source, scheme.primary, shape, LocalLessonReducedMotion.current, enabled),
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.textButtonColors(containerColor = scheme.surfaceContainerLow),
        border = BorderStroke(0.75.dp, scheme.outlineVariant.copy(alpha = 0.72f)),
        contentPadding = contentPadding,
        interactionSource = source,
        content = content,
    )
}

/** A restrained accent halo on release; the reduced-motion preference disables it. */
@Composable
private fun Modifier.lessonReleaseGlow(
    source: MutableInteractionSource,
    color: androidx.compose.ui.graphics.Color,
    shape: Shape,
    reducedMotion: Boolean,
    enabled: Boolean,
): Modifier {
    val glow = androidx.compose.runtime.remember(source) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(source, reducedMotion, enabled) {
        if (reducedMotion || !enabled) {
            glow.snapTo(0f)
        } else {
            source.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Release -> scope.launch {
                        glow.snapTo(0.82f)
                        glow.animateTo(0f, animationSpec = tween(durationMillis = 240))
                    }
                    is PressInteraction.Cancel -> scope.launch {
                        glow.animateTo(0f, animationSpec = tween(durationMillis = 100))
                    }
                }
            }
        }
    }
    return graphicsLayer {
        shadowElevation = (glow.value * 10f).dp.toPx()
        this.shape = shape
        clip = false
        ambientShadowColor = color.copy(alpha = glow.value * 0.72f)
        spotShadowColor = color.copy(alpha = glow.value)
    }
}
