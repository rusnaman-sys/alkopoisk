package kz.naman.alkopoisk

import org.json.JSONArray
import org.json.JSONObject

/** Копия корзины, избранного и истории одним файлом: переживает удаление приложения и переезд на другой телефон. */
data class Backup(val cart: List<CartItem>, val drinks: List<SavedDrink>, val purchases: List<Purchase>) {
    fun write(): String = JSONObject().put("app", APP).put("version", 1)
        .put("cart", Cart.save(cart)).put("drinks", saveDrinks(drinks))
        .put("purchases", JSONArray(purchases.map { JSONObject().put("id", it.id).put("time", it.time).put("items", Cart.save(it.items)) }))
        .toString()

    companion object {
        private const val APP = "AlkoGo"
        const val LIMIT = 20_000_000
        private val id = Regex("[0-9]{1,19}-[0-9a-f-]{36}")

        /** null — файл не наш или повреждён. Файл приходит извне, поэтому лишнее отбрасываем: имя покупки станет именем файла, а ссылки открывает браузер. */
        fun read(raw: String): Backup? = runCatching {
            val o = JSONObject(raw)
            require(o.getString("app") == APP && o.getInt("version") == 1)
            val list = o.getJSONArray("purchases")
            Backup(
                items(o.getString("cart")),
                readDrinks(o.getString("drinks")).filter { safe(it.item) },
                (0 until list.length()).map(list::getJSONObject).map { Purchase(it.getString("id"), it.getLong("time"), items(it.getString("items"))) }
                    .filter { id.matches(it.id) && it.items.isNotEmpty() },
            )
        }.getOrNull()

        private fun items(s: String) = Cart.load(s).filter(::safe)
        private fun safe(i: CartItem) = i.qty in 1..99 && i.product.offers.all { it.url.startsWith("https://") || it.url.startsWith("http://") }
    }
}
