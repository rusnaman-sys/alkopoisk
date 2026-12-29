package kz.naman.alkopoisk

import kotlinx.coroutines.*
import kz.naman.alkopoisk.core.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.Instant

/** Раздел каталога и где он лежит в каждом магазине. */
class Section(val id: String, val title: String, val xo: List<String>, val alma: List<String>, val elit: List<String>, val lux: List<String>, val champ: List<String>)

private fun s(id: String, title: String, xo: String, alma: String, elit: String, lux: String = "", champ: String = "") =
    Section(id, title, xo.list(), alma.list(), elit.list(), lux.list(), champ.list())
private fun String.list() = split(' ').filter { it.isNotEmpty() }

val sections = listOf(
    s("whisky", "Виски", "whiskey", "krepkiy_alkogol/viski", "whisky", "wiskey", "виски"),
    s("vodka", "Водка", "vodka", "krepkiy_alkogol/vodka", "vodka", "vodka", "водка"),
    s("cognac", "Коньяк", "cognac", "krepkiy_alkogol/konyak", "cognac", "kognac", "коньяк"),
    s("wine", "Вино", "wine", "vino", "wine", "wine", "вино"),
    s("sparkling", "Игристое и шампанское", "igristoe-vino champagne", "shampanskoe_i_igristye_vina", "champagnes sparkling", "", "шампанское игристое"),
    s("beer", "Пиво", "beer", "pivo", "beer", "beer", "пиво"),
    s("rum", "Ром", "rum", "krepkiy_alkogol/rom", "rum", "rom", "ром"),
    s("gin", "Джин", "Gin", "krepkiy_alkogol/dzhin", "gin", "", "джин"),
    s("tequila", "Текила и мескаль", "tequila meskal", "krepkiy_alkogol/tekila krepkiy_alkogol/meskal", "tequila mezcal", "tequila", "текила мескаль"),
    s("liqueur", "Ликёры и настойки", "liqueur nastoyka absinthe", "krepkiy_alkogol/liker krepkiy_alkogol/nastoyki krepkiy_alkogol/bitter krepkiy_alkogol/ledyanoy_jagermeister", "liqueur bitter absent sambuka", "liker", "ликер биттер"),
    s("vermouth", "Вермут и аперитив", "vermouth", "slaboalkogolnye_napitki/vermut slaboalkogolnye_napitki/aperitiv", "aperitive", "", "вермут аперитив"),
    s("brandy", "Бренди и другое", "brendi armanyak kalvados chacha", "krepkiy_alkogol/brendi krepkiy_alkogol/armanyak krepkiy_alkogol/kalvados krepkiy_alkogol/grappa krepkiy_alkogol/chacha", "brandy armagnac calvados grappa chacha pisko", "", "бренди арманьяк кальвадос граппа"),
    s(SYRUP, "Сиропы", "", "", ""),
)

/** Сиропы собираются иначе: у каждого магазина один раздел, а среди магазинов есть кофейные. */
private const val SYRUP = "syrup"

private const val PAUSE = 350L

/** Страницы раздела, пока приходят новые товары. */
private suspend fun pages(store: Store, max: Int, url: (Int) -> String): List<Offer> {
    val seen = LinkedHashMap<String, Offer>()
    for (p in 1..max) {
        val u = url(p)
        val got = try { store.parse(store.load(u), u).offers } catch (e: Exception) {
            if (p == 1) System.err.println("${store.name} $u: $e"); break
        }
        if (p == 1 && got.isEmpty()) System.err.println("${store.name} $u: страница без товаров")
        val n = seen.size
        got.forEach { seen.putIfAbsent(it.url, it) }
        if (seen.size == n) break
        delay(PAUSE)
    }
    return seen.values.toList()
}

private suspend fun champagne(s: Section): List<Offer> = s.champ.flatMap { w ->
    val u = Champagne.searchUrl(w)
    delay(PAUSE)
    try { Champagne.parse(Http.get(u), u).offers.filter { Text.normalize(it.title).startsWith(w.replace('ё', 'е')) } } catch (e: Exception) { System.err.println("Champagne $w: $e"); emptyList() }
}

/** Разделы сайта XO в Астане названы иначе, чем в Алматы. */
private val xoAstana = mapOf(
    "whisky" to "whisky", "vodka" to "vodka", "cognac" to "cognac", "wine" to "wine port-wine", "sparkling" to "sparkling-champagne", "beer" to "beer", "rum" to "rum", "gin" to "gin",
    "tequila" to "tequila mezcal", "liqueur" to "liqueur infusions absinthe", "vermouth" to "vermouth", "brandy" to "brandy armagnac kalvados chacha", SYRUP to "syrups",
)

/** Небольшие магазины города: берём витрину целиком, раздел узнаём по названию. */
private fun shelves(city: City): suspend (Section) -> List<Offer> =
    { s -> city.stores.filterIsInstance<ShelfStore>().flatMap { st -> try { st.all() } catch (e: Exception) { System.err.println("${st.name}: $e"); emptyList() }.filter { st.section(it.title) == s.id } } }

private fun astana(): List<suspend (Section) -> List<Offer>> = listOf(
    { s -> xoAstana[s.id].orEmpty().list().flatMap { c -> pages(XoAstana, 40) { "${XoAstana.home}/collection/$c.json?page_size=100&page=$it" } } },
    { s -> s.alma.flatMap { c -> pages(AlmaWineAstana, 80) { "${AlmaWineAstana.home}/catalog/$c/" + if (it > 1) "?PAGEN_1=$it" else "" } } },
    shelves(City.Astana),
)

/** Alcomag в обход не входит: его robots.txt закрывает страницы с параметрами. Его цены приложение спрашивает вживую. */
private suspend fun crawl(city: City): Map<String, List<Offer>> = coroutineScope {
    val jobs = if (city == City.Astana) astana() else if (city != City.Almaty) listOf(shelves(city)) else listOf<suspend (Section) -> List<Offer>>(
        { s -> s.xo.flatMap { c -> pages(Xo, 40) { "${Xo.home}/collection/$c.json?page_size=100&page=$it" } } },
        { s -> s.alma.flatMap { c -> pages(AlmaWine, 80) { "${AlmaWine.home}/catalog/$c/" + if (it > 1) "?PAGEN_1=$it" else "" } } },
        { s -> s.elit.flatMap { c -> pages(Elitalco, 90) { "${Elitalco.home}/ru/catalog/$c/" + if (it > 1) "?page=$it" else "" } } },
        { s -> s.lux.flatMap { c -> pages(LuxAlco, 90) { "${LuxAlco.home}/shop/$c" + if (it > 1) "?page=$it" else "" } } },
        { s -> champagne(s) },
        { s -> if (s.id != SYRUP) emptyList() else (City.Almaty.syrupStores - Magnum).flatMap { st -> try { st.syrups() } catch (e: Exception) { System.err.println("${st.name} сиропы: $e"); emptyList() } } },
    )
    val parts = jobs.map { j -> async { sections.associate { it.id to j(it) } } }.awaitAll()
    sections.associate { s -> s.id to parts.flatMap { it[s.id]!! }.distinctBy { it.url } }
}

/** Списки Kaspi (Магнум, Ruby Market) собирает tools/kaspi.py раньше этой программы; старше трёх дней не берём, лучше без цены, чем с неверной. */
private fun kaspi(store: KaspiStore, f: File): Pair<Map<String, List<Offer>>, Instant>? {
    if (!f.exists()) return null
    val j = JSONObject(f.readText()); val at = Instant.parse(j.getString("at"))
    if (java.time.Duration.between(at, Instant.now()).toDays() >= 3) { System.err.println("${store.name}: данные устарели"); return null }
    return sections.associate { s -> s.id to (j.optJSONArray(s.id) ?: JSONArray()).mapNotNull { store.offer(it as JSONObject) }.filter { s.id != SYRUP || Syrup.isSyrup(it.title) } } to at
}

/** Объёмы Champagne есть только на карточках. Известные помним, новых за раз берём не больше [budget]. */
private suspend fun volumes(all: Map<String, List<Offer>>, known: MutableMap<String, Double>, budget: Int) {
    var left = budget
    for (o in all.values.flatten()) {
        if (o.store != Champagne.name || o.volume != null || o.url in known) continue
        if (left-- <= 0) break
        try { val v = Champagne.volumes(Http.get(o.url)); known += v; if (o.url !in v) known[o.url] = 0.0 } catch (_: Exception) { }
        delay(PAUSE)
    }
}

/** Собирает каталог города в папку [out]. [min] — меньше скольких предложений каталог считаем неполным. */
private suspend fun build(city: City, out: File, min: Int, budget: Int = 0, raw: File? = null) {
    out.mkdirs()
    println("== ${city.title}")
    val volFile = File(out, "volumes.json")
    val known = HashMap<String, Double>()
    if (volFile.exists()) JSONObject(volFile.readText()).let { j -> j.keys().forEach { known[it] = j.getDouble(it) } }
    // Прошлые цены по магазинам: ими закрываем дыру, если магазин сегодня не ответил
    val old: Map<String, List<Offer>> = sections.associate { s -> s.id to File(out, "${s.id}.json").let { f -> if (f.exists()) CatalogJson.products(f.readText()).flatMap { it.offers }.distinctBy { it.url } else emptyList() } }
    val marks = File(out, "stores.json")
    val seen = HashMap<String, Instant>()
    if (marks.exists()) JSONObject(marks.readText()).let { j -> j.keys().forEach { seen[it] = Instant.parse(j.getString(it)) } }
    val offline = System.getenv("OFFLINE") != null
    val found: Map<String, List<Offer>> = if (offline) old.mapValues { (_, l) -> l.filter { !KaspiStore.sells(it.store) && it.store != Toimart.name } }
    else if (raw?.exists() == true) JSONObject(raw.readText()).let { j -> sections.associate { s -> s.id to j.getJSONArray(s.id).map { CatalogJson.offer(it as JSONObject) } } }
    else crawl(city).also { m -> raw?.writeText(JSONObject().apply { m.forEach { (k, v) -> put(k, JSONArray(v.map { CatalogJson.offer(it) })) } }.toString()) }
    val lists = city.stores.filterIsInstance<KaspiStore>().mapNotNull { st -> kaspi(st, File(out, st.file))?.let { st.name to it } }.toMap()
    // Список прошлых дней показываем, но за сегодняшние цены не выдаём
    val aged = lists.filterValues { (_, at) -> java.time.Duration.between(at, Instant.now()).toHours() >= 30 }.keys
    val tm = if (city != City.Almaty) emptyMap() else if (offline) old.mapValues { (_, l) -> l.filter { it.store == Toimart.name } } else try { Toimart.catalog() } catch (e: java.io.IOException) {
        System.err.println("TOIMART: $e")
        emptyMap()
    }
    val fresh = found.mapValues { (k, v) -> v + lists.values.flatMap { it.first[k].orEmpty() } + tm[k].orEmpty() }
    val now = Instant.now()
    val kept = keep(old, fresh, seen, now).filterNot(KaspiStore::sells).toSet() // у Kaspi своя отметка времени
    kept.forEach { System.err.println("$it: сегодня почти пусто, оставляем цены от ${seen[it] ?: "прошлого раза"}") }
    fresh.values.flatten().map { it.store }.toSet().minus(kept).forEach { seen[it] = now }
    kept.forEach { seen.putIfAbsent(it, now) }
    val all = sections.associate { s -> s.id to fresh[s.id].orEmpty().filter { it.store !in kept } + old[s.id].orEmpty().filter { it.store in kept } }
    val total = all.values.sumOf { it.size }
    val stores = all.values.flatten().groupingBy { it.store }.eachCount()
    println("${city.title}: всего $total, $stores")
    // Полупустой каталог не публикуем: пусть останется вчерашний. Проверяем до первой записи в папку
    check(total > min && stores.size >= if (city == City.Almaty || city == City.Astana) 3 else 1) { "Каталог неполный (${city.title}): $total предложений, магазины $stores" }
    // Повреждённую историю не заменяем пустой: программа упадёт, и останется вчерашний каталог
    val day = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Almaty")).toEpochDay().toInt()
    val priceFile = File(out, "prices.json")
    val history = PriceHistory(priceFile.takeIf { it.exists() }?.readText())
    if (budget > 0) { volumes(all, known, budget); volFile.writeText(JSONObject(known as Map<*, *>).toString()) }

    // Старые цены не выдаём за сегодняшние: ни в историю, ни в уведомления, ни в акции
    val latest = all.values.flatten().filter { it.store !in kept && it.store !in aged }.associate { it.url to it.price }
    latest.forEach { (u, p) -> history.record(u, p, day) }
    val grouped = LinkedHashMap<String, List<Product>>()
    val index = JSONArray()
    for (s in sections) {
        val offers = all[s.id]!!.map { o -> if (o.volume == null) o.copy(volume = known[o.url]?.takeIf { it > 0 }) else o }
        val products = Products.group(offers).sortedWith(compareBy({ -it.stores }, { -it.offers.size }, { it.name.lowercase() }))
        grouped[s.id] = products
        println("%-10s предложений %4d, напитков %4d, в 2+ магазинах %4d, без объёма %3d | %s".format(s.id, offers.size, products.size, products.count { it.stores > 1 },
            offers.count { it.volume == null }, offers.groupingBy { it.store }.eachCount()))
        File(out, "${s.id}.json").writeText(CatalogJson.products(products))
        if (products.isNotEmpty() || city == City.Almaty) index.put(JSONObject().put("id", s.id).put("t", s.title).put("n", products.size).put("i", products.firstOrNull { it.image != null }?.image))
    }
    val deals = Deals.find(grouped, history, day).filter { it.offer.store !in kept && it.offer.store !in aged }
    println("Акции: магазины объявили ${all.values.flatten().count { it.oldPrice != null }}, проверку прошли ${deals.size}: ${deals.groupingBy { it.proof }.eachCount()}")
    File(out, "deals.json").writeText(Deals.save(deals))
    File(out, "latest.json").writeText(JSONObject(latest as Map<*, *>).toString())
    priceFile.writeText(history.save(day))
    marks.writeText(JSONObject(seen.mapValues { it.value.toString() } as Map<*, *>).toString())
    File(out, "index.json").writeText(JSONObject().put("at", Instant.now().toString()).put("sections", index).put("deals", deals.size).toString())
}

/** Аргументы: папка результата, лимит карточек Champagne, файл сырых данных Алматы (для отладки склейки). ONLY=astana собирает один город,
 * OFFLINE=1 пересобирает из уже скачанного, не обращаясь к магазинам. */
fun main(a: Array<String>) = runBlocking {
    val out = File(a.getOrElse(0) { "out" })
    val only = System.getenv("ONLY")
    if (only == null || only == City.Almaty.id) build(City.Almaty, out, 2000, a.getOrNull(1)?.toInt() ?: 400, a.getOrNull(2)?.let(::File))
    // Сбой в другом городе не должен оставить Алматы без свежих цен: в папке города остаётся вчерашнее
    for (c in City.entries - City.Almaty) if (only == null || only == c.id)
        try { build(c, File(out, c.id), when (c) { City.Astana -> 800; City.Atyrau -> 40; else -> 300 }) } catch (e: Exception) { System.err.println("${c.title}: $e"); if (only != null) throw e }
}
