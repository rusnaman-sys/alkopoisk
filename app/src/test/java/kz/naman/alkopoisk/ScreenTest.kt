package kz.naman.alkopoisk

import android.graphics.Bitmap
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kz.naman.alkopoisk.core.CatalogIndex
import kz.naman.alkopoisk.core.Category
import kz.naman.alkopoisk.core.City
import kz.naman.alkopoisk.core.Offer
import kz.naman.alkopoisk.core.Product
import kz.naman.alkopoisk.core.Products
import org.junit.Assert.assertEquals
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-xhdpi", application = android.app.Application::class)
class ScreenTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private fun o(st: String, t: String, p: Int, old: Int?, v: Double, u: String) = Offer(st, t, p, old, v, u, null)
    private fun shot(n: String) {
        val f = File("build/shots/$n.png"); f.parentFile!!.mkdirs()
        rule.waitForIdle()
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(android.graphics.Canvas(b)) }
        f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun show(s: UiState, u: UpdateState = UpdateState(checked = true)) = rule.setContent { AppTheme { SearchScreen(s, {}, {}, {}, {}, {}, {}, u) } }

    @Test fun newStoreIsNotPriceDrop() {
        val x = o("XO", "Виски Jameson 0,7 л", 10000, null, .7, "x"); val l = x.copy(store = "Lux Alco", url = "l", price = 9000)
        val item = Cart.add(emptyList(), x, listOf(x), null).single()
        val found = SavedDrink(item, 10000).merge("XO", listOf(x)).merge("Lux Alco", listOf(l))
        assertEquals(2, found.verified.size); assertEquals(0, found.drop) // магазин нашёлся, цена не менялась
        val later = readDrinks(saveDrinks(listOf(found))).single().merge("Lux Alco", listOf(l.copy(price = 8500)))
        assertEquals(500, later.drop)
        val old = readDrinks(org.json.JSONArray(saveDrinks(listOf(found))).apply { getJSONObject(0).remove("base") }.toString()).single() // запись прошлой версии
        assertEquals(0, old.merge("Lux Alco", listOf(l)).drop); assertEquals(1000, old.merge("Lux Alco", listOf(l.copy(price = 8000))).drop)
    }
    @Test fun favoriteDrinksKeepVolumeAndBaseline() {
        val app = rule.activity.application
        val vm = DrinksViewModel(app)
        val a = o("XO", "Виски Jameson 0,7 л", 9900, null, .7, "https://newxo.kz/a")
        val b = a.copy(volume = 1.0, url = "https://newxo.kz/b", price = 12000)
        val both = listOf(a,b)
        vm.toggle(a, both, null)
        vm.toggle(b, both, null)
        val restored = DrinksViewModel(app)
        assertEquals(2, restored.state.value.rows.size)
        val first = restored.state.value.rows.single { it.matches(a) }
        assertEquals(false, first.matches(b))
        assertEquals(0, first.merge("XO", listOf(b.copy(price = 1))).drop)
        val fresh = first.merge("XO", listOf(a.copy(price = 9000)))
        assertEquals(900, fresh.drop)
        val saved = readDrinks(saveDrinks(listOf(fresh))).single()
        assertEquals(9900, saved.initial)
        assertEquals(0, saved.drop)
        restored.toggle(a, both, null)
        assertEquals(1.0, restored.state.value.rows.single().item.volume)
        restored.toggle(b, both, null)
        assertEquals(0, DrinksViewModel(app).state.value.rows.size)
    }

    @Test fun favoriteFromSearchAndRemoveFromSaved() {
        val vm = DrinksViewModel(rule.activity.application)
        val offer = o("XO", "Виски Jameson", 9900, null, .7, "https://newxo.kz/a")
        val screen = androidx.compose.runtime.mutableStateOf(UiState("j", "j", listOf(offer)))
        rule.setContent {
            val state = vm.state.collectAsState()
            androidx.compose.runtime.CompositionLocalProvider(LocalDrinks provides DrinkActions(state.value, vm::toggle)) {
                AppTheme { SearchScreen(screen.value, {}, {}, {}, {}, {}, {}) }
            }
        }
        rule.onNodeWithContentDescription("Добавить товар в избранное").assertDoesNotExist()
        rule.onNodeWithText(offer.title).performClick()
        rule.onNodeWithContentDescription("Добавить товар в избранное").performClick()
        rule.onNodeWithContentDescription("Убрать товар из избранного").assertExists()
        rule.onNodeWithContentDescription("Закрыть фото").performClick()
        rule.runOnIdle { screen.value = UiState() }
        rule.onNodeWithText("Избранное").performClick()
        rule.onNodeWithContentDescription("Убрать товар из избранного").assertDoesNotExist()
        rule.onNodeWithText(offer.title).performClick()
        rule.onNodeWithContentDescription("Убрать товар из избранного").performClick()
        rule.onNodeWithText(offer.title).assertDoesNotExist()
    }

    @Test fun results() {
        show(UiState("jameson", "jameson", listOf(
            o("XO", "Виски Jameson 0,7 л.", 10690, 14445, .7, "a"), o("Elitalco", "Виски Jameson Irish Whiskey 40% (0,7L)", 11660, null, .7, "b"),
            o("Alcomag", "Jameson Original 0,7", 12410, null, .7, "c"), o("XO", "Виски Jameson Orange 0,7 л. + Coca-Cola, 0,25 л. 2 шт. В подарочной упаковке", 15485, null, .7, "d"),
            o("XO", "Виски Jameson 50 мл.", 1365, null, .05, "e"), o("Alcomag", "Jameson 1", 19000, null, 1.0, "f")),
            listOf(StoreStatus("XO", "", 3), StoreStatus("Elitalco", "", 1), StoreStatus("Alcomag", "", 2), StoreStatus("Lux Alco", "", -1), StoreStatus("Champagne", "", 0))))
        rule.onNodeWithText("Лучшая цена").assertExists(); rule.onNodeWithText("Виски Jameson 50 мл.").assertDoesNotExist()
        shot("results")
    }
    @Test fun photo() {
        val opened = ArrayList<String>()
        val x = o("XO", "Виски Jameson 0,7 л.", 10825, null, 0.7, "https://newxo.kz/product/jameson").copy(image = "https://cdn.insales-shop.ru/images/products/1/2/3/compact_a_b.jpg")
        rule.setContent { AppTheme { SearchScreen(UiState("j", "j", listOf(x)), {}, {}, {}, {}, {}, { opened += it }) } }
        shot("row")
        rule.onNodeWithText("Виски Jameson 0,7 л.").performClick()
        rule.onNodeWithText("Открыть на сайте XO").assertExists(); assertEquals(emptyList<String>(), opened) // нажатие на карточку на сайт не уводит
        rule.onNodeWithText("Открыть на сайте XO").performClick()
        rule.onNodeWithContentDescription("Закрыть фото").performClick(); rule.onNodeWithText("Открыть на сайте XO").assertDoesNotExist()
        rule.onNodeWithText("На сайт").performClick()
        assertEquals(listOf(x.url, x.url), opened)
    }
    @Test fun toimartOpensOnlySelectedItem() {
        val store = kz.naman.alkopoisk.core.Toimart
        val x = o(store.name, "Виски Jameson 0,7 л", 13599, null, .7, store.home + "/product/jameson")
        val opened = ArrayList<String>()
        val items = Cart.add(emptyList(), x, listOf(x))
        rule.setContent { AppTheme {
            CartScreen(CartState(items), {}, { _, _ -> }, {}, {}, {}, {}, { opened += it },
                onCheckout = { error("Instashop opens externally") })
        } }
        rule.onNodeWithText("Оформить в " + store.name).assertDoesNotExist()
        rule.onNodeWithText("Открыть в Instashop", substring = true).performClick()
        assertEquals(listOf(x.url), opened)
    }

    @Test fun magnumCart() {
        fun item(t: String, p: Int, q: Int) = o("Magnum", t, p, null, 0.7, "https://kaspi.kz/shop/p/$p").let { CartItem(Product(Products.name(t), setOf(Products.key(t)), null, listOf(it)), 0.7, it.url, q) }
        val opened = ArrayList<String>()
        rule.setContent { AppTheme { androidx.compose.material3.Surface { CartScreen(CartState(listOf(item("Виски купажированный Jameson 40%, 0.7 л", 10229, 1), item("Ликер Aperol 11%, 0.7 л", 7990, 2))), {}, { _, _ -> }, {}, {}, {}, {}, { opened += it }) } } }
        shot("magnum-cart")
        rule.onNodeWithText("Kaspi: Jameson", substring = true).performClick()
        assertEquals(listOf("https://kaspi.kz/shop/p/10229"), opened)
    }
    @Test fun categoryIconsCoverTheCatalog() {
        val ids = listOf("whisky", "wine", "vodka", "sparkling", "beer", "cognac", "rum", "gin", "tequila", "liqueur", "vermouth", "brandy", "syrup")
        val icons = ids.map(::categoryIcon)
        assertEquals(ids.size, icons.distinct().size)
        org.junit.Assert.assertFalse(categoryIcon("new-category") in icons)
        icons.forEach { org.junit.Assert.assertNotNull(rule.activity.getDrawable(it)) }
    }

    @Test fun alkogoShelfAndNavigation() {
        val cats = listOf("whisky" to "Виски", "wine" to "Вино", "vodka" to "Водка",
            "sparkling" to "Игристое", "beer" to "Пиво", "syrup" to "Сиропы")
            .map { (id, title) -> Category(id, title, 2, null) }
        val catalog = CatalogState(index = CatalogIndex("2026-12-26T10:00:00Z", cats))
        val q = "Jameson"
        val s = UiState(history = listOf(q), stars = setOf(q), previews = mapOf(
            q to SearchPreview(null, .7, listOf("XO.kz" to 8990, "Magnum" to 9490, "AlmaWine" to 9990))))
        val actions = mutableListOf<String>()
        rule.setContent {
            AppTheme {
                SearchScreen(s, {}, { actions += it }, {}, {}, {}, {}, catalog = catalog,
                    onCategory = { actions += it.id }, onList = { actions += "cart" },
                    onStar = { actions += "star" })
            }
        }
        rule.onNodeWithContentDescription("AlkoGo. Твой алконавигатор").assertExists()
        shot("alkogo")
        rule.onNodeWithContentDescription("Виски").performClick()
        rule.onNodeWithText("Избранное").performClick()
        rule.onNodeWithText(q).performClick()
        rule.onNodeWithContentDescription("Убрать из избранного").performClick()
        rule.onNodeWithText("Список").performClick()
        rule.onNodeWithText("Поиск").performClick()
        rule.onNode(hasSetTextAction()).assertIsFocused()
        assertEquals(listOf("whisky", q, "star", "cart"), actions)
    }

    @Test fun previewUsesOneProductAndBestPricePerStore() {
        val a = o("A", "Jameson Original", 9900, null, .7, "a")
        val b = a.copy(store = "B", price = 9000, url = "b")
        val c = a.copy(price = 9800, url = "c")
        val s = UiState(offers = listOf(a, b, c), volumeTouched = true)
        assertEquals(listOf("B" to 9000, "A" to 9800), searchPreview(s)?.prices)
        org.junit.Assert.assertNull(searchPreview(s.copy(offers = listOf(a, b.copy(volume = 1.0)))))
        org.junit.Assert.assertNull(searchPreview(s.copy(offers = listOf(a, b.copy(title = "Gordon's Gin")))))
        org.junit.Assert.assertTrue(readPreviews("invalid").isEmpty())
    }

    @Test fun home() { show(UiState(input = "jame", history = listOf("Джек Дэниэлс 0.7", "beluga"))); shot("home") }
    @Test fun update() { show(UiState(history = listOf("beluga")), UpdateState(Release("1.0.7", 7, ""), checked = true)); shot("update") }

    @Test fun history() {
        val o = Offer("Magnum", "Виски Jameson 0,7 л", 10900, null, .7, "https://a", null)
        rule.setContent { AppTheme { androidx.compose.material3.Surface { PurchaseHistory(CartState(purchases = listOf(Purchase("1", 1798373194484, Cart.add(emptyList(), o, emptyList())))), {}, {}, {}) } } }; shot("history")
        rule.onNodeWithText("Сохранить копию").assertIsDisplayed(); rule.onNodeWithText("Восстановить").assertIsDisplayed()
    }

    @Test fun deals() {
        val a = o("XO", "Виски Aerstone Sea Cask 0,7 л. В подарочной коробке", 9155, 18305, .7, "a"); val b = o("Lux Alco", "Виски Aerstone Sea Cask 0.70L", 21000, null, .7, "b")
        val j = o("Magnum", "Ликер Baileys Original 17%, 0.5 л", 8000, null, .5, "j")
        val l = listOf(kz.naman.alkopoisk.core.Deal("whisky", Product("Aerstone", setOf("x"), null, listOf(a, b)), "a", 18305, kz.naman.alkopoisk.core.Proof.Market, 3),
            kz.naman.alkopoisk.core.Deal("liqueur", Product("Baileys", setOf("y"), null, listOf(j)), "j", 10500, kz.naman.alkopoisk.core.Proof.History))
        var opened = ""
        val index = CatalogIndex("2026-12-28T07:00:00Z", listOf(Category("whisky", "Виски", 5, null), Category("liqueur", "Ликёры и настойки", 5, null)), 2)
        val page = androidx.compose.runtime.mutableStateOf(0)
        rule.setContent { AppTheme { androidx.compose.material3.Surface {
            if (page.value == 0) DealsScreen(CatalogState(index = index, dealsOpen = true, deals = l), androidx.compose.foundation.lazy.rememberLazyListState(), {}, {}, {}, { opened = it.url })
            else SearchScreen(UiState(), {}, {}, {}, {}, {}, {}, UpdateState(checked = true), catalog = CatalogState(index = index), onDeals = { opened = "deals" })
        } } }
        shot("deals")
        rule.onNodeWithText("Дешевле, чем ещё в 3 магазинах").performClick(); assertEquals("a", opened)
        rule.runOnIdle { page.value = 1 }
        shot("home_deals")
        rule.onNodeWithText("Только проверенные скидки").performClick(); assertEquals("deals", opened)
    }

    @Test fun cities() {
        val now = androidx.compose.runtime.mutableStateOf(City.Almaty)
        rule.setContent { AppTheme { androidx.compose.material3.Surface { SearchScreen(UiState(), {}, {}, {}, {}, {}, {}, UpdateState(checked = true), city = now.value, onCity = { now.value = it }) } } }
        rule.onNodeWithText("Алматы", substring = true).performClick()
        rule.onNodeWithText("5 магазинов").assertIsDisplayed()
        rule.onNodeWithText("Астана").performClick()
        rule.waitForIdle(); assertEquals(City.Astana, now.value)
        shot("city")
    }
}
