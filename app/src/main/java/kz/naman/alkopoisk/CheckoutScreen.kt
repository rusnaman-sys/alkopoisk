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
import kz.naman.alkopoisk.core.City
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume

/** Как оформить заказ в магазине: [home] — откуда собирать корзину, [cart] — её страница; null — корзина открывается кнопкой. */
data class Checkout(val home: String, val cart: String?, val cookie: String? = null) {
    companion object {
        private val all = mapOf(
            "XO" to Checkout("https://newxo.kz/", "https://newxo.kz/cart_items"),
            // Магазин выбран кукой; ставим явно, иначе после другого города останется чужой
            "AlmaWine" to Checkout("https://almawine.kz/", "https://almawine.kz/basket/", "current_region=51; path=/"),
            "Elitalco" to Checkout("https://newelitalco.kz/", "https://newelitalco.kz/ru/basket.php"),
            "Lux Alco" to Checkout("https://luxalcomarket.kz/", "https://luxalcomarket.kz/cart"),
            "Alcomag" to Checkout("https://alcomag.kz/", "https://alcomag.kz/basket"),
            "Champagne" to Checkout("https://champagne.kz/", "https://champagne.kz/cart"),
            "Coffeemag" to Checkout("https://coffeemag.kz/", "https://coffeemag.kz/index.php?route=checkout/cart"),
            "Coffee Hub" to Checkout("https://coffeehub.kz/", null),
            "Royal Farfor" to Checkout("https://royal-farfor.kz/", null),
        )
        private val astana = mapOf(
            "XO" to Checkout("https://astana.xo.kz/", "https://astana.xo.kz/cart_items"),
            "AlmaWine" to Checkout("https://almawine.kz/", "https://almawine.kz/basket/", "current_region=32300; path=/"),
        )
        fun of(store: String, city: City = City.now): Checkout? = (if (city == City.Astana) astana else all)[store]

        fun items(l: List<CartItem>): String = JSONArray(l.map { JSONObject().put("url", it.url).put("qty", it.qty) }).toString()
    }
}

/** Адрес страницы принадлежит этому магазину. Без https или на чужом сайте скрипты не запускаем. */
fun trusted(url: String?, home: String): Boolean {
    val u = runCatching { java.net.URI(url!!) }.getOrNull() ?: return false
    val host = java.net.URI(home).host.removePrefix("www.")
    return u.scheme == "https" && (u.host == host || u.host == "www.$host")
}

/**
 * Что ответил сборщик cart.js. [ok] — количество сверено с корзиной магазина, [qty] — лежит не столько, сколько просили (ссылка → сколько есть),
 * [ask] — в корзине магазина уже было столько чужих позиций, и без согласия ничего не менялось, [unsure] — сверить не удалось.
 */
data class FillResult(val ok: Set<String>, val bad: Set<String>, val error: String?, val qty: Map<String, Int> = emptyMap(), val ask: Int = 0, val unsure: Boolean = false) {
    companion object {
        /** evaluateJavascript отдаёт строку в кавычках, внутри неё JSON; null — сборщик ещё работает. */
        fun parse(raw: String?): FillResult? {
            val s = raw?.let { runCatching { JSONTokener(it).nextValue() }.getOrNull() } as? String ?: return null
            val o = JSONObject(s)
            fun set(k: String) = o.getJSONArray(k).let { a -> (0 until a.length()).map(a::getString).toSet() }
            return FillResult(set("ok"), set("bad"), if (o.isNull("error")) null else o.getString("error"),
                o.optJSONArray("qty")?.let { a -> (0 until a.length()).map(a::getJSONObject).associate { it.getString("url") to it.getInt("got") } }.orEmpty(), o.optInt("ask"), o.optBoolean("unsure"))
        }
    }
}

internal suspend fun WebView.js(code: String): String? = suspendCancellableCoroutine { c -> evaluateJavascript(code) { if (c.isActive) c.resume(it) } }

/** Ждём, пока страница нужного сайта прочитана целиком; картинки и счётчики не ждём. */
private suspend fun WebView.ready(home: String): Boolean = withTimeoutOrNull(45_000) {
    while (!trusted(url, home) || js("document.readyState!=='loading'&&!!document.body") != "true") delay(400)
    true
} == true

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CheckoutScreen(store: String, items: List<CartItem>, onClose: (Boolean, Set<String>) -> Unit) {
    val ctx = LocalContext.current
    val target = remember { Checkout.of(store)!! }
    val list = remember { items } // список на момент нажатия
    var busy by remember { mutableStateOf(true) }
    var note by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var mode by remember { mutableStateOf("ask") }
    var foreign by remember { mutableIntStateOf(0) }
    var left by remember { mutableStateOf(emptySet<String>()) } // не легли в корзину магазина: останутся в нашем списке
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
                    if (r.url.scheme == "https") return false
                    if (r.url.scheme == "http") { view.loadUrl(r.url.toString().replaceFirst("http:", "https:")); return true } // без шифрования не ходим
                    if (r.url.scheme in setOf("file", "content", "javascript", "data", "about", "blob")) return true
                    runCatching {
                        val i = Intent.parseUri(r.url.toString(), Intent.URI_INTENT_SCHEME).addCategory(Intent.CATEGORY_BROWSABLE)
                        i.component = null; i.selector = null; i.`package` = null; i.flags = 0 // сайт не выбирает, какой экран открыть, и не раздаёт права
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
        target.cookie?.let { CookieManager.getInstance().setCookie(target.home, it) }
        web.loadUrl(target.home)
        val script = ctx.assets.open("cart.js").bufferedReader().readText()
        val res = if (!web.ready(target.home) || failed) null else {
            delay(700)
            web.js("window.__alko=null;$script;alkoFill(${Checkout.items(list)},'$mode');0")
            withTimeoutOrNull(120_000) {
                var r: FillResult? = null
                while (r == null) { delay(400); r = FillResult.parse(web.js("window.__alko")) }
                r
            }
        }
        if (res != null && res.ask > 0) { foreign = res.ask; return@LaunchedEffect } // ждём решения человека
        val missed = list.filter { it.url !in res?.ok.orEmpty() && it.url !in res?.qty.orEmpty() }
        val wrong = list.filter { it.url in res?.qty.orEmpty() }
        left = missed.map { it.url }.toSet()
        note = when {
            res == null -> "Сайт магазина не ответил. Попробуй ещё раз."
            res.error != null || (res.ok.isEmpty() && wrong.isEmpty()) -> "Не получилось собрать корзину на сайте. Попробуй ещё раз или добавь вручную."
            res.unsure -> "Товары отправлены, но корзину магазина проверить не удалось. Сверь состав и количество перед оплатой."
            wrong.isNotEmpty() -> "Проверь количество: " + wrong.joinToString("; ") { "${it.offer.title}: в корзине ${res.qty[it.url]} шт." } + if (missed.isEmpty()) "" else ". Не добавилось: " + missed.joinToString("; ") { it.offer.title }
            missed.isNotEmpty() -> "Не добавилось, добавь вручную: " + missed.joinToString("; ") { "${it.offer.title}, ${it.qty} шт." }
            else -> "Всё в корзине магазина. По нашим ценам ${money(list.sumOf { it.sum })}, сверь сумму перед оплатой."
        }
        failed = res == null || res.error != null || (res.ok.isEmpty() && wrong.isEmpty())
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
    if (foreign > 0) AlertDialog(
        { onClose(false, emptySet()) }, { TextButton({ foreign = 0; mode = "add"; attempt++ }) { Text("Оставить и добавить") } },
        dismissButton = {
            TextButton({ foreign = 0; mode = "replace"; attempt++ }) { Text("Заменить") }
            TextButton({ onClose(false, emptySet()) }) { Text("Отмена") }
        },
        title = { Text("В корзине $store уже есть товары") },
        text = { Text("Там ${plural(foreign, "позиция", "позиции", "позиций")}, которые положил не AlkoGo. Оставить их и добавить наши или заменить всё нашим списком?") },
    )
    if (ask) AlertDialog(
        { ask = false }, { TextButton({ onClose(true, left) }) { Text("Да, сохранить в историю") } },
        dismissButton = { TextButton({ onClose(false, emptySet()) }) { Text("Нет, оставить") } },
        title = { Text("Заказ в $store оформлен?") }, text = { Text("Сохраню товары в истории по ценам корзины AlkoGo без доставки и уберу их из списка." + if (left.isEmpty()) "" else " Те, что магазин не принял, останутся.") },
    )
}
