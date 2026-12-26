package kz.naman.alkopoisk.core

/**
 * Сиропы. У каждого магазина свои марки, поэтому сравниваем их не по марке, а по вкусу:
 * «Карамель» — это Monin, 1883, Barline и другие. Вкус пишут то по-русски, то по-английски.
 */
object Syrup {
    private const val I = "сироп"
    private val word = Regex("сироп|syrup|monin|монин", RegexOption.IGNORE_CASE)
    private val other = Regex("пюре|помпа|дозатор для|подставк|основа для|топпинг для", RegexOption.IGNORE_CASE)

    fun isSyrup(title: String) = word.containsMatchIn(title) && !other.containsMatchIn(title)

    private val brands = listOf(
        "Monin" to "monin|монин", "1883" to "1883|routin|рутин", "Barline" to "barline|барлайн", "Barinoff" to "barinoff?|баринофф?",
        "Esko Bar" to "esko|эско", "Vedrenne" to "vedrenne|ведрен", "Barbados" to "barbados|барбадос", "Spoom" to "spoom|спум",
        "Add Sweety" to "add sweety", "Дары Памира" to "дары памира", "The Maple Treat" to "maple treat", "Домашний погребок" to "погребок",
    ).map { it.first to Regex(it.second, RegexOption.IGNORE_CASE) }

    fun brand(t: String): String? = brands.firstOrNull { it.second.containsMatchIn(oneScript(t)) }?.first

    /** Составные вкусы стоят раньше простых: «соленая карамель» не должна стать «карамелью». */
    private val flavours: List<Pair<String, Regex>> = """
        Соленая карамель=солен\p{L}* карамел|salted caramel
        Арахис карамелизированный=арахис карамел|caramelised peanut
        Шоколадное печенье=шоколадн\p{L}* печен|chocolate cookie
        Шоколадный батончик=шоколадн\p{L}* батон|hazelnut bar
        Белый шоколад=бел\p{L}* шоколад|шоколад бел|white chocolate
        Черничный маффин=черничн\p{L}* маффин|blueberry muffin
        Имбирный пряник=имбирн\p{L}* пряник|gingerbread
        Имбирный эль=имбирн\p{L}* эль|ginger ale
        Имбирное пиво=имбирн\p{L}* пиво|ginger beer
        Ирландский крем=ирландск|irish cream|айриш крим
        Холодный чай=холодн\p{L}* чай|iced tea
        Чай с пряностями=чай с прян|chai tea
        Тыквенный пирог=тыквенн\p{L}* пирог|pumpkin pie
        Пряная тыква=прян\p{L}* тыкв|pumpkin spice
        Пряный манго=прян\p{L}* манго|spicy mango
        Манго-маракуйя=манго[-, ]+маракуй
        Киви-лайм=киви[-, ]+лайм
        Белый персик=бел\p{L}* персик|white peach
        Цветок вишни=цвет\p{L}* вишн|cherry blossom
        Розовый грейпфрут=розов\p{L}* грейп|pink grapefruit
        Красный апельсин=красн\p{L}* апельсин|blood orange
        Зеленое яблоко=зелен\p{L}* яблок|green apple
        Зеленая мята=зелен\p{L}* мят|green mint
        Морозная мята=морозн\p{L}* мят|frosted mint
        Зеленая дыня=зелен\p{L}* дын|green melon
        Черная смородина=черн\p{L}* смород|black ?currant
        Красная смородина=красн\p{L}* смород|red ?currant
        Земляника=земляник|wild strawberry
        Лесная ягода=лесн\p{L}* ягод|red berries
        Лесной орех=лесн\p{L}* орех|фундук|hazelnut
        Маракуйя=маракуй|passion ?fruit
        Пина колада=пина.?колада|pina colada
        Блю кюрасао=блю.?к[ую]расао|blue cura
        Баббл-гам=бабл.?гам|баббл|жевательн|bubble ?gum
        Сахарный тростник=тростник|sugar cane|cane sugar
        Крем-брюле=крем.?брюле|creme brulee
        Трипл сек=трипл|triple sec
        Лимон-лайм=лайм\p{L}* и желт|lime juice
        Юзу=юзу|yuzu
        Мохито=мохито|mojito
        Карамель=карамел|caramel
        Ваниль=ванил|vanill?a
        Шоколад=шоколад|chocolate
        Кокос=кокос|coconut
        Миндаль=миндал|almond
        Амаретто=амаретто|amaretto
        Фисташка=фисташ|pistachio
        Макадамия=макадам|macadamia
        Ириска=ириск|ирис(?!\p{L})|butterscotch|toffee
        Клубника=клубник|strawberry
        Малина=малин|raspberry
        Ежевика=ежевик|blackberry
        Черника=черник|blueberry
        Клюква=клюкв|cranberry
        Вишня=вишн|cherry
        Гренадин=гренадин|grenadine
        Гранат=гранат|pomegranate
        Грейпфрут=грейпфрут|grapefruit
        Апельсин=апельсин|orange
        Мандарин=мандарин|tangerine
        Лимон=лимон|lemon
        Лайм=лайм|lime
        Манго=манго|mango
        Банан=банан|banan
        Киви=киви|kiwi
        Ананас=ананас|pineapple
        Персик=персик|peach
        Абрикос=абрикос|apricot
        Груша=груш|pear(?!\p{L})
        Яблоко=яблок|apple
        Арбуз=арбуз|watermelon
        Дыня=дын|melon
        Личи=личи|lychee
        Бузина=бузин|elder
        Лаванда=лаванд|lavender
        Роза=роза|rose(?!\p{L})
        Фиалка=фиалк|violet
        Тархун=тархун|tarragon
        Мята=мят|mint
        Огурец=огур|cucumber
        Базилик=базилик|basil
        Имбирь=имбир|ginger
        Корица=кориц|cinnamon
        Кардамон=кардамон|cardamom
        Барбарис=барбарис|barberry
        Кленовый=кленов|maple
        Мед=м[её]д(?!\p{L})|медов|honey
        Сахар=(?<!без )сахарн?(?!а)|(?<!cane )sugar
        Брауни=брауни|brownie
        Тирамису=тирамису|tiramisu
        Спекулос=спекул|speculoos
        Попкорн=попкорн|popcorn
        Кофе=кофе(?!\p{L})|coffee
        Кола=кола(?!\p{L})|(?<!\p{L})cola
        Апероль=апероль|aperol
        Арахис=арахис|peanut
        Ром=(?<!\p{L})ром(?!\p{L})|(?<!\p{L})rum(?!\p{L})
        Топинамбур=топинамбур
    """.trimIndent().lines().map { val (n, r) = it.split('=', limit = 2); n to Regex(r, RegexOption.IGNORE_CASE) }

    private val zero = Regex("без сахара|sugar[- ]?free|zero", RegexOption.IGNORE_CASE)

    private fun find(t: String): String? = flavours.firstOrNull { it.second.containsMatchIn(t) }?.first

    /** Вкус по названию. В скобках часто перевод, поэтому сначала смотрим вне их. */
    fun flavour(title: String): String? {
        val t = clean(title)
        val f = find(t.replace(Regex("\\([^)]*\\)"), " ")) ?: find(t) ?: return null
        return if (f == "Холодный чай") "$f: " + (find(t.replace(Regex("холодн\\p{L}* чай|iced tea", RegexOption.IGNORE_CASE), " ")) ?: "").lowercase() else f
    }

    private fun clean(t: String): String = brands.fold(oneScript(t).replace('ё', 'е').replace('ç', 'c')) { s, b -> s.replace(b.second, " ") }

    /** Имя для списка: вкус; незнакомый вкус берём из названия как есть. */
    fun name(title: String): String {
        val f = flavour(title) ?: clean(title).replace(Regex("\\([^)]*\\)"), " ").let(Text::noVolume)
            .replace(Regex("сиропа?|syrup|maison|стекло|glass|пэт|с дозатором|фитнес|(?<!\\p{L})bar(?!\\p{L})|без сахара", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("[^\\p{L}\\p{N} -]"), " ").replace(Regex("\\s+"), " ").trim().replaceFirstChar(Char::uppercase).ifEmpty { "Сироп" }
        return if (zero.containsMatchIn(title)) "$f, без сахара" else f
    }

    fun key(title: String) = "$I " + name(title).lowercase()
    fun isKey(k: String) = k.startsWith("$I ")

    /** Человек ищет сироп, если сказал это словом или назвал марку сиропов. */
    fun asked(raw: String) = isSyrup(raw) || Regex("barline|барлайн|barinof|баринофф?|esko|эско.?бар|1883|routin|spoom", RegexOption.IGNORE_CASE).containsMatchIn(raw)

    /** Подходит ли сироп к запросу вроде «сироп карамель» или «monin лайм». */
    fun matches(title: String, raw: String): Boolean {
        if (!isSyrup(title)) return false
        val b = brand(raw)
        if (b != null && brand(title) != b) return false
        if (zero.containsMatchIn(raw) && !zero.containsMatchIn(title)) return false
        val f = flavour(raw)
        if (f != null) return flavour(title) == f
        val rest = Text.words(Text.noVolume(clean(raw))).filter { it !in setOf("сироп", "сиропы", "сиропа", "syrup", "bar", "maison", "без", "сахара", "для", "кофе", "коктейлей") }
        val w = Text.words(title)
        return rest.all { r -> w.any { it.startsWith(r.dropLast(if (r.length > 5) 2 else 0)) } }
    }
}
