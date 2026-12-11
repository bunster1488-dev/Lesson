package app.lesson.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect as AndroidRect
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Rect
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import app.lesson.diary.DiaryOcr
import app.lesson.library.LocalDocumentText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private const val MaxImageSide = 2400
private const val MaxImageBytes = 24 * 1024 * 1024
internal const val MaxMathTranscript = 1200
internal val FullMathCrop = Rect(0f, 0f, 1f, 1f)

internal data class MathImagePreview(val bitmap: Bitmap, val pageCount: Int = 0)
internal data class MathImageTranscript(
    val expression: String, val latex: String = "", val alternatives: List<String> = emptyList(),
    val uncertain: Boolean = false,
)

internal object MathImageMedia {
    fun captureDirectory(context: Context) = File(context.cacheDir, "math-captures").apply { mkdirs() }

    fun fileUri(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    suspend fun load(
        context: Context, uri: Uri, pdfPage: Int?, maxPhotoSide: Int = MaxImageSide,
    ): MathImagePreview = withContext(Dispatchers.IO) {
        require(maxPhotoSide in 1..MaxImageSide)
        // Providers can return a pipe. Copy within a byte limit before decoding or opening a PDF.
        val temp = File.createTempFile("math-import-", if (pdfPage == null) ".img" else ".pdf", context.cacheDir)
        try {
            val max = if (pdfPage == null) MaxImageBytes else LocalDocumentText.MAX_PDF_BYTES
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var size = 0
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        size += read
                        require(size <= max)
                        output.write(buffer, 0, read)
                    }
                }
            } ?: error("Image source unavailable")
            currentCoroutineContext().ensureActive()
            if (pdfPage == null) MathImagePreview(decodePhoto(temp, maxPhotoSide)) else renderPage(temp, pdfPage)
        } finally {
            temp.delete()
        }
    }

    private fun renderPage(file: File, pageIndex: Int): MathImagePreview {
        val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = try {
            PdfRenderer(descriptor)
        } catch (failure: Exception) {
            descriptor.close()
            throw failure
        }
        return renderer.use { pdf ->
            require(pageIndex in 0 until pdf.pageCount)
            pdf.openPage(pageIndex).use { page ->
                val scale = MaxImageSide.toFloat() / maxOf(page.width, page.height)
                val bitmap = Bitmap.createBitmap(
                    (page.width * scale).roundToInt().coerceAtLeast(1),
                    (page.height * scale).roundToInt().coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                MathImagePreview(bitmap, pdf.pageCount)
            }
        }
    }

    private fun decodePhoto(file: File, maxSide: Int): Bitmap {
        if (Build.VERSION.SDK_INT >= 28) {
            return decodeModern(ImageDecoder.createSource(file), maxSide)
        }
        val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, info)
        require(info.outWidth > 0 && info.outHeight > 0)
        var sample = 1
        while (maxOf(info.outWidth, info.outHeight) / sample > maxSide) sample *= 2
        val image = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("Image decoding failed")
        val exif = runCatching { ExifInterface(file) }.getOrNull()
        return orientCapture(image, exif)
    }

    suspend fun capture(bytes: ByteArray): Bitmap = withContext(Dispatchers.Default) {
        require(bytes.size in 1..MaxImageBytes)
        if (Build.VERSION.SDK_INT >= 28) {
            decodeModern(ImageDecoder.createSource(ByteBuffer.wrap(bytes)), MaxImageSide)
        } else {
            val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, info)
            require(info.outWidth > 0 && info.outHeight > 0)
            val options = BitmapFactory.Options().apply {
                while (maxOf(info.outWidth, info.outHeight) / inSampleSize.coerceAtLeast(1) > MaxImageSide) {
                    inSampleSize = inSampleSize.coerceAtLeast(1) * 2
                }
            }
            val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: error("Camera image unavailable")
            val exif = runCatching { ExifInterface(ByteArrayInputStream(bytes)) }.getOrNull()
            orientCapture(image, exif)
        }
    }

    @RequiresApi(28)
    private fun decodeModern(source: ImageDecoder.Source, maxSide: Int): Bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            require(info.size.width > 0 && info.size.height > 0)
            val scale = minOf(1f, maxSide.toFloat() / maxOf(info.size.width, info.size.height))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSize(
                (info.size.width * scale).roundToInt().coerceAtLeast(1),
                (info.size.height * scale).roundToInt().coerceAtLeast(1),
            )
        }

    private fun orientCapture(image: Bitmap, exif: ExifInterface?): Bitmap {
        val matrix = Matrix().apply {
            if (exif?.isFlipped == true) postScale(-1f, 1f)
            postRotate(exif?.rotationDegrees?.toFloat() ?: 0f)
        }
        val oriented = Bitmap.createBitmap(image, 0, 0, image.width, image.height, matrix, true)
        if (oriented !== image) image.recycle()
        return oriented
    }

    suspend fun local(context: Context, bitmap: Bitmap, crop: Rect): MathImageTranscript = withContext(Dispatchers.Default) {
        val cropped = croppedBitmap(bitmap, crop)
        try {
            val local = DiaryOcr.recognize(context, cropped)
            val expression = DiaryOcr.merge(local.cyrillic, local.latin).trim().take(MaxMathTranscript)
            val alternatives = listOf(local.cyrillic, local.latin)
                .map { head -> head.joinToString("\n") { it.text }.trim().take(MaxMathTranscript) }
                .filter { it.isNotBlank() && it != expression }
                .distinct()
            MathImageTranscript(expression, alternatives = alternatives,
                uncertain = "[?]" in expression || alternatives.isNotEmpty())
        } finally {
            if (cropped !== bitmap) cropped.recycle()
        }
    }

    fun writeCrop(bitmap: Bitmap, crop: Rect, file: File) {
        val region = cropPixels(bitmap, crop)
        // Match the attachment pipeline's size to avoid halving large but readable equations.
        val scale = minOf(1f, 1600f / maxOf(region.width(), region.height()))
        val encoded = Bitmap.createBitmap(
            (region.width() * scale).roundToInt().coerceAtLeast(1),
            (region.height() * scale).roundToInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
        try {
            encoded.eraseColor(Color.WHITE)
            val destination = AndroidRect(0, 0, encoded.width, encoded.height)
            Canvas(encoded).drawBitmap(bitmap, region, destination, Paint(Paint.FILTER_BITMAP_FLAG))
            file.outputStream().use { check(encoded.compress(Bitmap.CompressFormat.JPEG, 92, it)) }
        } finally {
            encoded.recycle()
        }
    }

    private fun croppedBitmap(bitmap: Bitmap, crop: Rect): Bitmap {
        val region = cropPixels(bitmap, crop)
        return Bitmap.createBitmap(bitmap, region.left, region.top, region.width(), region.height())
    }

    private fun cropPixels(bitmap: Bitmap, crop: Rect): AndroidRect {
        val left = floor(crop.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
        val top = floor(crop.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
        val right = ceil(crop.right * bitmap.width).toInt().coerceIn(left + 1, bitmap.width)
        val bottom = ceil(crop.bottom * bitmap.height).toInt().coerceIn(top + 1, bitmap.height)
        return AndroidRect(left, top, right, bottom)
    }
}
