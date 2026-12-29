package kz.naman.alkopoisk

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kz.naman.alkopoisk.core.About
import kz.naman.alkopoisk.core.Abouts
import kz.naman.alkopoisk.core.KaspiStore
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

fun siteLabel(store: String) = if (KaspiStore.sells(store)) "Открыть в Kaspi" else "Открыть на сайте $store"

/**
 * Фото крупно, под ним описание. [offers] — этот напиток в магазинах, первым тот, что открыли.
 * Нажатие на фото разворачивает его на весь экран, двойное нажатие и два пальца увеличивают.
 */
@Composable
fun PhotoViewer(
    offers: List<Offer>, image: String?, title: String, price: String, head: String, button: String, onButton: () -> Unit, onClose: () -> Unit, controls: (@Composable () -> Unit)? = null,
    favorite: (@Composable () -> Unit)? = null,
) = Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var full by rememberSaveable { mutableStateOf(false) }
    val about by produceState<About?>(null, offers.first().url) { value = withContext(Dispatchers.IO) { Abouts.load(offers) } }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onBackground) {
        Column(Modifier.safeDrawingPadding().padding(16.dp, 4.dp, 16.dp, 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(head, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                favorite?.invoke()
                IconButton(onClose) { Icon(Icons.Default.Close, "Закрыть фото") }
            }
            if (image != null) ZoomPhoto(image, Modifier.weight(1f).fillMaxWidth()) { full = !full }
            if (!full) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(title, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                            Text(price, Modifier.padding(top = 4.dp), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        }
                        if (controls != null) {
                            Spacer(Modifier.width(12.dp))
                            Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceVariant) { Box(Modifier.padding(6.dp)) { controls() } }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    val a = about
                    if (a == null) Text("Загружаю описание…", color = muted, fontSize = 15.sp) else {
                        a.facts.forEach { (k, v) ->
                            Row(Modifier.padding(vertical = 3.dp)) {
                                Text(k, Modifier.width(124.dp), color = muted, fontSize = 15.sp, lineHeight = 20.sp)
                                Text(v, Modifier.weight(1f), fontSize = 15.sp, lineHeight = 20.sp)
                            }
                        }
                        if (a.facts.isNotEmpty()) Spacer(Modifier.height(8.dp))
                        a.text.forEach { x ->
                            x.title?.let { Text(it, Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.primary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                            Text(x.text, Modifier.padding(bottom = 6.dp), fontSize = 15.sp, lineHeight = 22.sp)
                        }
                        a.source?.let { Text("Описание с сайта $it", Modifier.padding(top = 6.dp), color = muted, fontSize = 13.sp) }
                    }
                }
                Button(onButton, Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(16.dp)) { Text(button, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

/** Просмотр одного предложения; [all] — соседние, среди них ищем тот же напиток, если у магазина нет описания. */
@Composable
fun OfferViewer(o: Offer, image: String?, all: List<Offer>, open: (String) -> Unit, onClose: () -> Unit, product: kz.naman.alkopoisk.core.Product? = null, controls: @Composable () -> Unit) =
    PhotoViewer(remember(o.url) { Abouts.similar(o, all) }, image, o.title, money(o.price), o.store, siteLabel(o.store), { open(o.url) }, onClose, controls, favorite = { DrinkHeart(o, all, product) })

@Composable
private fun ZoomPhoto(url: String, modifier: Modifier, onTap: () -> Unit) {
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
        .pointerInput(Unit) { detectTapGestures(onTap = { onTap() }, onDoubleTap = { scale = if (scale > 1f) 1f else 2.5f; shift = Offset.Zero }) }
    ) {
        val m = Modifier.fillMaxSize().padding(12.dp).graphicsLayer { scaleX = scale; scaleY = scale; translationX = shift.x; translationY = shift.y }
        if (small) AsyncImage(url, null, m, contentScale = ContentScale.Fit) // миниатюра уже загружена, видна сразу
        if (!failed) AsyncImage(bigPhoto(url), "Фото крупно", m, contentScale = ContentScale.Fit, onSuccess = { small = false }, onError = { failed = true })
        if (small && !failed) CircularProgressIndicator(Modifier.align(Alignment.BottomEnd).padding(14.dp).size(22.dp), strokeWidth = 2.dp)
    }
}
