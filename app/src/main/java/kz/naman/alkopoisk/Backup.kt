package kz.naman.alkopoisk

import kz.naman.alkopoisk.core.City
import org.json.JSONArray
import org.json.JSONObject

/** Копия корзины, избранного и истории одним файлом: переживает удаление приложения и переезд на другой телефон. */
data class Backup(val cart: List<CartItem>, val drinks: List<SavedDrink>, val purchases: List<Purchase>) {
    fun write(): String = write(mapOf(City.Almaty to this))

    private fun json() = JSONObject()
        .put("cart", Cart.save(cart)).put("drinks", saveDrinks(drinks))
        .put("purchases", JSONArray(purchases.map { JSONObject().put("id", it.id).put("time", it.time).put("items", Cart.save(it.items)) }))

    companion object {
        /** Алматы лежит в корне файла, как в первых копиях, остальные города — под своими именами. */
        fun write(all: Map<City, Backup>): String = (all[City.Almaty] ?: Backup(emptyList(), emptyList(), emptyList())).json().put("app", APP).put("version", 1)
            .apply { all.forEach { (c, b) -> if (c != City.Almaty) put(c.id, b.json()) } }.toString()

        fun readAll(raw: String): Map<City, Backup>? = read(raw)?.let { first ->
            val o = JSONObject(raw)
            City.entries.mapNotNull { c -> if (c == City.Almaty) c to first else o.optJSONObject(c.id)?.let { j -> runCatching { parse(j) }.getOrNull() }?.let { c to it } }.toMap()
        }

        private const val APP = "AlkoGo"
        const val LIMIT = 20_000_000
        private val id = Regex("[0-9]{1,19}-[0-9a-f-]{36}")

        /** null — файл не наш или повреждён. Файл приходит извне, поэтому лишнее отбрасываем: имя покупки станет именем файла, а ссылки открывает браузер. */
        fun read(raw: String): Backup? = runCatching {
            val o = JSONObject(raw)
            require(o.getString("app") == APP && o.getInt("version") == 1)
            parse(o)
        }.getOrNull()

        private fun parse(o: JSONObject): Backup {
            val list = o.getJSONArray("purchases")
            return Backup(
                items(o.getString("cart")),
                readDrinks(o.getString("drinks")).filter { safe(it.item) },
                (0 until list.length()).map(list::getJSONObject).map { Purchase(it.getString("id"), it.getLong("time"), items(it.getString("items"))) }
                    .filter { id.matches(it.id) && it.items.isNotEmpty() },
            )
        }

        private fun items(s: String) = Cart.load(s).filter(::safe)
        private fun safe(i: CartItem) = i.qty in 1..99 && i.product.offers.all { it.url.startsWith("https://") || it.url.startsWith("http://") }
    }
}
