package kz.naman.alkopoisk

import kz.naman.alkopoisk.core.Http
import org.json.JSONObject

data class Release(val version: String, val code: Int, val url: String)

/**
 * Свежий APK лежит в релизах GitHub. Приложение только сообщает о новой версии, скачивает её браузер:
 * права ставить другие приложения у нас нет намеренно, из-за него Play Защита считает программу опасной.
 */
object Updater {
    /** В сборке для Google Play адрес пустой: там приложение обновляет только сам магазин, иначе его снимут. */
    val on get() = BuildConfig.UPDATES.isNotEmpty()

    /** Последний релиз; его тег — v1.0.N, где N — versionCode. */
    fun parse(json: String): Release? {
        val o = JSONObject(json)
        val v = o.getString("tag_name").removePrefix("v")
        val code = v.substringAfterLast('.').toIntOrNull() ?: return null
        val a = o.getJSONArray("assets")
        for (i in 0 until a.length()) a.getJSONObject(i).let {
            if (it.getString("name").endsWith(".apk")) return Release(v, code, it.getString("browser_download_url"))
        }
        return null
    }

    /** Новая версия или null, если стоит свежая. Нет связи — исключение. */
    suspend fun check(): Release? = parse(Http.get(BuildConfig.UPDATES))?.takeIf { it.code > BuildConfig.VERSION_CODE }
}
