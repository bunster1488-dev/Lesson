package app.lesson.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal class DockBackdrop(val glass: GraphicsLayer) {
    var pageOrigin by mutableStateOf(Offset.Zero)
}

@Composable
internal fun rememberDockBackdrop(enabled: Boolean): DockBackdrop? {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val glass = rememberGraphicsLayer()
    return remember(glass) { DockBackdrop(glass) }
}

/** Draw the page once and record two blur strengths from the same bottom strip. */
@Composable
internal fun Modifier.lessonDockBackdrop(backdrop: DockBackdrop?): Modifier {
    if (backdrop == null) return this

    val page = rememberGraphicsLayer()
    val soft = rememberGraphicsLayer()
    val strong = backdrop.glass
    return onGloballyPositioned { backdrop.pageOrigin = it.positionInRoot() }.drawWithCache {
        val width = size.width.roundToInt().coerceAtLeast(1)
        val height = size.height.roundToInt().coerceAtLeast(1)
        val fadeHeight = 112.dp.toPx().coerceAtMost(height.toFloat())
        val fadeTop = height - fadeHeight
        val sampleTop = (fadeTop - 60.dp.toPx()).coerceAtLeast(0f).roundToInt()
        val sampleSize = IntSize(width, (height - sampleTop).coerceAtLeast(1))
        val fadeBounds = Rect(0f, fadeTop, size.width, size.height)
        val paint = Paint()

        val softMask = Brush.verticalGradient(
            0f to Color.Transparent,
            .30f to Color.White.copy(alpha = .07f),
            .65f to Color.White.copy(alpha = .27f),
            1f to Color.White.copy(alpha = .62f),
            startY = fadeTop,
            endY = size.height,
        )
        val softRadius = 8.dp.toPx()
        val strongRadius = 27.dp.toPx()
        soft.renderEffect = BlurEffect(softRadius, softRadius, TileMode.Clamp)
        strong.renderEffect = BlurEffect(strongRadius, strongRadius, TileMode.Clamp)
        strong.topLeft = IntOffset(0, sampleTop)

        onDrawWithContent {
            page.record { this@onDrawWithContent.drawContent() }
            drawLayer(page)

            soft.record(size = sampleSize) {
                translate(top = -sampleTop.toFloat()) { drawLayer(page) }
            }
            strong.record(size = sampleSize) {
                translate(top = -sampleTop.toFloat()) { drawLayer(page) }
            }

            drawIntoCanvas { canvas ->
                canvas.saveLayer(fadeBounds, paint)
                translate(top = sampleTop.toFloat()) { drawLayer(soft) }
                drawRect(softMask, blendMode = BlendMode.DstIn)
                canvas.restore()
            }
        }
    }
}


/** Apply after the face clip so the stronger blur stays inside the pill or circle. */
@Composable
internal fun Modifier.dockGlass(backdrop: DockBackdrop?, surface: Color): Modifier {
    if (backdrop == null) return drawWithContent { drawRect(surface); drawContent() }

    var origin by remember(backdrop) { mutableStateOf(Offset.Zero) }
    return onGloballyPositioned { origin = it.positionInRoot() }.drawWithContent {
        val offset = backdrop.pageOrigin - origin
        translate(offset.x, offset.y) { drawLayer(backdrop.glass) }
        drawRect(surface)
        drawContent()
    }
}
