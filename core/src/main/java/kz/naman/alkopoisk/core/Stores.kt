package kz.naman.alkopoisk.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class Offer(
    val store: String, val title: String, val price: Int, val oldPrice: Int?, val volume: Double?,
    val url: String, val image: String?, val barcode: String? = null,
) { val perLitre: Int? get() = volume?.takeIf { it > 0 }?.let { (price / it).toInt() } }

/** Страница выдачи; [next] — есть ли смысл просить следующую. */
data class Page(val offers: List<Offer>, val next: Boolean)

abstract class Store(val name: String, val home: String) {
    abstract fun searchUrl(q: String, page: Int = 1): String
    abstract fun parse(body: String, url: String): Page
    open suspend fun refine(offers: List<Offer>): List<Offer> = offers
    /** Ссылка, которую можно открыть в браузере. */
    open fun humanUrl(q: String) = searchUrl(q)

    /** Страница [page] раздела сиропов; null — сиропов в магазине нет. */
    open fun syrupUrl(page: Int): String? = null
    private var syrups: Pair<Long, List<Offer>>? = null

    /** Раздел сиропов небольшой, берём его целиком и помним 10 минут, чтобы не дёргать магазин из-за каждой позиции корзины. */
    suspend fun syrups(): List<Offer> {
        syrups?.let { (at, l) -> if (System.currentTimeMillis() - at < 600_000) return l }
        val found = LinkedHashMap<String, Offer>()
        for (p in 1..12) {
            val u = syrupUrl(p) ?: break
            val got = try { parse(Http.get(u), u).offers } catch (e: IOException) { if (p == 1) throw e else break }
            val n = found.size
            got.filter { Syrup.isSyrup(it.title) }.forEach { found.putIfAbsent(it.url, it) }
            if (got.isEmpty() || (found.size == n && p > 1)) break
        }
        return found.values.toList().also { syrups = System.currentTimeMillis() to it }
    }

    suspend fun search(q: Text.Query, fits: (Offer) -> Boolean = { Text.matches(it.title, q) }): List<Offer> {
        if (q.syrup) return syrups().filter(fits)
        val found = LinkedHashMap<String, Offer>()
        var ok = false
        var error: IOException? = null
        for (s in q.searches) {
            try {
                for (p in 1..MAX_PAGES) {
                    val u = searchUrl(s, p)
                    val page = parse(Http.get(u), u)
                    ok = true
                    val before = found.size
                    page.offers.forEach { found.putIfAbsent(it.url, it) }
                    if (!page.next || found.size == before) break
                }
            } catch (e: IOException) { error = e }
        }
        if (!ok) throw error ?: IOException("нет ответа")
        return refine(found.values.filter(fits))
    }

    protected fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
    protected fun doc(body: String, url: String): Document = Jsoup.parse(body, url)
    protected fun clean(s: String) = Parser.unescapeEntities(s, false).replace(Regex("\\s+"), " ").trim()

    companion object { const val MAX_PAGES = 4 }
}

object Http {
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(30, TimeUnit.SECONDS).build()

    suspend fun get(url: String): String = try { once(url) } catch (e: IOException) {
        if (e is HttpError && e.code < 500 && e.code != 429) throw e // «занят» пройдёт, «не найдено» нет
        kotlinx.coroutines.delay(1500); once(url) // магазины иногда рвут соединение
    }

    private class HttpError(val code: Int) : IOException("ошибка $code")

    private suspend fun once(url: String): String = runInterruptible(Dispatchers.IO) {
        val r = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android) Alkopoisk/1.0")
            .header("Accept-Language", "ru").build()
        client.newCall(r).execute().use {
            if (!it.isSuccessful) throw HttpError(it.code)
            it.body?.string() ?: throw IOException("пустой ответ")
        }
    }
}

object Xo : Store("XO", "https://newxo.kz") {
    override fun searchUrl(q: String, page: Int) = "$home/search.json?q=${enc(q)}&page_size=100&page=$page"
    override fun humanUrl(q: String) = "$home/search?q=${enc(q)}"
    override fun syrupUrl(page: Int) = "$home/collection/syrups.json?page_size=100&page=$page"
    override fun parse(body: String, url: String): Page {
        // поиск отдаёт массив, раздел каталога — объект с products
        val a = if (body.trimStart().startsWith("{")) JSONObject(body).getJSONArray("products") else JSONArray(body)
        val out = ArrayList<Offer>()
        for (i in 0 until a.length()) {
            val p = a.getJSONObject(i)
            if (!p.optBoolean("available")) continue
            val vs = p.getJSONArray("variants")
            for (k in 0 until vs.length()) {
                val v = vs.getJSONObject(k)
                if (!v.optBoolean("available", true)) continue
                val price = v.optString("price").toDoubleOrNull()?.toInt()?.takeIf { it > 0 } ?: continue
                val old = v.optString("old_price").toDoubleOrNull()?.toInt()?.takeIf { it > price }
                val t = clean(p.getString("title") + " " + v.optString("title"))
                out += Offer(name, t, price, old, Text.volume(t), home + p.getString("url") + if (k > 0) "?variant_id=${v.optLong("id")}" else "",
                    p.optJSONObject("first_image")?.optString("compact_url"), v.optString("barcode").takeIf { it.length >= 8 })
            }
        }
        return Page(out, a.length() >= 100)
    }
}

object AlmaWine : Store("AlmaWine", "https://almawine.kz") {
    override fun searchUrl(q: String, page: Int) = "$home/catalog/?q=${enc(q)}&s=" + if (page > 1) "&PAGEN_2=$page" else ""
    override fun parse(body: String, url: String): Page {
        val d = doc(body, url)
        val offers = d.select(".item_info").mapNotNull { c ->
            val a = c.selectFirst(".item-title a") ?: return@mapNotNull null
            if (c.selectFirst(".item-stock .value")?.text()?.contains("нет", true) == true) return@mapNotNull null
            val prices = c.select(".price[data-value]").mapNotNull { it.attr("data-value").toDoubleOrNull()?.toInt() }.filter { it > 0 }
            val price = prices.minOrNull() ?: return@mapNotNull null
            val t = clean(a.text())
            val img = c.parent()?.selectFirst("img[data-src]")?.absUrl("data-src")
            Offer(name, t, price, prices.max().takeIf { it > price }, Text.volume(t), a.absUrl("href"), img,
                c.selectFirst(".article_block")?.attr("data-value")?.trim()?.takeIf { it.length >= 8 && it.all(Char::isDigit) })
        }
        return Page(offers, "PAGEN_2=" in body)
    }
}

object Elitalco : Store("Elitalco", "https://newelitalco.kz") {
    override fun searchUrl(q: String, page: Int) = "$home/ru/search.php?search=${enc(q)}"
    override fun syrupUrl(page: Int) = "$home/ru/catalog/syrup/?page=$page"
    override fun parse(body: String, url: String) = Page(doc(body, url).select(".product-item-inner").mapNotNull { c ->
        val a = c.selectFirst(".product-item-title a") ?: return@mapNotNull null
        // data-price — розничная цена; «Купить оптом» и Elite Club сюда не попадают
        val price = c.selectFirst("button.product-list-basket")?.attr("data-price")?.toDoubleOrNull()?.toInt()?.takeIf { it > 0 } ?: return@mapNotNull null
        val t = clean(a.text())
        Offer(name, t, price, null, Text.volume(t), a.absUrl("href"), c.selectFirst(".product-item-image img")?.absUrl("src"))
    }, false)
}

object LuxAlco : Store("Lux Alco", "https://luxalcomarket.kz") {
    override fun searchUrl(q: String, page: Int) = "$home/search?search=${enc(q)}" + if (page > 1) "&page=$page" else ""
    override fun syrupUrl(page: Int) = searchUrl("сироп", page) // отдельного раздела нет
    override fun parse(body: String, url: String): Page {
        val o = doc(body, url).select(".productItem").mapNotNull { c ->
            val a = c.selectFirst("a.productTitle") ?: return@mapNotNull null
            val price = Text.price(c.selectFirst(".priceCart")?.text()) ?: return@mapNotNull null
            val t = clean(a.text())
            Offer(name, t, price, null, Text.volume(t), a.absUrl("href"), c.selectFirst(".productImg img")?.absUrl("src"),
                a.attr("href").substringAfterLast('-').takeIf { it.length >= 8 && it.all(Char::isDigit) })
        }
        return Page(o, o.size >= 12)
    }
}

object Alcomag : Store("Alcomag", "https://alcomag.kz") {
    override fun searchUrl(q: String, page: Int) = "$home/catalog?search=${enc(q)}" + if (page > 1) "&page=$page" else ""
    override fun parse(body: String, url: String): Page {
        val o = Jsoup.parse(body, "$home/").select(".card").mapNotNull { c ->
            val a = c.selectFirst("a.card-title") ?: return@mapNotNull null
            if (c.selectFirst(".card-buy") == null) return@mapNotNull null
            val box = c.selectFirst(".card-price") ?: return@mapNotNull null
            val price = Text.price(box.selectFirst(".new")?.text() ?: box.text()) ?: return@mapNotNull null
            val old = Text.price(box.selectFirst(".old")?.text())?.takeIf { it > price }
            val t = clean(a.text())
            val vol = c.select(".card-info-item").firstNotNullOfOrNull { Text.volume(it.text()) } ?: Text.volume(t)
            Offer(name, t, price, old, vol, a.absUrl("href"), c.selectFirst(".card-img img")?.absUrl("src"))
        }
        return Page(o, o.size >= 12)
    }
}

object Champagne : Store("Champagne", "https://champagne.kz") {
    override fun searchUrl(q: String, page: Int) = "$home/search/?search=${enc(q)}&ajax=1"
    override fun humanUrl(q: String) = "$home/search/?search=${enc(q)}"
    override fun parse(body: String, url: String) = Page(doc(body, url).select(".product-populars").mapNotNull { c ->
        if ("В наличии" !in c.text()) return@mapNotNull null
        val a = c.select("a[href*=product=]").firstOrNull { it.text().isNotBlank() } ?: return@mapNotNull null
        val price = Text.price(c.selectFirst("p.price")?.text()) ?: return@mapNotNull null
        val t = clean(a.text())
        Offer(name, t, price, null, Text.volume(t), "$home/product/?product=" + c.attr("data-prodid"), c.selectFirst("img[id^=imageProduct]")?.absUrl("src"))
    }, false)

    /** В выдаче нет объёма: берём его с карточки, одна карточка описывает сразу все объёмы напитка. */
    override suspend fun refine(offers: List<Offer>): List<Offer> {
        if (offers.size > 60) return offers
        val vols = HashMap<String, Double>()
        var budget = 12
        for (o in offers) {
            if (o.volume != null || o.url in vols || budget == 0) continue
            budget--
            try { vols += volumes(Http.get(o.url)) } catch (_: IOException) { }
        }
        return offers.map { if (it.volume == null) it.copy(volume = vols[it.url]) else it }
    }

    fun volumes(body: String): Map<String, Double> = Jsoup.parse(body).select(".has-volume a[data-prodid]").mapNotNull { a ->
        val v = Regex("\\d+(?:[.,]\\d+)?").find(a.text())?.value?.replace(',', '.')?.toDoubleOrNull() ?: return@mapNotNull null
        "$home/product/?product=" + a.attr("data-prodid") to if (v >= 20) v / 1000 else v
    }.toMap()
}

/** Магазины на платформе Satu: описание товара лежит в карточке готовым JSON. */
class SatuStore(name: String, home: String, private val group: String) : Store(name, home) {
    override fun searchUrl(q: String, page: Int) = syrupUrl(page)
    override fun syrupUrl(page: Int) = "$home/$group" + if (page > 1) "/page_$page" else ""
    override fun parse(body: String, url: String) = Page(doc(body, url).select("[data-qaid=product_block] script[type=application/ld+json]").mapNotNull { e ->
        val j = try { JSONObject(e.data()) } catch (_: org.json.JSONException) { return@mapNotNull null }
        val o = j.optJSONObject("offers") ?: return@mapNotNull null
        if (!o.optString("availability").endsWith("InStock")) return@mapNotNull null
        val price = o.optString("price").toDoubleOrNull()?.toInt()?.takeIf { it > 0 } ?: return@mapNotNull null
        val t = clean(j.optString("name"))
        Offer(name, t, price, null, Text.volume(t), home + o.optString("url"), j.optString("image").ifEmpty { null })
    }, true)
}

val CoffeeHub = SatuStore("Coffee Hub", "https://coffeehub.kz", "g8857002-siropy-barinoff")
val RoyalFarfor = SatuStore("Royal Farfor", "https://royal-farfor.kz", "g8903116-siropy-1883-maison")

object Coffeemag : Store("Coffeemag", "https://coffeemag.kz") {
    override fun searchUrl(q: String, page: Int) = syrupUrl(page)
    override fun syrupUrl(page: Int) = "$home/siropi---toppingi---pjure/siropi/" + if (page > 1) "?page=$page" else ""
    override fun parse(body: String, url: String) = Page(doc(body, url).select(".cm-product-body").mapNotNull { c ->
        val a = c.selectFirst("h3 a") ?: return@mapNotNull null
        if (c.selectFirst(".cm-stock")?.text()?.contains("наличии", true) != true) return@mapNotNull null
        val prices = Regex("[\\d\\s\u00A0]+(?=тг)").findAll(c.selectFirst(".cm-price-row")?.text().orEmpty()).mapNotNull { Text.price(it.value) }.toList()
        val price = prices.minOrNull() ?: return@mapNotNull null
        val t = clean(a.text())
        Offer(name, t, price, prices.max().takeIf { it > price }, Text.volume(t), a.absUrl("href"),
            c.parent()?.selectFirst("img")?.let { i -> i.absUrl("data-src").ifEmpty { i.absUrl("src") } })
    }, true)
}

object Search {
    val stores = listOf(Xo, AlmaWine, Elitalco, LuxAlco, Alcomag, Champagne)

    /** Сиропы есть не везде, зато есть в кофейных магазинах. */
    val syrupStores = listOf(Elitalco, Xo, LuxAlco, Coffeemag, RoyalFarfor, CoffeeHub)
    fun storesFor(q: Text.Query): List<Store> = if (q.syrup) syrupStores else stores

    suspend fun all(q: Text.Query, fits: (Offer) -> Boolean = { Text.matches(it.title, q) }, onStore: (Store, Result<List<Offer>>) -> Unit) = coroutineScope {
        storesFor(q).map { s ->
            async(Dispatchers.IO) {
                val r = try { kotlinx.coroutines.withTimeoutOrNull(40_000) { Result.success(s.search(q, fits)) } ?: Result.failure(IOException("слишком долго")) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { Result.failure(e) }
                onStore(s, r)
            }
        }.awaitAll()
    }

    /** Объём, который продаёт больше всего магазинов: по нему цены честно сравнивать. */
    fun commonVolume(offers: List<Offer>): Double? = offers.filter { it.volume != null }.groupBy { it.volume!! }
        .maxWithOrNull(compareBy<Map.Entry<Double, List<Offer>>> { e -> e.value.distinctBy { it.store }.size }.thenBy { it.value.size }.thenBy { -kotlin.math.abs(it.key - 0.7) })?.key
}
