package kz.naman.alkopoisk.core

import org.json.JSONException
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Абзац описания; [title] — подзаголовок вроде «Вкус». */
data class Para(val title: String?, val text: String)

/** Что это за напиток. [source] — чей текст; null — ни у кого не нашлось, текст наш. */
data class About(val facts: List<Pair<String, String>>, val text: List<Para>, val source: String?)

/** Описание берём вживую с карточки товара: у каждого магазина своя разметка. */
object Abouts {
    private val cache = ConcurrentHashMap<String, About>()

    /** У кого описания подробнее, к тому идём раньше. */
    private val order = listOf("XO", "Elitalco", "Champagne", "AlmaWine", "Alcomag", "Lux Alco", "Magnum", "Ruby Market", "Coffeemag", "Coffee Hub", "Royal Farfor")

    /** Тот же напиток в других магазинах. Сиропы разных марок друг друга не описывают. */
    fun similar(o: Offer, all: List<Offer>): List<Offer> {
        val k = Products.key(o.title); val b = Syrup.brand(o.title)
        return listOf(o) + all.filter { it.url != o.url && Products.key(it.title) == k && (!Syrup.isSyrup(o.title) || Syrup.brand(it.title) == b) }
    }

    /** Первое предложение — то, что открыл человек: его карточка важнее. Остальные нужны, если там пусто. */
    suspend fun load(offers: List<Offer>): About {
        val first = offers.first()
        val turn = listOf(first) + offers.drop(1).filter { it.store != first.store }.filter { it.store in order }.sortedBy { order.indexOf(it.store) }.distinctBy { it.store }
        var facts = emptyList<Pair<String, String>>()
        for (o in turn.take(4)) {
            val a = cache[o.url] ?: try { parse(o.store, Http.get(pageUrl(o)), o.title).also { cache[o.url] = it } } catch (_: IOException) { continue } catch (_: JSONException) { continue }
            if (facts.isEmpty()) facts = a.facts
            if (a.text.sumOf { it.text.length } >= 60) return a.copy(facts = facts)
        }
        return About(facts, listOf(Para(null, general(first.title))), null)
    }

    private fun pageUrl(o: Offer) = if (o.store == Xo.name) o.url.substringBefore('?') + ".json" else o.url

    fun parse(store: String, body: String, title: String): About {
        if (store == Xo.name) return xo(JSONObject(body), title)
        val d = Jsoup.parse(body)
        fun pairs(row: String, name: String, value: String) = d.select(row).mapNotNull { r -> (r.selectFirst(name)?.text() ?: return@mapNotNull null) to (r.selectFirst(value)?.text() ?: return@mapNotNull null) }
        val (facts, text) = when (store) {
            AlmaWine.name -> pairs(".properties__item", ".properties__title", ".properties__value") to d.select(".detail-text-wrap .ordered-block__text")
            Elitalco.name -> pairs(".parameter-table-box tr", "th", "td") to d.select(".product-description")
            LuxAlco.name -> d.select(".detailBrand").map { it.select("span").text() to it.ownText() } to d.select(".detailDescr")
            Alcomag.name -> d.select(".product-column-info > div").map { it.ownText() to it.select("span").text() } to d.select(".description-text")
            Champagne.name -> pairs(".list-description li", ".name", ".value") to d.select(".description-block")
            KaspiStore.MAGNUM, KaspiStore.RUBY, KaspiStore.AGIP -> pairs(".specifications-list__specs", "dt", "dd") to d.select(".container.description")
            Coffeemag.name -> pairs(".cm-attributes > div", "dt", "dd") to d.select("[itemprop=description]")
            else -> pairs("[data-qaid=attribute_item]", "[data-qaid=attribute_name]", "[data-qaid=attribute_value]") to d.select("[data-qaid=description-content] [class^=UserContent]")
        }
        return About(facts(facts), text(text, title), store)
    }

    private fun xo(j: JSONObject, title: String): About {
        val p = j.optJSONObject("product") ?: j
        val names = p.optJSONArray("properties")?.let { a -> (0 until a.length()).map(a::getJSONObject).associate { it.getLong("id") to it.getString("title") } }.orEmpty()
        val f = p.optJSONArray("characteristics")?.let { a -> (0 until a.length()).map(a::getJSONObject).mapNotNull { c -> names[c.getLong("property_id")]?.let { it to c.getString("title") } } }.orEmpty()
            .groupBy({ it.first }, { it.second }).map { (k, v) -> k to v.distinct().joinToString(", ") }
        val html = listOf("short_description", "description").map { if (p.isNull(it)) "" else p.optString(it) }
        return About(facts(f), text(html.map { Jsoup.parseBodyFragment(it).body() }, title), Xo.name)
    }

    private fun re(s: String) = Regex(s, RegexOption.IGNORE_CASE)

    /** Показываем только то, что говорит о самом напитке; артикулы, коробки и сроки не нужны. */
    private val wanted = listOf(
        "Тип" to re("^(?:тип|вид|категория)(?: (?:виски|вина|напитка|водки|пива|коньяка|рома|джина))?$"), "Страна" to re("^(?:страна.*|производство|регион)$"), "Крепость" to re("^(?:крепость|содержание алкоголя).*"),
        "Выдержка" to re("^(?:выдержка|возраст|срок выдержки)$"), "Бочки" to re("^выдержка в бочках$|^бочк.*"), "Цвет" to re("^цвет(?: вина)?$"), "Сахар" to re("^(?:сахар|содержание сахара|сладость)$"),
        "Виноград" to re("^(?:виноград|сорт.*винограда|сорт)$"), "Вкус" to re("^вкус.*"), "Аромат" to re("^аромат$"), "С чем подавать" to re("^(?:гастрономия|гастрономическ.*)$"), "Состав" to re("^состав$"),
        "Бренд" to re("^бренд$"), "Производитель" to re("^производитель$"),
    )

    private fun facts(l: List<Pair<String, String>>): List<Pair<String, String>> {
        val clean = l.map { (k, v) -> k.trim(' ', ':', '\u00A0') to v.replace(" ,", ",").replace(Regex("\\s+"), " ").trim() }.filter { it.second.isNotEmpty() && it.second != "-" && !(it.first.startsWith("Крепость", true) && it.second in listOf("0", "0%")) }
        val r = wanted.mapNotNull { (n, x) -> clean.firstOrNull { x.matches(it.first) }?.let { n to it.second } }.map { (n, v) ->
            n to when { n == "Крепость" && v.all { it.isDigit() || it in ".," } -> "$v%"; n == "Страна" && v.startsWith("Сша") -> v.replace("Сша", "США"); else -> v.replaceFirstChar(Char::uppercase) }
        }
        val brand = r.firstOrNull { it.first == "Бренд" }?.second
        return r.filter { it.first != "Производитель" || it.second != brand }
    }

    private val junk = re("^(?:бренд|вес|срок годности|тара|об[ъь][её]м|артикул|штрихкод|упаковка)[^.]{0,40}:|^срок годности|условия хранения|купить|закаж|заказать|доставк|интернет-магазин|алматы|скидк|наш(?:ем|его) (?:магазин|сайт)")
    private const val HEAD = '\u0001'
    private const val LIMIT = 1800

    private fun text(roots: List<Element>, title: String): List<Para> {
        val out = ArrayList<Para>(); var size = 0; var head: String? = null
        for (line in roots.flatMap(::lines)) {
            if (line[0] == HEAD) { head = line.drop(1).trim(' ', ':').takeIf { !it.equals("описание", true) && it.isNotEmpty() }; continue }
            if (junk.containsMatchIn(line) || Text.normalize(line) == Text.normalize(title) || (head == null && line.length < 25) || out.any { it.text == line }) continue
            if (size > 0 && size + line.length > LIMIT) break
            out += Para(head, line); size += line.length; head = null
        }
        return out
    }

    private fun lines(root: Element): List<String> {
        val r = root.clone()
        r.select("script, style, button, svg, table, .ordered-block__spoiler").remove()
        r.select("*").forEach { e -> e.textNodes().forEach { it.text(it.wholeText.replace(Regex("[\\s\u00A0]+"), " ")) } }
        r.select("h1, h2, h3, h4, h5, h6, span.title, p:has(> strong:only-child), p:has(> b:only-child)")
            .filter { (it.tagName() != "p" || it.ownText().isBlank()) && it.text().length in 2..45 }.forEach { it.text(HEAD + it.text()) }
        r.select("br").forEach { it.after(TextNode("\n")) }
        r.select("p, div, li, ul, h1, h2, h3, h4, h5, h6, span.title").forEach { it.prependChild(TextNode("\n")); it.appendChild(TextNode("\n")) }
        return Parser.unescapeEntities(r.wholeText(), false).split('\n')
            .map { it.replace(Regex("[\\p{So}\uFE0F]"), "").replace(Regex(" +"), " ").trim().removePrefix("- ").removePrefix("— ").trim() }.filter { it.isNotEmpty() && it != HEAD.toString() }
    }

    private val kinds = listOf(
        "бурбон|bourbon" to "Бурбон: американский виски в основном из кукурузы, выдержан в новых обожжённых дубовых бочках. Обычно сладковатый, с ванилью и карамелью.",
        "виски|whisk" to "Виски: крепкий напиток из зерна, выдержанный в дубовых бочках.",
        "соджу|soju" to "Соджу: корейский напиток мягче водки, часто с фруктовым вкусом. Пьют охлаждённым.",
        "водка|vodka" to "Водка: крепкий напиток из очищенного спирта и воды, без выдержки.",
        "коньяк|cognac" to "Коньяк: крепкий напиток из белого вина, дважды перегнанного и выдержанного в дубовых бочках.",
        "бренди|brandy|арманьяк|кальвадос|граппа|чача" to "Напиток из перегнанного виноградного или фруктового сырья, родственник коньяка.",
        "шампанск|игрист|просекко|prosecco|lambrusco|spumante|cava" to "Игристое вино: с пузырьками, подают хорошо охлаждённым.",
        "вермут|vermouth" to "Вермут: вино, настоянное на травах и пряностях. Пьют со льдом и в коктейлях.",
        "вино|wine" to "Вино: напиток из перебродившего виноградного сока.", "пив|beer" to "Пиво: слабоалкогольный напиток из солода и хмеля.",
        "(?<!\\p{L})ром(?!\\p{L})|(?<!\\p{L})rum" to "Ром: крепкий напиток из сахарного тростника. Хорош сам по себе и в коктейлях.",
        "джин|(?<!\\p{L})gin" to "Джин: крепкий напиток с можжевельником и травами. Чаще всего пьют с тоником.",
        "текила|мескаль|мезкаль|tequila|mezcal" to "Мексиканский крепкий напиток из агавы.", "ликер|ликёр|liqueur" to "Ликёр: сладкий напиток на спирту с фруктами, травами или сливками.",
        "настойк|биттер|бальзам|bitter" to "Настойка: спирт, настоянный на травах, ягодах или пряностях.",
    ).map { re(it.first) to it.second }

    /** Запасной текст, когда магазины ничего не написали. */
    fun general(title: String): String {
        if (Syrup.isSyrup(title)) return listOfNotNull("Сироп" + (Syrup.brand(title)?.let { " $it" } ?: ""), Syrup.name(title).takeIf { it != "Сироп" }?.let { "вкус: ${it.lowercase()}" }).joinToString(", ") +
            ". Добавляют в кофе, коктейли, лимонады и десерты."
        return kinds.firstOrNull { it.first.containsMatchIn(title) }?.second ?: "Магазины не дали описания этого напитка."
    }
}
