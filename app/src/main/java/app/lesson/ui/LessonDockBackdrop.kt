package app.lesson.ui

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Draw the page once, then sample only its bottom strip before drawing the dock above it. */
@Composable
internal fun Modifier.lessonDockBackdrop(enabled: Boolean): Modifier {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return this

    val page = rememberGraphicsLayer()
    val soft = rememberGraphicsLayer()
    val strong = rememberGraphicsLayer()
    return drawWithCache {
        val width = size.width.roundToInt().coerceAtLeast(1)
        val height = size.height.roundToInt().coerceAtLeast(1)
        val fadeHeight = 122.dp.toPx().coerceAtMost(height.toFloat())
        val fadeTop = height - fadeHeight
        val sampleTop = (fadeTop - 60.dp.toPx()).coerceAtLeast(0f).roundToInt()
        val sampleSize = IntSize(width, (height - sampleTop).coerceAtLeast(1))
        val fadeBounds = Rect(0f, fadeTop, size.width, size.height)
        val paint = Paint()

        val softMask = Brush.verticalGradient(
            0f to Color.Transparent,
            .24f to Color.White.copy(alpha = .25f),
            .55f to Color.White.copy(alpha = .82f),
            .79f to Color.White,
            startY = fadeTop,
            endY = size.height,
        )
        val strongMask = Brush.verticalGradient(
            0f to Color.Transparent,
            .19f to Color.Transparent,
            .48f to Color.White.copy(alpha = .58f),
            .73f to Color.White.copy(alpha = .94f),
            1f to Color.White,
            startY = fadeTop,
            endY = size.height,
        )
        val softRadius = 6.dp.toPx()
        val strongRadius = 24.dp.toPx()
        soft.renderEffect = BlurEffect(softRadius, softRadius, TileMode.Clamp)
        strong.renderEffect = BlurEffect(strongRadius, strongRadius, TileMode.Clamp)

        onDrawWithContent {
            page.record { this@onDrawWithContent.drawContent() }
            drawLayer(page)

            soft.record(size = sampleSize) {
                translate(top = -sampleTop.toFloat()) { drawLayer(page) }
            }
            strong.record(size = sampleSize) { drawLayer(soft) }

            drawIntoCanvas { canvas ->
                canvas.saveLayer(fadeBounds, paint)
                translate(top = sampleTop.toFloat()) { drawLayer(soft) }
                drawRect(softMask, blendMode = BlendMode.DstIn)
                canvas.restore()

                canvas.saveLayer(fadeBounds, paint)
                translate(top = sampleTop.toFloat()) { drawLayer(strong) }
                drawRect(strongMask, blendMode = BlendMode.DstIn)
                canvas.restore()
            }
        }
    }
}
