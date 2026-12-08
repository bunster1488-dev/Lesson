@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.lesson.ai

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import app.lesson.ui.LocalLessonReducedMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ChatImageGallery(images: List<ChatImageAttachment>) {
    if (images.isEmpty()) return
    var open by remember(images) { mutableIntStateOf(-1) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(images, key = { _, image -> image.imageId }) { index, image ->
            Card(Modifier.fillParentMaxWidth(if (images.size == 1) 1f else .72f).clickable {
                focus.clearFocus()
                keyboard?.hide()
                open = index
            }) {
                Column {
                    RemotePicture(image.thumbnailUrl, image.altText, Modifier.fillMaxWidth().height(138.dp), preview = true)
                    Text(image.altText, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), maxLines = 2)
                    Text(image.sourceName, Modifier.padding(start = 8.dp, bottom = 6.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
    if (open in images.indices) LessonImageViewer(images[open], open, images.size, { open = it }, { open = -1 })
}

@Composable
private fun LessonImageViewer(item: ChatImageAttachment, index: Int, total: Int, onIndex: (Int) -> Unit, close: () -> Unit) {
    val w = LocalWords.current
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var saved by remember(item.imageId) { mutableStateOf<Boolean?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(item.mimeType)) { uri ->
        if (uri != null) scope.launch {
            saved = try {
                LessonImageSearch.saveOriginal(item, context.contentResolver, uri)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
        }
    }

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        RespectViewerMotion()
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(item.altText, Modifier.weight(1f).padding(8.dp), maxLines = 2,
                        style = MaterialTheme.typography.titleMedium)
                    LessonTextButton(onClick = close) { Text(w.t("Close", "Закрыть", "Închide")) }
                }
                LessonPictureViewport(item.imageId, item.altText, Modifier.weight(1f).fillMaxWidth()) { transform ->
                    RemotePicture(item.originalUrl ?: item.thumbnailUrl, item.altText, Modifier.fillMaxSize(),
                        imageModifier = transform, announceImage = false, preview = item.originalUrl == null,
                        fallback = item.thumbnailUrl, markThumbnail = item.originalUrl == null)
                }
                Text(listOf(item.sourceName, item.creator, item.license).filter { it.isNotBlank() }.joinToString(" · "),
                    Modifier.padding(8.dp), style = MaterialTheme.typography.labelMedium)
                saved?.let { ok ->
                    Text(if (ok) w.t("Image saved", "Изображение сохранено", "Imagine salvată")
                    else w.t("Original could not be saved", "Не удалось сохранить оригинал", "Originalul nu a putut fi salvat"))
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (total > 1) {
                        LessonTextButton(enabled = index > 0, onClick = { onIndex(index - 1) }) { Text(w.t("Previous", "Назад", "Anterioară")) }
                        LessonTextButton(enabled = index + 1 < total, onClick = { onIndex(index + 1) }) { Text(w.t("Next", "Дальше", "Următoarea")) }
                    }
                    LessonTextButton(onClick = { runCatching { uriHandler.openUri(item.sourcePageUrl) } }) {
                        Text(w.t("Source", "Источник", "Sursă"))
                    }
                    if (item.originalUrl != null) LessonTextButton(onClick = {
                        val ext = when (item.mimeType) { "image/png" -> "png"; "image/webp" -> "webp"; "image/gif" -> "gif"; else -> "jpg" }
                        save.launch("Wikimedia-${item.imageId}.$ext")
                    }) { Text(w.t("Save original", "Сохранить оригинал", "Salvează originalul")) }
                }
            }
        }
    }
}

@Composable
private fun LessonPictureViewport(imageKey: Any, imageLabel: String, modifier: Modifier, picture: @Composable (Modifier) -> Unit) {
    val w = LocalWords.current
    var zoom by remember(imageKey) { mutableStateOf(1f) }
    var pan by remember(imageKey) { mutableStateOf(Offset.Zero) }
    Box(modifier.clipToBounds().semantics(mergeDescendants = true) {
        contentDescription = imageLabel
        customActions = listOf(
            CustomAccessibilityAction(w.t("Zoom in", "Приблизить", "Mărește")) {
                zoom = (zoom + 0.75f).coerceAtMost(4f); true
            },
            CustomAccessibilityAction(w.t("Reset zoom", "Сбросить масштаб", "Resetează zoomul")) {
                zoom = 1f; pan = Offset.Zero; true
            },
        )
    }.pointerInput(imageKey) {
        detectTapGestures(onDoubleTap = {
            zoom = if (zoom > 1f) 1f else 2.5f
            pan = Offset.Zero
        })
    }.pointerInput(imageKey) {
        detectTransformGestures { _, movement, scale, _ ->
            if (scale.isFinite()) zoom = (zoom * scale).coerceIn(1f, 4f)
            val limitX = size.width * (zoom - 1f) / 2
            val limitY = size.height * (zoom - 1f) / 2
            pan = Offset((pan.x + movement.x).coerceIn(-limitX, limitX), (pan.y + movement.y).coerceIn(-limitY, limitY))
        }
    }, contentAlignment = Alignment.Center) {
        picture(Modifier.fillMaxSize().graphicsLayer {
            scaleX = zoom
            scaleY = zoom
            translationX = pan.x
            translationY = pan.y
        })
    }
}

@Composable
internal fun LocalLessonImageViewer(uri: Uri, title: String, pdfPage: Int? = null, close: () -> Unit) {
    val context = LocalContext.current
    val w = LocalWords.current
    val result by produceState<Result<Bitmap>?>(null, uri, pdfPage) {
        value = try {
            Result.success(MathImageMedia.load(context, uri, pdfPage).bitmap)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        RespectViewerMotion()
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f).padding(8.dp), style = MaterialTheme.typography.titleMedium)
                    LessonTextButton(onClick = close) { Text(w.t("Close", "Закрыть", "Închide")) }
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val bitmap = result?.getOrNull()
                    when {
                        bitmap != null -> LessonPictureViewport(uri, title, Modifier.fillMaxSize()) { transform ->
                            Image(bitmap.asImageBitmap(), null, transform, contentScale = ContentScale.Fit)
                        }
                        result == null -> ViewerLoading()
                        else -> Text(w.t("Image unavailable", "Изображение недоступно", "Imagine indisponibilă"))
                    }
                }
            }
        }
    }
}

@Composable
private fun RespectViewerMotion() {
    val reduced = LocalLessonReducedMotion.current
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    val originalAnimation = remember(window) { window?.attributes?.windowAnimations ?: 0 }
    SideEffect { window?.setWindowAnimations(if (reduced) 0 else originalAnimation) }
}

private data class PictureResult(val bitmap: Bitmap?, val usedFallback: Boolean)

@Composable
private fun RemotePicture(url: String, label: String, modifier: Modifier, preview: Boolean, fallback: String? = null,
                          imageModifier: Modifier = Modifier.fillMaxSize(), markThumbnail: Boolean = false,
                          announceImage: Boolean = true) {
    val w = LocalWords.current
    val result by produceState<PictureResult?>(null, url, preview) {
        value = null
        value = try {
            PictureResult(LessonImageSearch.bitmap(url, preview), false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            val available = if (!preview && fallback != null && fallback != url) try {
                LessonImageSearch.bitmap(fallback, true)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } else null
            PictureResult(available, available != null)
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val picture = result
        when {
            picture == null -> ViewerLoading()
            picture.bitmap == null -> Text(w.t("Image unavailable", "Изображение недоступно", "Imagine indisponibilă"))
            else -> {
                Image(picture.bitmap.asImageBitmap(), label.takeIf { announceImage }, imageModifier, contentScale = ContentScale.Fit)
                if (picture.usedFallback || markThumbnail) Surface(Modifier.align(Alignment.BottomCenter)) {
                    Text(w.t("Preview", "Миниатюра", "Previzualizare"), Modifier.padding(6.dp))
                }
            }
        }
    }
}

@Composable
private fun ViewerLoading() {
    val w = LocalWords.current
    if (LocalLessonReducedMotion.current) Text(w.t("Loading image…", "Загрузка изображения…", "Se încarcă imaginea…"))
    else CircularProgressIndicator()
}
