package kz.naman.alkopoisk.core

/** Напиток, собранный из предложений разных магазинов. */
data class Product(
    val name: String, val keys: Set<String>, val image: String?, val offers: List<Offer>,
    val color: String? = null, val taste: String? = null,
) {
    val stores: Int get() = offers.distinctBy { it.store }.size
}

/** Склейка одного и того же напитка, который магазины называют по-разному. */
object Products {
    private val percent = Regex("\\(?\\d{1,2}(?:[.,]\\d+)?\\s*(?:%|°)\\)?")
    private val young = Regex("(?<!\\d)[1-3]\\s*(?:y\\.?\\s?o\\.?|years?( old)?)(?!\\p{L})", RegexOption.IGNORE_CASE)
    private val age = Regex("(\\d{1,2})\\s*(?:y\\.?(?:\\s?o\\.?)?|years?(?: old)?|лет\\p{L}*|года?)(?!\\p{L})", RegexOption.IGNORE_CASE)

    /** Упаковка и подарки: на сам напиток не влияют. */
    private val pack = Regex(
        "\\+.*$|\\s[cс]о?\\s+(?:\\d|двумя|бо[лк]|стакан|рюмк|фляжк|носк|очк|шот|кол|кастер|кружк|магнит|подар).*$|" +
            "(?:в|in)\\s+(?:подарочн\\p{L}*|металлическ\\p{L}*|железн\\p{L}*|деревянн\\p{L}*|gift|metal|wooden)?\\s*(?:упаковк|коробк|туб|футляр|box|tube|tin)\\p{L}*|" +
            "(?<!\\p{L})(?:[пж]/уп?|п/к|пу|кор|gift box|giftbox|box|tube|тубус|туба)\\.?(?!\\p{L})", RegexOption.IGNORE_CASE,
    )

    private val freeWord = Regex("безалк|алкоголь\\s*0|non[- ]?alco|alcohol[- ]?free|0[.,]0(?!\\d)", RegexOption.IGNORE_CASE)
    private val weak = Regex("(?<![\\d.,])(\\d{1,2}(?:[.,]\\d+)?)\\s*%")

    /** Безалкогольное — это другой напиток, хоть и называется так же. */
    private fun isFree(t: String) = freeWord.containsMatchIn(t) || weak.find(t)?.let { it.groupValues[1].replace(',', '.').toDouble() <= 0.5 } == true

    private val colors = listOf("красное" to Regex("красн|\\bred\\b", RegexOption.IGNORE_CASE), "розовое" to Regex("розов|\\bros[eé]\\b", RegexOption.IGNORE_CASE), "белое" to Regex("бел(?:ое|ый)|\\bwhite\\b", RegexOption.IGNORE_CASE))
    private val tastes = listOf("полусладкое", "полусухое", "сладкое", "сухое")
    private val wine = Regex("вин[оа]|игрист|шампан", RegexOption.IGNORE_CASE)

    fun color(t: String): String? = if (wine.containsMatchIn(t)) colors.filter { it.second.containsMatchIn(t) }.singleOrNull()?.first else null
    fun taste(t: String): String? = if (wine.containsMatchIn(t)) t.lowercase().let { l -> tastes.firstOrNull { it in l } } else null
    private fun agree(a: String?, b: String?) = a == null || b == null || a == b

    /** Подходит ли предложение, найденное вживую, к напитку из каталога. */
    fun fits(p: Product, title: String) = key(title) in p.keys && agree(p.color, color(title)) && agree(p.taste, taste(title))

    /** Запросы к поиску магазинов: имя без запятых и апострофов, которые все пишут по-разному. */
    fun query(p: Product): Text.Query {
        val w = p.name.split(Regex("[^\\p{L}\\p{N}'.]+")).map { it.substringBefore('\'').trim('.') }.filter { it.length > 1 || it.any(Char::isDigit) }
            .ifEmpty { listOf(p.name) }
        val broad = setOf("chateau", "villa", "casa", "domaine", "marques", "old", "the", "vina", "игристое", "вино", "зеленая", "русский", "белая", "la", "de", "il", "don", "san")
        val s = linkedSetOf(w.take(2).joinToString(" "))
        if (w[0].length >= 4 && w[0].lowercase() !in broad) s += w[0]
        else w.drop(1).filter { it.length >= 4 }.maxByOrNull { it.length }?.let { s += it }
        return Text.Query(p.name, emptyList(), null, s.toList())
    }

    private val noise = (
        "виски виски водка вино пиво коньяк ром джин текила ликер шампанское вермут бренди whisky whiskey vodka wine beer cognac rum gin tequila liqueur brandy " +
            "шотландский ирландский американский японский купажированный односолодовый солодовый зерновой бурбон bourbon scotch blended irish single malt " +
            "красное белое розовое сухое полусухое полусладкое сладкое игристое брют тихое крепленое столовое светлое темное фильтрованное нефильтрованное пастеризованное " +
            "безалкогольное безалкогольный non alcoholic free alcohol банка фильтр паст пастериз св светл ст жестебанка напиток алкогольный спиртной настойка биттер аперитив арманьяк кальвадос граппа чача мескаль мезкаль абсент самбука " +
            "original ориджинал edition gift wooden tub tube aged regal the and with de la le di in of et y л l бут стекло жб can glass bottle шт new"
        ).split(' ').toSet()

    /** Ключ напитка: значимые слова без объёма, крепости, упаковки и порядка. */
    fun key(title: String): String {
        val t = strip(oneScript(title)).replace(young, " ").replace(age, " $1 ")
        val all = Text.words(t).map { w -> Text.toLatin[w] ?: w }.map { stem(it) }.filter { !Regex("(19|20)\\d\\d").matches(it) }
        val main = all.filter { it !in noise }
        return (main.ifEmpty { all } + listOfNotNull("безалк".takeIf { isFree(title) })).distinct().sorted().joinToString(" ")
    }

    /** «Сhivas» с русской С и «Bиски» с латинской B: приводим слово к той азбуке, которой в нём больше. */
    private fun oneScript(t: String) = Regex("\\p{L}+").replace(t) { m ->
        val w = m.value
        val cyr = w.count { it in 'А'..'я' }
        if (cyr == 0 || cyr == w.length) w
        else if (cyr * 2 > w.length) w.map { c -> LAT.indexOf(c).let { if (it >= 0) CYR[it] else c } }.joinToString("")
        else w.map { c -> CYR.indexOf(c).let { if (it >= 0) LAT[it] else c } }.joinToString("")
    }
    private const val CYR = "АВЕКМНОРСТХаеорсху"
    private const val LAT = "ABEKMHOPCTXaeopcxy"

    private fun stem(w: String) = if (w.length > 4 && w.endsWith("s") && !w.endsWith("ss")) w.dropLast(1) else w

    private fun strip(title: String) = title.replace(Regex("1\\s*уп\\S*|\\d+\\s*шт\\.?", RegexOption.IGNORE_CASE), " ").replace('ё', 'е').replace(pack, " ").replace(percent, " ")
        .replace(Text.millis, " ").replace(Text.litres, " ").replace(Text.bare, " ").replace(Text.tail, " ")

    private val lead = Regex("^(?:(?:сухое|полусухое|полусладкое|сладкое|красное|белое|розовое|игристое|шотландский|купажированный|односолодовый|солодовый|брют|виски|водка|вино|пиво|коньяк|ром|джин|текила|ликер|шампанское|вермут|бренди|биттер|настойка|аперитив|арманьяк|кальвадос|граппа|чача|мескаль|мезкаль|абсент|самбука)\\s+)+", RegexOption.IGNORE_CASE)

    /** Короткое имя для списка: без рода напитка, объёма и упаковки. */
    fun name(title: String): String = strip(title).replace(Regex("[\"«»()]"), " ").replace('`', '\'').replace('’', '\'')
        .replace(Regex("\\s+"), " ").trim(' ', ',', '.', '-').replace(lead, "").replace(Regex("\\s+([,.])"), "$1").trim(' ', ',', '.', '-')
        .replace(Regex("[\\s,]+(?:Can|Glass|Bottle|ст|жб)$", RegexOption.IGNORE_CASE), "")
        .ifEmpty { title }.let { if (isFree(title) && !it.contains("безалк", true)) "$it, безалкогольное" else it }.replaceFirstChar(Char::uppercase)

    fun group(offers: List<Offer>): List<Product> {
        val byKey = LinkedHashMap<String, MutableList<Offer>>()
        offers.forEach { byKey.getOrPut(key(it.title)) { ArrayList() } += it }
        // Одинаковый штрихкод склеивает ключи, но только если одно название — уточнение другого
        val parent = byKey.keys.associateWithTo(HashMap()) { it }
        fun root(k: String): String { var r = k; while (parent[r] != r) r = parent[r]!!; return r }
        val sets = byKey.keys.associateWith { it.split(' ').toSet() }
        byKey.entries.flatMap { (k, l) -> l.mapNotNull { o -> o.barcode?.let { it to k } } }.groupBy({ it.first }, { it.second }).values.forEach { ks ->
            val d = ks.distinct()
            for (i in 1 until d.size) {
                val a = sets[d[0]]!!; val b = sets[d[i]]!!
                val diff = (a - b) + (b - a)
                if ((a.containsAll(b) || b.containsAll(a)) && diff.none { w -> w.all(Char::isDigit) }) {
                    // не склеивать через третье название то, что между собой не сходится
                    val ra = root(d[0]); val rb = root(d[i])
                    val ma = byKey.keys.filter { root(it) == ra }; val mb = byKey.keys.filter { root(it) == rb }
                    if (ma.all { x -> mb.all { y -> sets[x]!!.containsAll(sets[y]!!) || sets[y]!!.containsAll(sets[x]!!) } }) parent[rb] = ra
                }
            }
        }
        return byKey.keys.groupBy { root(it) }.values.flatMap { ks ->
            val parts = byTraits(ks.flatMap { byKey[it]!! }.distinctBy { it.url })
            parts.map { build(ks.toSet(), it, parts.size > 1) }
        }
    }

    /** Одно имя, но разный цвет или сладость вина — разные напитки. */
    private fun byTraits(l: List<Offer>): List<List<Offer>> {
        val out = ArrayList<MutableList<Offer>>()
        l.sortedBy { listOfNotNull(color(it.title), taste(it.title)).size * -1 }.forEach { o ->
            val c = color(o.title); val t = taste(o.title)
            (out.firstOrNull { g -> g.all { agree(color(it.title), c) && agree(taste(it.title), t) } } ?: ArrayList<Offer>().also { out += it }) += o
        }
        return out
    }

    private fun build(ks: Set<String>, l: List<Offer>, split: Boolean): Product {
            val color = l.firstNotNullOfOrNull { color(it.title) }; val taste = l.firstNotNullOfOrNull { taste(it.title) }
            val names = l.map { name(it.title) }
            var best = names.groupingBy { it }.eachCount().entries.sortedWith(compareBy({ -it.value }, { it.key.length })).first().key
            if (split) listOfNotNull(color, taste).filter { !best.contains(it.take(5), true) }.let { if (it.isNotEmpty()) best += ", " + it.joinToString(" ") }
            return Product(best, ks, l.firstNotNullOfOrNull { it.image?.takeIf(String::isNotBlank) }, l, color, taste)
    }
}
