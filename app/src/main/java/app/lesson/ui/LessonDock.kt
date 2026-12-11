package app.lesson.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.lerp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private val minimumExpandedDockHeight = 62.dp
private val compactDockHeight = 49.dp
private val expandedDockPadding = 10.dp
private val expandedTabPadding = 4.dp
private val dockIconSize = 23.dp
private val dockIconLabelGap = 3.dp
private val dockLabelLineHeight = 12.sp
private const val dockLabelMaxLines = 2

@Composable
internal fun lessonDockClearance(): Dp {
    val labelHeight = with(LocalDensity.current) { dockLabelLineHeight.toDp() * dockLabelMaxLines }
    return expandedDockHeight(labelHeight) + expandedDockPadding * 2
}

private fun expandedDockHeight(labelHeight: Dp): Dp =
    (dockIconSize + dockIconLabelGap + expandedTabPadding * 2 + labelHeight).coerceAtLeast(minimumExpandedDockHeight)

/**
 * Lesson's two physically separate controls: a circular menu LEFT and a three-tab panel RIGHT.
 * Tabs retain native select semantics. A horizontal drag claims the pointer only after slop,
 * cancels a child's click, follows the finger and resolves one destination at release.
 */
@Composable
internal fun LessonDock(
    selected: Int,
    onSelect: (Int) -> Unit,
    onMenu: () -> Unit,
    reducedMotion: Boolean,
    menuOpen: Boolean = false,
    collapseProgress: State<Float> = remember { mutableFloatStateOf(0f) },
    modifier: Modifier = Modifier,
    backdrop: DockBackdrop? = null,
) {
    val w = LocalWords.current
    val labels = listOf(w.today, w.planner, w.progress)
    val direction = LocalLayoutDirection.current
    val rtl = direction == LayoutDirection.Rtl
    fun physical(logical: Int) = if (rtl) 2 - logical else logical
    val initial = physical(selected.coerceIn(0, 2)).toFloat()
    val position = remember { Animatable(initial) }
    val scope = rememberCoroutineScope()
    val latestSelect by rememberUpdatedState(onSelect)
    val latestSelected by rememberUpdatedState(selected)
    var settleJob by remember { mutableStateOf<Job?>(null) }
    var dragging by remember { mutableStateOf(false) }
    var fingerPosition by remember { mutableFloatStateOf(initial) }
    var fingerVelocity by remember { mutableFloatStateOf(0f) }
    val hovered by remember(rtl) {
        derivedStateOf {
            if (dragging) physical(fingerPosition.roundToInt().coerceIn(0, 2)) else -1
        }
    }
    var skipSelectionAnimation by remember { mutableStateOf<Int?>(null) }
    var pillWidth by remember { mutableIntStateOf(1) }
    val sources = remember { List(3) { MutableInteractionSource() } }
    val menuSource = remember { MutableInteractionSource() }
    val releasePulse = remember { Animatable(0f) }
    val pressed = sources.map { it.collectIsPressedAsState().value }.any { it } || dragging
    LaunchedEffect(sources, reducedMotion) {
        if (reducedMotion) {
            releasePulse.snapTo(0f)
        } else {
            sources.forEach { source ->
                launch {
                    source.interactions.collect { interaction ->
                        if (interaction is PressInteraction.Release) {
                            releasePulse.snapTo(1f)
                            releasePulse.animateTo(0f, tween(durationMillis = 260))
                        }
                    }
                }
            }
        }
    }
    val pressure = animateFloatAsState(
        if (pressed && !reducedMotion) 1f else 0f,
        if (reducedMotion) snap() else spring(dampingRatio = 0.68f, stiffness = 620f),
        label = "dock-lens-pressure",
    )
    val visibility = animateFloatAsState(
        if (selected in 0..2 || dragging) 1f else 0f,
        if (reducedMotion) snap() else spring(dampingRatio = 1f, stiffness = 700f),
        label = "dock-lens-visibility",
    )
    LaunchedEffect(reducedMotion, rtl) {
        if (reducedMotion) {
            settleJob?.cancel()
            dragging = false
            fingerVelocity = 0f
            position.snapTo(physical(selected.coerceIn(0, 2)).toFloat())
        }
    }
    LaunchedEffect(selected, rtl, reducedMotion) {
        if (skipSelectionAnimation == selected) {
            skipSelectionAnimation = null
        } else if (!dragging && selected in 0..2) {
            val target = physical(selected).toFloat()
            if (reducedMotion) position.snapTo(target)
            else position.animateTo(target, spring(dampingRatio = 0.62f, stiffness = 385f))
        }
    }
    val scheme = MaterialTheme.colorScheme
    val panel = scheme.surfaceContainerHigh.copy(alpha = if (backdrop == null) 1f else .57f)
    val ink = scheme.onSurface
    val secondaryInk = scheme.onSurfaceVariant
    val edge = scheme.outlineVariant
    val mark = LocalLessonMarkColor.current
    val lensFill = lerp(scheme.surfaceContainerHighest, mark, 0.28f)
    val lensInk = contrastingAccentText(lerp(lensFill, ink, 0.16f))
    val lensEdge = lerp(edge, mark, 0.42f).copy(alpha = 0.88f)
    val pillShape = lessonTabShape(38.dp)
    val collapse = collapseProgress.value.coerceIn(0f, 1f)
    val labelHeight = with(LocalDensity.current) { dockLabelLineHeight.toDp() * dockLabelMaxLines }
    val dockHeight = lerp(expandedDockHeight(labelHeight), compactDockHeight, collapse)
    val menuSize = lerp(minimumExpandedDockHeight, compactDockHeight, collapse)
    val menuCorner = lessonPressedCornerRadius(menuSource, menuSize / 2f, reducedMotion)
    val menuShape = RoundedCornerShape(menuCorner)
    val horizontalInset = lerp(20.dp, 18.dp, collapse)
    val gap = 12.dp

    // Menu position is intentionally physical LEFT; tab order still follows the system RTL order.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(
            modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = horizontalInset, vertical = lerp(expandedDockPadding, 8.dp, collapse)),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(menuSize)
                    .lessonPressFeedback(menuSource, reducedMotion)
                    .clip(menuShape)
                    .dockGlass(backdrop, panel)
                    .dockEdge(edge, menuCorner.value)
                    .lessonReflectiveEdge(menuSource, reducedMotion, cornerRadiusDp = menuCorner.value)
                    .selectable(
                        selected = menuOpen || selected == -1,
                        interactionSource = menuSource,
                        indication = null,
                        role = Role.Button,
                        onClick = onMenu,
                    )
                    .semantics(mergeDescendants = true) {
                        contentDescription = w.t("Lesson menu", "Меню Lesson", "Meniu Lesson")
                    },
                contentAlignment = Alignment.Center,
            ) {
                CompositionLocalProvider(LocalContentColor provides ink) {
                    LessonMenuIcon(menuOpen, reducedMotion, Modifier.size(25.dp))
                }
            }
            Box(
                Modifier.weight(1f)
                    .height(dockHeight)
                    .onSizeChanged { pillWidth = it.width }
                    .clip(pillShape)
                    .dockGlass(backdrop, panel)
                    .border(0.75.dp, edge.copy(alpha = 0.38f), pillShape)
                    .selectableGroup()
                    .pointerInput(reducedMotion, rtl) {
                        if (reducedMotion) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val tracker = VelocityTracker()
                            tracker.addPosition(down.uptimeMillis, down.position)
                            val cell = pillWidth.toFloat().coerceAtLeast(1f) / 3f
                            val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                                change.consume()
                            }
                            if (start != null) {
                                settleJob?.cancel()
                                val origin = (if (dragging) fingerPosition else position.value).coerceIn(0f, 2f)
                                dragging = true
                                fingerPosition = origin
                                fun coordinate(x: Float) = (origin + (x - start.position.x) / cell).coerceIn(0f, 2f)
                                fingerVelocity = 0f
                                tracker.addPosition(start.uptimeMillis, start.position)
                                val released = horizontalDrag(start.id) { change ->
                                    change.consume()
                                    tracker.addPosition(change.uptimeMillis, change.position)
                                    val elapsed = (change.uptimeMillis - change.previousUptimeMillis).coerceAtLeast(1)
                                    val next = coordinate(change.position.x)
                                    val instant = ((next - fingerPosition) * 1000f / elapsed)
                                        .coerceIn(-12f, 12f)
                                    fingerVelocity = fingerVelocity * 0.36f + instant * 0.64f
                                    fingerPosition = next
                                }
                                val releaseVelocity = (tracker.calculateVelocity().x / cell).coerceIn(-12f, 12f)
                                val velocity = releaseVelocity.coerceIn(-fingerPosition * 10f, (2f - fingerPosition) * 10f)
                                val resting = if (released) (fingerPosition + velocity * 0.075f).roundToInt().coerceIn(0, 2)
                                    else physical(latestSelected.coerceIn(0, 2))
                                val logical = if (rtl) 2 - resting else resting
                                val from = fingerPosition
                                if (released) {
                                    skipSelectionAnimation = if (logical != latestSelected) logical else null
                                    latestSelect(logical)
                                }
                                // The drag value becomes the initial spring displacement; release
                                // velocity controls settling and deformation instead of a fixed tween.
                                settleJob = scope.launch {
                                    position.snapTo(from)
                                    dragging = false
                                    position.animateTo(
                                        resting.toFloat(),
                                        spring(dampingRatio = 0.62f, stiffness = 385f),
                                        initialVelocity = if (released) velocity else 0f,
                                    )
                                }
                            }
                        }
                    },
            ) {
                val lensPath = remember { Path() }
                Canvas(Modifier.matchParentSize().clearAndSetSemantics { }) {
                    val press = pressure.value.coerceIn(0f, 1f)
                    val index = (if (dragging) fingerPosition else position.value).coerceIn(0f, 2f)
                    val velocity = if (dragging) fingerVelocity else position.velocity
                    val edgeRoom = minOf(index, 2f - index).div(.35f).coerceIn(0f, 1f)
                    val edgeEase = edgeRoom * edgeRoom * (3f - 2f * edgeRoom)
                    val direction = if (reducedMotion) 0f else (velocity / 7f).coerceIn(-1f, 1f) * edgeEase
                    val stretch = abs(direction) * 0.31f
                    val cell = size.width / 3f
                    val edgeInset = lerp(12.dp, 9.dp, collapse).toPx()
                    val width = (cell - lerp(12.dp, 16.dp, collapse).toPx()) * (1f + stretch + 0.12f * press * edgeEase)
                    val height = (size.height - edgeInset) * (1f - 0.21f * stretch - 0.09f * press)
                    val centerX = (index + 0.5f + direction * 0.07f) * cell
                    val left = (centerX - width / 2f)
                        .coerceIn(6.dp.toPx(), (size.width - width - 6.dp.toPx()).coerceAtLeast(6.dp.toPx()))
                    val right = left + width
                    val top = (size.height - height) / 2f
                    val bottom = top + height
                    val leftCurve = (height * (0.48f - 0.11f * direction)).coerceAtMost(width / 2f)
                    val rightCurve = (height * (0.48f + 0.11f * direction)).coerceAtMost(width / 2f)
                    val middle = size.height / 2f
                    // The tighter trailing corner follows the shared Lesson shape.
                    val leftRatio = if (rtl) 0.42f else 1f
                    val rightRatio = if (rtl) 1f else 0.42f
                    val halfHeight = height / 2f
                    val bottomLeftStart = bottom - halfHeight * leftRatio
                    val bottomRightStart = bottom - halfHeight * rightRatio
                    val alpha = visibility.value
                    lensPath.reset()
                    lensPath.moveTo(left + leftCurve, top)
                    lensPath.lineTo(right - rightCurve, top)
                    lensPath.quadraticTo(right, top, right, middle)
                    lensPath.lineTo(right, bottomRightStart)
                    lensPath.quadraticTo(right, bottom, right - rightCurve * rightRatio, bottom)
                    lensPath.lineTo(left + leftCurve * leftRatio, bottom)
                    lensPath.quadraticTo(left, bottom, left, bottomLeftStart)
                    lensPath.lineTo(left, middle)
                    lensPath.quadraticTo(left, top, left + leftCurve, top)
                    lensPath.close()
                    val fill = lerp(lensFill, ink, 0.12f + 0.08f * press)
                    drawPath(lensPath, fill, alpha = alpha)
                    // Brief accent pulse on release: a crisp local rim, with no blur/backdrop.
                    val pulse = releasePulse.value.coerceIn(0f, 1f) * alpha
                    if (pulse > 0.001f) {
                        drawPath(lensPath, mark.copy(alpha = 0.13f * pulse),
                            style = Stroke(5.dp.toPx()))
                        drawPath(lensPath, mark.copy(alpha = 0.52f * pulse),
                            style = Stroke(1.5.dp.toPx()))
                    }
                    drawPath(lensPath, lensEdge, alpha = alpha, style = Stroke(1.25.dp.toPx()))
                }
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Row(Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        labels.forEachIndexed { index, label ->
                            val active = selected == index
                            val animatedSelection = if (hovered >= 0) hovered == index else active
                            Column(
                                Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp)
                                    .selectable(
                                        selected = active,
                                        interactionSource = sources[index],
                                        indication = null,
                                        role = Role.Tab,
                                        onClick = { latestSelect(index) },
                                    )
                                    .semantics(mergeDescendants = true) { contentDescription = label }
                                    .padding(horizontal = 3.dp, vertical = lerp(expandedTabPadding, 1.dp, collapse)),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                CompositionLocalProvider(LocalContentColor provides if (animatedSelection) lensInk else secondaryInk) {
                                    LessonNavIcon(index, animatedSelection, reducedMotion, Modifier.size(dockIconSize))
                                }
                                Spacer(Modifier.height(lerp(dockIconLabelGap, 0.dp, collapse)))
                                Box(
                                    Modifier.heightIn(max = lerp(labelHeight, 0.dp, collapse))
                                        .clipToBounds()
                                        .graphicsLayer { alpha = 1f - collapse },
                                ) {
                                    Text(
                                        label,
                                        color = if (active) lensInk else secondaryInk,
                                        fontSize = 10.sp,
                                        lineHeight = dockLabelLineHeight,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                        textAlign = TextAlign.Center,
                                        maxLines = dockLabelMaxLines,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.clearAndSetSemantics { },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A crisp, neutral outline; intentionally no gradient highlight or glass reflection. */
private fun Modifier.dockEdge(edge: Color, radiusDp: Float) = drawWithCache {
    val stroke = Stroke(0.75.dp.toPx())
    val inset = 0.375.dp.toPx()
    val radius = CornerRadius((radiusDp.dp.toPx() - inset).coerceAtLeast(0f))
    onDrawWithContent {
        drawContent()
        drawRoundRect(
            color = edge.copy(alpha = 0.38f),
            topLeft = Offset(inset, inset),
            size = Size((size.width - inset * 2).coerceAtLeast(0f), (size.height - inset * 2).coerceAtLeast(0f)),
            cornerRadius = radius,
            style = stroke,
        )
    }
}

@Composable
private fun LessonMenuIcon(open: Boolean, reducedMotion: Boolean, modifier: Modifier) {
    val progress = animateFloatAsState(if (open) 1f else 0f,
        if (reducedMotion) snap() else spring(dampingRatio = .7f, stiffness = 500f), label = "menu-vector")
    val ink = LocalContentColor.current
    Canvas(modifier.clearAndSetSemantics { }) {
        val p = progress.value.coerceIn(-.05f, 1.05f)
        val u = size.minDimension / 24f
        fun point(x: Float, y: Float) = Offset(x * u, y * u)
        val stroke = 1.9f * u
        drawLine(ink, point(5f + p, 6f), point(19f - p, 6f + 12f * p), stroke, StrokeCap.Round)
        drawLine(ink, point(5f + 6f * p, 12f), point(16f - 4f * p, 12f), stroke, StrokeCap.Round,
            alpha = 1f - p.coerceIn(0f, 1f))
        drawLine(ink, point(5f + p, 18f), point(19f - p, 18f - 12f * p), stroke, StrokeCap.Round)
    }
}
