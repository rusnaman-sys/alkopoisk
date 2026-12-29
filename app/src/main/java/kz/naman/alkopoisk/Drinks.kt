package kz.naman.alkopoisk

import android.app.Application
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kz.naman.alkopoisk.core.City
import kz.naman.alkopoisk.core.Offer
import kz.naman.alkopoisk.core.Product
import kz.naman.alkopoisk.core.Products
import kz.naman.alkopoisk.core.Search
import org.json.JSONArray
import org.json.JSONObject

// Используем группировку предложений корзины без изменения самой корзины.
// [base] — первая цена, которую видели у каждого предложения (ссылка → цена): снижение считаем только внутри одного магазина.
data class SavedDrink(val item: CartItem, val initial: Int, val live: Set<String> = emptySet(), val base: Map<String, Int> = item.product.offers.associate { it.url to it.price }) {
    val verified get() = item.product.offers.filter { it.url in live }
    /** Насколько подешевело самое выгодное сейчас предложение. Новый магазин с ценой ниже — это находка, а не снижение. */
    val drop get() = verified.minByOrNull { it.price }?.let { ((base[it.url] ?: it.price) - it.price).coerceAtLeast(0) } ?: 0
    fun matches(o: Offer) = item.volume == o.volume && item.product.offers.any { it.url == o.url }
    fun merge(store: String, offers: List<Offer>?): SavedDrink {
        val (next, urls) = Cart.refresh(item, store, offers?.filter { it.volume == item.volume || it.volume == null })
        val valid = next.product.offers.filter { it.volume == item.volume }.map { it.url }.toSet()
        return copy(item = next, live = (live + urls).intersect(valid), base = next.product.offers.associate { it.url to it.price } + base)
    }
}

internal fun saveDrinks(rows: List<SavedDrink>) = JSONArray(rows.map {
    JSONObject().put("price", it.initial).put("item", Cart.save(listOf(it.item))).put("base", JSONObject(it.base))
}).toString()

internal fun readDrinks(raw: String): List<SavedDrink> {
    val a = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
    return (0 until a.length()).mapNotNull { n ->
        runCatching {
            val obj = a.getJSONObject(n)
            val row = SavedDrink(Cart.load(obj.getString("item")).single(), obj.getInt("price"))
            obj.optJSONObject("base")?.let { m -> row.copy(base = row.base + m.keys().asSequence().associateWith(m::getInt)) } ?: row // до 1.0.22 цен по магазинам не хранили
        }.getOrNull()
    }
}

data class DrinkState(val rows: List<SavedDrink> = emptyList(), val busy: Boolean = false)
class DrinksViewModel @JvmOverloads constructor(app: Application, city: City = City.now) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences(city.key("favorite_drinks"), 0)
    private val data = MutableStateFlow(DrinkState(readDrinks(prefs.getString("v1", "[]") ?: "[]")))
    val state = data.asStateFlow()
    private var job: Job? = null

    private fun replace(rows: List<SavedDrink>) {
        data.value = data.value.copy(rows = rows)
        prefs.edit().putString("v1", saveDrinks(rows)).apply()
    }

    fun toggle(o: Offer, all: List<Offer>, product: Product?) {
        val rows = data.value.rows
        val found = rows.firstOrNull { it.matches(o) }
        if (found != null) {
            replace(rows - found)
            return
        }
        val item = Cart.add(emptyList(), o, all, product).single()
        val existing = rows.firstOrNull { row -> item.product.offers.any { row.matches(it) } }
        if (existing != null) {
            val combined = (item.product.offers + existing.item.product.offers).distinctBy { it.url }
            replace(rows.map { if (it != existing) it else it.copy(item = it.item.copy(product = it.item.product.copy(offers = combined))) })
        } else replace(listOf(SavedDrink(item, item.choices.first().price)) + rows)
    }

    /** Добавляет избранное из копии, уже сохранённые напитки не трогает. */
    fun restore(list: List<SavedDrink>): Int {
        stop()
        val rows = data.value.rows
        val new = list.distinctBy { it.item.url }.filter { d -> rows.none { row -> d.item.product.offers.any(row::matches) } }
        if (new.isNotEmpty()) replace(rows + new)
        return new.size
    }

    fun stop() {
        job?.cancel()
        data.value = data.value.copy(busy = false)
    }

    fun refresh() {
        stop()
        val todo = data.value.rows.map { it.copy(live = emptySet()) }
        data.value = DrinkState(todo, todo.isNotEmpty())
        job = viewModelScope.launch {
            try {
                for (row in data.value.rows) {
                    ensureActive()
                    if (data.value.rows.none { it === row }) continue
                    val p = row.item.product
                    var next = row
                    try {
                        Search.all(Products.query(p), { o -> row.matches(o) || Products.fits(p, o.title) }) { store, r ->
                            synchronized(row) { next = next.merge(store.name, r.getOrNull()) }
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { continue }
                    ensureActive()
                    replace(data.value.rows.map { if (it === row) next else it })
                }
            } finally {
                if (isActive) data.value = data.value.copy(busy = false)
            }
        }
    }
}

class DrinkActions(
    val state: DrinkState = DrinkState(),
    val toggle: (Offer, List<Offer>, Product?) -> Unit = { _, _, _ -> },
    val refresh: () -> Unit = {},
    val stop: () -> Unit = {},
    /** Включены ли уведомления о снижении цен; null — не показывать строку о них. */
    val notify: Boolean? = null,
    val enableNotify: () -> Unit = {},
)
val LocalDrinks = compositionLocalOf { DrinkActions() }

@Composable
fun DrinkHeart(o: Offer, all: List<Offer>, product: Product? = null) {
    val actions = LocalDrinks.current
    val saved = actions.state.rows.any { it.matches(o) }
    IconToggleButton(saved, { actions.toggle(o, all, product) }) {
        Icon(if (saved) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
            if (saved) "Убрать товар из избранного" else "Добавить товар в избранное",
            tint = if (saved) Color(0xFFD65300) else Color(0xFF74452F))
    }
}

@Composable
fun DrinkCard(row: SavedDrink, open: (String) -> Unit) {
    val item = row.item
    val p = item.product
    val prices = p.offers.sortedWith(compareBy<Offer>({ it.url !in row.live }, { it.price })).distinctBy { it.store }
    var expanded by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf(false) }
    if (viewing) PhotoViewer(p.offers, p.image, item.offer.title, money(item.offer.price),
        item.offer.store, siteLabel(item.offer.store), { open(item.offer.url) }, { viewing = false },
        favorite = { DrinkHeart(item.offer, p.offers, p) })
    Surface(shape = RoundedCornerShape(18.dp), color = Color(0xFFFFFBF6)) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Row(Modifier.fillMaxWidth().clickable { viewing = true }, verticalAlignment = Alignment.CenterVertically) {
                Photo(p.image, 52.dp, 74.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.offer.title, fontWeight = FontWeight.Bold, lineHeight = 20.sp)
                    item.volume?.let { Text(litres(it), color = Color(0xFF71584D)) }
                    if (row.drop > 0) Text("↓ " + money(row.drop) + " с добавления", color = Color(0xFF167043), fontSize = 13.sp)
                }
            }
            prices.take(if (expanded) prices.size else 3).forEach { o ->
                Row(Modifier.fillMaxWidth().clickable { open(o.url) }.heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(o.store)
                        if (o.url !in row.live) Text("Сохранённая цена", fontSize = 12.sp, color = Color(0xFF71584D))
                    }
                    Text(money(o.price), fontWeight = FontWeight.Bold)
                }
            }
            if (prices.size > 3) TextButton({ expanded = !expanded }) {
                Text(if (expanded) "Свернуть" else "Все магазины · " + prices.size)
            }
        }
    }
}
