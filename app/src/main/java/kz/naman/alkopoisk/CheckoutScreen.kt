package kz.naman.alkopoisk

import android.annotation.SuppressLint
import android.content.Intent
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

/** Как оформить заказ в магазине: [home] — откуда собирать корзину, [cart] — её страница; null — корзина открывается кнопкой. */
data class Checkout(val home: String, val cart: String?) {
    companion object {
        private val all = mapOf(
            "XO" to Checkout("https://newxo.kz/", "https://newxo.kz/cart_items"),
            "AlmaWine" to Checkout("https://almawine.kz/", "https://almawine.kz/basket/"),
            "Elitalco" to Checkout("https://newelitalco.kz/", "https://newelitalco.kz/ru/basket.php"),
            "Lux Alco" to Checkout("https://luxalcomarket.kz/", "https://luxalcomarket.kz/cart"),
            "Alcomag" to Checkout("https://alcomag.kz/", "https://alcomag.kz/basket"),
            "Champagne" to Checkout("https://champagne.kz/", "https://champagne.kz/cart"),
            "Coffeemag" to Checkout("https://coffeemag.kz/", "https://coffeemag.kz/index.php?route=checkout/cart"),
            "Coffee Hub" to Checkout("https://coffeehub.kz/", null),
            "Royal Farfor" to Checkout("https://royal-farfor.kz/", null),
        )
        fun of(store: String): Checkout? = all[store]

        fun items(l: List<CartItem>): String = JSONArray(l.map { JSONObject().put("url", it.url).put("qty", it.qty) }).toString()
    }
}

/** Что ответил сборщик cart.js. */
data class FillResult(val ok: Set<String>, val bad: Set<String>, val error: String?) {
    companion object {
        /** evaluateJavascript отдаёт строку в кавычках, внутри неё JSON; null — сборщик ещё работает. */
        fun parse(raw: String?): FillResult? {
            val s = raw?.let { runCatching { JSONTokener(it).nextValue() }.getOrNull() } as? String ?: return null
            val o = JSONObject(s)
            fun set(k: String) = o.getJSONArray(k).let { a -> (0 until a.length()).map(a::getString).toSet() }
            return FillResult(set("ok"), set("bad"), if (o.isNull("error")) null else o.getString("error"))
        }
    }
}

internal suspend fun WebView.js(code: String): String? = suspendCancellableCoroutine { c -> evaluateJavascript(code) { if (c.isActive) c.resume(it) } }

/** Ждём, пока страница нужного сайта прочитана целиком; картинки и счётчики не ждём. */
private suspend fun WebView.ready(home: String): Boolean = withTimeoutOrNull(45_000) {
    val host = android.net.Uri.parse(home).host!!.removePrefix("www.")
    while (js("document.readyState!=='loading'&&location.hostname.endsWith('$host')&&!!document.body") != "true") delay(400)
    true
} == true

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CheckoutScreen(store: String, items: List<CartItem>, onClose: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val target = remember { Checkout.of(store)!! }
    val list = remember { items } // список на момент нажатия
    var busy by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val web = remember {
        WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true) // без этого не работают окна оплаты
            webViewClient = object : WebViewClient() {
                /** Телефон, WhatsApp и приложения банков открываем снаружи. */
                override fun shouldOverrideUrlLoading(view: WebView, r: WebResourceRequest): Boolean {
                    if (r.url.scheme == "https" || r.url.scheme == "http") return false
                    runCatching {
                        val i = Intent.parseUri(r.url.toString(), Intent.URI_INTENT_SCHEME).addCategory(Intent.CATEGORY_BROWSABLE)
                        i.component = null; i.selector = null
                        ctx.startActivity(i)
                    }
                    return true
                }
                override fun onReceivedError(view: WebView, r: WebResourceRequest, e: WebResourceError) { if (r.isForMainFrame) failed = true }
            }
        }
    }
    DisposableEffect(Unit) { onDispose { CookieManager.getInstance().flush(); web.destroy() } }

    LaunchedEffect(attempt) {
        busy = true; note = null; failed = false
        web.loadUrl(target.home)
        val script = ctx.assets.open("cart.js").bufferedReader().readText()
        val res = if (!web.ready(target.home) || failed) null else {
            delay(700)
            web.js("window.__alko=null;$script;alkoFill(${Checkout.items(list)});0")
            withTimeoutOrNull(120_000) {
                var r: FillResult? = null
                while (r == null) { delay(400); r = FillResult.parse(web.js("window.__alko")) }
                r
            }
        }
        val missed = list.filter { it.url !in res?.ok.orEmpty() }
        note = when {
            res == null -> "Сайт магазина не ответил. Попробуй ещё раз."
            res.error != null || res.ok.isEmpty() -> "Не получилось собрать корзину на сайте. Попробуй ещё раз или добавь вручную."
            missed.isNotEmpty() -> "Не добавилось, добавь вручную: " + missed.joinToString("; ") { "${it.offer.title}, ${it.qty} шт." }
            else -> "Всё в корзине магазина. По нашим ценам ${money(list.sumOf { it.sum })}, сверь сумму перед оплатой."
        }
        failed = res == null || res.error != null || res.ok.isEmpty()
        if (target.cart != null) web.loadUrl(target.cart) else if (res != null) {
            web.reload(); delay(1500); web.ready(target.home); delay(2500)
            web.js("$script;alkoOpen();0")
        }
        web.clearHistory()
        busy = false
    }

    BackHandler { if (!busy && web.canGoBack()) web.goBack() else ask = true }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(store, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            IconButton({ ask = true }) { Icon(Icons.Default.Close, "Закрыть магазин") }
        }
        note?.let {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(it, Modifier.weight(1f).heightIn(max = 120.dp), fontSize = 13.sp)
                TextButton({ if (failed) attempt++ else note = null }) { Text(if (failed) "Повторить" else "Понятно") }
            }
        }
        Box(Modifier.weight(1f)) {
            AndroidView({ web }, Modifier.fillMaxSize())
            if (busy) Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Spacer(Modifier.height(20.dp))
                Text("Собираю корзину в $store…", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Text("${plural(list.size, "позиция", "позиции", "позиций")}, это займёт несколько секунд", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
    }
    if (ask) AlertDialog(
        { ask = false }, { TextButton({ onClose(true) }) { Text("Да, убрать из списка") } },
        dismissButton = { TextButton({ onClose(false) }) { Text("Нет, оставить") } },
        title = { Text("Заказ в $store оформлен?") }, text = { Text("Если да, уберу эти напитки из корзины Алкопоиска.") },
    )
}
