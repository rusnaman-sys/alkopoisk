package kz.naman.alkopoisk

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kz.naman.alkopoisk.core.City

/** Выбранный город помним между запусками. */
object CityPref {
    private fun prefs(c: Context) = c.getSharedPreferences("city", Context.MODE_PRIVATE)
    fun load(c: Context): City = City.of(prefs(c).getString("id", null)).also { City.now = it }
    fun save(c: Context, city: City) { prefs(c).edit().putString("id", city.id).apply(); City.now = city }
}

@Composable
fun CityDialog(now: City, onPick: (City) -> Unit, onClose: () -> Unit) = AlertDialog(
    onClose, { TextButton(onClose) { Text("Закрыть") } }, title = { Text("Город") },
    text = {
        Column {
            City.entries.forEach { c ->
                Row(Modifier.fillMaxWidth().clickable { onClose(); if (c != now) onPick(c) }.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(c == now, null)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(c.title, fontSize = 17.sp)
                        Text(plural(c.stores.size, "магазин", "магазина", "магазинов"), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Text("Корзина, избранное и история у каждого города свои.", Modifier.padding(top = 8.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    },
)
