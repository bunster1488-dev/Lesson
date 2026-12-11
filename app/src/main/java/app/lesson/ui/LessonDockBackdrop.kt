package app.lesson.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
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
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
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

/** Draw the page once and record the blur levels from the same bottom strip. */
@Composable
internal fun Modifier.lessonDockBackdrop(backdrop: DockBackdrop?): Modifier {
    if (backdrop == null) return this

    val navigationInset = WindowInsets.navigationBars.getBottom(LocalDensity.current)
    val page = rememberGraphicsLayer()
    val sample = rememberGraphicsLayer()
    val soft = rememberGraphicsLayer()
    val bottom = rememberGraphicsLayer()
    val edge = rememberGraphicsLayer()
    val strong = backdrop.glass
    return onGloballyPositioned { backdrop.pageOrigin = it.positionInRoot() }.drawWithCache {
        val width = size.width.roundToInt().coerceAtLeast(1)
        val height = size.height.roundToInt().coerceAtLeast(1)
        val fadeHeight = (88.dp.toPx() + navigationInset).coerceAtMost(height.toFloat())
        val fadeTop = height - fadeHeight
        val sampleTop = (fadeTop - 60.dp.toPx()).coerceAtLeast(0f).roundToInt()
        // The dock is a small, already defocused region. Blur at quarter resolution to
        // avoid re-filtering a large full-resolution surface during every list frame.
        val downsample = 4
        val sampleSize = IntSize((width + 1) / downsample, (height - sampleTop + 1) / downsample)
        val sampleScale = 1f / downsample
        val maskStart = (fadeTop - sampleTop) * sampleScale
        val maskEnd = (size.height - sampleTop) * sampleScale
        val fadeBounds = Rect(0f, maskStart, sampleSize.width.toFloat(), maskEnd)
        val paint = Paint()

        val softMask = Brush.verticalGradient(
            0f to Color.Transparent,
            .30f to Color.White.copy(alpha = .15f),
            .54f to Color.White.copy(alpha = .68f),
            .72f to Color.White,
            1f to Color.White,
            startY = maskStart,
            endY = maskEnd,
        )
        val bottomMask = Brush.verticalGradient(
            0f to Color.Transparent,
            .39f to Color.Transparent,
            .69f to Color.White.copy(alpha = .52f),
            .88f to Color.White,
            1f to Color.White,
            startY = maskStart,
            endY = maskEnd,
        )
        fun prepareBlur(layer: GraphicsLayer, radius: Float) {
            layer.renderEffect = BlurEffect(radius * sampleScale, radius * sampleScale, TileMode.Clamp)
        }
        fun enlarge(layer: GraphicsLayer) {
            layer.pivotOffset = Offset.Zero
            layer.scaleX = downsample.toFloat()
            layer.scaleY = downsample.toFloat()
            layer.topLeft = IntOffset(0, sampleTop)
        }
        prepareBlur(soft, 6.dp.toPx())
        prepareBlur(bottom, 16.dp.toPx())
        prepareBlur(strong, 27.dp.toPx())
        enlarge(strong)
        enlarge(edge)
        edge.compositingStrategy = CompositingStrategy.Offscreen

        var blurLayersRecorded = false
        onDrawWithContent {
            page.record { this@onDrawWithContent.drawContent() }
            drawLayer(page)

            if (!blurLayersRecorded) {
                // The recorded layers reference the live page layer. Rebuild the masks
                // and sampling transforms only when the drawing area changes.
                sample.record(size = sampleSize) {
                    scale(sampleScale, sampleScale, pivot = Offset.Zero) {
                        translate(top = -sampleTop.toFloat()) { drawLayer(page) }
                    }
                }
                soft.record(size = sampleSize) { drawLayer(sample) }
                bottom.record(size = sampleSize) { drawLayer(sample) }
                strong.record(size = sampleSize) { drawLayer(sample) }

                edge.record(size = sampleSize) {
                    drawIntoCanvas { canvas ->
                        canvas.saveLayer(fadeBounds, paint)
                        drawLayer(soft)
                        drawRect(softMask, blendMode = BlendMode.DstIn)
                        canvas.restore()

                        // Fully replace the page near the system gesture bar, so sharp text
                        // cannot show through with a blurred halo around it.
                        canvas.saveLayer(fadeBounds, paint)
                        drawLayer(bottom)
                        drawRect(bottomMask, blendMode = BlendMode.DstIn)
                        canvas.restore()
                    }
                }
                blurLayersRecorded = true
            }
            drawLayer(edge)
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
