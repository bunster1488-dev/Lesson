@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.lesson.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

internal data class LessonMenuOption(val label: String, val icon: ImageVector, val open: () -> Unit)

private val menuEntrance = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

@Composable
internal fun LessonMenu(
    options: List<LessonMenuOption>,
    reducedMotion: Boolean,
    onDismiss: () -> Unit
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val entrance = remember { Animatable(if (reducedMotion) 1f else 0f) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(reducedMotion) {
        if (reducedMotion) entrance.snapTo(1f)
        else entrance.animateTo(1f, tween(durationMillis = 360, easing = LinearEasing))
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 18.dp, end = 18.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                "Lesson", style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(start = 12.dp, bottom = 10.dp)
            )
            options.forEachIndexed { index, entry ->
                fun fraction(): Float {
                    if (reducedMotion) return 1f
                    val delay = (index * 0.095f).coerceAtMost(0.44f)
                    return ((entrance.value - delay) / 0.56f).coerceIn(0f, 1f)
                }
                ListItem(
                    headlineContent = { Text(entry.label, style = MaterialTheme.typography.titleMedium) },
                    leadingContent = {
                        Box(
                            Modifier.size(40.dp).graphicsLayer {
                                val pop = sin(fraction() * PI).toFloat()
                                scaleX = 1f + 0.12f * pop
                                scaleY = scaleX
                                rotationZ = pop * (if (index % 2 == 0) -9f else 9f)
                            }.background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(14.dp)),
                            contentAlignment = Alignment.Center
                        ) { Icon(entry.icon, null, Modifier.size(22.dp)) }
                    },
                    trailingContent = {
                        Icon(
                            Icons.AutoMirrored.Outlined.KeyboardArrowRight, null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    modifier = Modifier.fillMaxWidth().graphicsLayer {
                        val step = fraction()
                        alpha = step
                        translationY = (1f - menuEntrance.transform(step)) * 26.dp.toPx()
                    }.clip(RoundedCornerShape(18.dp)).clickable(enabled = !closing, role = Role.Button) {
                        closing = true
                        scope.launch {
                            if (!reducedMotion) sheet.hide()
                            onDismiss()
                            entry.open()
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )
            }
        }
    }
}
