@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.lesson.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.style.TextOverflow

@Composable
internal fun LessonHeader(title: String, navigationIcon: @Composable () -> Unit) {
    val background = MaterialTheme.colorScheme.background
    TopAppBar(
        title = { Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge) },
        navigationIcon = navigationIcon,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = background,
            scrolledContainerColor = background,
        ),
    )
}
