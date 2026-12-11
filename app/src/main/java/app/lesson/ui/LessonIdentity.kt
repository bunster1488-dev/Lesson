package app.lesson.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal fun lessonTabShape(radius: Dp) = RoundedCornerShape(
    topStart = radius,
    topEnd = radius,
    bottomEnd = radius * .42f,
    bottomStart = radius,
)

@Composable
internal fun LessonExpansionArrow(expanded: Boolean, tint: Color = LocalContentColor.current) {
    val angle by animateFloatAsState(
        if (expanded) 180f else 0f,
        if (LocalLessonReducedMotion.current) snap() else tween(160),
        label = "lesson-expansion-arrow",
    )
    Icon(Icons.Outlined.ExpandMore, null, tint = tint,
        modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = angle })
}
