package kz.naman.alkopoisk.core

import org.json.JSONArray
import org.json.JSONObject

data class Category(val id: String, val title: String, val count: Int, val image: String?)
data class CatalogIndex(val at: String, val categories: List<Category>, val deals: Int = 0)

/** Формат файлов каталога: их пишет сборщик и читает приложение. */
object CatalogJson {
    fun offer(o: Offer): JSONObject = JSONObject().put("s", o.store).put("t", o.title).put("p", o.price).put("u", o.url).apply {
        o.oldPrice?.let { put("o", it) }; o.volume?.let { put("v", it) }; o.image?.let { put("i", it) }; o.barcode?.let { put("b", it) }
    }

    fun offer(o: JSONObject) = Offer(
        o.getString("s"), o.getString("t"), o.getInt("p"), o.optInt("o").takeIf { it > 0 }, o.optDouble("v").takeIf { !it.isNaN() },
        o.getString("u"), o.optString("i").ifEmpty { null }, o.optString("b").ifEmpty { null },
    )

    fun products(l: List<Product>): String = JSONArray(l.map { p ->
        JSONObject().put("n", p.name).put("k", JSONArray(p.keys)).put("o", JSONArray(p.offers.map { offer(it) })).apply {
            p.image?.let { put("i", it) }; p.color?.let { put("c", it) }; p.taste?.let { put("w", it) }
        }
    }).toString()

    private fun <T> JSONArray.list(f: (Int) -> T) = (0 until length()).map(f)

    fun products(s: String): List<Product> = JSONArray(s).let { a ->
        a.list { i ->
            val o = a.getJSONObject(i); val k = o.getJSONArray("k"); val l = o.getJSONArray("o")
            Product(o.getString("n"), k.list(k::getString).toSet(), o.optString("i").ifEmpty { null }, l.list { offer(l.getJSONObject(it)) },
                o.optString("c").ifEmpty { null }, o.optString("w").ifEmpty { null })
        }
    }

    fun index(s: String): CatalogIndex = JSONObject(s).let { j ->
        val a = j.getJSONArray("sections")
        CatalogIndex(j.getString("at"), a.list { i -> a.getJSONObject(i).let { Category(it.getString("id"), it.getString("t"), it.getInt("n"), it.optString("i").ifEmpty { null }) } }, j.optInt("deals"))
    }
}
