package kz.naman.alkopoisk

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kz.naman.alkopoisk.core.Http
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException

data class Release(val version: String, val code: Int, val url: String, val size: Long)

/** Обновление в одну кнопку: свежий APK лежит в релизах GitHub, телефон ставит его поверх. */
object Updater {
    private const val REPO = "rusnaman-sys/alkopoisk"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"

    /** Последний релиз; его тег — v1.0.N, где N — versionCode. */
    fun parse(json: String): Release? {
        val o = JSONObject(json)
        val v = o.getString("tag_name").removePrefix("v")
        val code = v.substringAfterLast('.').toIntOrNull() ?: return null
        val a = o.getJSONArray("assets")
        for (i in 0 until a.length()) a.getJSONObject(i).let {
            if (it.getString("name").endsWith(".apk")) return Release(v, code, it.getString("browser_download_url"), it.optLong("size"))
        }
        return null
    }

    /** Новая версия или null, если стоит свежая. Нет связи — исключение. */
    suspend fun check(): Release? = parse(Http.get(API))?.takeIf { it.code > BuildConfig.VERSION_CODE }

    suspend fun download(ctx: Context, r: Release, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val file = File(ctx.cacheDir, "update/alkopoisk.apk").apply { parentFile!!.mkdirs() }
        OkHttpClient().newCall(Request.Builder().url(r.url).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("ошибка ${resp.code}")
            val input = resp.body!!.byteStream()
            file.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    ensureActive()
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n); done += n
                    if (r.size > 0) onProgress((done.toFloat() / r.size).coerceAtMost(1f))
                }
                if (r.size > 0 && done != r.size) throw IOException("файл скачался не полностью")
            }
        }
        file
    }

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    fun askPermission(ctx: Context) =
        ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")))

    fun install(ctx: Context, file: File) = ctx.startActivity(
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file), "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )
}
