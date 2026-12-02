package app.lesson.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer

internal class ButtonLiftHost(val layer: GraphicsLayer) {
    var owner by mutableStateOf<Any?>(null)
        private set
    private var origin: (() -> Offset)? = null

    fun lift(id: Any, position: () -> Offset) {
        origin = position
        owner = id
    }

    fun release(id: Any) {
        if (owner === id) {
            owner = null
            origin = null
        }
    }

    fun position(): Offset = origin?.invoke() ?: Offset.Zero
}

internal val LocalButtonLiftHost = compositionLocalOf<ButtonLiftHost?> { null }

@Composable
internal fun ButtonLiftOverlay(content: @Composable () -> Unit) {
    val layer = rememberGraphicsLayer()
    val host = remember(layer) { ButtonLiftHost(layer) }
    CompositionLocalProvider(LocalButtonLiftHost provides host) {
        Box(Modifier.fillMaxSize().drawWithContent {
            drawContent()
            if (host.owner != null) {
                val at = host.position()
                translate(at.x, at.y) { drawLayer(layer) }
            }
        }) {
            content()
        }
    }
}
