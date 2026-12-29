package kz.naman.alkopoisk.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import kz.naman.alkopoisk.core.KaspiStore.Companion.MAGNUM
import kz.naman.alkopoisk.core.KaspiStore.Companion.RUBY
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
    /** Как получить страницу. По умолчанию обычный запрос. */
    open suspend fun load(url: String): String = Http.get(url)
    open suspend fun refine(offers: List<Offer>): List<Offer> = offers
    /** Выдача дополняется непохожими товарами: страница без подходящих означает, что дальше их нет. */
    protected open val ranked = false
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
            val got = try { parse(load(u), u).offers } catch (e: IOException) { if (p == 1) throw e else break }
            val n = found.size
            got.filter { Syrup.isSyrup(it.title) }.forEach { found.putIfAbsent(it.url, it) }
            if (got.isEmpty() || (found.size == n && p > 1)) break
        }
        return found.values.toList().also { syrups = System.currentTimeMillis() to it }
    }

    open suspend fun search(q: Text.Query, fits: (Offer) -> Boolean = { Text.matches(it.title, q) }): List<Offer> {
        if (q.syrup) return syrups().filter(fits)
        val found = LinkedHashMap<String, Offer>()
        var ok = false
        var error: IOException? = null
        for (s in q.searches) {
            try {
                for (p in 1..MAX_PAGES) {
                    val u = searchUrl(s, p)
                    val page = parse(load(u), u)
                    ok = true
                    val before = found.size
                    page.offers.forEach { found.putIfAbsent(it.url, it) }
                    if (!page.next || found.size == before || (ranked && page.offers.none(fits))) break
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

    suspend fun get(url: String, cookie: String? = null): String = try { once(url, cookie) } catch (e: IOException) {
        if (e is HttpError && e.code < 500 && e.code != 429) throw e // «занят» пройдёт, «не найдено» нет
        kotlinx.coroutines.delay(1500); once(url, cookie) // магазины иногда рвут соединение
    }

    private class HttpError(val code: Int) : IOException("ошибка $code")

    private suspend fun once(url: String, cookie: String?): String = runInterruptible(Dispatchers.IO) {
        val r = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android) Alkopoisk/1.0")
            .header("Accept-Language", "ru").apply { if (cookie != null) header("Cookie", cookie) }.build()
        client.newCall(r).execute().use {
            if (!it.isSuccessful) throw HttpError(it.code)
            it.body?.string() ?: throw IOException("пустой ответ")
        }
    }
}

/** У каждого города свой сайт на одной платформе. */
open class XoStore(home: String) : Store("XO", home) {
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

object Xo : XoStore("https://newxo.kz")
object XoAstana : XoStore("https://astana.xo.kz")

/** Сайт один на все города: что есть в наличии, зависит от магазина, выбранного в куке [region]. */
open class AlmaWineStore(private val region: String?) : Store("AlmaWine", "https://almawine.kz") {
    override suspend fun load(url: String) = Http.get(url, region?.let { "current_region=$it" })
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

object AlmaWine : AlmaWineStore(null) // без куки сайт показывает Абылай хана, 123
object AlmaWineAstana : AlmaWineStore("32300") // Кунаева, 35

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

/** Продавец на Kaspi: [city] — код города, [seller] — его код, [zone] — склад Магнума, без которого в части городов товары не видны. */
open class KaspiStore(name: String, private val seller: String, private val city: String, zone: String? = null) : Store(name, "https://kaspi.kz") {
    private val where = zone?.let { ":availableInZones:$it" }.orEmpty()
    private val who = ":allMerchants:$seller"
    private fun api(q: String, text: String, page: Int) = "/yml/product-view/pl/results?page=${page - 1}&q=${enc(q)}&text=${enc(text)}&sort=relevance&ui=d&i=-1&c=$city"

    /** Файл со списком этого продавца в папке города, его пишет tools/kaspi.py. */
    val file get() = files.getValue(name)

    override val ranked = true
    override fun searchUrl(q: String, page: Int) = api("$where:category:Alcohol$who", q, page)
    override fun syrupUrl(page: Int): String? = api("$where:category:Syrups and toppings$who", "", page)
    override fun humanUrl(q: String) = "$home/shop/search/?text=${enc(q)}&q=${enc(where + who)}&c=$city"
    override suspend fun load(url: String) = (Magnum.browser ?: throw IOException("нужен браузер"))(url)

    override fun parse(body: String, url: String): Page {
        val j = JSONObject(body)
        if (j.has("error")) throw IOException(j.optString("error"))
        val a = j.getJSONArray("items")
        return Page((0 until a.length()).mapNotNull { offer(a.getJSONObject(it)) }, j.optInt("n") >= 12)
    }

    /** Когда у продавца товара нет, Kaspi подставляет других: их цены под его именем не показываем. */
    fun offer(x: JSONObject): Offer? {
        if (!x.optString("m").equals(seller, true) || x.optInt("s", 1) <= 0) return null
        val price = x.optDouble("p").takeIf { it > 0 }?.toInt() ?: return null
        val t = Magnum.tidy(clean(x.getString("t")))
        return Offer(name, t, price, x.optDouble("o").takeIf { it > price }?.toInt(), Text.volume(t), "$home/shop${x.getString("u")}&m=$seller", x.optString("i").takeIf { it.startsWith("http") })
    }

    companion object {
        const val MAGNUM = "Magnum"
        const val RUBY = "Ruby Market"
        const val AGIP = "Аджип"
        /** Через Kaspi корзину за человека не собираем: открываем товар с выбранным продавцом. */
        fun sells(store: String) = store in files
        private val files = mapOf(MAGNUM to "magnum.json", RUBY to "ruby.json", AGIP to "agip.json")
    }
}

object MagnumAstana : KaspiStore(MAGNUM, "Magnum", "710000000", "Magnum_ZONE5")
object MagnumShymkent : KaspiStore(MAGNUM, "Magnum", "511010000", "Magnum_ZONE6")
object MagnumKaraganda : KaspiStore(MAGNUM, "Magnum", "351010000")
object MagnumAtyrau : KaspiStore(MAGNUM, "Magnum", "231010000")
object MagnumOskemen : KaspiStore(MAGNUM, "Magnum", "631010000")
object AgipAtyrau : KaspiStore(KaspiStore.AGIP, "12635009", "231010000")

private const val RUBY_ID = "30345280"
object Ruby : KaspiStore(RUBY, RUBY_ID, "750000000")
object RubyShymkent : KaspiStore(RUBY, RUBY_ID, "511010000")
object RubyKaraganda : KaspiStore(RUBY, RUBY_ID, "351010000")

/**
 * Магнум продаёт алкоголь через Kaspi. Цены там подгружает сама страница, поэтому читаем их браузером:
 * в приложении это невидимый WebView ([browser]), в ночном каталоге tools/kaspi.py.
 */
object Magnum : KaspiStore(MAGNUM, "Magnum", "750000000", "Magnum_ZONE1") {
    /** Выполняет kaspi.js на открытой странице Kaspi для адреса списка и отдаёт его ответ. */
    @Volatile var browser: (suspend (String) -> String)? = null
    val script: String by lazy { Magnum::class.java.getResource("/kaspi.js")!!.readText() }

    private fun re(s: String) = Regex(s, RegexOption.IGNORE_CASE)
    private val strong = re("^(?:виски|ром|джин|текила|коньяк|бренди|ликер|вермут|абсент)")
    /** «со вкусом ванили, карамели и дуба»: у крепкого это описание. У водки и пива вкус — сам напиток, там не трогаем. */
    private val notes = re(",?\\s*(?<!\\p{L})(?:(?:со? )?(?:[\\p{L}-]+ )?(?:вкусом|вкус|нотами)|с пряностями|с можжевельником|с ванилью)(?!\\p{L})[^\\d%]*")
    private val mild = re(",?\\s*(?:с )?(?:мягк\\p{L}*|фруктов\\p{L}*|пшеничн\\p{L}*|дымн\\p{L}*|ягодн\\p{L}*|орехов\\p{L}*)\\s+вкус(?:ом|а)?(?!\\p{L})|со вкусом (?:фруктов|игристого)")
    private val aged = re(
        "(?:с )?выдерж\\p{L}*|(?:в )?дубовых бочках|из-под бурбона(?: и хереса)?|из американского дуба|обожженные бочки|холодн\\p{L}* фильтраци\\p{L}*|" +
            "классификация|из винограда|из белых сортов винограда|18 месяцев|(?<![\\p{L}\\d])[1-4] (?:года?|лет)(?!\\p{L})|(?<!\\p{L})(?:трех|пяти)летний")
    private val country = re(",\\s*(?:Казахстан|Шотландия|Ирландия|США|Великобритания|Испания|Италия|Франция|Армения|Германия|Молдавия|Халиско)(?!\\p{L})|(?<!\\p{L})(?:Шотландия|США|из Казахстана|Украины|(?:Казахстан|Армения(?=\\s*\\d)(?<!Старая Армения)|из Халиско|Халиско|Ирландия|Испания|Италия|Франция|Южная Корея|Молдавия)(?=\\s*(?:,|\\d|$)))(?!\\p{L})")
    private val filler = re("(?<!\\p{L})(?:солод|солодовый|бурбон|фруктов\\p{L}+|дымный|пряный|однозерновой|YO(?=\\s*(?:,|\\d|$))|классическ\\p{L}+|зернов\\p{L}+|ржан\\p{L}+|мягк\\p{L}+|легкая|органическая|прозрачный|аньехо|марочный|десертн\\p{L}+|травяной|ароматизированный|десертное|столовое|сортовое|лагерное|ячменное)(?!\\p{L})")
    private val shade = re("(?<!\\p{L})(?:белый|золотой|черный|голубой|можжевельник|кардамон|земляника)(?!\\p{L})")

    private val SOJU = listOf("соджу" to "Soju", "(?:со вкусом )?слив\\p{L}+" to "Plum", "персик" to "Peach", "вишня" to "Cherry", "грейпфрут" to "Grapefruit", "клубника" to "Strawberry", "виноград" to "Grape", "лимон" to "Lemon")
    private val SAME = listOf("Absolut Оригинальная" to "Absolut", "Jack Daniels медовый" to "Jack Daniels Honey", "Finlandia клюква" to "Finlandia Cranberry", "Finlandia лайм" to "Finlandia Lime",
        "Regal Regal" to "Regal", "Крем-ликер" to "", "APEROL Aperitivo" to "Aperol", "Pernod Ricard Malibu" to "Malibu", "Ballantine's Finest BTB" to "Ballantine's Finest")

    /** На Kaspi в название дописывают характеристики («холодная фильтрация, 3 года»). Без них название такое же, как у других. */
    fun tidy(title: String): String {
        var t = title.replace('`', '\'').replace(Regex("(\\d+)-летн\\p{L}+"), "$1 лет")
        if (Syrup.isSyrup(t)) return t
        val spiced = re("Havana|Jerry").containsMatchIn(t) // здесь «пряный» отличает один ром от другого
        t = t.replace(mild, " ")
        if (strong.containsMatchIn(t)) t = t.replace(notes, " ")
        if (re("^(?:ром|джин)").containsMatchIn(t)) t = t.replace(shade, " ")
        // «5 звезд, выдержка 5 лет» и «VSOP 8 лет» — одно и то же дважды
        re("(\\d+) звезд").find(t)?.let { m -> t = t.replace(Regex("(?<!\\d)${m.groupValues[1]} лет(?!\\p{L})"), " ") }
        if (re("^(?:коньяк|бренди).*(?<!\\p{L})(?:vs|vsop|x\\.?o)(?!\\p{L})").containsMatchIn(t) && !re("арарат|ararat").containsMatchIn(t)) t = t.replace(Regex("\\d+ лет(?!\\p{L})"), " ")
        t = t.replace(aged, " ").replace(country, " ").replace(if (spiced) re("аньехо|ароматизированный") else filler, " ")
        if (re("Хортиця|Morosha").containsMatchIn(t)) t = t.replace(re("особая"), " ")
        if (t.startsWith("Вермут", true)) t = t.replace(re("(?<!\\p{L})(?:сладкий|сухой)(?!\\p{L})|-?цитрусовый|из белых виноградных сортов|из белого винограда"), " ")
        if (re("арарат|ararat|bacchus").containsMatchIn(t)) t = t.replace(re("арарат"), "Ararat").replace(re("(?<!\\p{L})(?:reserve|extra)(?!\\p{L})"), " ").replace(re("(\\d) звезд\\p{L}*"), "$1 лет")
        if (re("jinro|sakura").containsMatchIn(t)) SOJU.forEach { (ru, en) -> t = t.replace(re(ru), en) }
        t = t.replace(Regex("\\s+"), " ")
        for ((ru, en) in SAME) t = t.replace(ru, en, true)
        return t.replace(Regex("\\s+"), " ").replace(Regex("\\s+,"), ",").replace(Regex(",(?:\\s*,)+"), ",").replace(Regex("^(\\p{L}+),"), "$1").trim(' ', ',')
    }
}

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
    fun storesFor(q: Text.Query, city: City = City.now): List<Store> = if (q.syrup) city.syrupStores else city.stores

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
