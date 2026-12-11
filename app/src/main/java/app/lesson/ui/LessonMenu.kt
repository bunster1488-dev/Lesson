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
import androidx.compose.ui.platform.testTag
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
private fun drawerGlassProgress(progress: Float): Float {
    val value = progress.coerceIn(0f, 1f)
    return value * value * (3f - 2f * value)
}

private fun drawerBlurFeatherWidth(screenWidth: Float, drawerWidth: Float, progress: Float): Float {
    // Cover the exposed page from the start; the shared gesture controls the blur radius.
    val exposed = (screenWidth - drawerWidth * progress).coerceAtLeast(0f)
    return exposed * 3.4f
}

internal class DrawerBackdrop(
    val page: GraphicsLayer,
    val sample: GraphicsLayer,
    val panelMatte: GraphicsLayer,
    val strong: GraphicsLayer,
    val soft: GraphicsLayer,
    val composite: GraphicsLayer,
)

@Composable
internal fun rememberDrawerBackdrop(enabled: Boolean): DrawerBackdrop? {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val page = rememberGraphicsLayer()
    val sample = rememberGraphicsLayer()
    val panelMatte = rememberGraphicsLayer()
    val strong = rememberGraphicsLayer()
    val soft = rememberGraphicsLayer()
    val composite = rememberGraphicsLayer()
    return remember(page, sample, panelMatte, strong, soft, composite) { DrawerBackdrop(page, sample, panelMatte, strong, soft, composite) }
}

/** Capture the whole screen in its own coordinates, before the page translation. */
internal fun Modifier.lessonDrawerBackdrop(backdrop: DrawerBackdrop?): Modifier {
    if (backdrop == null) return this
    return drawWithCache {
        val sampleSize = drawerSampleSize(size)
        val matteRadius = 52.dp.toPx() / DrawerSampleFactor
        backdrop.panelMatte.renderEffect = BlurEffect(matteRadius, matteRadius, TileMode.Clamp)
        onDrawWithContent {
            backdrop.page.record { this@onDrawWithContent.drawContent() }
            clipRect(0f, 0f, size.width, size.height) { drawLayer(backdrop.page) }
            backdrop.sample.record(size = sampleSize) {
                val scale = 1f / DrawerSampleFactor
                clipRect(0f, 0f, size.width, size.height) {
                    scale(scale, scale, pivot = Offset.Zero) { drawLayer(backdrop.page) }
                }
            }
            backdrop.panelMatte.record(size = sampleSize) { drawLayer(backdrop.sample) }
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
        fun exteriorMask(opacity: Float, middle: Float) = Brush.horizontalGradient(
            0f to Color.White.copy(alpha = opacity),
            .24f to Color.White.copy(alpha = opacity * .88f),
            .50f to Color.White.copy(alpha = opacity * middle),
            .78f to Color.White.copy(alpha = opacity * middle * .45f),
            1f to Color.Transparent,
            startX = 0f,
            endX = 1f,
        )
        val softInside = gradient(1f, .86f)
        val softOutside = exteriorMask(.86f, .80f)
        val strongInside = gradient(1f, 1f)
        val strongOutside = Brush.horizontalGradient(
            0f to Color.White,
            .78f to Color.White,
            .90f to Color.White.copy(alpha = .86f),
            .97f to Color.White.copy(alpha = .42f),
            1f to Color.Transparent,
            startX = 0f,
            endX = 1f,
        )
        val strong = 44.dp.toPx() / DrawerSampleFactor
        val soft = 19.dp.toPx() / DrawerSampleFactor
        var previousStep = -1

        onDrawBehind {
            val value = progress()
            if (value <= 0f) return@onDrawBehind
            val step = (value * 192).roundToInt()
            if (step != previousStep) {
                previousStep = step
                val strength = drawerGlassProgress(value).coerceAtLeast(.001f)
                backdrop.strong.renderEffect = BlurEffect(strong * strength, strong * strength, TileMode.Clamp)
                backdrop.soft.renderEffect = BlurEffect(soft * strength, soft * strength, TileMode.Clamp)
            }
            val drawer = drawerWidth / DrawerSampleFactor
            val covered = (drawer * value).coerceIn(0f, width)
            val feather = drawerBlurFeatherWidth(width, drawer, value)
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
        strongRadius = 60.dp.toPx() / DrawerSampleFactor,
        edgeRadius = 38.dp.toPx() / DrawerSampleFactor,
        transitionWidth = 96.dp.toPx() / DrawerSampleFactor,
        prefilterRadius = 10.dp.toPx() / DrawerSampleFactor,
        distortion = 23.dp.toPx() / DrawerSampleFactor,
    )
    var previousStep = -1
    onDrawBehind {
        val value = progress()
        val step = (value * 192).roundToInt()
        if (step == 0) return@onDrawBehind
        val onset = (value / .22f).coerceIn(0f, 1f)
        layer.alpha = onset * onset * (3f - 2f * onset)
        val shift = drawerPageShift(size.width, value, rtl)
        if (step != previousStep) {
            previousStep = step
            layer.renderEffect = blur.effect(
                covered = drawerWidth * value / DrawerSampleFactor,
                shift = shift / DrawerSampleFactor,
                featherWidth = drawerBlurFeatherWidth(size.width, drawerWidth, value) / DrawerSampleFactor,
                strength = drawerGlassProgress(value),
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
    val contentColor = Color(0xFFF5EFE9)
    val scheme = MaterialTheme.colorScheme
    val hasBlur = backdrop != null
    val graphite = Color(0xFF25211E)
    val accent = remember(scheme.primary) { accentAgainst(scheme.primary, graphite, 4.5f) }
    val lightTheme = scheme.surface.luminance() > .5f
    val panelBrush = remember(hasBlur, lightTheme, rtl) {
        val dense = if (!hasBlur) .96f else if (lightTheme) .925f else .87f
        val edge = if (!hasBlur) .92f else if (lightTheme) .88f else .77f
        val stops = listOf(0f to 0f, .25f to .16f, .55f to .52f, .8f to .84f, 1f to 1f)
            .map { (position, blend) ->
                (if (rtl) 1f - position else position) to graphite.copy(alpha = dense + (edge - dense) * blend)
            }
            .sortedBy { it.first }
        Brush.horizontalGradient(*stops.toTypedArray())
    }
    val scrimBrush = remember(graphite) {
        Brush.horizontalGradient(
            0f to graphite.copy(alpha = .24f),
            .12f to graphite.copy(alpha = .225f),
            .32f to graphite.copy(alpha = .19f),
            .58f to graphite.copy(alpha = .125f),
            .82f to graphite.copy(alpha = .09f),
            .94f to graphite.copy(alpha = .035f),
            1f to Color.Transparent,
            startX = 0f,
            endX = 1f,
        )
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = minOf(maxWidth * .80f, 390.dp)
        val viewportWidth = with(density) { maxWidth.toPx() }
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
                    val feather = drawerBlurFeatherWidth(size.width, widthPx, value)
                    if (feather > 0f) {
                        translate(left = if (rtl) size.width - covered else covered) {
                            scale(if (rtl) -feather else feather, 1f, pivot = Offset.Zero) {
                                drawRect(scrimBrush, alpha = value, size = Size(1f, size.height))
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
                .drawBehind {
                    if (backdrop != null) {
                        val value = progress()
                        val panelOrigin = (if (rtl) viewportWidth - widthPx else 0f) + drawerTranslation(value)
                        val sampleOffset = drawerPageShift(viewportWidth, value, rtl) - panelOrigin
                        drawRect(scheme.background)
                        translate(left = sampleOffset) {
                            scale(DrawerSampleFactor, DrawerSampleFactor, pivot = Offset.Zero) {
                                drawLayer(backdrop.panelMatte)
                            }
                        }
                    }
                }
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
                Box(
                    Modifier.size(44.dp).background(Color(0xFFFFB080).copy(alpha = .16f), lessonTabShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(app.lesson.R.drawable.ic_lesson_foreground),
                        contentDescription = null,
                        tint = Color(0xFFFFB080),
                        modifier = Modifier.size(40.dp),
                    )
                }
                Text("Lesson", style = MaterialTheme.typography.headlineSmall, color = contentColor)
            }

            HorizontalDivider(color = contentColor.copy(alpha = .10f), thickness = 1.dp)

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().navigationBarsPadding().testTag("lesson_drawer_items"),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                itemsIndexed(options, key = { index, entry -> "${entry.label}-$index" }) { _, entry ->
                    val shape = lessonTabShape(18.dp)
                    val rowColor = if (entry.selected) accent.copy(alpha = .24f) else Color.Transparent
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(shape)
                            .graphiteScrollReveal().background(rowColor)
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
