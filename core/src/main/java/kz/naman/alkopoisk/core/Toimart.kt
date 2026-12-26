package kz.naman.alkopoisk.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

/** Только опубликованные витрины одного филиала. Поиск и фильтрация выполняются локально. */
object Toimart : Store("TOIMART · Instashop", "https://instashop.kz/ru/almaty/stores/toimart_kunaeva") {
    val shelf = "$home/alkogol-534883a619fa"
    private val sections = listOf(
        "whisky" to "viski-burbon-ad3ae8d23fb9",
        "vodka" to "vodka-fef86455d387",
        "cognac" to "kon-yak-arman-yak-brendi-b900ec2dec9c",
        "mixed" to "rom-dzhin-tekila-absent-a6f7acb8740c",
        "liqueur" to "likery-nastoyki-bal-zamy-a7222aae5236",
        "sparkling" to "igristoe-vino-172cd608973f",
        "wine" to "krasnoe-vino-ff28b50f588a",
        "wine" to "beloe-i-rozovoe-vino-66a7c2ee",
        "beer" to "pivo-5ee5e8af6755",
        "other" to shelf.substringAfterLast('/')
    )

    override fun searchUrl(q: String, page: Int) = shelf
    private fun key(s: String) = s.lowercase().replace(Regex("[\\s\\u00a0]+"), " ").trim()
    private val prefix = Regex("^\\d{1,4}\\s+(?=виски|водка|коньяк|пиво|ром\\b|джин\\b|вино|лик[её]р|текила|бренди)", RegexOption.IGNORE_CASE)
    private val pack = Regex("(?i)\\s+(?:ст/бут|ж/б|ст/б)\\.?\\s*(?:/\\d+)?$")
    override fun parse(body: String, url: String): Page {
        val html = doc(body, url)
        // Список ссылок и видимые карточки могут идти в разном порядке.
        val links = html.select("a[href*=/product/]").filter { it.absUrl("href").startsWith("$home/product/") }
            .groupBy({ key(it.text()) }, { it.absUrl("href") })
        val rows = html.select("div.gradient-card").mapNotNull { card ->
            val title = card.selectFirst("h3")?.text()?.trim() ?: return@mapNotNull null
            val link = links[key(title)]?.distinct()?.singleOrNull() ?: return@mapNotNull null
            val button = card.selectFirst("button") ?: return@mapNotNull null
            if (button.hasAttr("disabled") || !button.text().contains("В корзину", true)) return@mapNotNull null
            val price = Text.price(card.selectFirst("span.font-bold:contains(₸)")?.text())?.takeIf { it > 0 }
                ?: return@mapNotNull null
            val old = Text.price(card.selectFirst("del")?.text())?.takeIf { it > price }
            val image = card.selectFirst("img")?.absUrl("src")?.takeIf { it.startsWith("https://instashop.kz/") }
            val t = title.replace(prefix, "").replace(pack, "").trim()
            Offer(name, t, price, old, Text.volume(t), link, image)
        }
        return Page(rows.distinctBy { it.url }, false)
    }

    private fun category(group: String, title: String): String? {
        val t = key(title)
        return when {
            "вермут" in t || "аперитив" in t -> "vermouth"
            "бренди" in t || "арманьяк" in t -> "brandy"
            group != "mixed" && group != "other" -> group
            "текила" in t || "мескаль" in t -> "tequila"
            "джин" in t -> "gin"
            Regex("\\bром\\b").containsMatchIn(t) -> "rum"
            "абсент" in t || "ликер" in t || "ликёр" in t || "настойка" in t -> "liqueur"
            "виски" in t -> "whisky"
            "водка" in t -> "vodka"
            "коньяк" in t -> "cognac"
            "вино игр" in t || "шампан" in t -> "sparkling"
            "вино" in t -> "wine"
            "пиво" in t -> "beer"
            else -> null
        }
    }

    private val mutex = Mutex()
    private var cache = emptyMap<String, List<Offer>>()
    private var until = 0L
    suspend fun catalog(): Map<String, List<Offer>> = mutex.withLock {
        if (cache.isNotEmpty() && System.nanoTime() < until) return@withLock cache
        val pages = sections.chunked(2).flatMap { batch ->
            coroutineScope {
                batch.map { (group, path) -> async(Dispatchers.IO) {
                    val url = "$home/$path"
                    try {
                        parse(Http.get(url), url).offers.mapNotNull { o -> category(group, o.title)?.let { it to o } }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { emptyList() }
                } }.awaitAll()
            }
        }
        val result = pages.flatten().distinctBy { it.second.url }.groupBy({ it.first }, { it.second })
        if (result.isEmpty()) throw IOException("Витрина TOIMART недоступна")
        cache = result
        until = System.nanoTime() + (if (pages.any { it.isEmpty() }) 60L else 600L) * 1_000_000_000L
        result
    }

    override suspend fun search(q: Text.Query, fits: (Offer) -> Boolean): List<Offer> =
        catalog().values.flatten().filter(fits)
}
