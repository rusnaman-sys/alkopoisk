package kz.naman.alkopoisk

import androidx.compose.foundation.clickable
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
import kz.naman.alkopoisk.core.Magnum
import kz.naman.alkopoisk.core.Offer

private val Gold = Color(0xFFE8B04A)
private val Ink = Color(0xFF15120F)
private val Muted = Color(0xFFB3A695)

@Composable
fun AppTheme(content: @Composable () -> Unit) = MaterialTheme(
    darkColorScheme(
        primary = Gold, onPrimary = Ink, background = Ink, onBackground = Color(0xFFF6EBD8),
        surface = Ink, onSurface = Color(0xFFF6EBD8), surfaceVariant = Color(0xFF241F1A), onSurfaceVariant = Muted,
        secondaryContainer = Color(0xFF4A3A1C), onSecondaryContainer = Color(0xFFFFE2A8), outline = Color(0xFF5A5046),
        error = Color(0xFFF2927F),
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
    cart: CartActions = CartActions(),
) {
    val focus = LocalFocusManager.current
    val go = { t: String -> focus.clearFocus(); onSearch(t) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding()) {
            OutlinedTextField(
                s.input, onInput, Modifier.fillMaxWidth().padding(16.dp, 12.dp, 16.dp, 8.dp), singleLine = true,
                placeholder = { Text("Jameson 0.7 или сироп карамель") }, shape = RoundedCornerShape(16.dp),
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = { if (s.input.isNotEmpty()) IconButton({ onInput("") }) { Icon(Icons.Default.Close, "Очистить") } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { go(s.input) }),
            )
            UpdateBanner(update, onUpdate)
            if (s.query == null) Home(s, go, onForget, update, onCheck, catalog, onCategory, onRetryCatalog) else Results(s, onVolume, onSort, open, cart)
        }
    }
}

@Composable
private fun Home(s: UiState, go: (String) -> Unit, onForget: (String) -> Unit, u: UpdateState, onCheck: () -> Unit,
    c: CatalogState, onCategory: (Category) -> Unit, onRetry: () -> Unit) = LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp)) {
    item {
        Button({ go(s.input) }, Modifier.fillMaxWidth().height(52.dp), enabled = s.input.isNotBlank(), shape = RoundedCornerShape(16.dp)) {
            Text("Найти лучшую цену", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(20.dp))
        Text("Каталог", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        c.updated?.let { Text("Обновлён $it", color = Muted, fontSize = 13.sp) }
        Spacer(Modifier.height(8.dp))
        if (c.index == null) {
            if (c.indexError) TextButton(onRetry) { Text("Каталог не загрузился. Повторить") } else LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
        }
    }
    items(c.index?.categories.orEmpty().chunked(2), key = { it[0].id }) { pair ->
        Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pair.forEach { x -> CategoryTile(x, Modifier.weight(1f)) { onCategory(x) } }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    if (s.history.isNotEmpty()) item {
        Spacer(Modifier.height(16.dp))
        Text("Недавно искал", color = Muted)
    }
    items(s.history, key = { "h:$it" }) { h ->
        Row(Modifier.fillMaxWidth().clickable { go(h) }, verticalAlignment = Alignment.CenterVertically) {
            Text(h, Modifier.weight(1f), fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            IconButton({ onForget(h) }) { Icon(Icons.Default.Close, "Убрать $h", tint = Muted, modifier = Modifier.size(18.dp)) }
        }
    }
    item { VersionLine(u, onCheck) }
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
    onVolume: (Double?) -> Unit, onSort: (Boolean) -> Unit, open: (String) -> Unit, cart: CartActions, note: (Offer) -> String?,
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
    items(shown.size, key = { shown[it].url }) { OfferRow(shown[it], it == 0, loading, open, note(shown[it]), cart, shown) }
}

@Composable
private fun OfferRow(o: Offer, best: Boolean, provisional: Boolean, open: (String) -> Unit, note: String?, cart: CartActions, all: List<Offer>) {
    var big by rememberSaveable { mutableStateOf(false) }
    val qty = @Composable { QtyControl(cart.counts[o.url] ?: 0, { cart.add(o) }) { cart.change(o.url, it) } }
    if (big) OfferViewer(o, o.image, all, open, { big = false }, qty)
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
                Text(if (o.store == Magnum.name) "Открыть в Kaspi" else "На сайт", Modifier.clip(RoundedCornerShape(8.dp)).clickable { open(o.url) }.padding(top = 11.dp, bottom = 11.dp, end = 16.dp),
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
            Text(st.name, Modifier.weight(1f), fontSize = 15.sp)
            Text(
                when (st.found) { null -> "ищу…"; -1 -> "не ответил"; 0 -> "нет"; else -> "найдено: ${st.found}" },
                color = if (st.found == -1) MaterialTheme.colorScheme.error else Muted, fontSize = 14.sp,
            )
        }
    }
}
