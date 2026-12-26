package kz.naman.alkopoisk

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kz.naman.alkopoisk.core.Magnum
import kz.naman.alkopoisk.core.Offer

/** То же фото в большом размере: у каждого магазина своё правило, как из миниатюры получить оригинал. */
fun bigPhoto(url: String): String = when {
    "insales-shop.ru/" in url -> url.replace(Regex("/(?:compact|thumb|small|medium|large)_(?=[^/]*$)"), "/")
    "elitclub.kz/" in url -> url.replace("/images/small/", "/images/")
    "cdn-kaspi.kz/" in url -> url.replace(Regex("format=preview-\\w+"), "format=gallery-large")
    "coffeemag.kz/image/cache/" in url -> url.replace("/image/cache/", "/image/").replace(Regex("-\\d+x\\d+(?=\\.\\w+$)"), "")
    "images.satu.kz/" in url -> url.replace(Regex("_w\\d+_h\\d+_"), "_")
    else -> url
}

fun siteLabel(store: String) = if (store == Magnum.name) "Открыть в Kaspi" else "Открыть на сайте $store"

/** Фото на весь экран: увеличивается двумя пальцами или двойным нажатием. На сайт ведёт отдельная кнопка. */
@Composable
fun PhotoViewer(o: Offer, image: String?, open: (String) -> Unit, onClose: () -> Unit, controls: @Composable () -> Unit) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
        Column(Modifier.safeDrawingPadding().padding(16.dp, 4.dp, 16.dp, 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(o.store, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                IconButton(onClose) { Icon(Icons.Default.Close, "Закрыть фото") }
            }
            if (image == null) Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { Text("У магазина нет фото", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else ZoomPhoto(image, Modifier.weight(1f).fillMaxWidth())
            Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(o.title, fontSize = 16.sp, lineHeight = 21.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Text(money(o.price), Modifier.padding(top = 4.dp), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(12.dp))
                Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceVariant) { Box(Modifier.padding(6.dp)) { controls() } }
            }
            Button({ open(o.url) }, Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp)) {
                Text(siteLabel(o.store), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ZoomPhoto(url: String, modifier: Modifier) {
    var scale by remember { mutableFloatStateOf(1f) }
    var shift by remember { mutableStateOf(Offset.Zero) }
    var small by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    Box(modifier.clip(RoundedCornerShape(20.dp)).background(Color.White)
        .pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, _ ->
                scale = (scale * zoom).coerceIn(1f, 5f)
                val x = size.width * (scale - 1) / 2; val y = size.height * (scale - 1) / 2 // дальше края не сдвинуть
                shift = Offset((shift.x + pan.x).coerceIn(-x, x), (shift.y + pan.y).coerceIn(-y, y))
            }
        }
        .pointerInput(Unit) { detectTapGestures(onDoubleTap = { scale = if (scale > 1f) 1f else 2.5f; shift = Offset.Zero }) }
    ) {
        val m = Modifier.fillMaxSize().padding(12.dp).graphicsLayer { scaleX = scale; scaleY = scale; translationX = shift.x; translationY = shift.y }
        if (small) AsyncImage(url, null, m, contentScale = ContentScale.Fit) // миниатюра уже загружена, видна сразу
        if (!failed) AsyncImage(bigPhoto(url), "Фото крупно", m, contentScale = ContentScale.Fit, onSuccess = { small = false }, onError = { failed = true })
        if (small && !failed) CircularProgressIndicator(Modifier.align(Alignment.BottomEnd).padding(14.dp).size(22.dp), strokeWidth = 2.dp)
    }
}
