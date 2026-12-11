package app.lesson.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu as MaterialDropdownMenu
import androidx.compose.material3.DropdownMenuItem as MaterialDropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp

private val popupShape = lessonTabShape(22.dp)
private val menuItemShape = RoundedCornerShape(14.dp)
private val LocalMenuSlide = staticCompositionLocalOf<MenuSlideSelection?> { null }

@Composable
internal fun LessonDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val slide = remember { MenuSlideSelection() }
    val scroll = rememberScrollState()
    MaterialDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier.menuSlideSelection(slide, scroll, expanded),
        scrollState = scroll,
        shape = popupShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        content = {
            CompositionLocalProvider(LocalMenuSlide provides slide) { content() }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ExposedDropdownMenuBoxScope.LessonExposedDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val slide = remember { MenuSlideSelection() }
    val scroll = rememberScrollState()
    ExposedDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = Modifier.menuSlideSelection(slide, scroll, expanded),
        scrollState = scroll,
        shape = popupShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        content = {
            CompositionLocalProvider(LocalMenuSlide provides slide) { content() }
        },
    )
}

@Composable
internal fun LessonDropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    val source = remember { MutableInteractionSource() }
    val reducedMotion = LocalLessonReducedMotion.current
    val slide = LocalMenuSlide.current
    val currentAction = rememberUpdatedState(onClick)
    val currentEnabled = rememberUpdatedState(enabled)
    val row = remember(slide) { MenuSlideRow(currentAction, currentEnabled) }
    DisposableEffect(slide, row) {
        slide?.rows?.add(row)
        onDispose { slide?.remove(row) }
    }
    val highlighted = enabled && row.highlighted
    val colorScheme = MaterialTheme.colorScheme
    val trackRow = if (slide == null) Modifier else Modifier.onGloballyPositioned { row.coordinates = it }
    MaterialDropdownMenuItem(
        text = { ProvideTextStyle(MaterialTheme.typography.bodyMedium, content = text) },
        onClick = onClick,
        modifier = modifier.padding(horizontal = 6.dp).then(trackRow)
            .lessonPressFeedback(source, reducedMotion, enabled)
            .clip(menuItemShape)
            .then(if (highlighted) Modifier.background(colorScheme.primaryContainer) else Modifier),
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        enabled = enabled,
        colors = if (highlighted) MenuDefaults.itemColors(
            textColor = colorScheme.onPrimaryContainer,
            leadingIconColor = colorScheme.onPrimaryContainer,
            trailingIconColor = colorScheme.onPrimaryContainer,
        ) else MenuDefaults.itemColors(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        interactionSource = source,
    )
}

private class MenuSlideRow(
    val action: State<() -> Unit>,
    val enabled: State<Boolean>,
) {
    var coordinates: LayoutCoordinates? = null
    var highlighted by mutableStateOf(false)
}

private class MenuSlideSelection {
    val rows = linkedSetOf<MenuSlideRow>()
    var viewport: LayoutCoordinates? = null
    private var current: MenuSlideRow? = null

    fun rowAt(position: Offset): MenuSlideRow? {
        val menu = viewport ?: return null
        if (!menu.isAttached || position.x < 0f || position.y < 0f ||
            position.x >= menu.size.width || position.y >= menu.size.height
        ) return null
        return rows.firstOrNull { row ->
            val item = row.coordinates
            row.enabled.value && item != null && item.isAttached &&
                menu.localBoundingBoxOf(item, clipBounds = true).contains(position)
        }
    }

    fun highlight(row: MenuSlideRow?) {
        if (row === current) return
        current?.highlighted = false
        row?.highlighted = true
        current = row
    }

    fun remove(row: MenuSlideRow) {
        if (current === row) highlight(null)
        rows.remove(row)
    }
}

private fun Modifier.menuSlideSelection(
    slide: MenuSlideSelection,
    scroll: ScrollState,
    expanded: Boolean,
): Modifier = onGloballyPositioned { slide.viewport = it }
    .pointerInput(slide, scroll, expanded) {
        if (!expanded) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.type != PointerType.Touch && down.type != PointerType.Stylus) return@awaitEachGesture
            if (scroll.isScrollInProgress) return@awaitEachGesture
            val first = slide.rowAt(down.position) ?: return@awaitEachGesture
            var selecting = !scroll.canScrollForward && !scroll.canScrollBackward
            slide.highlight(first)
            if (selecting) down.consume()
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.singleOrNull()?.takeIf { it.id == down.id } ?: break
                    if (change.isConsumed) break
                    if (!selecting) {
                        // A quick drag belongs to the menu's native scroll container. A hold
                        // grants selection before that container receives the next move.
                        selecting = change.uptimeMillis - down.uptimeMillis >= viewConfiguration.longPressTimeoutMillis
                        if (!selecting && (!change.pressed ||
                            (change.position - down.position).getDistance() > viewConfiguration.touchSlop)
                        ) break
                    }
                    val row = slide.rowAt(change.position)
                    if (selecting) change.consume()
                    if (!change.pressed) {
                        if (selecting) row?.action?.value?.invoke()
                        break
                    }
                    slide.highlight(row)
                }
            } finally {
                slide.highlight(null)
            }
        }
    }
