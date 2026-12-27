package kz.naman.alkopoisk

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import org.json.JSONObject

data class Purchase(val id: String, val time: Long, val items: List<CartItem>) {
    val store get() = items.first().offer.store
    val total get() = items.sumOf { it.sum }
}

// One immutable local snapshot per confirmed store. Never store WebView or payment data.
internal class PurchaseLog(private val dir: File) {
    fun save(items: List<CartItem>): Purchase {
        require(items.isNotEmpty())
        dir.mkdirs()
        val time = System.currentTimeMillis()
        return Purchase("$time-${UUID.randomUUID()}", time, items).also(::put)
    }

    private fun put(p: Purchase) {
        val json = JSONObject().put("time", p.time).put("items", Cart.save(p.items))
        val tmp = File(dir, "${p.id}.tmp")
        try {
            tmp.writeText(json.toString())
            check(tmp.renameTo(File(dir, "${p.id}.json")))
        } finally { tmp.delete() }
    }

    /** Добавляет покупки из копии; те, что уже есть, не трогает. Возвращает, сколько добавилось. */
    fun restore(list: List<Purchase>): Int {
        dir.mkdirs()
        return list.distinctBy { it.id }.filter { !File(dir, "${it.id}.json").exists() }.onEach(::put).size
    }

    fun read(): List<Purchase> = dir.listFiles().orEmpty().filter { it.extension == "json" }
        .mapNotNull { file ->
            runCatching {
                val json = JSONObject(file.readText())
                val lines = Cart.load(json.getString("items"))
                require(lines.isNotEmpty())
                Purchase(file.nameWithoutExtension, json.getLong("time"), lines)
            }.getOrNull()
        }.sortedByDescending { it.time }

    fun delete(p: Purchase) = File(dir, p.id + ".json").delete()
}

internal fun repeatItems(current: List<CartItem>, receipt: Purchase): List<CartItem> =
    receipt.items.fold(current) { list, line ->
        if (list.any { it.url == line.url }) Cart.change(list, line.url, line.qty)
        else list + line
    }

@Composable
internal fun PurchaseHistory(c: CartState, back: () -> Unit, repeat: (Purchase) -> Unit, delete: (Purchase) -> Unit, onSave: () -> Unit = {}, onRestore: () -> Unit = {}) {
    BackHandler(onBack = back)
    var removing by remember { mutableStateOf<Purchase?>(null) }
    val format = remember { DateTimeFormatter.ofPattern("dd.MM.yyyy · HH:mm").withZone(ZoneId.systemDefault()) }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Header("История покупок", back)
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text("Копия корзины, избранного и истории в файле пригодится при переустановке или смене телефона.",
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onSave) { Text("Сохранить копию") }
                TextButton(onRestore) { Text("Восстановить") }
            }
        }
        if (c.loadingHistory) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (c.purchases.isEmpty()) {
            Text("Здесь появятся покупки, которые вы подтвердите в корзине.", Modifier.padding(24.dp))
        } else LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Text("Цены из корзины AlkoGo на момент подтверждения. Доставка не включена.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
            }
            items(c.purchases, key = { it.id }) { purchase ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(format.format(Instant.ofEpochMilli(purchase.time)), fontSize = 14.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(purchase.store, Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(money(purchase.total), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        }
                        purchase.items.forEach { line ->
                            HorizontalDivider()
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Photo(line.offer.image ?: line.product.image, 38.dp, 58.dp)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(line.offer.title, fontWeight = FontWeight.Medium)
                                    Text(listOfNotNull(line.volume?.let(::litres), "${line.qty} × ${money(line.offer.price)}")
                                        .joinToString(" · "), fontSize = 13.sp)
                                }
                                Text(money(line.sum), Modifier.padding(start = 8.dp), fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Button({ repeat(purchase) }) { Text("В корзину") }
                            TextButton({ removing = purchase }) { Text("Удалить") }
                        }
                    }
                }
            }
        }
    }
    removing?.let { p ->
        AlertDialog(onDismissRequest = { removing = null },
            title = { Text("Удалить покупку из истории?") },
            text = { Text("${p.store} · ${money(p.total)}. Корзина и заказ в магазине не изменятся.") },
            confirmButton = { TextButton({ removing = null; delete(p) }) { Text("Удалить") } },
            dismissButton = { TextButton({ removing = null }) { Text("Отмена") } })
    }
}
