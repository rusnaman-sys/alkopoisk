package kz.naman.alkopoisk

import android.content.Context
import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

// Separate from app.xml so backups never transfer this installation's first launch.
@Suppress("DEPRECATION")
internal fun claimIntro(context: Context): Boolean {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    return claimIntro(context, info.firstInstallTime, info.lastUpdateTime)
}

@Synchronized
internal fun claimIntro(context: Context, installed: Long, updated: Long): Boolean {
    val prefs = context.getSharedPreferences("intro_install", Context.MODE_PRIVATE)
    if (prefs.getBoolean("opened", false)) return false
    // Claim on entry, including when the app is closed halfway through playback.
    prefs.edit().putBoolean("opened", true).apply()
    return installed == updated
}

@Composable
internal fun IntroPlayer(done: () -> Unit) {
    BackHandler(onBack = done)
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = remember(context) { VideoView(context) }
    var prepared by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var foreground by remember { mutableStateOf(false) }
    var position by remember { mutableIntStateOf(0) }
    val finish by rememberUpdatedState(done)

    DisposableEffect(view, lifecycle) {
        view.setOnCompletionListener { finish() }
        view.setOnErrorListener { _, _, _ -> finish(); true }
        view.setOnPreparedListener {
            prepared = true
            if (position > 0) view.seekTo(position)
            if (foreground && !paused) view.start()
        }
        var stopped = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    foreground = true
                    if (prepared && !paused) view.start()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    foreground = false
                    if (prepared) {
                        position = view.currentPosition.coerceAtLeast(0)
                        view.pause()
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    prepared = false
                    stopped = true
                    view.suspend()
                }
                Lifecycle.Event.ON_START -> if (stopped) {
                    stopped = false
                    view.resume()
                }
                else -> Unit
            }
        }
        view.setVideoURI(Uri.parse("android.resource://" + context.packageName + "/" + R.raw.alkogo_intro))
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            view.setOnCompletionListener(null)
            view.setOnErrorListener(null)
            view.setOnPreparedListener(null)
            view.stopPlayback()
        }
    }
    LaunchedEffect(prepared, foreground) {
        if (!prepared && foreground) {
            delay(8000)
            finish()
        }
    }
    Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            AndroidView(factory = { view }, modifier = Modifier.aspectRatio(9f / 16f))
            if (!prepared) CircularProgressIndicator(color = Color.White)
        }
        Row(Modifier.fillMaxWidth().padding(16.dp, 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = prepared, onClick = {
                paused = !paused
                if (paused) view.pause() else view.start()
            }) { Text(if (paused) "Продолжить" else "Пауза", color = Color.White) }
            Button(onClick = done) { Text("Пропустить") }
        }
    }
}
