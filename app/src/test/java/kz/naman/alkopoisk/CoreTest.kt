package kz.naman.alkopoisk

import kotlinx.coroutines.runBlocking
import kz.naman.alkopoisk.core.*
import org.junit.Assert.*
import org.junit.Assert
import org.junit.Assume
import org.junit.Test

class CoreTest {
    @Test fun volumes() {
        mapOf("Виски Jameson 0,5 л." to .5, "Виски Jameson 50 мл." to .05, "Jameson Irish Whiskey 40% (0,7L)" to .7,
            "Виски Jameson 1L" to 1.0, "Jameson Irish Whiskey 1" to 1.0, "Виски Jameson Crested 40% 0,7" to .7,
            "Виски Jack Daniel’s 0.70L" to .7, "Водка FINLANDIA 1,75 л." to 1.75, "Jameson Original 4,5 L" to 4.5,
            "Chivas Regal 12 yo 4,5 литра" to 4.5, "Chivas Regal 18" to null, "Виски Talisker 10 YO 45,8%" to null)
            .forEach { (t, v) -> assertEquals(t, v, Text.volume(t)) }
    }
    @Test fun release() {
        val r = Updater.parse("""{"tag_name":"v1.0.12","assets":[{"name":"alkopoisk.apk","size":5,"browser_download_url":"https://x/a.apk"}]}""")!!
        assertEquals(12, r.code); assertEquals("1.0.12", r.version)
    }
    private fun o(st: String, t: String, u: String, b: String? = null) = Offer(st, t, 1000, null, Text.volume(t), u, null, b)
    @Test fun sameDrink() {
        for (t in listOf("Jameson Irish Whiskey 0,7", "Виски Jameson Irish Whiskey 40% (0,7L)", "Jameson Original 4,5 L", "Виски \"Jameson\"", "Виски Jameson 0,7 л. В подарочной упаковке с 2 бокалами"))
            assertEquals(t, "jameson", Products.key(t))
        assertEquals(Products.key("Виски Chivas Regal 12 YO 40% (0,5L)"), Products.key("Виски Сhivas Regal 12 Y.O 0.50L")) // русская С
        assertEquals(Products.key("Виски Jack Daniel’s 0.70L"), Products.key("Виски Jack Daniel`s 40% (0,7L)"))
        assertNotEquals(Products.key("Виски Jameson Orange 0,7 л."), Products.key("Виски Jameson 0,7 л."))
        assertNotEquals(Products.key("Виски Glenfiddich 12 0,7"), Products.key("Виски Glenfiddich 15 0,7"))
        assertNotEquals(Products.key("Пиво Krombacher Pils 0% Glass (0,33L)"), Products.key("Пиво Krombacher Pils 4,8% Can (0,5L)"))
    }
    @Test fun grouping() {
        val g = Products.group(listOf(o("A", "Виски Glenfiddich 15 0,7", "1", "50001"), o("B", "Виски Glenfiddich 15 Y.O. Solera 0.7L", "2", "50001"),
            o("A", "Вино Арба красное сухое 0,75", "3"), o("B", "Вино Арба белое сухое 0,75", "4")))
        assertEquals(3, g.size)
        assertEquals(2, g.first { "15 glenfiddich" in it.keys }.offers.size)
        assertEquals(g, CatalogJson.products(CatalogJson.products(g)))
    }
    @Test fun livePrices() {
        val old = listOf(o("A", "X 0,7 л", "1"), o("A", "X 1 л", "2"), o("B", "X 0,7 л", "3"))
        val p = Product("X", setOf("x"), null, old)
        val s = ProductState(p, old, listOf(StoreStatus("A", "", null), StoreStatus("B", "", null))).merge("A", listOf(old[0].copy(price = 900))).merge("B", null)
        assertEquals(setOf("1"), s.live); assertEquals(3, s.offers.size); assertEquals(900, s.offers.first { it.url == "1" }.price)
        assertEquals(listOf(2, -1), s.stores.map { it.found }); assertFalse(s.loading)
    }
    private fun x(st: String, t: String, p: Int) = Offer(st, t, p, null, Text.volume(t), "$st/$t", null)
    @Test fun cart() {
        val j = listOf(x("A", "Виски Jameson 0,7 л", 100), x("B", "Jameson Irish Whiskey 0,7", 120), x("A", "Виски Jameson 1 л", 150), x("A", "Виски Jameson Orange 0,7 л", 90))
        val b = listOf(x("A", "Водка Beluga 0,5 л", 80), x("B", "Водка Белуга 0.5L", 50))
        var c = Cart.add(emptyList(), j[1], j)
        assertEquals(2, c[0].product.offers.size) // другой объём и Orange не подмешались
        c = Cart.add(c, j[1], j); c = Cart.add(c, b[0], b)
        assertEquals(listOf(2, 1), c.map { it.qty }); assertEquals(320, c.sumOf { it.sum })
        val best = Cart.cheapest(c); assertEquals(250, best.total); assertEquals(2, best.stores.size)
        val one = Cart.oneStore(c)!!; assertEquals(280, one.total); assertEquals(listOf("A"), one.stores)
        assertEquals(280, Cart.pick(c, one.urls).sumOf { it.sum })
        assertEquals(c, Cart.load(Cart.save(c)))
        val two = Cart.add(c, j[0], j); assertEquals(3, Cart.pick(two, Cart.cheapest(two).urls)[0].qty) // одинаковые сложились
        assertEquals(1, Cart.change(c, b[0].url, -1).size)
        val (r, live) = Cart.refresh(c[0], "B", listOf(j[1].copy(price = 110))); assertEquals(110, r.offer.price); assertEquals(setOf(j[1].url), live)
        assertEquals(120, Cart.refresh(c[0], "B", emptyList()).first.offer.price) // пропал из выдачи, но из корзины не исчез
        val nov = Offer("C", "Виски Jameson", 10, null, null, "c", null)
        assertEquals(1, Cart.add(emptyList(), nov, j + nov)[0].product.offers.size)
        assertNull(Cart.oneStore(Cart.add(c, nov, listOf(nov))))
    }
    @Test fun syrup() {
        for ((t, n) in listOf("Сироп Monin Salted Caramel (1L)" to "Соленая карамель", "Сироп 1883 Maison Routin Соленая карамель (Salted Caramel), 1 л, стекло" to "Соленая карамель",
            "Barline сироп Карамель, без сахара, ПЭТ, 1л" to "Карамель, без сахара", "Сироп Esko Вar Персик 1.0L" to "Персик", "Сироп Esko Bar Sugar (1L)" to "Сахар",
            "Barline сироп Фундук, стекло, с дозатором, 1л" to "Лесной орех", "Monin Черная Смородина, \"BLACKCURRANT\" 1 л." to "Черная смородина",
            "Сироп 1883 Maison Routin Гренадин (Mixed Berries), 1 л, стекло" to "Гренадин", "Сироп 1883 Maison Routin Финик (Date), 1 л, стекло" to "Финик",
            "Barline сироп Арахис, стекло, с дозатором, 1л" to "Арахис"))
            assertEquals(t, n, Products.name(t))
        assertFalse(Syrup.isSyrup("Пюре 1883 Maison Routin Банан")); assertNotEquals("сироп", Products.key("Ликер Baileys Salted Caramel 0,7 л").substringBefore(' '))
        val q = Text.parse("сироп карамель"); assertTrue(q.syrup); assertFalse(Text.parse("ликер карамель").syrup)
        assertTrue(Text.matches("Сироп Monin Caramel (1L)", q)); assertFalse(Text.matches("Сироп Monin Vanilla (1L)", q)); assertFalse(Text.matches("Ликер Caramel", q)); assertFalse(Text.matches("Сироп Monin Salted Caramel (1L)", q))
        assertTrue(Text.matches("Сироп Monin Lime (1L)", Text.parse("монин лайм"))); assertFalse(Text.matches("Сироп Esko Bar Lime (1L)", Text.parse("monin лайм")))
        assertTrue(Text.matches("Barline сироп Попкорн, 1л", Text.parse("сиропы")))
        val l = listOf(x("E", "Сироп Monin Caramel (1L)", 6870), x("C", "Barline сироп Карамель, стекло, 1л", 3650), x("L", "Сироп Monin Карамель 1 л", 6000))
        assertEquals(1, Products.group(l).size)
        assertEquals(listOf("L", "E"), Cart.add(emptyList(), l[0], l)[0].choices.map { it.store }) // чужую марку не подсовываем
    }
    @Test fun magnum() {
        fun x(t: String, m: String = "Magnum", stock: Int = 1) = """{"t":"$t","p":10229,"o":14069,"u":"/p/x-1/?c=750000000","m":"$m","s":$stock}"""
        val p = Magnum.parse("""{"n":12,"items":[${x("Виски купажированный Jameson Irish Whiskey, холодная фильтрация, 3 года 40%, 0.7 л")},${x("Виски Lagavulin 16 YO", "XO")},${x("Водка Absolut", stock = 0)}]}""", "")
        assertTrue(p.next)
        val o = p.offers.single() // чужой продавец и пустой склад отброшены
        assertEquals(0.7, o.volume!!, 0.0); assertEquals(14069, o.oldPrice)
        assertEquals("https://kaspi.kz/shop/p/x-1/?c=750000000&m=Magnum", o.url)
        assertEquals(Products.key("Виски Jameson 0,7 л"), Products.key(o.title))
        for ((kaspi, other) in listOf(
            "Виски купажированный Chivas Regal, 12-летний, холодная фильтрация 40%, 0.7 л" to "Виски Chivas Regal 12 Y.O 0,7",
            "Виски купажированный Chivas Regal, 18 лет 40%, 0.7 л" to "Виски Chivas Regal 18 Y.O 0,7",
            "Виски бурбон выдержкой 3 года, США Jack Daniels 40%, 1 л" to "Виски Jack Daniel's 1 л",
            "Коньяк Арарат Наири 20 лет reserve Армения 40%, 0.5 л" to "Коньяк Ararat Наири 20 лет 0,5 л",
            "Ром выдержанный 4 года Bacardi Carta Negra со вкусом пряностей 40%, 0.7 л" to "Ром Bacardi Carta Negra 0,7",
        )) assertEquals(Products.key(other), Products.key(Magnum.tidy(kaspi)))
        assertTrue("сливы" in Magnum.tidy("Пиво Umami со вкусом сливы 4%, 0.5 л")) // у пива вкус — это сам напиток
        assertTrue(runCatching { Magnum.parse("""{"error":"HTTP 403"}""", "") }.isFailure)
        assertTrue("alkoKaspi" in Magnum.script)
    }

    @Test fun photos() {
        assertEquals("https://cdn.insales-shop.ru/images/products/1/5/9/compact_transparent-x_1.jpg".replace("compact_", ""), bigPhoto("https://cdn.insales-shop.ru/images/products/1/5/9/compact_transparent-x_1.jpg"))
        assertEquals("https://elitclub.kz/upload/images/2_04.jpg", bigPhoto("https://elitclub.kz/upload/images/small/2_04.jpg"))
        assertEquals("https://coffeemag.kz/image/data/item-3227-500x500.jpg", bigPhoto("https://coffeemag.kz/image/cache/data/item-3227-500x500-400x400.jpg"))
        assertEquals("https://images.satu.kz/215811980_sirop-1883.jpg", bigPhoto("https://images.satu.kz/215811980_w300_h300_sirop-1883.jpg"))
        assertEquals("https://resources.cdn-kaspi.kz/a.bin?format=gallery-large", bigPhoto("https://resources.cdn-kaspi.kz/a.bin?format=preview-medium"))
    }

    @Test fun checkout() {
        for (s in (City.Almaty.stores + City.Almaty.syrupStores).toSet()) {
            if (s is KaspiStore || s == Toimart) assertNull(s.name, Checkout.of(s.name))
            else assertNotNull(s.name, Checkout.of(s.name))
        }
        val l = Cart.change(Cart.add(emptyList(), x("A", "Виски Jameson 0,7 л", 100), emptyList()), "A/Виски Jameson 0,7 л", 2)
        assertEquals("""[{"qty":3,"url":"A\/Виски Jameson 0,7 л"}]""".replace("\\/", "/"), Checkout.items(l).replace("\\/", "/"))
        val r = FillResult.parse(org.json.JSONObject.quote("""{"ok":["a"],"bad":["b"],"error":null,"why":[]}"""))!!
        assertEquals(setOf("a"), r.ok); assertEquals(setOf("b"), r.bad); assertNull(r.error); assertNull(FillResult.parse("null"))
        val q = FillResult.parse(org.json.JSONObject.quote("""{"ok":[],"bad":[],"qty":[{"url":"c","want":3,"got":2}],"ask":1,"unsure":true,"error":null}"""))!!
        assertEquals(mapOf("c" to 2), q.qty); assertEquals(1, q.ask); assertTrue(q.unsure)
        val home = "https://newxo.kz/"
        assertTrue(trusted("https://newxo.kz/cart_items", home)); assertTrue(trusted("https://www.newxo.kz/", home))
        for (u in listOf("https://evil-newxo.kz/", "http://newxo.kz/", "https://newxo.kz.evil.com/", "https://evil.com/?newxo.kz", "about:blank", null)) assertFalse("$u", trusted(u, home))
    }
    @Test fun query() {
        val q = Text.parse("виски Джек Дэниэлс 0,7")
        assertEquals(.7, q.volume!!, 0.0)
        assertTrue(q.searches.toString(), "jack daniels" in q.searches && "daniel" in q.searches)
        assertTrue(Text.matches("Виски Jack Daniel’s Honey 0.70L", q))
        assertTrue(Text.matches("Виски Jack Daniel&rsquo;s 1.0L", q))
        assertFalse(Text.matches("Виски Jim Beam", q))
        assertFalse(Text.matches("Chivas Regal 18", Text.parse("chivas 12")))
        assertTrue(Text.matches("Ликер Jägermeister 1 л", Text.parse("егермейстер")))
        assertTrue(Text.matches("Коньяк Hennessy V.S.O.P. 0,7", Text.parse("хеннесси vsop")))
        assertFalse(Text.matches("Коньяк Hennessy V.S.O.P. 0,7", Text.parse("hennessy vs")))
        assertTrue(Text.matches("Виски Jameson 0,7 л.", Text.parse("jameson irish")))
        assertTrue(Text.matches("Водка Белуга", Text.parse("beluga")))
    }
    @Test fun champagneVolumes() {
        val m = Champagne.volumes("""<div class="has-volume"><a data-prodid="541">0,5</a></div><div class="has-volume"><a data-prodid="542"> 1 L </a></div>""")
        assertEquals(.5, m["https://champagne.kz/product/?product=541"]!!, 0.0)
        assertEquals(1.0, m["https://champagne.kz/product/?product=542"]!!, 0.0)
    }
    @Test fun liveSyrups() = runBlocking {
        Assume.assumeTrue(System.getProperty("live").orEmpty().isNotBlank())
        val g = Products.group(City.Almaty.syrupStores.flatMap { st -> runCatching { st.syrups() }.onFailure { println("${st.name}: $it") }.getOrDefault(emptyList()) }).sortedByDescending { it.stores }
        println("СИРОПЫ ${g.size}: " + g.joinToString("; ") { "${it.name} [${it.offers.joinToString { o -> (Syrup.brand(o.title) ?: "?" + o.title) }}]" })
        Assert.assertTrue(g.size > 60)
    }
    /** Живая проверка магазинов: gradle testDebugUnitTest -Dlive="jameson;absolut 0.7" */
    @Test fun live() = runBlocking {
        val qs = System.getProperty("live").orEmpty().let { if (it == "file") java.io.File("/tmp/live.txt").readText() else it }.split(';').filter { it.isNotBlank() }
        Assume.assumeTrue(qs.isNotEmpty())
        for (s in qs) {
            val q = Text.parse(s); val t0 = System.currentTimeMillis()
            println("\n##### $s -> ${q.searches}")
            val all = java.util.Collections.synchronizedList(ArrayList<Offer>())
            Search.all(q) { st, r -> println("${st.name}: ${r.fold({ "${it.size}" }, { "FAIL $it" })} ${System.currentTimeMillis() - t0}ms"); all += r.getOrDefault(emptyList()) }
            val v = q.volume ?: Search.commonVolume(all)
            println("объём $v; без объёма: ${all.filter { it.volume == null }.map { it.store + ":" + it.title }.take(6)}; без фото: ${all.count { it.image.isNullOrBlank() }}")
            all.filter { it.volume == v }.sortedBy { it.price }.take(12).forEach { println("  ${it.price} (${it.oldPrice}) ${it.store} | ${it.title} | ${it.url}") }
        }
    }

    /** Одна карточка Kaspi у двух продавцов: предложения разные, а напиток один. */
    @Test fun twoKaspiSellers() {
        fun x(m: String, p: Int) = """{"n":1,"items":[{"t":"Вино сухое красное PICCINI Chianti 12.5%, 750 мл","p":$p,"u":"/p/x-1/?c=511010000","m":"$m"}]}"""
        val a = MagnumShymkent.parse(x("Magnum", 5195), "").offers.single(); val b = RubyShymkent.parse(x("30345280", 4596), "").offers.single()
        assertEquals("Ruby Market", b.store); assertNotEquals(a.url, b.url); assertTrue(RubyShymkent.parse(x("Magnum", 1), "").offers.isEmpty())
        assertEquals(2, Products.group(listOf(a, b)).single().stores)
        assertTrue("Magnum_ZONE6" in MagnumShymkent.humanUrl("вино")); assertFalse("ZONE" in MagnumKaraganda.humanUrl("вино")); assertTrue("c=351010000" in RubyKaraganda.searchUrl("вино"))
    }
}
