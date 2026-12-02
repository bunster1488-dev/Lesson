package app.lesson.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private data class NoteThumbnailKey(val uri: String, val revision: Long)

private val thumbnailCache = object : LruCache<NoteThumbnailKey, Bitmap>(8 * 1024 * 1024) {
    override fun sizeOf(key: NoteThumbnailKey, value: Bitmap): Int = value.allocationByteCount
}
private val previewDecodeSlots = Semaphore(2)

@Composable
internal fun NotePhotoPreview(uri: String, modifier: Modifier = Modifier, thumbnailRevision: Long? = null) {
    val context = LocalContext.current
    // The editor loads the current image at full preview quality. Scrolling may reuse list thumbnails.
    val cacheKey = thumbnailRevision?.let { NoteThumbnailKey(uri, it) }
    val maxEdge = if (cacheKey == null) 1280 else 768
    val initial = remember(cacheKey) { cacheKey?.let(thumbnailCache::get) }
    val bitmap = produceState<Bitmap?>(initial, uri, cacheKey) {
        value = cacheKey?.let(thumbnailCache::get)
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                previewDecodeSlots.withPermit {
                    cacheKey?.let(thumbnailCache::get) ?: decodeNotePreview(context, uri, maxEdge)?.also { decoded ->
                        if (cacheKey != null) thumbnailCache.put(cacheKey, decoded)
                    }
                }
            }
        }
    }.value
    Box(
        modifier.clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainer),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap != null) {
            Image(bitmap.asImageBitmap(), contentDescription = "Photo note", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else Icon(Icons.Outlined.Image, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun decodeNotePreview(context: android.content.Context, rawUri: String, maxEdge: Int): Bitmap? = runCatching {
    val uri = Uri.parse(rawUri)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxEdge) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
}.getOrNull()
