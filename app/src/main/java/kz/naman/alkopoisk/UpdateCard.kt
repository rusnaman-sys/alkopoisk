package kz.naman.alkopoisk

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Что сейчас с обновлением. */
data class UpdateState(
    val release: Release? = null, val checking: Boolean = false, val checked: Boolean = false,
    val progress: Float? = null, val installing: Boolean = false, val slow: Boolean = false, val error: String? = null,
)

/** Плашка о новой версии. Если её нет, места не занимает. */
@Composable
fun UpdateBanner(u: UpdateState, onUpdate: () -> Unit, open: (String) -> Unit) {
    val r = u.release ?: return
    Surface(Modifier.fillMaxWidth().padding(16.dp, 4.dp), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onBackground) {
        Column(Modifier.padding(16.dp, 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Вышла версия ${r.version}", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Button(onUpdate, enabled = u.progress == null && !u.installing) { Text(if (u.installing) "Ставлю…" else if (u.progress != null) "Качаю…" else "Обновить") }
            }
            u.progress?.let { LinearProgressIndicator({ it }, Modifier.fillMaxWidth().padding(vertical = 6.dp)) }
            if (u.installing) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 6.dp))
                Text(if (u.slow) "Телефон долго проверяет файл. Проверь, нет ли окна Play Защиты, или скачай браузером." else "Приложение закроется само. Открой его снова.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
            u.error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
            if (u.slow || u.error != null) TextButton({ open(Updater.PAGE) }) { Text("Скачать браузером") }
        }
    }
}

/** Строка внизу главного экрана: версия и ручная проверка. */
@Composable
fun VersionLine(u: UpdateState, onCheck: () -> Unit) = Row(Modifier.padding(top = 24.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(
        "Версия ${BuildConfig.VERSION_NAME}" + when {
            u.release != null || u.checking -> ""
            u.error != null -> ", ${u.error}"
            u.checked -> ", свежая"
            else -> ""
        }, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
    )
    TextButton(onCheck, enabled = !u.checking && u.progress == null) { Text(if (u.checking) "Проверяю…" else "Проверить обновление") }
}
