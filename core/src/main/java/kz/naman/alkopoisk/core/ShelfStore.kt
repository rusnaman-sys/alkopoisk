package kz.naman.alkopoisk.core

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jsoup.nodes.Element

/** Небольшой магазин, весь алкоголь которого помещается на одной странице [shelf]: берём её целиком и ищем у себя. */
abstract class ShelfStore(name: String, home: String, private val shelf: String) : Store(name, home) {
    private val lock = Mutex()
    private var cache: Pair<Long, List<Offer>>? = null

    override fun searchUrl(q: String, page: Int) = shelf
    protected abstract val card: String
    protected abstract fun offer(c: Element): Offer?
    override fun parse(body: String, url: String) = Page(doc(body, url).select(card).mapNotNull(::offer).distinctBy { it.url }, false)

    suspend fun all(): List<Offer> = lock.withLock {
        cache?.let { (at, l) -> if (System.currentTimeMillis() - at < 600_000) return@withLock l }
        parse(load(shelf), shelf).offers.also { if (it.isNotEmpty()) cache = System.currentTimeMillis() to it }
    }

    override suspend fun search(q: Text.Query, fits: (Offer) -> Boolean) = all().filter(fits)

    /** Раздел каталога по названию; null — не алкоголь. */
    fun section(title: String): String? {
        val t = Text.normalize(title)
        fun has(s: String) = Regex("(?<!\\p{L})(?:$s)").containsMatchIn(t)
        return when {
            has("вода|сок|лимонад") -> null
            Syrup.isSyrup(title) -> "syrup"
            has("вермут|аперитив|апероль") -> "vermouth"
            has("игрист|шампан|просекко|кава(?!\\p{L})|prosecco|cava(?!\\p{L})|champagne|cremant") -> "sparkling"
            has("граппа|чача|бренди|кальвадос|арманьяк") -> "brandy"
            has("настойк|настройк|ликер|биттер|бальзам|абсент|медов|лимончелло|самбука") -> "liqueur"
            has("виски|бурбон") -> "whisky"
            has("коньяк") -> "cognac"
            has("текила|мескаль") -> "tequila"
            has("джин(?!\\p{L})") -> "gin"
            has("ром(?!\\p{L})") -> "rum"
            has("водка") -> "vodka"
            has("пиво") -> "beer"
            has("вино(?!\\p{L})|винн|сухое|полусухое|полусладкое") -> "wine"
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
