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

// Rank neighbouring lines together so the second half of a name is not lost.
internal data class LabelLine(val text: String, val x: Int, val y: Int, val h: Int)
internal fun labelLines(lines: List<LabelLine>, width: Int, height: Int): String {
    if (lines.isEmpty()) return ""
    fun rank(line: LabelLine): Double {
        val dx = kotlin.math.abs(line.x.toDouble() / width.coerceAtLeast(1) - 0.5)
        val dy = kotlin.math.abs(line.y.toDouble() / height.coerceAtLeast(1) - 0.5)
        return line.h / (1.0 + 3 * dx + 2 * dy)
    }
    val ordered = lines.sortedByDescending(::rank)
    val first = ordered.first()
    val nearby = ordered.filter { line ->
        line.h >= first.h * 0.60 && kotlin.math.abs(line.x - first.x) <= first.h * 2 &&
            kotlin.math.abs(line.y - first.y) <= first.h * 2.2
    }.sortedBy { it.y }
    val head = nearby.joinToString(" ") { it.text }
    return (listOf(head) + ordered.filterNot { it in nearby }.map { it.text }).joinToString("\n")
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
            val result = reader.process(image).await()
            val lines = result.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                line.boundingBox?.let { box -> LabelLine(line.text, box.centerX(), box.centerY(), box.height()) }
            }
            val swap = image.rotationDegrees % 180 != 0
            labelLines(lines, if (swap) image.height else image.width,
                if (swap) image.width else image.height).ifBlank { result.text }
        }
    } catch (e: CancellationException) { throw e } catch (_: Exception) { "" }
    BottleLabel(codes, text)
}

@Composable
internal fun BottleSearch(show: Boolean, close: () -> Unit, choose: (BottleMatch) -> Unit, search: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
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
    fun analyze(uri: Uri, captured: File? = null) {
        reset()
        busy = "Читаю этикетку и штрихкод…"
        job = scope.launch {
            try {
                val label = try { recognize(context, uri) } finally { captured?.delete() }
                if (label.codes.isEmpty() && label.text.isBlank()) {
                    message = "Не удалось прочитать этикетку. Снимите её крупнее или сфотографируйте штрихкод."
                    return@launch
                }
                query = labelQuery(label.text)
                val suggestion = incompleteBrand(query)
                busy = "Сравниваю с каталогом ${kz.naman.alkopoisk.core.City.now.title.replace("Астана", "Астаны")}…"
                val result = findBottles(CatalogRepo(context), label)
                matches = result.hits
                if (matches.isEmpty() && suggestion != null) query = suggestion
                message = when {
                    matches.isEmpty() && suggestion != null -> "Название прочитано не полностью. Возможно, это «$suggestion». Проверьте подсказку перед поиском."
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
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) analyze(uri)
    }
    fun pick() {
        try { gallery.launch("image/*") }
        catch (_: Exception) { message = "Не удалось открыть галерею." }
    }
    if (!show) return
    if (busy.isEmpty() && message.isEmpty()) {
        BottleCamera(::dismiss, ::pick) { file -> analyze(Uri.fromFile(file), file) }
        return
    }
    AlertDialog(onDismissRequest = ::dismiss, title = { Text("Поиск по фото") }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (busy.isNotBlank()) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(busy)
            } else {
                Text(message)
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
                Button(onClick = ::reset, modifier = Modifier.fillMaxWidth()) { Text("Снять ещё раз") }
                OutlinedButton(onClick = ::pick, modifier = Modifier.fillMaxWidth()) { Text("Выбрать из галереи") }

            }
        }
    }, confirmButton = { TextButton(onClick = ::dismiss) { Text("Закрыть") } })
}
