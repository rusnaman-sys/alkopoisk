package kz.naman.alkopoisk.core

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jsoup.nodes.Element
import java.io.IOException

/** Небольшой магазин, у которого легче взять всю витрину [shelves], чем искать. С [live] поиск идёт на сайте, а витрина нужна только каталогу. */
abstract class ShelfStore(name: String, home: String, private val shelves: List<String>, private val live: Boolean = false) : Store(name, home) {
    constructor(name: String, home: String, shelf: String) : this(name, home, listOf(shelf))

    private val lock = Mutex()
    private var cache: Pair<Long, List<Offer>>? = null

    override fun searchUrl(q: String, page: Int) = shelves.first()
    protected abstract val card: String
    protected abstract fun offer(c: Element): Offer?
    override fun parse(body: String, url: String) = Page(doc(body, url).select(card).mapNotNull(::offer).distinctBy { it.url }, false)

    suspend fun all(): List<Offer> = lock.withLock {
        cache?.let { (at, l) -> if (System.currentTimeMillis() - at < 600_000) return@withLock l }
        val found = LinkedHashMap<String, Offer>()
        var error: IOException? = null
        for (part in shelves.chunked(3)) {
            val n = found.size
            val pages = coroutineScope { part.map { u -> async { try { parse(load(u), u).offers } catch (e: IOException) { error = e; null } } }.awaitAll() }
            pages.filterNotNull().flatten().forEach { found.putIfAbsent(it.url, it) }
            if (found.size == n && null !in pages) break // страницы кончились: сайт повторяет последнюю
        }
        if (found.isEmpty()) error?.let { throw it }
        found.values.toList().also { if (it.isNotEmpty() && error == null) cache = System.currentTimeMillis() to it }
    }

    override suspend fun search(q: Text.Query, fits: (Offer) -> Boolean) = if (live) super.search(q, fits) else all().filter(fits)

    /** Раздел каталога по названию; null — не алкоголь. */
    fun section(title: String): String? {
        val t = Text.normalize(title)
        fun has(s: String) = Regex("(?<!\\p{L})(?:$s)").containsMatchIn(t)
        return when {
            has("вода|сок|лимонад") -> null
            Syrup.isSyrup(title) -> "syrup"
            has("вермут|аперитив|апероль|aperol|мартини(?! асти)") -> "vermouth"
            has("игрист|шампан|lambrusco|ламбруско|spumante|просекко|кава(?!\\p{L})|prosecco|cava(?!\\p{L})|champagne|cremant") -> "sparkling"
            has("граппа|чача|бренди|кальвадос|арманьяк") -> "brandy"
            has("ликёр|настойк|настройк|ликер|биттер|бальзам|абсент|медов|лимончелло|самбука|absent|спиртной напиток") -> "liqueur"
            has("виски|бурбон") -> "whisky"
            has("коньяк") -> "cognac"
            has("текила|мескаль") -> "tequila"
            has("джин(?!\\p{L})") -> "gin"
            has("ром(?!\\p{L})") -> "rum"
            has("водка") -> "vodka"
            has("пиво") -> "beer"
            has("вино(?!\\p{L})|винн|херес|портвейн|сухое|полусухое|полусладкое") -> "wine"
            else -> null
        }
    }
}

/** Винотека в Астане, Токпанова, 8/4. На витрине остатки по бутылкам. */
object Cantina : ShelfStore("Cantina", "https://cantina.kz", "https://cantina.kz/catalog/alkogol/?SHOWALL_1=1") {
    override val card = ".product-item-container"
    private val pack = Regex("(?i)\\s*\\d+/\\d+\\s*с/б|\\s*\\([^)]*\\d{8,}[^)]*\\)")
    /** «13,5%, 0,750, 2020»: литры без единицы. */
    private val bare = Regex("(?<![\\d.,])(0[.,](?:187|2|25|33|35|375|5|500|7|700|75|750)|1[.,]5)(?![\\d%]|[.,]\\d)")
    override fun offer(c: Element): Offer? {
        val a = c.selectFirst(".product-item-title a") ?: return null
        val left = c.selectFirst(".product-item-quantity")?.text()?.let { Regex("\\d+").find(it)?.value?.toIntOrNull() } ?: return null
        val price = Text.price(c.selectFirst(".product-item-price-current")?.text()) ?: return null
        if (left <= 0 || price <= 0) return null
        val old = c.selectFirst(".product-item-price-old")?.let { Text.price(it.text()) }?.takeIf { it > price }
        val t = clean(a.text()).replace(pack, " ").replace(Regex("(?i)кр/"), "красное ").replace(Regex("(?i)бел/"), "белое ").replace(Regex("\\s+"), " ").trim(' ', ',')
        val v = Text.volume(t) ?: bare.findAll(t).lastOrNull()?.value?.replace(',', '.')?.toDoubleOrNull()
        val img = c.selectFirst(".product-item-image-original")?.attr("style")?.let { Regex("url\\('([^']+)'").find(it)?.groupValues?.get(1) }
        return Offer(name, t, price, old, v, a.absUrl("href"), img?.let { home + it })
    }
}

/** Рыбный магазин с винной полкой: возит по Алматы и Астане по одним ценам. */
object Kingfisher : ShelfStore("Kingfisher", "https://kingfisher.kz", "https://kingfisher.kz/alkogolnye-napitki/vino/") {
    override val card = ".goodsBlock"
    override fun offer(c: Element): Offer? {
        val a = c.selectFirst("a.title") ?: return null
        if (c.selectFirst(".btn_addToCart") == null) return null
        val price = Text.price(c.selectFirst(".price .new")?.text()) ?: return null
        val old = Text.price(c.selectFirst(".price .old")?.text())?.takeIf { it > price }
        val t = clean(a.text())
        val img = c.selectFirst("a.image")?.attr("style")?.let { Regex("url\\(([^)]+)\\)").find(it)?.groupValues?.get(1)?.trim('\'', '"') }
        return Offer(name, t, price, old, Text.volume(t), a.absUrl("href"), img?.let { if (it.startsWith("/")) home + it else it })
    }
}

/** Супермаркет в Усть-Каменогорске. Листать разделы robots.txt не разрешает, поэтому в каталог идут их первые страницы, а поиск показывает всё. */
object Produktoff : ShelfStore("Produktoff", "https://produktoff.kz",
    ("viski vodka konyak rom dzhin-tekila liker-nastoika vermut vino vino-1 vino-novyi-svet vino-gruziya vino-mestnoe shampanskoe-igristye-vina sodzhu-risovoe-vino pivo-butyllochnoe-zhb")
        .split(' ').map { "https://produktoff.kz/categories/$it" }, live = true) {
    override fun searchUrl(q: String, page: Int) = "$home/search?q=${enc(q)}"
    override val card = "[data-offer]"
    private val data = Regex("Amount: *([\\d.]+), *RoundedPrice: *(\\d+)")
    override fun offer(c: Element): Offer? {
        val a = c.selectFirst("a.products-view-name-link") ?: return null
        val (left, price) = data.find(c.attr("data-offer"))?.destructured ?: return null
        if ((left.toDoubleOrNull() ?: 0.0) <= 0 || price.toInt() <= 0) return null
        val t = clean(a.text()).replace("*s ", "'s ")
        val old = Text.price(c.selectFirst(".price-old")?.text())?.takeIf { it > price.toInt() }
        return Offer(name, t, price.toInt(), old, Text.volume(t), a.absUrl("href"), c.selectFirst("img.products-view-picture")?.absUrl("src")?.ifEmpty { null })
    }
}

/** Доставка продуктов в Атырау с винной полкой. */
object IDorba : ShelfStore("I-Dorba", "https://i-dorba.kz", (1..24).map { "https://i-dorba.kz/catalog/alkogolnaya_produktsiya/" + if (it > 1) "?PAGEN_1=$it" else "" }) {
    override val card = ".catalog-block__item"
    override fun offer(c: Element): Offer? {
        if (c.selectFirst("[itemprop=availability]")?.attr("href")?.endsWith("OutOfStock") == true || c.text().contains("нет в наличии", true)) return null
        val t = clean(c.selectFirst("meta[itemprop=name]")?.attr("content") ?: return null)
        val price = c.selectFirst("meta[itemprop=price]")?.attr("content")?.toDoubleOrNull()?.toInt()?.takeIf { it > 0 } ?: return null
        val url = c.selectFirst("link[itemprop=url]")?.absUrl("href")?.ifEmpty { null } ?: return null
        val old = Text.price(c.selectFirst(".price__old-val")?.text())?.takeIf { it > price }
        return Offer(name, t, price, old, Text.volume(t), url, c.selectFirst("meta[itemprop=image]")?.absUrl("content")?.ifEmpty { null })
    }
}
