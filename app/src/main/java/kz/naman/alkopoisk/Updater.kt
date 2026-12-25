package kz.naman.alkopoisk

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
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
    /** Скачать свежий APK браузером, если из приложения не вышло. */
    const val PAGE = "https://github.com/$REPO/releases/latest/download/alkopoisk.apk"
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

    /** Чем закончилась установка: null — ещё идёт, "" — готово, иначе причина. */
    val installResult = MutableStateFlow<String?>(null)

    /**
     * Ставим через свою сессию, а не чужим окном: система сообщает итог и причину отказа,
     * а на Android 12+ может обойтись без окна вовсе.
     */
    suspend fun install(ctx: Context, file: File) = withContext(Dispatchers.IO) {
        installResult.value = null
        val pi = ctx.packageManager.packageInstaller
        pi.mySessions.forEach { runCatching { pi.abandonSession(it.sessionId) } } // прошлая зависшая попытка
        val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        p.setAppPackageName(ctx.packageName)
        p.setSize(file.length())
        if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = pi.createSession(p)
        pi.openSession(id).use { s ->
            s.openWrite("app.apk", 0, file.length()).use { out -> file.inputStream().use { it.copyTo(out) }; s.fsync(out) }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            s.commit(PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallReceiver::class.java), flags).intentSender)
        }
    }
}

/** Система сообщает сюда, как идёт установка. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        when (val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                ctx.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.installResult.value = ""
            else -> Updater.installResult.value = when (st) {
                PackageInstaller.STATUS_FAILURE_ABORTED -> "Установка отменена"
                PackageInstaller.STATUS_FAILURE_BLOCKED -> "Телефон заблокировал установку"
                PackageInstaller.STATUS_FAILURE_STORAGE -> "Не хватает места"
                else -> "Не установилось"
            } + (i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.let { " ($it)" } ?: "")
        }
    }
}
