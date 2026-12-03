package app.lesson.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.lesson.data.HomeworkEntity
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal fun allHomeworkDoneToday(homework: List<HomeworkEntity>, today: Long): Boolean {
    val due = homework.filter { it.dueEpochDay == today && it.kind != "EXAM" }
    return due.isNotEmpty() && due.all { it.completed }
}

@Composable
internal fun HomeworkCompletionFeedback(allDone: Boolean, completedEvent: Int, celebrationEvent: Int) {
    val words = LocalWords.current
    val reduced = LocalLessonReducedMotion.current
    val colors = MaterialTheme.colorScheme
    val motion = remember { Animatable(1f) }
    var showSingle by remember { mutableStateOf(false) }
    var playedCelebration by remember { mutableIntStateOf(celebrationEvent) }
    var playedCompletion by remember { mutableIntStateOf(completedEvent) }
    LaunchedEffect(celebrationEvent, completedEvent, reduced) {
        val celebrate = celebrationEvent != playedCelebration
        val completed = completedEvent != playedCompletion
        playedCelebration = celebrationEvent
        playedCompletion = completedEvent
        if (!celebrate && !completed) return@LaunchedEffect
        showSingle = !allDone
        motion.snapTo(if (reduced) 1f else 0f)
        if (!reduced) motion.animateTo(1f, tween(if (celebrate) 500 else 220, easing = LinearOutSlowInEasing))
        if (!allDone) {
            kotlinx.coroutines.delay(950)
            showSingle = false
        }
    }
    if (!allDone && !showSingle) return
    val palette = listOf(colors.primary, colors.onSurface, colors.tertiary, colors.secondary)
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
        shape = RoundedCornerShape(16.dp),
        color = if (allDone) colors.surfaceContainerHigh else colors.surfaceContainer,
    ) {
        Box {
            if (allDone && motion.value < 1f && !reduced) {
                Canvas(Modifier.matchParentSize()) {
                    val progress = motion.value
                    drawRect(colors.primary, alpha = (1f - progress) * .12f)
                    val spread = size.minDimension * (0.12f + progress * 0.9f)
                    repeat(18) { i ->
                        val angle = i * 2.399963 * PI / 2.0
                        val distance = spread * (.58f + (i % 5) * .11f)
                        val center = Offset(size.width * .68f + cos(angle).toFloat() * distance,
                            size.height * .48f + sin(angle).toFloat() * distance)
                        rotate(i * 29f + 65f * progress, center) {
                            drawRoundRect(
                                palette[i % palette.size], topLeft = center,
                                size = androidx.compose.ui.geometry.Size(5.dp.toPx(), 2.5.dp.toPx()),
                                alpha = (1f - progress) * .85f,
                            )
                        }
                    }
                }
            }
            val settle = if (reduced) 1f else motion.value
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .blur(if (allDone) (2.5f * (1f - settle)).dp else 0.dp)
                    .graphicsLayer {
                        alpha = .65f + settle * .35f
                        if (!allDone) translationY = 4.dp.toPx() * (1f - settle)
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Icon(Icons.Outlined.Check, null, tint = colors.primary, modifier = Modifier.size(19.dp))
                Text(
                    if (allDone) words.t("All done for today!", "Ура, все задания на сегодня сделаны!", "Gata, ai terminat temele de azi!")
                    else words.t("Assignment done", "Задание выполнено", "Temă finalizată"),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface,
                )
            }
        }
    }
}
