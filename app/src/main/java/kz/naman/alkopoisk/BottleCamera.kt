package kz.naman.alkopoisk

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import java.io.File

@Composable
internal fun BottleCamera(close: () -> Unit, gallery: () -> Unit, onPhoto: (File) -> Unit) {
    val context = LocalContext.current
    val permission = Manifest.permission.CAMERA
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) }
    var requested by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    LaunchedEffect(Unit) {
        if (!allowed && !requested) {
            requested = true
            ask.launch(permission)
        }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding(),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Поиск по фото", Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = close) { Text("Закрыть", color = Color.White) }
            }
            if (allowed) {
                CameraPreview(Modifier.weight(1f).fillMaxWidth(), onPhoto)
            } else {
                Column(Modifier.weight(1f).padding(24.dp), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Для съёмки разрешите доступ к камере в настройках AlkoGo.", color = Color.White)
                    TextButton(onClick = { ask.launch(permission) }) { Text("Разрешить доступ", color = Color(0xFFFFB86C)) }
                }
            }
            GalleryButton(gallery)
        }
    }
}

@Composable
internal fun GalleryButton(gallery: () -> Unit) {
    TextButton(onClick = gallery, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text("Выбрать из галереи", color = Color(0xFFFFC484))
    }
}

@Composable
private fun CameraPreview(modifier: Modifier, onPhoto: (File) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = ContextCompat.getMainExecutor(context)
    val preview = remember(context) {
        PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
    }
    val camera = remember(context) { LifecycleCameraController(context) }
    var ready by remember { mutableStateOf(false) }
    var taking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val active = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val deliver by rememberUpdatedState(onPhoto)
    DisposableEffect(owner, camera, preview) {
        active.set(true)
        val observer = Observer<PreviewView.StreamState> { state ->
            ready = state == PreviewView.StreamState.STREAMING
            if (ready) error = ""
        }
        preview.previewStreamState.observe(owner, observer)
        try {
            camera.setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            preview.controller = camera
            camera.bindToLifecycle(owner)
        } catch (_: Exception) { error = "Камера недоступна. Выберите фото из галереи." }
        onDispose {
            active.set(false)
            preview.previewStreamState.removeObserver(observer)
            preview.controller = null
            camera.unbind()
        }
    }
    LaunchedEffect(ready) {
        if (!ready) {
            delay(6000)
            if (!ready) error = "Камера недоступна. Выберите фото из галереи."
        }
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
            if (!ready && error.isEmpty()) CircularProgressIndicator(color = Color.White)
        }
        Text(error.ifEmpty { "Наведите камеру на этикетку или штрихкод" },
            Modifier.padding(12.dp), color = Color.White, style = MaterialTheme.typography.bodyMedium)
        Button(enabled = ready && !taking, modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp).heightIn(min = 54.dp),
            onClick = {
                taking = true
                val file = File(context.cacheDir, "bottle-" + java.util.UUID.randomUUID() + ".jpg")
                fun failed() {
                    file.delete()
                    if (active.get()) {
                        taking = false
                        error = "Снимок не получился. Попробуйте ещё раз."
                    }
                }
                try {
                    camera.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), executor,
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(result: ImageCapture.OutputFileResults) {
                                if (active.get()) deliver(file) else file.delete()
                            }
                            override fun onError(exception: ImageCaptureException) = failed()
                        })
                } catch (_: Exception) { failed() }
            }) { Text(if (taking) "Снимаю…" else "Сфотографировать") }
    }
}
