package app.lesson.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

internal data class LessonMenuOption(
    val label: String,
    val icon: ImageVector,
    val selected: Boolean = false,
    val open: () -> Unit,
)

internal fun drawerPageShift(width: Float, progress: Float, rtl: Boolean): Float =
    width * .065f * progress * if (rtl) -1f else 1f

internal class DrawerBackdrop(val page: GraphicsLayer, val blurred: GraphicsLayer)

@Composable
internal fun rememberDrawerBackdrop(enabled: Boolean): DrawerBackdrop? {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val page = rememberGraphicsLayer()
    val blurred = rememberGraphicsLayer()
    return remember(page, blurred) { DrawerBackdrop(page, blurred) }
}

/** Capture the whole screen in its own coordinates, before the page translation. */
internal fun Modifier.lessonDrawerBackdrop(backdrop: DrawerBackdrop?): Modifier {
    if (backdrop == null) return this
    return drawWithCache {
        val sampleSize = IntSize(
            ceil(size.width / 4f).toInt().coerceAtLeast(1),
            ceil(size.height / 4f).toInt().coerceAtLeast(1),
        )
        val radius = 14.dp.toPx() / 4f
        backdrop.blurred.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
        onDrawWithContent {
            backdrop.page.record { this@onDrawWithContent.drawContent() }
            drawLayer(backdrop.page)
            backdrop.blurred.record(size = sampleSize) {
                scale(.25f, .25f, pivot = Offset.Zero) { drawLayer(backdrop.page) }
            }
        }
    }
}

@Composable
internal fun LessonMenu(
    options: List<LessonMenuOption>,
    progress: () -> Float,
    backdrop: DrawerBackdrop?,
    isOpen: Boolean,
    isDragging: Boolean,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: (Float) -> Unit,
    onDismiss: () -> Unit,
    onSelect: (LessonMenuOption) -> Unit,
) {
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val w = LocalWords.current
    val contentColor = Color(0xFFF4F3F6)
    val scheme = MaterialTheme.colorScheme
    val accent = scheme.primary
    val lightTheme = scheme.surface.luminance() > .5f
    val hasBlur = backdrop != null
    val graphite = Color(0xFF202125)
    val panelBrush = remember(hasBlur, lightTheme, rtl) {
        val dense = graphite.copy(alpha = if (!hasBlur) .98f else if (lightTheme) .88f else .73f)
        val clear = graphite.copy(alpha = if (!hasBlur) .94f else if (lightTheme) .81f else .58f)
        Brush.horizontalGradient(if (rtl) listOf(clear, dense) else listOf(dense, clear))
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenWidth = with(density) { maxWidth.toPx() }
        val width = minOf(maxWidth * .80f, 390.dp)
        val widthPx = with(density) { width.toPx() }.coerceAtLeast(1f)
        val direction = if (rtl) -1f else 1f
        val shape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
        fun drawerTranslation(value: Float) = -direction * (1f - value) * widthPx
        val dragState = rememberDraggableState { delta -> onDrag(delta * direction / widthPx) }

        Box(
            Modifier.fillMaxSize()
                .drawBehind {
                    val value = progress()
                    val covered = widthPx * value
                    val exposed = (size.width - covered).coerceAtLeast(0f)
                    drawRect(
                        Color.Black.copy(alpha = .23f * value),
                        topLeft = Offset(if (rtl) 0f else covered, 0f),
                        size = androidx.compose.ui.geometry.Size(exposed, size.height),
                    )
                }
                .clickable(
                    role = Role.Button,
                    onClickLabel = w.t("Close menu", "Закрыть меню", "Închide meniul"),
                    onClick = onDismiss,
                )
        )

        Column(
            Modifier.width(width).fillMaxHeight()
                .align(Alignment.CenterStart)
                .graphicsLayer { translationX = drawerTranslation(progress()) }
                .clip(shape)
                .drawBehind {
                    val value = progress()
                    if (backdrop != null) {
                        val drawerLeft = (if (rtl) screenWidth - widthPx else 0f) + drawerTranslation(value)
                        val shift = drawerPageShift(screenWidth, value, rtl)
                        translate(left = shift - drawerLeft) {
                            scale(4f, 4f, pivot = Offset.Zero) { drawLayer(backdrop.blurred) }
                        }
                    }
                    drawRect(panelBrush)
                }
                .draggable(
                    state = dragState,
                    orientation = Orientation.Horizontal,
                    enabled = isOpen,
                    onDragStarted = { onDragStart() },
                    onDragStopped = { velocity -> onDragEnd(velocity * direction / widthPx) },
                )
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
                            .clickable(enabled = isOpen && !isDragging, role = Role.Button) { onSelect(entry) }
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
