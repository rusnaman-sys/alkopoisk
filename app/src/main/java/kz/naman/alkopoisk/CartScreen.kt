package kz.naman.alkopoisk

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kz.naman.alkopoisk.core.KaspiStore
import kz.naman.alkopoisk.core.Offer

/** Что строка предложения знает о корзине. */
class CartActions(val counts: Map<String, Int> = emptyMap(), val add: (Offer) -> Unit = {}, val change: (String, Int) -> Unit = { _, _ -> })

/** «+», а после добавления «− 2 +». */
@Composable
fun QtyControl(n: Int, onAdd: () -> Unit, onChange: (Int) -> Unit) {
    // На золотистой карточке лучшей цены обычная кнопка сливается с фоном
    val colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.primary)
    if (n == 0) FilledTonalIconButton(onAdd, Modifier.size(44.dp), colors = colors) { Icon(Icons.Default.Add, "В корзину") }
    else Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton({ onChange(-1) }, Modifier.size(40.dp).semantics { contentDescription = "Убрать одну" }, colors = colors) { Text("−", fontSize = 22.sp) }
        Text("$n", Modifier.widthIn(min = 28.dp), fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        FilledTonalIconButton({ onChange(1) }, Modifier.size(40.dp), colors = colors) { Icon(Icons.Default.Add, "Добавить ещё") }
    }
}

/** Полоса внизу всех экранов, пока в корзине что-то есть. */
@Composable
fun CartBar(c: CartState, onOpen: () -> Unit) = Column {
    Surface(onOpen, Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
        Row(Modifier.padding(20.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.ShoppingCart, null)
            Spacer(Modifier.width(12.dp))
            Text("Корзина · ${c.count}", Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(money(c.total), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
    Spacer(Modifier.navigationBarsPadding()) // под кнопками телефона остаётся тёмный фон, иначе их не видно
}

@Composable
fun CartScreen(
    c: CartState, onBack: () -> Unit, onChange: (String, Int) -> Unit, onPick: (List<String>) -> Unit, onClear: () -> Unit,
    onRefresh: () -> Unit, onShare: () -> Unit, open: (String) -> Unit, onCheckout: (String) -> Unit = {}, onOrdered: (String) -> Unit = {},
    onHistory: () -> Unit = {},
) = Column(Modifier.safeDrawingPadding()) {
    var ask by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { Header("Корзина", onBack) }
        if (c.items.isNotEmpty()) {
            IconButton(onShare) { Icon(Icons.Default.Share, "Отправить список") }
            IconButton({ ask = true }) { Icon(Icons.Default.Delete, "Очистить корзину") }
        }
    }
    var bought by rememberSaveable { mutableStateOf<String?>(null) }
    TextButton(onHistory, Modifier.fillMaxWidth()) { Text("История покупок") }
    bought?.let { store ->
        val lines = c.items.filter { it.offer.store == store }
        AlertDialog(onDismissRequest = { bought = null },
            title = { Text("Сохранить покупку в $store?") },
            text = { Text("${lines.sumOf { it.qty }} шт. · ${money(lines.sumOf { it.sum })} по ценам AlkoGo без доставки. Товары этого магазина перейдут из корзины в историю.") },
            confirmButton = { TextButton({ bought = null; onOrdered(store) }) { Text("Сохранить") } },
            dismissButton = { TextButton({ bought = null }) { Text("Отмена") } })
    }
    if (ask) AlertDialog(
        { ask = false }, { TextButton({ ask = false; onClear() }) { Text("Очистить") } }, dismissButton = { TextButton({ ask = false }) { Text("Оставить") } },
        title = { Text("Очистить корзину?") }, text = { Text("Все выбранные напитки пропадут из списка.") },
    )
    if (c.refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    if (c.items.isEmpty()) {
        Text("Пока пусто. Найди напиток и нажми «+» рядом с ценой.", Modifier.padding(16.dp, 32.dp), color = muted, fontSize = 16.sp)
        return@Column
    }
    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "plans") { Plans(c, onPick) }
        items(c.items.groupBy { it.offer.store }.toList(), key = { "s:" + it.first }) { (store, l) ->
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onBackground) {
                Column(Modifier.padding(12.dp)) {
                    Row {
                        Text(store, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                        Text(money(l.sumOf { it.sum }), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    }
                    l.forEach { i -> ItemRow(i, c, onChange, { u -> onPick(c.items.map { if (it.url == i.url) u else it.url }) }, open) }
                    if (Checkout.of(store) != null) Button({ onCheckout(store) }, Modifier.fillMaxWidth().padding(top = 10.dp).height(48.dp), shape = RoundedCornerShape(14.dp)) {
                        Text("Оформить в $store", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                    // Kaspi — банк: корзину там за человека не собираем, открываем сам товар с выбранным продавцом
                    if (store == kz.naman.alkopoisk.core.Toimart.name) {
                        Text("Цены Instashop на Кунаева могут отличаться от цен в магазине. Доставка не включена.", color = muted, fontSize = 13.sp)
                        l.forEach { i -> TextButton({ open(i.url) }) { Text("Открыть в Instashop · " + i.product.name) } }
                    }
                    if (KaspiStore.sells(store)) {
                        Text("$store продаёт через Kaspi. Открой каждый напиток и добавь в корзину там.", Modifier.padding(top = 10.dp), color = muted, fontSize = 13.sp)
                        l.forEach { i ->
                            Button({ open(i.url) }, Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp), shape = RoundedCornerShape(14.dp)) {
                                Text(if (l.size == 1) "Открыть в Kaspi" else "Kaspi: ${i.product.name}, ${i.qty} шт.", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    if (Checkout.of(store) == null && !KaspiStore.sells(store) && store != kz.naman.alkopoisk.core.Toimart.name) {
                        Text("Здесь корзину заранее собрать нельзя. Открой напиток и добавь его на сайте.", Modifier.padding(top = 10.dp), color = muted, fontSize = 13.sp)
                        l.forEach { i -> TextButton({ open(i.url) }) { Text("Открыть: ${i.product.name}, ${i.qty} шт.", maxLines = 1, overflow = TextOverflow.Ellipsis) } }
                    }
                    TextButton({ bought = store }) { Text("Уже купил · сохранить в историю") }
                }
            }
        }
        item(key = "note") {
            Text(if (c.refreshing) "Проверяю свежие цены…" else "Доставка в сумму не входит. «Оформить» соберёт корзину на сайте магазина, адрес и оплата там.", color = muted, fontSize = 13.sp)
            if (!c.refreshing) TextButton(onRefresh) { Text("Проверить цены") }
        }
    }
    Row(Modifier.padding(20.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Итого, ${c.count} шт.", Modifier.weight(1f), fontSize = 17.sp)
        Text(money(c.total), fontSize = 24.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Plans(c: CartState, onPick: (List<String>) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val best = Cart.cheapest(c.items)
    val one = Cart.oneStore(c.items)
    val now = c.items.map { it.url }
    PlanCard("Дешевле всего", if (best.stores.size == 1) "всё в ${best.stores[0]}" else plural(best.stores.size, "магазин", "магазина", "магазинов"), best, now, onPick)
    if (one != null && best.stores.size > 1) PlanCard("Всё в ${one.stores[0]}", "один заказ, дороже на ${money(one.total - best.total)}", one, now, onPick)
    if (one == null && c.items.size > 1) Text("Всего набора сразу нет ни в одном магазине.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
}

@Composable
private fun PlanCard(title: String, sub: String, p: Plan, now: List<String>, onPick: (List<String>) -> Unit) {
    val on = p.urls == now
    Surface(
        { onPick(p.urls) }, shape = RoundedCornerShape(16.dp), contentColor = MaterialTheme.colorScheme.onBackground,
        color = if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background,
        border = androidx.compose.foundation.BorderStroke(1.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline),
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(if (on) "$sub · выбрано" else sub, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
            Text(money(p.total), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ItemRow(i: CartItem, c: CartState, onChange: (String, Int) -> Unit, onStore: (String) -> Unit, open: (String) -> Unit) = Column(Modifier.padding(top = 12.dp)) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    var big by rememberSaveable { mutableStateOf(false) }
    val image = i.offer.image ?: i.product.image
    if (big) OfferViewer(i.offer, image, i.product.offers, open, { big = false }) { QtyControl(i.qty, {}) { onChange(i.url, it) } }
    Row(Modifier.clickable { big = true }, verticalAlignment = Alignment.CenterVertically) {
        Photo(image, 44.dp, 62.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(i.offer.title, fontSize = 15.sp, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(i.volume?.let(::litres), if (i.qty > 1) "${money(i.offer.price)} за шт." else null, "цена не подтвердилась".takeIf { c.checked && i.url !in c.live }).joinToString(" · "),
                color = muted, fontSize = 13.sp,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(money(i.sum), fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
    c.previousPrices[i.url]?.let { previous ->
        val diff = i.offer.price - previous
        val change = when {
            i.url !in c.live -> "актуальная цена не подтверждена"
            diff == 0 -> "цена не изменилась"
            diff < 0 -> "дешевле на " + money(-diff)
            else -> "дороже на " + money(diff)
        }
        Text("В прошлой покупке ${money(previous)} за шт. · $change", fontSize = 13.sp, color = muted)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        var menu by remember { mutableStateOf(false) }
        val choices = i.choices
        Box(Modifier.weight(1f)) {
            if (choices.size > 1) {
                TextButton({ menu = true }, contentPadding = PaddingValues(0.dp)) { Text("Сменить магазин"); Icon(Icons.Default.ArrowDropDown, null) }
                DropdownMenu(menu, { menu = false }) {
                    choices.forEach { o -> DropdownMenuItem({ Text("${o.store}   ${money(o.price)}", fontWeight = if (o.store == i.offer.store) FontWeight.Bold else null) }, { menu = false; onStore(o.url) }) }
                }
            }
        }
        QtyControl(i.qty, {}) { onChange(i.url, it) }
    }
}
