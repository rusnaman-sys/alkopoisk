package kz.naman.alkopoisk.core

/** Город: свои магазины, свой каталог, свои корзина и избранное. [inCity] — «в Астане». */
enum class City(val id: String, val title: String, val inCity: String) {
    Almaty("almaty", "Алматы", "Алматы"), Astana("astana", "Астана", "Астане");

    val stores: List<Store> by lazy {
        when (this) {
            Almaty -> listOf(Xo, AlmaWine, Elitalco, LuxAlco, Alcomag, Champagne, Magnum, Toimart)
            Astana -> listOf(XoAstana, AlmaWineAstana, MagnumAstana, Cantina, Kingfisher)
        }
    }

    /** Сиропы есть не везде, зато в Алматы есть в кофейных магазинах. */
    val syrupStores: List<Store> by lazy {
        when (this) {
            Almaty -> listOf(Elitalco, Xo, LuxAlco, Coffeemag, RoyalFarfor, CoffeeHub, Magnum)
            Astana -> listOf(XoAstana, MagnumAstana)
        }
    }

    /** Имя файла или настроек этого города. Алматы появился первым и хранится под старыми именами. */
    fun key(name: String) = if (this == Almaty) name else "$name-$id"
    /** Папка города в ветке catalog. */
    val folder = if (name == "Almaty") "" else "$id/"

    companion object {
        /** Город, который сейчас открыт в приложении. */
        @Volatile var now = Almaty
        fun of(id: String?) = entries.firstOrNull { it.id == id } ?: Almaty
    }
}
