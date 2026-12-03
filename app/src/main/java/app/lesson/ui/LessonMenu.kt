package app.lesson.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

internal data class LessonMenuOption(
    val label: String,
    val icon: ImageVector,
    val selected: Boolean = false,
    val open: () -> Unit,
)

internal class DrawerBackdrop(val page: GraphicsLayer) {
    var pageOrigin by mutableStateOf(Offset.Zero)
}

@Composable
internal fun rememberDrawerBackdrop(enabled: Boolean): DrawerBackdrop? {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val page = rememberGraphicsLayer()
    return remember(page) { DrawerBackdrop(page) }
}

/** Records the underlying page while the drawer is open, so blur work is not done during normal scrolling. */
internal fun Modifier.lessonDrawerBackdrop(backdrop: DrawerBackdrop?): Modifier {
    if (backdrop == null) return this
    return onGloballyPositioned { backdrop.pageOrigin = it.positionInRoot() }.drawWithContent {
        backdrop.page.record { this@drawWithContent.drawContent() }
        drawLayer(backdrop.page)
    }
}

@Composable
internal fun LessonMenu(
    options: List<LessonMenuOption>,
    progress: Animatable<Float, AnimationVector1D>,
    backdrop: DrawerBackdrop?,
    reducedMotion: Boolean,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val dragUpdates = remember(progress) { Channel<Float>(Channel.CONFLATED) }
    LaunchedEffect(dragUpdates, progress) {
        for (value in dragUpdates) progress.snapTo(value)
    }
    DisposableEffect(dragUpdates) { onDispose { dragUpdates.close() } }
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val darkGraphite = Color(0xFF202125)
    val darkGraphiteEdge = Color(0xFF292A2F)
    val contentColor = Color(0xFFF4F3F6)
    val accent = MaterialTheme.colorScheme.primary
    val panelBrush = remember(darkGraphite, darkGraphiteEdge, backdrop) {
        Brush.horizontalGradient(listOf(darkGraphite.copy(alpha = if (backdrop == null) .98f else .91f), darkGraphiteEdge.copy(alpha = if (backdrop == null) .93f else .82f)))
    }
    val blurRadius = with(density) { 18.dp.toPx() }
    val backdropBlur = remember(backdrop, blurRadius) { BlurEffect(blurRadius, blurRadius) }
    val easingSpring = spring<Float>(dampingRatio = 0.84f, stiffness = 360f)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = minOf(maxWidth * .80f, 390.dp)
        val widthPx = with(density) { width.toPx() }
        val rtl = layoutDirection == LayoutDirection.Rtl

        // This scrim is intentionally above the translated page and below the drawer.
        // Its click consumes the gesture so controls behind it can never be activated.
        Box(
            Modifier.fillMaxSize()
                .background(Color.Black.copy(alpha = .34f * progress.value))
                .clickable(role = Role.Button, onClickLabel = "Close navigation") { onDismiss() }
        )

        Column(
            Modifier
                .width(width)
                .fillMaxHeight()
                .align(if (rtl) Alignment.CenterEnd else Alignment.CenterStart)
                .graphicsLayer {
                    translationX = (if (rtl) 1f else -1f) * (1f - progress.value) * widthPx
                    alpha = (.82f + .18f * progress.value).coerceIn(0f, 1f)
                }
                .lessonDrawerGlass(backdrop, panelBrush, backdropBlur)
                .pointerInput(progress, rtl) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val slopChange = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                            change.consume()
                        } ?: return@awaitEachGesture
                        scope.launch { progress.stop() }
                        var lastX = slopChange.position.x
                        var change = slopChange
                        while (change.pressed) {
                            val event = awaitPointerEvent()
                            val next = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (next.pressed) {
                                val delta = next.position.x - lastX
                                lastX = next.position.x
                                val logicalDelta = if (rtl) -delta else delta
                                dragUpdates.trySend((progress.value + logicalDelta / widthPx.coerceAtLeast(1f)).coerceIn(0f, 1f))
                                next.consume()
                            }
                            change = next
                        }
                        if (progress.value < .52f) onDismiss()
                        else if (!reducedMotion) scope.launch { progress.animateTo(1f, easingSpring) }
                    }
                }
        ) {
            Row(
                Modifier.fillMaxWidth().statusBarsPadding().padding(start = 22.dp, end = 18.dp, top = 14.dp, bottom = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Icon(
                    painter = painterResource(app.lesson.R.drawable.ic_lesson_foreground),
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(38.dp)
                )
                Column {
                    Text("Lesson", style = MaterialTheme.typography.headlineSmall, color = contentColor)
                }
            }

            HorizontalDivider(color = contentColor.copy(alpha = .10f), thickness = 1.dp)

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().navigationBarsPadding(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(options, key = { index, entry -> "${entry.label}-$index" }) { _, entry ->
                    val shape = RoundedCornerShape(18.dp)
                    val rowColor = if (entry.selected) accent.copy(alpha = .24f) else Color.Transparent
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(shape)
                            .background(rowColor)
                            .clickable(role = Role.Button) {
                                scope.launch {
                                    if (!reducedMotion) progress.animateTo(0f, easingSpring)
                                    onDismiss()
                                    entry.open()
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(13.dp),
                    ) {
                        Box(
                            Modifier.size(38.dp).clip(RoundedCornerShape(13.dp))
                                .background(if (entry.selected) accent.copy(alpha = .26f) else Color.White.copy(alpha = .075f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(entry.icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(21.dp))
                        }
                        Text(
                            entry.label,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                            color = contentColor,
                        )
                        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = contentColor.copy(alpha = .56f))
                    }
                }
            }
        }
    }
}

@Composable
private fun Modifier.lessonDrawerGlass(
    backdrop: DrawerBackdrop?,
    panelBrush: Brush,
    backdropBlur: BlurEffect,
): Modifier {
    if (backdrop == null) return drawWithContent {
        drawRect(panelBrush)
        drawContent()
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val blurred = rememberGraphicsLayer()
    return onGloballyPositioned { origin = it.positionInRoot() }.drawWithContent {
        blurred.renderEffect = backdropBlur
        val offset = backdrop.pageOrigin - origin
        blurred.record {
            translate(offset.x, offset.y) { drawLayer(backdrop.page) }
        }
        drawLayer(blurred)
        drawRect(panelBrush)
        drawContent()
    }
}
