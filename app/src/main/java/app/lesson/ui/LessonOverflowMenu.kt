package app.lesson.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.animateIntSizeAsState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt

/** Menu attached to an overflow button. Layout stays fixed during its entrance and exit. */
@Composable
internal fun LessonOverflowMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val reducedMotion = LocalLessonReducedMotion.current
    val visibility = remember { MutableTransitionState(false) }
    visibility.targetState = expanded
    if (!visibility.currentState && !expanded && visibility.isIdle) return

    val transition = rememberTransition(visibility, label = "lesson-overflow")
    val open = transition.animateFloat(transitionSpec = {
        when {
            reducedMotion -> snap()
            targetState -> spring(dampingRatio = .54f, stiffness = 490f, visibilityThreshold = .003f)
            else -> spring(dampingRatio = .86f, stiffness = 910f, visibilityThreshold = .006f)
        }
    }, label = "overflow-scale") { if (it) 1f else 0f }
    val opacity = transition.animateFloat(transitionSpec = {
        if (reducedMotion) snap() else tween(if (targetState) 105 else 110, easing = FastOutSlowInEasing)
    }, label = "overflow-opacity") { if (it) 1f else 0f }

    val density = LocalDensity.current
    var pivot by remember { mutableStateOf(TransformOrigin(.5f, 0f)) }
    val position = remember(density) {
        OverflowMenuPosition(with(density) { 6.dp.roundToPx() }, with(density) { 8.dp.roundToPx() }) {
            pivot = it
        }
    }
    val acceptingInput = rememberUpdatedState(expanded)
    val slide = remember { MenuSlideSelection(gliding = true, interactive = acceptingInput) }
    val scroll = rememberScrollState()
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    val haptics = LocalLessonHaptics.current
    val onPreview = rememberUpdatedState {
        if (haptics) view.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK
            else HapticFeedbackConstants.KEYBOARD_TAP,
        )
        Unit
    }
    Popup(
        popupPositionProvider = position,
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = expanded),
    ) {
        Surface(
            modifier = Modifier.graphicsLayer {
                val progress = open.value
                transformOrigin = pivot
                scaleX = .87f + .13f * progress
                scaleY = .76f + .24f * progress
                translationY = (pivot.pivotFractionY * 2f - 1f) * (1f - progress) * 18.dp.toPx()
                alpha = opacity.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }.clipOverflowReveal(slide, scroll),
            shape = lessonMenuShape,
            color = colors.surfaceContainerHigh,
            contentColor = colors.onSurface,
            shadowElevation = 9.dp,
            border = BorderStroke(.75.dp, colors.outlineVariant.copy(alpha = .78f)),
        ) {
            CompositionLocalProvider(LocalMenuSlide provides slide) {
                Column(
                    modifier.widthIn(min = 168.dp, max = 280.dp).width(IntrinsicSize.Max)
                        .menuSlideSelection(slide, scroll, expanded, onPreview)
                        .overflowHighlight(slide, reducedMotion)
                        .verticalScroll(scroll)
                        .padding(vertical = 6.dp),
                    content = content,
                )
            }
        }
    }
}

@Composable
internal fun LessonOverflowMenuSection(
    expanded: Boolean,
    content: @Composable () -> Unit,
    followingContent: @Composable ColumnScope.() -> Unit = {},
) {
    val reducedMotion = LocalLessonReducedMotion.current
    val slide = LocalMenuSlide.current
    val visibility = remember { MutableTransitionState(false) }
    visibility.targetState = expanded
    val transition = rememberTransition(visibility, label = "overflow-section")
    val reveal = transition.animateFloat(transitionSpec = {
        when {
            reducedMotion -> snap()
            targetState -> spring(dampingRatio = .62f, stiffness = 480f, visibilityThreshold = .004f)
            else -> spring(dampingRatio = .92f, stiffness = 760f, visibilityThreshold = .006f)
        }
    }, label = "overflow-section-reveal") { if (it) 1f else 0f }
    DisposableEffect(slide, reveal) {
        slide?.sectionProgress = reveal
        onDispose {
            slide?.sectionProgress = null
            slide?.sectionHeight = 0
        }
    }
    val mounted = expanded || visibility.currentState || !visibility.isIdle

    // Reserve the measured height once. Per-frame progress only clips or moves layers,
    // so the popup window and intrinsic-width calculation do not follow the spring.
    Column {
        Box(Modifier.onSizeChanged { slide?.sectionHeight = it.height }.drawWithContent {
            clipRect(bottom = size.height * reveal.value.coerceIn(0f, 1f)) { this@drawWithContent.drawContent() }
        }) {
            if (mounted) Box(Modifier.graphicsLayer {
                val progress = reveal.value
                translationY = (progress - 1f) * 15.dp.toPx()
                alpha = (progress * 1.6f).coerceIn(0f, 1f)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }) {
                content()
            }
        }
        Column(
            Modifier.graphicsLayer { translationY = -(slide?.hiddenSectionHeight ?: 0f) },
            content = followingContent,
        )
    }
}

private fun Modifier.clipOverflowReveal(slide: MenuSlideSelection, scroll: ScrollState): Modifier = drawWithCache {
    val clip = Path()
    onDrawWithContent {
        val hidden = (slide.hiddenSectionHeight - scroll.maxValue).coerceAtLeast(0f)
        if (hidden <= .5f) {
            drawContent()
        } else {
            val visibleSize = Size(size.width, (size.height - hidden).coerceAtLeast(0f))
            val outline = lessonMenuShape.createOutline(visibleSize, layoutDirection, this)
            clip.reset()
            when (outline) {
                is Outline.Rectangle -> clip.addRect(outline.rect)
                is Outline.Rounded -> clip.addRoundRect(outline.roundRect)
                is Outline.Generic -> clip.addPath(outline.path)
            }
            clipPath(clip) { this@onDrawWithContent.drawContent() }
        }
    }
}

@Composable
private fun Modifier.overflowHighlight(slide: MenuSlideSelection, reducedMotion: Boolean): Modifier {
    val bounds = slide.highlightBounds ?: return this
    val tint = MaterialTheme.colorScheme.onSurface
    return key(slide.gesture) {
        val origin = animateIntOffsetAsState(
            IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()),
            if (reducedMotion) snap() else spring(dampingRatio = .86f, stiffness = 720f),
            label = "overflow-highlight-origin",
        )
        val extent = animateIntSizeAsState(
            IntSize(bounds.width.roundToInt(), bounds.height.roundToInt()),
            if (reducedMotion) snap() else spring(dampingRatio = .92f, stiffness = 720f),
            label = "overflow-highlight-size",
        )
        val opacity = remember { Animatable(0f) }
        val visible = slide.highlightVisible
        LaunchedEffect(visible, reducedMotion) {
            val target = if (visible) .13f else 0f
            if (reducedMotion) opacity.snapTo(target)
            else opacity.animateTo(target, tween(if (visible) 125 else 115, easing = FastOutSlowInEasing))
        }
        drawBehind {
            val start = origin.value
            val size = extent.value
            val inset = 2.dp.toPx()
            drawRoundRect(
                color = tint,
                alpha = opacity.value,
                topLeft = Offset(start.x.toFloat(), start.y + inset),
                size = Size(size.width.toFloat(), (size.height - inset * 2).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(14.dp.toPx()),
            )
        }
    }
}

private class OverflowMenuPosition(
    private val gap: Int,
    private val margin: Int,
    private val onPosition: (TransformOrigin) -> Unit,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val width = popupContentSize.width
        val height = popupContentSize.height
        val left = (if (layoutDirection == LayoutDirection.Ltr) anchorBounds.right - width else anchorBounds.left)
            .coerceIn(margin, (windowSize.width - margin - width).coerceAtLeast(margin))
        val below = anchorBounds.bottom + gap
        val above = anchorBounds.top - gap - height
        val maxTop = (windowSize.height - margin - height).coerceAtLeast(margin)
        val top = when {
            below <= maxTop -> below.coerceAtLeast(margin)
            above >= margin -> above.coerceAtMost(maxTop)
            else -> maxTop
        }
        onPosition(TransformOrigin(
            (anchorBounds.center.x - left).toFloat().div(width.coerceAtLeast(1)).coerceIn(0f, 1f),
            (anchorBounds.center.y - top).toFloat().div(height.coerceAtLeast(1)).coerceIn(0f, 1f),
        ))
        return IntOffset(left, top)
    }
}
