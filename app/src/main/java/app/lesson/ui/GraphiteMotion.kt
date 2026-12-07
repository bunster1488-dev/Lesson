package app.lesson.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.invisibleToUser
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val LocalLessonPageActive = staticCompositionLocalOf { true }

private data class PageMotion<T>(val lower: T, val upper: T)

@Composable
internal fun <T : Any> GraphiteNavigation(
    page: T,
    backPage: T?,
    backEnabled: Boolean,
    onBack: () -> Unit,
    bottomTabs: Set<T> = emptySet(),
    useGlass: Boolean = true,
    content: @Composable (T) -> Unit,
) {
    val reduced = LocalLessonReducedMotion.current
    val direction = if (!useGlass && LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val scope = rememberCoroutineScope()
    val parentActive = LocalLessonPageActive.current
    val latestPage by rememberUpdatedState(page)
    val latestParent by rememberUpdatedState(backPage)
    // Callable references can compare equal while capturing different routes.
    val latestBack = remember { mutableStateOf(onBack, referentialEqualityPolicy()) }
    SideEffect { latestBack.value = onBack }
    val canGoBack by rememberUpdatedState(parentActive && backEnabled && backPage != null)
    var presented by remember { mutableStateOf(page) }
    var presentedParent by remember { mutableStateOf(backPage) }
    var motion by remember { mutableStateOf<PageMotion<T>?>(null) }
    var cover by remember { mutableFloatStateOf(1f) }
    var animation by remember { mutableStateOf<Job?>(null) }
    var motionId by remember { mutableIntStateOf(0) }
    val settleSpec = remember { spring<Float>(dampingRatio = .92f, stiffness = 320f) }

    fun interrupt(): Int {
        animation?.cancel()
        motionId++
        return motionId
    }

    fun settleTo(value: Float, id: Int, onSettled: () -> Unit) {
        animation = scope.launch {
            animate(cover, value, animationSpec = settleSpec) { position, _ ->
                if (id == motionId) cover = position.coerceIn(0f, 1f)
            }
            if (id == motionId) onSettled()
        }
    }

    LaunchedEffect(page, backPage, reduced) {
        val oldPage = presented
        val oldParent = presentedParent
        presented = page
        presentedParent = backPage
        // Skip graphite animation for bottom tab switches — instant transition
        val isBottomTabSwitch = bottomTabs.contains(oldPage) && bottomTabs.contains(page) && oldPage != page
        if (reduced || isBottomTabSwitch) {
            interrupt()
            motion = null
            cover = 1f
        } else if (oldPage != page) {
            val id = interrupt()
            val returning = oldParent == page
            val next = if (returning) PageMotion(page, oldPage) else PageMotion(oldPage, page)
            if (motion != next) cover = if (returning) 1f else 0f
            motion = next
            settleTo(if (returning) 0f else 1f, id) { motion = null }
        }
    }

    PredictiveBackHandler(enabled = parentActive && backEnabled && backPage != null) { events ->
        val destination = latestParent
        if (!canGoBack || destination == null) return@PredictiveBackHandler
        val origin = latestPage
        val id = interrupt()
        val next = PageMotion(destination, origin)
        val start = if (motion == next) cover else 1f
        if (!reduced) {
            motion = next
            cover = start
        }
        try {
            events.collect { event ->
                if (!reduced && id == motionId) {
                    cover = start * (1f - event.progress.coerceIn(0f, 1f) * .88f)
                }
            }
            if (latestPage != origin) return@PredictiveBackHandler
            // Commit input and accessibility immediately. The route effect retains the
            // same two layers and finishes the motion from the last gesture frame.
            latestBack.value.invoke()
        } catch (cancelled: CancellationException) {
            if (!reduced && id == motionId && latestPage == origin && motion == next) {
                settleTo(1f, id) { motion = null }
            }
            throw cancelled
        }
    }

    val frame = if (reduced) null else motion
    val background = MaterialTheme.colorScheme.background
    val graphite = MaterialTheme.colorScheme.surfaceContainerHighest
    val blurStep by remember {
        derivedStateOf {
            (glassStrength(cover) * 8f).roundToInt()
        }
    }
    Box(Modifier.fillMaxSize().background(background).clipToBounds()) {
        val pages = if (frame == null) listOf(if (reduced) page else presented) else listOf(frame.lower, frame.upper)
        pages.forEach { item ->
            key(item) {
                val upper = frame?.upper == item
                val interactive = parentActive && item == page
                val glass = if (frame == null || !useGlass) Modifier else if (upper) {
                    Modifier.glassRim(MaterialTheme.colorScheme.onSurface) { glassStrength(cover) }
                } else {
                    Modifier.navigationGlass(graphite) { cover }.blur(blurStep.dp)
                }
                Box(
                    Modifier.fillMaxSize().zIndex(if (upper) 1f else 0f)
                        .graphicsLayer {
                            val shown = cover
                            translationX = when {
                                frame == null -> 0f
                                upper -> direction * size.width * (1f - shown) * if (useGlass) 1f else .12f
                                else -> -direction * size.width * shown * if (useGlass) .085f else .025f
                            }
                            alpha = if (frame != null && upper && !useGlass) shown else 1f
                            clip = useGlass && upper && shown < .999f
                            shadowElevation = if (clip) 14.dp.toPx() * (1f - shown) else 0f
                            if (clip) {
                                shape = AbsoluteRoundedCornerShape(
                                    topLeft = (22f * (1f - shown)).dp,
                                    bottomLeft = (22f * (1f - shown)).dp,
                                )
                            }
                        }
                        .semantics { if (!interactive) invisibleToUser() }
                        .background(background).then(glass),
                ) {
                    CompositionLocalProvider(LocalLessonPageActive provides interactive) { content(item) }
                    if (!interactive) {
                        Box(Modifier.fillMaxSize().pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                            }
                        })
                    }
                }
            }
        }

    }
}

private fun glassStrength(cover: Float): Float = 4f * cover * (1f - cover)

private fun Modifier.navigationGlass(color: Color, cover: () -> Float): Modifier = drawWithCache {
    val feather = Brush.horizontalGradient(
        0f to Color.Transparent,
        .24f to color.copy(alpha = .12f),
        .74f to color.copy(alpha = .68f),
        1f to color,
        startX = 0f, endX = 1f,
    )
    onDrawWithContent {
        drawContent()
        val progress = cover()
        val strength = glassStrength(progress)
        if (strength > .005f) {
            // Match the front page edge after compensating for the back page's parallax.
            val edge = size.width * (1f - progress + .085f * progress)
            val span = minOf(size.width * .78f, 430.dp.toPx())
            clipRect {
                translate(left = edge - span) {
                    scale(scaleX = span, scaleY = 1f, pivot = Offset.Zero) {
                        drawRect(feather, size = Size(1f, size.height), alpha = strength * .62f)
                    }
                }
            }
        }
    }
}

private fun Modifier.glassRim(color: Color, amount: () -> Float): Modifier = drawWithCache {
    val sheen = Brush.verticalGradient(
        0f to color.copy(alpha = .32f),
        .45f to color.copy(alpha = .13f),
        1f to color.copy(alpha = .24f),
    )
    onDrawWithContent {
        drawContent()
        val strength = amount()
        if (strength > .005f) drawRect(sheen, size = Size(1.dp.toPx(), size.height), alpha = strength)
    }
}

internal fun Modifier.graphiteVeil(
    color: Color,
    vertical: Boolean = false,
    amount: () -> Float,
): Modifier = drawWithCache {
    val colors = if (vertical) listOf(color, color.copy(alpha = .62f), Color.Transparent)
        else listOf(color.copy(alpha = .18f), color)
    val veil = if (vertical) Brush.verticalGradient(colors) else Brush.horizontalGradient(colors)
    onDrawWithContent {
        drawContent()
        val strength = amount().coerceIn(0f, 1f)
        if (strength > .005f) drawRect(veil, alpha = strength)
    }
}

/** Estimate the part of a prefetched row that is inside the clipped scroll viewport. */
@Composable
internal fun Modifier.graphiteScrollReveal(): Modifier {
    if (LocalLessonReducedMotion.current) return this
    val surface = MaterialTheme.colorScheme.surfaceContainerHighest
    val sheen = MaterialTheme.colorScheme.onSurface
    var exposed by remember { mutableFloatStateOf(1f) }
    return onGloballyPositioned { coordinates ->
        val height = coordinates.size.height
        exposed = if (height > 0) (coordinates.boundsInWindow().height / height).coerceIn(0f, 1f) else 1f
    }.drawWithCache {
        val graphite = Brush.verticalGradient(
            listOf(surface.copy(alpha = .76f), surface.copy(alpha = .50f), surface.copy(alpha = .20f)),
        )
        val horizon = Brush.horizontalGradient(listOf(Color.Transparent, sheen.copy(alpha = .33f), Color.Transparent))
        onDrawWithContent {
            drawContent()
            val remaining = (1f - exposed).coerceIn(0f, 1f)
            val veil = remaining * remaining
            if (veil > .005f) {
                drawRect(graphite, alpha = veil)
                drawRect(horizon, size = Size(size.width, 1.dp.toPx()), alpha = veil)
            }
        }
    }
}
