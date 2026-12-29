package kz.naman.alkopoisk.core

/** Город: свои магазины, свой каталог, свои корзина и избранное. */
enum class City(val id: String, val title: String, /** «каталог Астаны» */ val ofCity: String) {
    Almaty("almaty", "Алматы", "Алматы"), Astana("astana", "Астана", "Астаны"),
    Shymkent("shymkent", "Шымкент", "Шымкента"), Karaganda("karaganda", "Караганда", "Караганды"),
    Atyrau("atyrau", "Атырау", "Атырау"), Oskemen("oskemen", "Усть-Каменогорск", "Усть-Каменогорска");

    val stores: List<Store> by lazy {
        when (this) {
            Almaty -> listOf(Xo, AlmaWine, Elitalco, LuxAlco, Alcomag, Champagne, Magnum, Ruby, Toimart)
            Astana -> listOf(XoAstana, AlmaWineAstana, MagnumAstana, Cantina, Kingfisher)
            Shymkent -> listOf(MagnumShymkent, RubyShymkent)
            Karaganda -> listOf(MagnumKaraganda, RubyKaraganda)
            Atyrau -> listOf(MagnumAtyrau, AgipAtyrau, IDorba)
            Oskemen -> listOf(MagnumOskemen, Produktoff)
        }
    }

    /** Сиропы есть не везде, зато в Алматы есть в кофейных магазинах. */
    val syrupStores: List<Store> by lazy {
        when (this) {
            Almaty -> listOf(Elitalco, Xo, LuxAlco, Coffeemag, RoyalFarfor, CoffeeHub, Magnum)
            Astana -> listOf(XoAstana, MagnumAstana)
            Shymkent -> listOf(MagnumShymkent)
            Karaganda -> listOf(MagnumKaraganda)
            Atyrau -> listOf(MagnumAtyrau)
            Oskemen -> listOf(MagnumOskemen)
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
