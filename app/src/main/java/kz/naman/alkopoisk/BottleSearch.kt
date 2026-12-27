package kz.naman.alkopoisk

import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import java.io.File
import java.io.IOException

private fun readImage(context: Context, uri: Uri): InputImage {
    val resolver = context.contentResolver
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    if (opts.outWidth <= 0 || opts.outHeight <= 0) throw IOException()
    while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 2400) opts.inSampleSize *= 2
    opts.inJustDecodeBounds = false
    val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: throw IOException()
    val rotation = runCatching {
        resolver.openInputStream(uri)?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) {
                6 -> 90
                3 -> 180
                8 -> 270
                else -> 0
            }
        }
    }.getOrNull() ?: 0
    return InputImage.fromBitmap(bitmap, rotation)
}

private suspend fun recognize(context: Context, uri: Uri): BottleLabel = withContext(Dispatchers.IO) {
    val image = readImage(context, uri)
    val options = BarcodeScannerOptions.Builder().setBarcodeFormats(
        Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_ITF
    ).build()
    val codes = try {
        BarcodeScanning.getClient(options).use { scanner ->
            scanner.process(image).await().mapNotNull { it.rawValue }.toSet()
        }
    } catch (e: CancellationException) { throw e } catch (_: Exception) { emptySet<String>() }
    val text = try {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).use { reader ->
            reader.process(image).await().textBlocks.flatMap { it.lines }
                .sortedByDescending { it.boundingBox?.height() ?: 0 }
                .joinToString("\n") { it.text }
        }
    } catch (e: CancellationException) { throw e } catch (_: Exception) { "" }
    BottleLabel(codes, text)
}

@Composable
internal fun BottleSearch(show: Boolean, close: () -> Unit, choose: (BottleMatch) -> Unit, search: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val file = remember { File(context.cacheDir, "bottle/capture.jpg") }
    var pending by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var matches by remember { mutableStateOf(emptyList<BottleMatch>()) }
    var query by rememberSaveable { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    fun reset() {
        job?.cancel()
        busy = ""
        message = ""
        matches = emptyList()
        query = ""
    }
    fun dismiss() { reset(); close() }
    fun analyze(uri: Uri, captured: Boolean) {
        reset()
        busy = "Читаю этикетку и штрихкод…"
        job = scope.launch {
            try {
                val label = try { recognize(context, uri) } finally { if (captured) file.delete() }
                if (label.codes.isEmpty() && label.text.isBlank()) {
                    message = "Не удалось прочитать этикетку. Снимите её крупнее или сфотографируйте штрихкод."
                    return@launch
                }
                query = labelQuery(label.text)
                busy = "Сравниваю с каталогом Алматы…"
                val result = findBottles(CatalogRepo(File(context.filesDir, "catalog")), label)
                matches = result.hits
                message = when {
                    matches.isEmpty() && query.isNotEmpty() -> "В каталоге совпадений нет. Проверьте название и поищите в магазинах."
                    matches.isEmpty() -> "Марку не удалось определить. Снимите штрихкод или введите название."
                    matches.first().code != null -> "Совпадение по штрихкоду. Объём можно выбрать в карточке."
                    else -> "Похожие названия. Проверьте марку и сорт. Объём можно выбрать в карточке."
                } + if (result.incomplete) " Часть каталога недоступна." else ""
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                message = if (busy.startsWith("Читаю")) "Не удалось открыть фото. Попробуйте другой снимок."
                    else "Не удалось загрузить каталог. Проверьте подключение."
            } finally { if (isActive) busy = "" }
        }
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        pending = false
        if (ok) analyze(Uri.fromFile(file), true) else file.delete()
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        pending = false
        if (uri != null) analyze(uri, false)
    }
    if (!show || pending) return
    AlertDialog(onDismissRequest = ::dismiss, title = { Text("Поиск по фото") }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (busy.isNotBlank()) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(busy)
            } else {
                Text(message.ifEmpty { "Снимите крупно штрихкод или этикетку с названием. Объём указывать не нужно. Фото обрабатывается на телефоне." })
                if (message.isNotEmpty() && matches.firstOrNull()?.code == null) {
                    OutlinedTextField(query, { query = it }, label = { Text("Название напитка") }, singleLine = true)
                    TextButton(onClick = { val q = query.trim(); dismiss(); search(q) }, enabled = query.isNotBlank()) { Text("Искать в магазинах") }
                }
                matches.forEach { hit ->
                    Row(Modifier.fillMaxWidth().clickable { dismiss(); choose(hit) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Photo(hit.product.image, 46.dp, 64.dp)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(hit.product.name, style = MaterialTheme.typography.titleSmall)
                            val sizes = hit.product.offers.mapNotNull { it.volume }.distinct().sorted()
                            Text(sizes.joinToString(" · ") { litres(it) }.ifEmpty { "Смотреть цены" },
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    HorizontalDivider()
                }
                Button(onClick = {
                    try {
                        file.parentFile?.mkdirs()
                        file.delete()
                        val uri = FileProvider.getUriForFile(context, context.packageName + ".bottle", file)
                        pending = true
                        camera.launch(uri)
                    } catch (_: Exception) { pending = false; message = "Камера недоступна. Выберите фото." }
                }, modifier = Modifier.fillMaxWidth()) { Text("Сфотографировать") }
                OutlinedButton(onClick = {
                    try { pending = true; gallery.launch("image/*") }
                    catch (_: Exception) { pending = false; message = "Не удалось открыть галерею." }
                }, modifier = Modifier.fillMaxWidth()) { Text("Выбрать фото") }

            }
        }
    }, confirmButton = { TextButton(onClick = ::dismiss) { Text("Закрыть") } })
}
