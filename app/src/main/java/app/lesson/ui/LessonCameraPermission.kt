package app.lesson.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

@Composable
internal fun rememberLessonCameraRequest(onGranted: () -> Unit, onDenied: () -> Unit): () -> Unit {
    val context = LocalContext.current
    var pending by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pending = false
        if (granted) onGranted() else onDenied()
    }
    return {
        if (!pending) {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                onGranted()
            } else {
                pending = true
                request.launch(Manifest.permission.CAMERA)
            }
        }
    }
}

internal fun Words.cameraPermissionDenied() = t(
    "Camera access was denied. You can choose an existing photo.",
    "Доступ к камере не предоставлен. Можно выбрать готовое фото.",
    "Accesul la cameră nu a fost acordat. Poți alege o fotografie existentă.",
)
