package kz.naman.alkopoisk.core

import java.text.Normalizer

/** Разбор запроса и названий: нормализация, объём бутылки, русские написания брендов. */
object Text {
    private val categories = setOf(
        "виски", "водка", "вино", "пиво", "коньяк", "ром", "джин", "текила", "ликер", "шампанское",
        "вермут", "бренди", "whisky", "whiskey", "vodka", "wine", "beer", "cognac", "rum", "gin",
        "tequila", "liqueur", "brandy",
        "irish", "scotch", "blended", "original", "ирландский", "шотландский", // пишут не все магазины
    )

    /** Русское написание → как бренд обычно записан в магазинах. */
    private val latin: Map<String, String> = """
        джемесон джеймсон джемисон=jameson; джек=jack; дэниэлс дэниелс дениелс дениэлс даниэлс даниелс дэниэл=daniels
        джим=jim; бим=beam; джонни джони=johnnie; уокер волкер вокер=walker; баллантайнс балантайнс баллантайн балантайнз=ballantine
        чивас=chivas; ригал регал=regal; макаллан маккаллан=macallan; гленфиддик гленфидик=glenfiddich
        гленливет=glenlivet; гленморанджи=glenmorangie; лагавулин=lagavulin; лафройг=laphroaig; ардбег=ardbeg
        талискер=talisker; бушмилс=bushmills; талламор туламор тулламор=tullamore; дью=dew; дюарс=dewar
        вильям уильям=william; лоусонс лоусон=lawson; грантс=grant; граус=grouse; синглтон=singleton
        макнейр=mcnair; уайт=white; хорс=horse; лейбл=label; ред=red; блэк=black; голд=gold; блю=blue
        абсолют=absolut; финляндия=finlandia; смирнофф=smirnoff; грей=grey; гус=goose; онегин=onegin
        хеннесси хенесси хенеси=hennessy; мартель=martell; курвуазье=courvoisier; реми=remy; мартин=martin; камю=camus
        бакарди=bacardi; капитан=captain; морган=morgan; гавана=havana; клуб=club; закапа=zacapa
        бифитер=beefeater; гордонс=gordon; бомбей=bombay; сапфир=sapphire; хендрикс=hendrick; танкерей=tanqueray
        ольмека=olmeca; патрон=patron; сауза=sauza; хосе=jose; куэрво=cuervo
        егермейстер ягермейстер ягермайстер=jagermeister; бейлис бейлиз бейлис=bailey; бейлиc=bailey; калуа=kahlua; куантро=cointreau
        самбука=sambuca; бехеровка=becherovka; шеридан шериданс=sheridan; апероль=aperol; кампари=campari
        мартини=martini; чинзано=cinzano; просекко=prosecco; моет=moet; шандон=chandon; клико=clicquot
        асти=asti; кьянти=chianti; хайнекен=heineken; корона=corona; гиннесс гиннес=guinness; стелла=stella; будвайзер=budweiser
        хугарден=hoegaarden; дон=don; хулио=julio; монкей=monkey; шолдер=shoulder; хани=honey
    """.trimIndent().split('\n', ';').filter { '=' in it }.flatMap { e ->
        val (ru, en) = e.split('='); ru.trim().split(' ').map { it to en.trim() }
    }.toMap()

    /** «daniels» в запросе и «Daniel's» на сайте: без окончания находит больше. */
    private val possessive = setOf("daniels", "ballantines", "gordons", "grants", "baileys", "lawsons", "dewars")

    /** Бренды, которые магазины пишут и по-русски, и латиницей: ищем оба варианта. */
    private val pairs = listOf("белуга" to "beluga", "хортица" to "khortytsa", "онегин" to "onegin", "царская" to "tsarskaya", "немирофф" to "nemiroff")
    internal val toLatin = latin + pairs
    private val toCyr = pairs.associate { it.second to it.first }

    data class Query(val raw: String, val tokens: List<Set<String>>, val volume: Double?, val searches: List<String>, val syrup: Boolean = false)

    fun normalize(s: String): String =
        Normalizer.normalize(s.lowercase().replace('ё', 'е').replace("й", "\u0001"), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "").replace("\u0001", "й")
            .replace(Regex("&rsquo;|&#0?39;|['’`‘´]"), "")
            // V.S.O.P. и X.O. → vsop, xo
            .replace(Regex("(?<![\\p{L}\\p{N}])((?:\\p{L}\\.){1,}\\p{L})(?![\\p{L}\\p{N}])\\.?")) { it.groupValues[1].replace(".", "") }

    internal fun words(s: String) = normalize(s).split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    private const val NUM = "(\\d{1,3}(?:[.,]\\d{1,3})?)"
    internal val litres = Regex("$NUM\\s*(?:литр[а-я]*|л|l|lt)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
    internal val millis = Regex("(\\d{2,4})\\s*(?:мл|ml)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
    internal val bare = Regex("(?<![\\d.,])(0[.,]\\d{1,3})(?![\\d%]|\\s*%)")
    internal val tail = Regex("\\s(1|1[.,]0|1[.,]75|3|4[.,]5)\\s*$")

    fun volume(title: String): Double? {
        millis.find(title)?.let { return it.groupValues[1].toDouble() / 1000 }
        val m = litres.find(title) ?: bare.find(title) ?: tail.find(title) ?: return null
        return m.groupValues[1].replace(',', '.').toDouble().takeIf { it in 0.02..30.0 }
    }

    internal fun noVolume(s: String) = s.replace(millis, " ").replace(litres, " ").replace(bare, " ").replace(tail, " ")

    fun parse(raw: String): Query {
        val vol = volume(raw)
        if (Syrup.asked(raw)) return Query(raw.trim(), emptyList(), vol, listOf("сироп"), syrup = true)
        var s = raw.trim()
        if (vol != null) s = s.replace(millis, " ").replace(litres, " ").replace(bare, " ").replace(tail, " ")
        val all = words(s)
        val main = all.filter { it !in categories }.ifEmpty { all }
        val tokens = main.map { w -> setOfNotNull(w, toLatin[w], toCyr[w]) }
        val searches = linkedSetOf<String>()
        searches += main.joinToString(" ") { toLatin[it] ?: it }
        searches += main.joinToString(" ")
        // Магазины ищут фразу целиком и «chivas 12» не находят в «Chivas Regal 12»,
        // поэтому дополнительно спрашиваем одно главное слово, а лишнее отсеет matches().
        val anchor = main.map { toLatin[it] ?: it }.filter { w -> w.length >= 4 && w.none { it.isDigit() } }.maxByOrNull { it.length }
        if (anchor != null) searches += if (anchor in possessive) anchor.dropLast(1) else anchor
        if (main.any { it in toCyr }) searches += main.joinToString(" ") { toCyr[it] ?: it }
        return Query(raw.trim(), if (all.all { it in categories }) emptyList() else tokens, vol, searches.filter { it.isNotBlank() })
    }

    fun matches(title: String, q: Query): Boolean {
        if (q.syrup) return Syrup.matches(title, q.raw)
        val w = words(title)
        return q.tokens.all { alts -> alts.any { a -> w.any { same(it, a) } } }
    }

    private fun same(word: String, token: String): Boolean {
        if (word == token) return true
        if (token.all { it.isDigit() }) return false
        if (token.length >= 3 && word.startsWith(token)) return true
        if (token.length < 5 || word.length < 5) return false
        return distance1(word, token)
    }

    private fun distance1(a: String, b: String): Boolean {
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        var j = 0
        while (j < a.length - i && j < b.length - i && a[a.length - 1 - j] == b[b.length - 1 - j]) j++
        return maxOf(a.length, b.length) - i - j <= 1
    }

    fun price(s: String?): Int? = s?.filter { it.isDigit() }?.takeIf { it.length in 2..8 }?.toInt()
}
