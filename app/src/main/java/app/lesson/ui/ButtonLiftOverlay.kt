package app.lesson.ui

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalView

internal class ButtonLiftHost(val layer: GraphicsLayer, val windowView: android.view.View) {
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
    val view = LocalView.current
    val host = remember(layer, view) { ButtonLiftHost(layer, view) }
    CompositionLocalProvider(LocalButtonLiftHost provides host) {
        Box(Modifier.fillMaxSize()) {
            content()
            Canvas(Modifier.matchParentSize().zIndex(1000f)) {
                if (host.owner != null) {
                    val at = host.position()
                    translate(at.x, at.y) { drawLayer(layer) }
                }
            }
        }
    }
}
