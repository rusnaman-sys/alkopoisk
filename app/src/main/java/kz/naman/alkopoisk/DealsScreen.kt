package kz.naman.alkopoisk

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kz.naman.alkopoisk.core.Deal
import kz.naman.alkopoisk.core.Proof

private val Green = Color(0xFF167043)

/** Вход в раздел с главного экрана. */
@Composable
fun DealsCard(n: Int, onClick: () -> Unit) = Surface(
    onClick, Modifier.fillMaxWidth().padding(top = 12.dp), shape = RoundedCornerShape(18.dp), color = Green, contentColor = Color.White,
) {
    Row(Modifier.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("%", fontSize = 30.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Акции", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("Только проверенные скидки", fontSize = 13.sp)
        }
        Text("$n", fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun DealsScreen(s: CatalogState, list: LazyListState, onBack: () -> Unit, onCategory: (String?) -> Unit, onRetry: () -> Unit, onOpen: (Deal) -> Unit) =
    Column(Modifier.safeDrawingPadding()) {
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        Header("Акции", onBack)
        Text("Зачёркнутым ценам магазинов не верим: сравниваем с прежней ценой и с другими магазинами." + (s.updated?.let { " Обновлено $it." } ?: ""),
            Modifier.padding(16.dp, 4.dp), color = muted, fontSize = 13.sp, lineHeight = 17.sp)
        val counts = s.deals.orEmpty().groupingBy { it.category }.eachCount()
        if (counts.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(s.dealsCategory == null, { onCategory(null) }, { Text("Все · ${s.deals!!.size}") })
            s.index?.categories.orEmpty().filter { it.id in counts }.forEach { c ->
                FilterChip(s.dealsCategory == c.id, { onCategory(c.id) }, { Text("${c.title} · ${counts[c.id]}") })
            }
        }
        when {
            s.dealsError -> Column(Modifier.padding(16.dp, 32.dp)) {
                Text("Акции не загрузились. Проверь интернет.", color = muted)
                TextButton(onRetry) { Text("Повторить") }
            }
            s.deals == null -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp, 24.dp))
            s.shownDeals.isEmpty() -> Text("Сегодня проверенных скидок нет.", Modifier.padding(16.dp, 32.dp), color = muted)
            else -> LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(s.shownDeals, key = { it.url }) { DealRow(it, onOpen) }
            }
        }
    }

internal fun proofText(d: Deal) = when (d.proof) {
    Proof.History -> "Раньше стоил ${money(d.usual)}"
    Proof.Market -> "Дешевле, чем ещё в " + if (d.shops % 10 == 1 && d.shops % 100 != 11) "${d.shops} магазине" else "${d.shops} магазинах"
}

@Composable
private fun DealRow(d: Deal, onOpen: (Deal) -> Unit) = Surface(
    { onOpen(d) }, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onBackground,
) {
    val o = d.offer
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Photo(o.image ?: d.product.image, 56.dp, 80.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(o.title, fontSize = 15.sp, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            Text(listOfNotNull(o.store, o.volume?.let(::litres)).joinToString(" · "), color = muted, fontSize = 13.sp)
            Text(proofText(d), color = Green, fontSize = 13.sp)
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text("−${d.percent}%", color = Green, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(money(o.price), fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(money(d.usual), color = muted, fontSize = 13.sp, textDecoration = TextDecoration.LineThrough, maxLines = 1)
        }
    }
}
