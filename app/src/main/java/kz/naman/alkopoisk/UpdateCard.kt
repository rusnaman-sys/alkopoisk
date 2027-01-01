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
    val error: String? = null,
)

/** Плашка о новой версии. Если её нет, места не занимает. */
@Composable
fun UpdateBanner(u: UpdateState, onUpdate: () -> Unit) {
    val r = u.release ?: return
    Surface(Modifier.fillMaxWidth().padding(16.dp, 4.dp), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant, contentColor = MaterialTheme.colorScheme.onBackground) {
        Row(Modifier.padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Вышла версия ${r.version}", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text("Скачает браузер, потом открой файл", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
            Spacer(Modifier.width(8.dp))
            Button(onUpdate) { Text("Скачать") }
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
    if (Updater.on) TextButton(onCheck, enabled = !u.checking) { Text(if (u.checking) "Проверяю…" else "Проверить обновление") }
}
