package app.lesson.ui

import android.os.PowerManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import java.time.LocalDate
import kotlin.math.sin
import kotlin.random.Random

@Composable
internal fun BoxScope.SeasonalSnow(day: LocalDate, dark: Boolean) {
    if (day.year != 2026 || day.monthValue != 12 || day.dayOfMonth > 10 || LocalLessonReducedMotion.current) return
    if (LocalContext.current.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true) return
    var played by rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    val particles = remember { Random(42).let { random -> List(16) { FloatArray(4) { random.nextFloat() } } } }
    LaunchedEffect(Unit) {
        if (!played) {
            played = true
            progress.animateTo(1f, tween(2600, easing = LinearEasing))
        }
    }
    Canvas(Modifier.matchParentSize().clipToBounds()) {
        val t = progress.value
        val envelope = minOf(t * 8f, (1f - t) * 3f, 1f)
        if (envelope <= 0f) return@Canvas
        for ((x, y, seed, depth) in particles) {
            val vertical = y + t * (.14f + depth * .28f) - .2f
            val drift = sin((t + seed) * 4f) * size.width * .026f
            val ink = if (dark) Color(0xFFD7E4F4) else Color(0xFF5B7189)
            drawCircle(ink, radius = density * (.6f + depth * 1.1f),
                center = Offset(x * size.width + drift, vertical * size.height),
                alpha = envelope * (.13f + depth * .18f))
        }
    }
}
