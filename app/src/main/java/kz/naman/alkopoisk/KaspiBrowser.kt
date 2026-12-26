package kz.naman.alkopoisk

import android.annotation.SuppressLint
import android.app.Application
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kz.naman.alkopoisk.core.Magnum
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException

/**
 * Невидимая страница Kaspi: через неё читаем цены Магнума, как если бы человек открыл сайт сам.
 * Живёт, пока идут поиски, и ещё две минуты: следующий поиск тогда отвечает сразу.
 */
class KaspiBrowser(private val app: Application, private val scope: CoroutineScope = MainScope()) {
    private val lock = Mutex()
    private var web: WebView? = null
    private var idle: Job? = null

    suspend fun get(path: String): String = withContext(Dispatchers.Main.immediate) {
        lock.withLock {
            idle?.cancel()
            try {
                withTimeoutOrNull(25_000) {
                    val w = web ?: start()
                    w.js("alkoKaspi(${JSONObject.quote(path)});0")
                    var r: String? = null
                    while (r == null) { delay(150); r = w.js("window.__kaspi")?.let { runCatching { JSONTokener(it).nextValue() }.getOrNull() } as? String }
                    r
                } ?: run { stop(); throw IOException("Kaspi не ответил") }
            } catch (e: CancellationException) { stop(); throw e } // запрос на странице мог остаться висеть
            finally { idle = scope.launch { delay(120_000); lock.withLock { stop() } } }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun start(): WebView {
        val w = WebView(app)
        web = w
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.settings.blockNetworkImage = true
        w.settings.allowFileAccess = false
        w.settings.allowContentAccess = false
        w.webViewClient = WebViewClient()
        w.loadUrl("https://kaspi.kz/shop/c/alcohol/")
        while (w.js("document.readyState!=='loading'&&location.hostname==='kaspi.kz'&&!!document.body") != "true") delay(150)
        w.js(Magnum.script + ";0")
        return w
    }

    private fun stop() { web?.destroy(); web = null }
}
