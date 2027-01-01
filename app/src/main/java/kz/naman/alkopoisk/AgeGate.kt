package kz.naman.alkopoisk

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

const val PRIVACY = "https://github.com/rusnaman-sys/alkopoisk/blob/main/PRIVACY.md"

/** Алкоголь в Казахстане продают с 21 года: до ответа на вопрос приложение ничего не показывает. Ответ «нет» не запоминаем. */
object AgeGate {
    private fun prefs(c: Context) = c.getSharedPreferences("age", Context.MODE_PRIVATE)
    fun passed(c: Context) = prefs(c).getBoolean("adult", false)
    fun pass(c: Context) = prefs(c).edit().putBoolean("adult", true).apply()
}

@Composable
fun AgeScreen(onAdult: () -> Unit, onPrivacy: () -> Unit) {
    var young by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp, 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("21+", fontSize = 64.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(16.dp))
            if (young) Text("AlkoGo только для тех, кому уже есть 21 год.", fontSize = 20.sp, textAlign = TextAlign.Center)
            else {
                Text("Вам есть 21 год?", fontSize = 26.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Text("В приложении цены на алкоголь. AlkoGo его не продаёт: покупку оформляет магазин, он же проверяет возраст.", fontSize = 16.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(28.dp))
                Button(onAdult, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Да, есть 21", fontSize = 17.sp) }
                Spacer(Modifier.height(8.dp))
                OutlinedButton({ young = true }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Нет", fontSize = 17.sp) }
            }
            Spacer(Modifier.height(28.dp))
            Text("Чрезмерное употребление алкоголя вредит здоровью.", fontSize = 14.sp, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onPrivacy) { Text("Политика конфиденциальности") }
        }
    }
}
