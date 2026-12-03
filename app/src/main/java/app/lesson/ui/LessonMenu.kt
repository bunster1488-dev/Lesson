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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.IntSize
import kotlin.math.ceil
import kotlin.math.roundToInt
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

private const val DrawerSampleFactor = 4f
private fun drawerFeatherWidth(screenWidth: Float, drawerWidth: Float, progress: Float): Float =
    // On full opening the feather finishes beyond the viewport, so the sharp page stays hidden.
    (screenWidth - drawerWidth).coerceAtLeast(0f) * 1.55f * progress

internal class DrawerBackdrop(
    val page: GraphicsLayer,
    val sample: GraphicsLayer,
    val strong: GraphicsLayer,
    val soft: GraphicsLayer,
    val composite: GraphicsLayer,
)

@Composable
internal fun rememberDrawerBackdrop(enabled: Boolean): DrawerBackdrop? {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val page = rememberGraphicsLayer()
    val sample = rememberGraphicsLayer()
    val strong = rememberGraphicsLayer()
    val soft = rememberGraphicsLayer()
    val composite = rememberGraphicsLayer()
    return remember(page, sample, strong, soft, composite) { DrawerBackdrop(page, sample, strong, soft, composite) }
}

/** Capture the whole screen in its own coordinates, before the page translation. */
internal fun Modifier.lessonDrawerBackdrop(backdrop: DrawerBackdrop?): Modifier {
    if (backdrop == null) return this
    return drawWithCache {
        val sampleSize = drawerSampleSize(size)
        onDrawWithContent {
            backdrop.page.record { this@onDrawWithContent.drawContent() }
            drawLayer(backdrop.page)
            backdrop.sample.record(size = sampleSize) {
                val scale = 1f / DrawerSampleFactor
                scale(scale, scale, pivot = Offset.Zero) { drawLayer(backdrop.page) }
            }
            backdrop.strong.record(size = sampleSize) { drawLayer(backdrop.sample) }
            if (Build.VERSION.SDK_INT < 33) {
                backdrop.soft.record(size = sampleSize) { drawLayer(backdrop.sample) }
            }
        }
    }
}

private fun drawerSampleSize(size: Size) = IntSize(
    ceil(size.width / DrawerSampleFactor).toInt().coerceAtLeast(1),
    ceil(size.height / DrawerSampleFactor).toInt().coerceAtLeast(1),
)

/** Blend two blur radii at quarter resolution. The masks meet at the moving drawer edge. */
private fun Modifier.drawerBlurGradient(
    backdrop: DrawerBackdrop?,
    drawerWidth: Float,
    rtl: Boolean,
    progress: () -> Float,
): Modifier {
    if (backdrop == null) return this
    if (Build.VERSION.SDK_INT >= 33) {
        return progressiveDrawerBlur(backdrop.strong, drawerWidth, rtl, progress)
    }
    return drawWithCache {
        val sampleSize = drawerSampleSize(size)
        val width = size.width / DrawerSampleFactor
        val height = size.height / DrawerSampleFactor
        val paint = Paint()
        fun gradient(start: Float, end: Float) = Brush.horizontalGradient(
            0f to Color.White.copy(alpha = start),
            1f to Color.White.copy(alpha = end),
            startX = 0f,
            endX = 1f,
        )
        fun exteriorMask(opacity: Float) = Brush.horizontalGradient(
            0f to Color.White.copy(alpha = opacity),
            .18f to Color.White,
            .65f to Color.White,
            .78f to Color.White.copy(alpha = .69f),
            .90f to Color.White.copy(alpha = .20f),
            1f to Color.Transparent,
            startX = 0f,
            endX = 1f,
        )
        val softInside = gradient(1f, .86f)
        val softOutside = exteriorMask(.86f)
        val strongInside = gradient(1f, .68f)
        val strongOutside = exteriorMask(.68f)
        val strong = 44.dp.toPx() / DrawerSampleFactor
        val soft = 25.dp.toPx() / DrawerSampleFactor
        backdrop.strong.renderEffect = BlurEffect(strong, strong, TileMode.Clamp)
        backdrop.soft.renderEffect = BlurEffect(soft, soft, TileMode.Clamp)

        onDrawBehind {
            val value = progress()
            if (value <= 0f) return@onDrawBehind
            val drawer = drawerWidth / DrawerSampleFactor
            val covered = (drawer * value).coerceIn(0f, width)
            val feather = drawerFeatherWidth(width, drawer, value)
            val shift = drawerPageShift(size.width, value, rtl) / DrawerSampleFactor
            val painted = (covered + feather).coerceAtMost(width)
            val left = if (rtl) width - painted else 0f
            val right = if (rtl) width else painted
            val bounds = Rect(left, 0f, right, height)
            backdrop.composite.record(size = sampleSize) {
                fun mask(brush: Brush, start: Float, span: Float) {
                    if (span <= 0f) return
                    val origin = if (rtl) width - start else start
                    translate(left = origin) {
                        scale(if (rtl) -span else span, 1f, pivot = Offset.Zero) {
                            drawRect(brush, size = Size(1f, height), blendMode = BlendMode.DstIn)
                        }
                    }
                }

                fun pass(layer: GraphicsLayer, inside: Brush, outside: Brush) {
                    clipRect(left = left, right = right) {
                        drawIntoCanvas { canvas ->
                            canvas.saveLayer(bounds, paint)
                            translate(left = shift) { drawLayer(layer) }
                            mask(inside, 0f, covered)
                            mask(outside, covered, feather)
                            canvas.restore()
                        }
                    }
                }

                pass(backdrop.soft, softInside, softOutside)
                pass(backdrop.strong, strongInside, strongOutside)
            }
            scale(DrawerSampleFactor, DrawerSampleFactor, pivot = Offset.Zero) {
                drawLayer(backdrop.composite)
            }
        }
    }
}

@androidx.annotation.RequiresApi(33)
private fun Modifier.progressiveDrawerBlur(
    layer: GraphicsLayer,
    drawerWidth: Float,
    rtl: Boolean,
    progress: () -> Float,
): Modifier = drawWithCache {
    val dimensions = drawerSampleSize(size)
    val blur = ProgressiveDrawerBlur(
        width = dimensions.width.toFloat(),
        height = dimensions.height.toFloat(),
        rtl = rtl,
        strongRadius = 54.dp.toPx() / DrawerSampleFactor,
        edgeRadius = 23.dp.toPx() / DrawerSampleFactor,
        exposedRadius = 52.dp.toPx() / DrawerSampleFactor,
        transitionWidth = 96.dp.toPx() / DrawerSampleFactor,
        prefilterRadius = 8.dp.toPx() / DrawerSampleFactor,
    )
    var previousStep = -1
    onDrawBehind {
        val value = progress()
        val step = (value * 192).roundToInt()
        if (step == 0) return@onDrawBehind
        val shift = drawerPageShift(size.width, value, rtl)
        if (step != previousStep) {
            previousStep = step
            layer.renderEffect = blur.effect(
                covered = drawerWidth * value / DrawerSampleFactor,
                shift = shift / DrawerSampleFactor,
                featherWidth = drawerFeatherWidth(size.width, drawerWidth, value) / DrawerSampleFactor,
            )
        }
        translate(left = shift) {
            scale(DrawerSampleFactor, DrawerSampleFactor, pivot = Offset.Zero) { drawLayer(layer) }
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
        val dense = if (!hasBlur) .98f else if (lightTheme) .945f else .89f
        val edge = if (!hasBlur) .94f else if (lightTheme) .90f else .79f
        val stops = listOf(0f to 0f, .25f to .16f, .55f to .52f, .8f to .84f, 1f to 1f)
            .map { (position, blend) ->
                (if (rtl) 1f - position else position) to graphite.copy(alpha = dense + (edge - dense) * blend)
            }
            .sortedBy { it.first }
        Brush.horizontalGradient(*stops.toTypedArray())
    }
    val scrimBrush = remember(graphite) {
        Brush.horizontalGradient(
            0f to graphite.copy(alpha = .12f),
            .18f to graphite.copy(alpha = .11f),
            .48f to graphite.copy(alpha = .10f),
            .70f to graphite.copy(alpha = .06f),
            .85f to graphite.copy(alpha = .02f),
            1f to Color.Transparent,
            startX = 0f,
            endX = 1f,
        )
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = minOf(maxWidth * .80f, 390.dp)
        val widthPx = with(density) { width.toPx() }.coerceAtLeast(1f)
        val direction = if (rtl) -1f else 1f
        val shape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
        fun drawerTranslation(value: Float) = -direction * (1f - value) * widthPx
        val dragState = rememberDraggableState { delta -> onDrag(delta * direction / widthPx) }

        Box(
            Modifier.fillMaxSize()
                .drawerBlurGradient(backdrop, widthPx, rtl, progress)
                .drawBehind {
                    val value = progress()
                    val covered = widthPx * value
                    val feather = drawerFeatherWidth(size.width, widthPx, value)
                    if (feather > 0f) {
                        translate(left = if (rtl) size.width - covered else covered) {
                            scale(if (rtl) -feather else feather, 1f, pivot = Offset.Zero) {
                                drawRect(scrimBrush, size = Size(1f, size.height))
                            }
                        }
                    }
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
                .background(panelBrush)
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
