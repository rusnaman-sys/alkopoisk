package kz.naman.alkopoisk

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import kz.naman.alkopoisk.core.Category
import kz.naman.alkopoisk.core.Product

@Composable
fun Photo(url: String?, w: Dp, h: Dp, modifier: Modifier = Modifier) =
    AsyncImage(url, null, modifier.size(w, h).clip(RoundedCornerShape(10.dp)).background(Color.White).padding(4.dp), contentScale = ContentScale.Fit)

fun plural(n: Int, one: String, few: String, many: String) =
    "$n " + if (n % 100 in 11..14) many else when (n % 10) { 1 -> one; in 2..4 -> few; else -> many }

@Composable
fun CategoryTile(c: Category, modifier: Modifier, onClick: () -> Unit) = Surface(
    onClick, modifier.height(92.dp), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onBackground,
) {
    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(categoryIcon(c.id)), null, Modifier.size(48.dp, 72.dp))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(c.title, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text("${c.count}", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun Header(title: String, onBack: () -> Unit, action: (@Composable () -> Unit)? = null) = Row(Modifier.fillMaxWidth().padding(4.dp, 8.dp, 16.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) {
    IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
    Text(title, Modifier.weight(1f), fontSize = 20.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    action?.invoke()
}

@Composable
fun CategoryScreen(
    s: CatalogState, list: LazyListState, onBack: () -> Unit, onFilter: (String) -> Unit, onSort: (ListSort) -> Unit, onRetry: () -> Unit, onOpen: (Product) -> Unit,
) = Column(Modifier.safeDrawingPadding()) {
    Header(s.category?.title.orEmpty(), onBack)
    OutlinedTextField(
        s.filter, onFilter, Modifier.fillMaxWidth().padding(16.dp, 8.dp), singleLine = true, shape = RoundedCornerShape(16.dp),
        placeholder = { Text("Найти в разделе") },
        trailingIcon = { if (s.filter.isNotEmpty()) IconButton({ onFilter("") }) { Icon(Icons.Default.Close, "Очистить") } },
    )
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ListSort.entries.forEach { FilterChip(s.sort == it, { onSort(it) }, { Text(it.title) }) }
    }
    when {
        s.listError -> Column(Modifier.padding(16.dp, 32.dp)) {
            Text("Раздел не загрузился. Проверь интернет.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onRetry) { Text("Повторить") }
        }
        s.rows == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp, 24.dp))
        s.shownRows.isEmpty() -> Text("В этом разделе такого нет. Попробуй общий поиск на главном экране.", Modifier.padding(16.dp, 32.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(s.shownRows, key = { it.product.offers.first().url }) { ProductRow(it, onOpen) }
        }
    }
}

@Composable
private fun ProductRow(r: ListRow, onOpen: (Product) -> Unit) {
    var big by rememberSaveable { mutableStateOf(false) }
    val from = (if (r.product.offers.size > 1) "от " else "") + money(r.from)
    if (big) PhotoViewer(r.product.offers, r.product.image, r.product.name, from + (r.volume?.let { " за " + litres(it) } ?: ""), if (r.product.stores > 1) plural(r.product.stores, "магазин", "магазина", "магазинов") else r.product.offers.first().store,
        "Цены и магазины", { big = false; onOpen(r.product) }, { big = false },
        favorite = {
            r.product.offers.filter { r.volume == null || it.volume == r.volume }
                .minByOrNull { it.price }?.let { DrinkHeart(it, r.product.offers, r.product) }
        })
    Surface(
        { onOpen(r.product) }, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Photo(r.product.image, 48.dp, 68.dp, Modifier.clickable(onClickLabel = "Увеличить фото") { big = true })
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(r.product.name, fontSize = 16.sp, lineHeight = 20.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Text(
                    if (r.product.stores > 1) plural(r.product.stores, "магазин", "магазина", "магазинов") else r.product.offers.first().store,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp,
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(from, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                r.volume?.let { Text("за " + litres(it), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp) }
            }
        }
    }
}

@Composable
fun ProductScreen(p: ProductState, onBack: () -> Unit, onVolume: (Double?) -> Unit, onSort: (Boolean) -> Unit, open: (String) -> Unit, cart: CartActions = CartActions()) = Column(Modifier.safeDrawingPadding()) {
    Header(p.product.name, onBack) {
        p.shown.minByOrNull { it.price }?.let { DrinkHeart(it, p.offers, p.product) }
    }
    Text(
        if (p.loading) "Проверяю свежие цены…" else "Цены проверены сейчас", Modifier.padding(start = 56.dp, bottom = 6.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp,
    )
    if (p.loading) LinearProgressIndicator(Modifier.fillMaxWidth()) else Spacer(Modifier.height(4.dp))
    LazyColumn(contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        offers(p.volumes, p.volume, p.byLitre, p.shown, p.loading, onVolume, onSort, open, cart, p.product) { o -> if (o.url in p.live || p.loading) null else "цена из каталога" }
        item(key = "stores") { Stores(p.stores, open) }
    }
}
