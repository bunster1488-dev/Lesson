@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.lesson.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp

@Composable
internal fun Modifier.graphiteHeader(): Modifier {
    val scheme = MaterialTheme.colorScheme
    return drawWithCache {
        val rim = 1.dp.toPx()
        val surface = Brush.verticalGradient(
            0f to scheme.background,
            .30f to scheme.surfaceContainerHigh,
            .75f to scheme.surface,
            1f to scheme.background,
        )
        val edge = Brush.horizontalGradient(
            0f to Color.Transparent,
            .35f to scheme.outlineVariant.copy(alpha = .65f),
            .65f to scheme.outlineVariant.copy(alpha = .65f),
            1f to Color.Transparent,
        )
        onDrawBehind {
            drawRect(surface)
            drawRect(edge, topLeft = Offset(0f, size.height - rim), size = Size(size.width, rim))
        }
    }
}

@Composable
internal fun LessonHeader(title: String, navigationIcon: @Composable () -> Unit) {
    TopAppBar(
        title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge) },
        navigationIcon = navigationIcon,
        modifier = Modifier.graphiteHeader(),
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
    )
}
