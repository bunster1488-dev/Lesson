package app.lesson.ai

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import android.util.Size
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size as DrawSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.lesson.ui.LessonButton
import app.lesson.ui.LessonIconButton
import app.lesson.ui.LessonTextButton
import app.lesson.ui.LocalWords
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val viewfinderRegion = Rect(.075f, .30f, .925f, .70f)

private data class MathCameraSpec(
    val id: String,
    val preview: Size,
    val still: Size,
    val sensorOrientation: Int,
    val frontFacing: Boolean,
    val continuousFocus: Boolean,
) {
    fun orientation(displayRotation: Int): Int {
        val degrees = when (displayRotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        return (sensorOrientation + (if (frontFacing) degrees else -degrees) + 360) % 360
    }

    fun ratio(size: Size, rotation: Int) =
        if (orientation(rotation) % 180 == 0) size.width.toFloat() / size.height else size.height.toFloat() / size.width
}

private fun selectMathCamera(manager: CameraManager): MathCameraSpec? =
    manager.cameraIdList.map { it to manager.getCameraCharacteristics(it) }
        .sortedBy { (_, info) -> info.get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_BACK }
        .firstNotNullOfOrNull { (id, info) ->
            val streams = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return@firstNotNullOfOrNull null
            val preview = streams.getOutputSizes(SurfaceHolder::class.java).orEmpty()
                .filter { it.width <= 1920 && it.height <= 1080 }
                .maxWithOrNull(compareBy<Size> { 4 * it.height == 3 * it.width }.thenBy { it.width.toLong() * it.height })
                ?: return@firstNotNullOfOrNull null
            val jpeg = streams.getOutputSizes(ImageFormat.JPEG).orEmpty().filter { maxOf(it.width, it.height) <= 4000 }
                .minWithOrNull(compareBy<Size> {
                    abs(it.width.toDouble() / it.height - preview.width.toDouble() / preview.height)
                }.thenByDescending { it.width.toLong() * it.height })
                ?: return@firstNotNullOfOrNull null
            MathCameraSpec(
                id, preview, jpeg,
                info.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0,
                info.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT,
                info.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.contains(
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                ) == true,
            )
        }

/** The smaller aspect ratio uses the central part of the wider camera output. */
internal fun mathCameraCrop(previewRatio: Float, imageRatio: Float): Rect {
    val width = minOf(1f, previewRatio / imageRatio)
    val height = minOf(1f, imageRatio / previewRatio)
    val dx = (1f - width) / 2f
    val dy = (1f - height) / 2f
    return Rect(
        dx + viewfinderRegion.left * width, dy + viewfinderRegion.top * height,
        dx + viewfinderRegion.right * width, dy + viewfinderRegion.bottom * height,
    )
}

private enum class CameraStage { STARTING, READY, CAPTURING, FAILED }

/** All lifecycle and camera transitions are serialized on the main looper. */
private class MathCameraSession(
    private val manager: CameraManager,
    private val spec: MathCameraSpec,
    private val captured: (ByteArray, Rect) -> Unit,
) : SurfaceHolder.Callback {
    private val callbacks = Handler(Looper.getMainLooper())
    private var holder: SurfaceHolder? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var resumed = false
    private var opening = false
    private var generation = 0
    private var captureRotation = Surface.ROTATION_0
    private val timeout = Runnable(::fail)
    var stage by mutableStateOf(CameraStage.STARTING)
        private set

    fun attach(view: SurfaceView) {
        holder?.removeCallback(this)
        holder = view.holder.apply {
            setFixedSize(spec.preview.width, spec.preview.height)
            addCallback(this@MathCameraSession)
        }
        start()
    }

    fun resume() { resumed = true; start() }

    fun pause() {
        resumed = false
        close()
        stage = CameraStage.STARTING
    }

    fun dispose() {
        pause()
        holder?.removeCallback(this)
        holder = null
    }

    override fun surfaceCreated(holder: SurfaceHolder) = start()
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = start()
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        close()
        if (stage != CameraStage.FAILED) stage = CameraStage.STARTING
    }

    private fun close() {
        generation++
        callbacks.removeCallbacks(timeout)
        opening = false
        session?.close()
        device?.close()
        reader?.close()
        session = null
        device = null
        reader = null
    }

    private fun fail() {
        close()
        stage = CameraStage.FAILED
    }

    fun retry() {
        stage = CameraStage.STARTING
        start()
    }

    @SuppressLint("MissingPermission")
    private fun start() {
        val surface = holder?.surface ?: return
        if (!resumed || !surface.isValid || opening || device != null || stage == CameraStage.FAILED) return
        val token = ++generation
        opening = true
        callbacks.postDelayed(timeout, 10_000)
        try {
            manager.openCamera(spec.id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (token != generation) {
                        camera.close()
                        return
                    }
                    opening = false
                    device = camera
                    configure(camera, surface, token)
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    if (token == generation) fail()
                }

                override fun onError(camera: CameraDevice, error: Int) = onDisconnected(camera)
            }, callbacks)
        } catch (_: Exception) { fail() }
    }

    @Suppress("DEPRECATION")
    private fun configure(camera: CameraDevice, preview: Surface, token: Int) {
        try {
            val photos = ImageReader.newInstance(spec.still.width, spec.still.height, ImageFormat.JPEG, 2)
            reader = photos
            photos.setOnImageAvailableListener({ input ->
                if (token == generation && stage == CameraStage.CAPTURING) receive(input)
            }, callbacks)
            camera.createCaptureSession(listOf(preview, photos.surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(configured: CameraCaptureSession) {
                    if (token != generation) {
                        configured.close()
                        return
                    }
                    session = configured
                    try {
                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(preview)
                            if (spec.continuousFocus) set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                        }
                        configured.setRepeatingRequest(request.build(), object : CameraCaptureSession.CaptureCallback() {
                            override fun onCaptureStarted(
                                session: CameraCaptureSession, request: CaptureRequest, timestamp: Long, frameNumber: Long,
                            ) {
                                if (token == generation && stage == CameraStage.STARTING) {
                                    callbacks.removeCallbacks(timeout)
                                    stage = CameraStage.READY
                                }
                            }
                        }, callbacks)
                    } catch (_: Exception) { fail() }
                }

                override fun onConfigureFailed(configured: CameraCaptureSession) {
                    configured.close()
                    if (token == generation) fail()
                }
            }, callbacks)
        } catch (_: Exception) { fail() }
    }

    fun takePhoto(rotation: Int) {
        val camera = device ?: return
        val active = session ?: return
        val photos = reader ?: return
        if (stage != CameraStage.READY) return
        stage = CameraStage.CAPTURING
        captureRotation = rotation
        val token = generation
        callbacks.postDelayed(timeout, 8_000)
        try {
            val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                addTarget(photos.surface)
                set(CaptureRequest.JPEG_ORIENTATION, spec.orientation(rotation))
                set(CaptureRequest.JPEG_QUALITY, 94.toByte())
                if (spec.continuousFocus) set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            }
            active.capture(request.build(), object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureFailed(session: CameraCaptureSession, request: CaptureRequest, failure: CaptureFailure) {
                    if (token == generation && stage == CameraStage.CAPTURING) fail()
                }
            }, callbacks)
        } catch (_: Exception) { fail() }
    }

    private fun receive(input: ImageReader) {
        val bytes = try {
            input.acquireNextImage()?.use { photo ->
                val data = photo.planes.single().buffer
                ByteArray(data.remaining().also { require(it in 1..(24 * 1024 * 1024)) }).also { data.get(it) }
            } ?: return
        } catch (_: Exception) {
            fail()
            return
        }
        val region = mathCameraCrop(spec.ratio(spec.preview, captureRotation), spec.ratio(spec.still, captureRotation))
        close()
        captured(bytes, region)
    }
}

@Composable
internal fun MathCameraCapture(
    permitted: Boolean,
    permissionPending: Boolean,
    onRequestPermission: () -> Unit,
    onClose: () -> Unit,
    onGallery: () -> Unit,
    onPhoto: (ByteArray, Rect) -> Unit,
) {
    val words = LocalWords.current
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(CameraManager::class.java) }
    val spec by produceState<Result<MathCameraSpec>?>(null, manager, permitted) {
        value = if (permitted) withContext(Dispatchers.IO) {
            runCatching { manager?.let(::selectMathCamera) ?: error("Camera unavailable") }
        } else null
    }
    val cameraSpec = spec?.getOrNull()
    val callback by rememberUpdatedState(onPhoto)
    val controller = remember(manager, cameraSpec) {
        if (manager != null && cameraSpec != null) MathCameraSession(manager, cameraSpec) { bytes, crop -> callback(bytes, crop) }
        else null
    }
    if (controller != null) {
        LifecycleResumeEffect(controller) {
            controller.resume()
            onPauseOrDispose { controller.pause() }
        }
        DisposableEffect(controller) { onDispose { controller.dispose() } }
    }
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val view = LocalView.current
        val configuration = LocalConfiguration.current
        val rotation = remember(view.display?.rotation, configuration) { view.display?.rotation ?: Surface.ROTATION_0 }
        val stage = controller?.stage
        BackHandler(onBack = onClose)
        Column(
            Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
                .safeDrawingPadding().testTag("lesscalc-live-camera"),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                LessonIconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, words.t("Back", "Назад", "Înapoi"))
                }
                Text(words.t("Scan an equation", "Сканировать задачу", "Scanează ecuația"), style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(start = 8.dp))
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (controller != null && cameraSpec != null && stage != CameraStage.FAILED) {
                    val ratio = cameraSpec.ratio(cameraSpec.preview, rotation)
                    val width = minOf(maxWidth, maxHeight * ratio)
                    Box(Modifier.size(width, width / ratio).background(Color.Black), contentAlignment = Alignment.Center) {
                        AndroidView(
                            factory = { context -> SurfaceView(context).also(controller::attach) },
                            modifier = Modifier.fillMaxSize(),
                        )
                        val accent = MaterialTheme.colorScheme.primary
                        Canvas(Modifier.fillMaxSize()) {
                            val selected = Rect(
                                size.width * viewfinderRegion.left, size.height * viewfinderRegion.top,
                                size.width * viewfinderRegion.right, size.height * viewfinderRegion.bottom,
                            )
                            val shade = Color.Black.copy(alpha = .43f)
                            drawRect(shade, size = DrawSize(size.width, selected.top))
                            drawRect(shade, Offset(0f, selected.bottom), DrawSize(size.width, size.height - selected.bottom))
                            drawRect(shade, Offset(0f, selected.top), DrawSize(selected.left, selected.height))
                            drawRect(shade, Offset(selected.right, selected.top), DrawSize(size.width - selected.right, selected.height))
                            drawRoundRect(accent, selected.topLeft, selected.size, CornerRadius(12.dp.toPx()), style = Stroke(2.dp.toPx()))
                        }
                    }
                } else {
                    Column(Modifier.padding(24.dp).widthIn(max = 380.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(when {
                            permissionPending -> words.t("Waiting for camera access…", "Ожидаем доступ к камере…", "Se așteaptă accesul la cameră…")
                            !permitted -> words.t("Open an image or allow access to use the scanner.",
                                "Выберите фото или разрешите доступ к камере.", "Alege o imagine sau permite accesul la cameră.")
                            stage == CameraStage.FAILED || spec?.isFailure == true -> words.t("Camera unavailable. You can scan a photo from the gallery.",
                                "Камера недоступна. Выберите фото из галереи.", "Camera nu este disponibilă. Poți scana o fotografie din galerie.")
                            else -> words.t("Opening camera…", "Открываем камеру…", "Se deschide camera…")
                        }, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        if (!permitted && !permissionPending) LessonTextButton(onClick = onRequestPermission) {
                            Text(words.t("Allow camera access", "Разрешить камеру", "Permite camera"))
                        }
                        if (stage == CameraStage.FAILED) LessonTextButton(onClick = { controller?.retry() }) {
                            Text(words.t("Try again", "Повторить", "Încearcă din nou"))
                        }
                    }
                }
            }
            Column(
                Modifier.align(Alignment.CenterHorizontally).widthIn(max = 480.dp).fillMaxWidth()
                    .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (stage == CameraStage.READY) Text(words.t("Fit the whole problem inside the frame.",
                    "Поместите задачу целиком в рамку.", "Încadrează problema în întregime."),
                    style = MaterialTheme.typography.bodyMedium)
                if (stage == CameraStage.STARTING || stage == CameraStage.CAPTURING) Text(
                    if (stage == CameraStage.CAPTURING) words.t("Capturing…", "Снимаем…", "Se face fotografia…")
                    else words.t("Opening camera…", "Открываем камеру…", "Se deschide camera…"),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium,
                )
                LessonButton(
                    onClick = { controller?.takePhoto(view.display?.rotation ?: rotation) },
                    enabled = stage == CameraStage.READY, modifier = Modifier.fillMaxWidth().testTag("lesscalc_camera_capture"),
                ) {
                    Icon(Icons.Outlined.CameraAlt, null, Modifier.padding(end = 8.dp))
                    Text(words.t("Capture and scan", "Снять и распознать", "Fotografiază și scanează"))
                }
                LessonTextButton(onClick = onGallery, enabled = stage != CameraStage.CAPTURING, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.PhotoLibrary, null, Modifier.padding(end = 8.dp))
                    Text(words.t("Choose a photo", "Выбрать фото", "Alege o fotografie"))
                }
            }
        }
    }
}
