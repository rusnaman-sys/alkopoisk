package kz.naman.alkopoisk

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.launch
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kz.naman.alkopoisk.core.Category
import kz.naman.alkopoisk.core.City
import kz.naman.alkopoisk.core.KaspiStore
import kz.naman.alkopoisk.core.Offer

private val Gold = Color(0xFF944000)
private val Ink = Color(0xFF381C11)
private val Muted = Color(0xFF71584D)

@Composable
fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(
    lightColorScheme(
        primary = Gold, onPrimary = Color.White, background = Color(0xFFFFF9EF), onBackground = Ink,
        surface = Color(0xFFFFFBF6), onSurface = Ink, surfaceVariant = Color(0xFFFFEFE0), onSurfaceVariant = Muted,
        secondaryContainer = Color(0xFFFFD7A7), onSecondaryContainer = Color(0xFF431E08), outline = Color(0xFF5A5046),
        error = Color(0xFFAA281B),
    ), content = content,
)

fun money(n: Int) = "%,d".format(java.util.Locale.US, n).replace(',', '\u00A0') + "\u00A0₸"
fun litres(v: Double) = if (v < 0.1 || Math.round(v * 1000) % 10 != 0L) "${Math.round(v * 1000)} мл" else v.toBigDecimal().stripTrailingZeros().toPlainString().replace('.', ',') + " л"

@Composable
fun SearchScreen(
    s: UiState, onInput: (String) -> Unit, onSearch: (String) -> Unit, onVolume: (Double?) -> Unit,
    onSort: (Boolean) -> Unit, onForget: (String) -> Unit, open: (String) -> Unit,
    update: UpdateState = UpdateState(), onCheck: () -> Unit = {}, onUpdate: () -> Unit = {},
    catalog: CatalogState = CatalogState(), onCategory: (Category) -> Unit = {}, onRetryCatalog: () -> Unit = {},
    cart: CartActions = CartActions(), onList: () -> Unit = {}, onStar: (String) -> Unit = {},
    onBottle: (BottleMatch) -> Unit = {}, onDeals: () -> Unit = {}, favoritesAt: Int = 0,
    city: City = City.Almaty, onCity: (City) -> Unit = {},
) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val request = remember { FocusRequester() }
    val go = { t: String -> focus.clearFocus(); onSearch(t) }
    var photo by rememberSaveable { mutableStateOf(false) }
    BottleSearch(photo, { photo = false }, onBottle, go)
    val input: @Composable () -> Unit = {
        OutlinedTextField(
            s.input, onInput, Modifier.fillMaxWidth().focusRequester(request), singleLine = true,
            placeholder = { Text("Что ищем?") }, shape = RoundedCornerShape(32.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = Color.White.copy(alpha = .76f),
                unfocusedBorderColor = Color.White, focusedContainerColor = Color.White),
            leadingIcon = { IconButton({ go(s.input) }, enabled = s.input.isNotBlank()) { Icon(Icons.Default.Search, "Найти лучшую цену") } },
            trailingIcon = {
                Row {
                    if (s.input.isNotEmpty()) IconButton({ onInput("") }) { Icon(Icons.Default.Close, "Очистить") }
                    IconButton({ focus.clearFocus(); photo = true }) {
                        Icon(painterResource(R.drawable.ic_bottle_camera), "Поиск по фото", tint = Gold)
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { go(s.input) }),
        )
    }
    var cities by remember { mutableStateOf(false) }
    if (cities) CityDialog(city, onCity) { cities = false }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var saved by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(favoritesAt) { if (favoritesAt > 0) saved = true } // пришли из уведомления
    val drinks = LocalDrinks.current
    val favorites = drinks.state
    if (saved && s.query == null) DisposableEffect(Unit) {
        drinks.refresh()
        onDispose { drinks.stop() }
    }
    BackHandler(saved && s.query == null) { saved = false }
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(
        0f to Color(0xFFFEF9EF), .19f to Color(0xFFFEF9EF), .36f to Color(0xFFFFE6D1),
        .57f to Color(0xFFFFF8F1), 1f to Color(0xFFFFF5EB))).safeDrawingPadding()) {
        if (s.query != null) {
            Box(Modifier.padding(12.dp, 8.dp)) { input() }
            UpdateBanner(update, onUpdate)
            Results(s, onVolume, onSort, open, cart)
        } else {
            val entries = if (saved) s.stars.sorted() else s.history
            LazyColumn(Modifier.weight(1f), state = list, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                item {
                    Image(painterResource(R.drawable.alkogo_brand), "AlkoGo. Твой алконавигатор",
                        Modifier.fillMaxWidth().heightIn(max = 128.dp).aspectRatio(3f))
                    Row(Modifier.padding(vertical = 2.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Выбрать город") { cities = true }.heightIn(min = 44.dp).padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.LocationOn, null, Modifier.size(20.dp))
                        Text(" ${city.title}", fontWeight = FontWeight.Medium)
                        Icon(Icons.Default.ArrowDropDown, null)
                    }
                    input()
                    UpdateBanner(update, onUpdate)
                    if (!saved) {
                        DrinkShelf(catalog, onCategory, onRetryCatalog)
                        catalog.index?.deals?.takeIf { it > 0 }?.let { DealsCard(it, onDeals) }
                    }
                }
                if (saved) {
                    item {
                        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Мои товары", Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            if (favorites.rows.isNotEmpty()) TextButton(drinks.refresh, enabled = !favorites.busy) {
                                Text(if (favorites.busy) "Проверяю…" else "Обновить цены")
                            }
                        }
                        when (drinks.notify) {
                            true -> Text("Сообщу, если цена снизится больше чем на 1 000 ₸", color = Muted, fontSize = 13.sp)
                            false -> TextButton(drinks.enableNotify) { Text("Включить уведомления о снижении цен") }
                            null -> {}
                        }
                        if (favorites.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (favorites.rows.isEmpty()) Text("Откройте карточку товара и нажмите на сердечко вверху.",
                            Modifier.padding(top = 8.dp), color = Muted, fontSize = 14.sp)
                    }
                    items(favorites.rows, key = { "drink:" + it.item.url + ":" + it.item.volume }) { row ->
                        Spacer(Modifier.height(10.dp))
                        DrinkCard(row, open)
                    }
                }
                if (entries.isNotEmpty()) item {
                    Text(if (saved) "Сохранённые запросы" else "Недавно искали", Modifier.padding(top = 16.dp),
                        fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text("Цены на момент поиска. Нажмите для обновления.", color = Muted, fontSize = 12.sp)
                }
                items(entries, key = { "entry:$it" }) { h ->
                    SearchEntry(h, s.previews[h], h in s.stars, { go(h) }, { onStar(h) }, if (saved) null else ({ onForget(h) }))
                }
                if (!saved) {
                    item {
                        Text("Каталог", Modifier.padding(top = 14.dp), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        catalog.updated?.let { Text("Обновлён $it", color = Muted, fontSize = 13.sp) }
                        Spacer(Modifier.height(8.dp))
                    }
                    items(catalog.index?.categories.orEmpty().chunked(2)) { pair ->
                        Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { x -> CategoryTile(x, Modifier.weight(1f)) { onCategory(x) } }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
                item { if (BuildConfig.DEBUG) Text("AlkoGo · тестовая версия", Modifier.padding(16.dp), color = Muted) else VersionLine(update, onCheck) }
                item { TextButton({ open(PRIVACY) }, contentPadding = PaddingValues(0.dp)) { Text("21+ · Политика конфиденциальности", fontSize = 14.sp) } }
            }
            Row(Modifier.padding(8.dp).fillMaxWidth().background(Color(0xFF2C1B14), RoundedCornerShape(36.dp)).padding(5.dp)) {
                val count = cart.counts.values.sum()
                val icons = listOf(Icons.Default.Home, Icons.Default.Search, Icons.Default.Favorite, Icons.AutoMirrored.Filled.List)
                listOf("Главная", "Поиск", "Избранное", if (count > 0) "Список · $count" else "Список").forEachIndexed { i, title ->
                    val selected = i == if (saved) 2 else 0
                    val tint = if (selected) Ink else Color.White
                    Column(Modifier.weight(if (i == 2) 1.25f else 1f).clip(RoundedCornerShape(28.dp))
                        .background(if (selected) Color(0xFFFFB86C) else Color.Transparent).clickable {
                            focus.clearFocus()
                            if (i == 3) onList() else {
                                saved = i == 2
                                scope.launch {
                                    list.scrollToItem(0)
                                    if (i == 1 && list.layoutInfo.visibleItemsInfo.firstOrNull()?.index == 0) {
                                        request.requestFocus()
                                        keyboard?.show()
                                    }
                                }
                            }
                        }.heightIn(min = 50.dp).padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(icons[i], null, Modifier.size(22.dp), tint = tint)
                        Text(title, fontSize = 11.sp, lineHeight = 15.sp, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

private val shelfIcons = linkedMapOf(
    "whisky" to ("Виски" to R.drawable.glass_0),
    "wine" to ("Вино" to R.drawable.glass_1),
    "vodka" to ("Водка" to R.drawable.glass_2),
    "sparkling" to ("Игристое и шампанское" to R.drawable.glass_3),
    "beer" to ("Пиво" to R.drawable.glass_4),
    "cognac" to ("Коньяк" to R.drawable.glass_cognac),
    "rum" to ("Ром" to R.drawable.glass_rum),
    "gin" to ("Джин" to R.drawable.glass_gin),
    "tequila" to ("Текила и мескаль" to R.drawable.glass_tequila),
    "liqueur" to ("Ликёры и настойки" to R.drawable.glass_liqueur),
    "vermouth" to ("Вермут и аперитив" to R.drawable.glass_vermouth),
    "brandy" to ("Бренди и другое" to R.drawable.glass_brandy),
    "syrup" to ("Сиропы" to R.drawable.glass_syrup),
)

internal fun categoryIcon(id: String): Int = shelfIcons[id]?.second ?: R.drawable.alkogo_icon

@Composable
private fun DrinkShelf(c: CatalogState, open: (Category) -> Unit, retry: () -> Unit) {
    val sections = c.index?.categories
    if (sections.isNullOrEmpty()) {
        if (c.indexError || sections != null) TextButton(retry) { Text("Каталог не загрузился. Повторить") }
        else LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
    }
    // При первом запуске полка доступна ещё до ответа сервера.
    val available = sections.orEmpty().ifEmpty {
        shelfIcons.map { (id, entry) -> Category(id, entry.first, 0, null) }
    }
    val sorted = available.sortedBy { shelfIcons.keys.indexOf(it.id).let { n -> if (n < 0) shelfIcons.size else n } }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        val unit = (maxWidth / 5).coerceAtLeast(62.dp)
        Box(Modifier.fillMaxWidth().padding(top = 68.dp).height(14.dp).background(Brush.verticalGradient(
            listOf(Color.White, Color(0xFFEDBE8E), Color(0xFFFFE8C6), Color.White)), RoundedCornerShape(7.dp)))
        LazyRow {
            items(sorted, key = { it.id }) { x ->
                val art = categoryIcon(x.id)
                Column(Modifier.width(if (x.id == "sparkling") unit * 1.36f else if (x.title.length > 8) unit * 1.55f else unit * .91f)
                    .clickable { open(x) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(painterResource(art), x.title, Modifier.height(76.dp).fillMaxWidth())
                    Text(if (x.id == "sparkling") "Шампанское" else x.title, Modifier.padding(top = 6.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center, fontSize = 12.sp, maxLines = 2, lineHeight = 15.sp, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun SearchEntry(query: String, preview: SearchPreview?, star: Boolean, search: () -> Unit,
    toggle: () -> Unit, forget: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().clickable(onClick = search).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        preview?.image?.let { Photo(it, 40.dp, 74.dp); Spacer(Modifier.width(7.dp)) }
        Column(Modifier.weight(1f)) {
            Text(query, fontSize = 15.sp, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
            preview?.volume?.let { Text(litres(it), color = Muted, fontSize = 13.sp) }
        }
        if (preview != null) Column(Modifier.weight(1.35f)) {
            preview.prices.forEachIndexed { i, (shop, price) ->
                Row(Modifier.fillMaxWidth().background(if (i == 0) Color(0xFFFFD6A8) else Color.Transparent,
                    RoundedCornerShape(6.dp)).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(shop, Modifier.weight(1f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(money(price), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
        Column {
            IconButton(toggle) { Icon(Icons.Default.Star, if (star) "Убрать из избранного" else "В избранное",
                Modifier.size(20.dp), tint = if (star) Gold else Color(0xFFAD998A)) }
            if (forget != null) IconButton(forget) { Icon(Icons.Default.Close, "Убрать $query", Modifier.size(18.dp)) }
        }
    }
    HorizontalDivider(color = Color(0xFFECD7C6))
}

@Composable
private fun Results(s: UiState, onVolume: (Double?) -> Unit, onSort: (Boolean) -> Unit, open: (String) -> Unit, cart: CartActions) = Column {
    if (s.loading) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.height(4.dp))
    LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (s.shown.isEmpty()) item(key = "empty") {
            val failed = s.stores.isNotEmpty() && s.stores.all { it.found == -1 }
            Text(
                when {
                    s.loading -> "Обхожу магазины…"
                    failed -> "Ни один магазин не ответил. Проверь интернет и повтори поиск."
                    else -> "Ничего не нашлось. Попробуй короче или латиницей, как на этикетке."
                }, Modifier.padding(vertical = 32.dp), color = Muted, fontSize = 16.sp,
            )
        }
        offers(s.volumes, s.volume, s.byLitre, s.shown, s.loading, onVolume, onSort, open, cart) { null }
        if (!s.loading && s.offers.size > 150) item(key = "wide") {
            Text("Запрос широкий, магазины отдали не весь список. Для точной цены укажи марку.", color = Muted, fontSize = 14.sp)
        }
        item(key = "stores") { Stores(s.stores, open) }
    }
}

/** Кнопки объёма и сортировки, затем предложения: первое помечено как лучшее. */
fun LazyListScope.offers(
    volumes: List<Pair<Double, Int>>, volume: Double?, byLitre: Boolean, shown: List<Offer>, loading: Boolean,
    onVolume: (Double?) -> Unit, onSort: (Boolean) -> Unit, open: (String) -> Unit, cart: CartActions, product: kz.naman.alkopoisk.core.Product? = null, note: (Offer) -> String?,
) {
    if (volumes.isNotEmpty()) item(key = "filters") {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(volume == null, { onVolume(null) }, { Text("Все") })
            volumes.forEach { (v, n) -> FilterChip(volume == v, { onVolume(v) }, { Text("${litres(v)} · $n") }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!byLitre, { onSort(false) }, { Text("По цене") })
            FilterChip(byLitre, { onSort(true) }, { Text("По цене за литр") })
        }
    }
    items(shown.size, key = { shown[it].url }) { OfferRow(shown[it], it == 0, loading, open, note(shown[it]), cart, shown, product) }
}

@Composable
private fun OfferRow(o: Offer, best: Boolean, provisional: Boolean, open: (String) -> Unit, note: String?, cart: CartActions, all: List<Offer>, product: kz.naman.alkopoisk.core.Product?) {
    var big by rememberSaveable { mutableStateOf(false) }
    val qty = @Composable { QtyControl(cart.counts[o.url] ?: 0, { cart.add(o) }) { cart.change(o.url, it) } }
    if (big) OfferViewer(o, o.image, all, open, { big = false }, product, qty)
    Surface(
        onClick = { big = true }, shape = RoundedCornerShape(16.dp),
        color = if (best) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Photo(o.image, 60.dp, 84.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                if (best) Text(if (provisional) "Пока дешевле всех" else "Лучшая цена", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(o.title, fontSize = 15.sp, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Text(listOfNotNull(o.store, o.volume?.let(::litres), note).joinToString(" · "), color = Muted, fontSize = 13.sp)
                Text(when { KaspiStore.sells(o.store) -> "Открыть в Kaspi"; o.store == kz.naman.alkopoisk.core.Toimart.name -> "Instashop · Кунаева"; else -> "На сайт" }, Modifier.clip(RoundedCornerShape(8.dp)).clickable { open(o.url) }.padding(top = 11.dp, bottom = 11.dp, end = 16.dp),
                    color = Gold, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(money(o.price), fontSize = if (best) 21.sp else 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                o.oldPrice?.let { Text(money(it), color = Muted, fontSize = 13.sp, textDecoration = TextDecoration.LineThrough, maxLines = 1) }
                o.perLitre?.let { Text(money(it) + "/л", color = Muted, fontSize = 12.sp, maxLines = 1) }
                Spacer(Modifier.height(6.dp))
                qty()
            }
        }
    }
}

@Composable
fun Stores(l: List<StoreStatus>, open: (String) -> Unit) = Column(Modifier.padding(top = 16.dp)) {
    Text("Где искал", color = Muted, fontSize = 14.sp)
    l.forEach { st ->
        Row(Modifier.fillMaxWidth().clickable { open(st.url) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(st.name, fontSize = 15.sp)
                if (st.name == kz.naman.alkopoisk.core.Toimart.name) Text("видна только часть товаров", color = Muted, fontSize = 12.sp)
            }
            Text(
                when (st.found) { null -> "ищу…"; -1 -> "не ответил"; 0 -> if (st.name == kz.naman.alkopoisk.core.Toimart.name) "не видно" else "нет"; else -> "найдено: ${st.found}" },
                color = if (st.found == -1) MaterialTheme.colorScheme.error else Muted, fontSize = 14.sp,
            )
        }
    }
}
