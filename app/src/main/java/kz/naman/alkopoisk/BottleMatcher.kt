package kz.naman.alkopoisk

import kz.naman.alkopoisk.core.Product
import kz.naman.alkopoisk.core.Text
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal data class BottleLabel(val codes: Set<String>, val text: String)
data class BottleMatch(val product: Product, val volume: Double?, val code: String?, val score: Int)
internal data class BottleResults(val hits: List<BottleMatch>, val incomplete: Boolean)

private val units = Regex("""(?<![\d.,])(\d{1,4}(?:[.,]\d{1,3})?)\s*(ml|мл|cl|сл|l|л)(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
internal fun labelSize(text: String): Double? = units.findAll(text).mapNotNull { m ->
    val n = m.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return@mapNotNull null
    val divisor = when (m.groupValues[2].lowercase()) {
        "ml", "мл" -> 1000
        "cl", "сл" -> 100
        else -> 1
    }
    (n / divisor).takeIf { it in 0.02..30.0 }
}.distinct().singleOrNull()

private val ignore = "irish whiskey whisky pure blended scotch single malt vodka rum brandy wine gin cognac tequila original premium reserve distillery distilled alcohol product made limited edition quality volume proof alc vol london dry aged years old the and for from with bottle export imported spirit spirits liquor liqueur champagne виски водка вино".split(' ').toSet()
private val word = Regex("""[\p{L}]{3,}|\b\d{2}\b""")
private fun words(text: String) = word.findAll(Text.normalize(text)).map { it.value }.filterNot { it in ignore }.toSet()
private fun gtin(s: String) = s.padStart(14, '0')

internal fun compatibleCode(code: String?, other: String?) =
    code == null || other.isNullOrBlank() || gtin(code) == gtin(other)

// A different size normally has its own GTIN. Keep it available for manual selection.
internal fun BottleMatch.includes(offer: kz.naman.alkopoisk.core.Offer): Boolean =
    volume == null || (offer.volume != null && offer.volume != volume) || compatibleCode(code, offer.barcode)

// Grape, geography and release descriptions cannot identify a producer.
private val descriptors = ("vinedos vinedo vina vineyard vineyards winery estate bodega bodegas special release " +
    "valle valley central chile chileno argentina france italy spain australia new zealand " +
    "reserva gran grand selection collection vintage bottled sauvignon blanc blanche cabernet " +
    "merlot chardonnay riesling syrah shiraz malbec pinot noir grigio gris prosecco rose rosso bianco " +
    "red white sparkling sweet semi sec brut extra doc docg aoc").split(' ').toSet()
private val weakNames = setOf("santa", "santo", "san", "saint", "chateau", "domaine", "villa", "casa")
private val grapes = listOf("sauvignon blanc", "cabernet sauvignon", "pinot noir", "pinot grigio",
    "pinot gris", "merlot", "chardonnay", "riesling", "syrah", "shiraz", "malbec")

private fun identity(line: String) = words(line).filter { it.first().isLetter() && it !in descriptors }

// Lines arrive in descending order of letter height. Reconstruct an editable search term.
internal fun labelQuery(text: String): String {
    val lines = text.lines().map { units.replace(it, " ").trim() }
    val parts = lines.map(::identity)
    val i = parts.indexOfFirst { line -> line.any { it !in weakNames } }
    if (i < 0) return ""
    val prefix = if (parts[i].size == 1) {
        parts.firstOrNull { it.size == 1 && it.first() in weakNames }.orEmpty()
    } else emptyList()
    val brand = (prefix + parts[i]).distinct().take(5)
    val tokens = words(text)
    val grape = grapes.firstOrNull { tokens.containsAll(it.split(' ')) }
    return (brand + listOfNotNull(grape)).joinToString(" ") { word ->
        word.split(" ").joinToString(" ") { it.replaceFirstChar(Char::uppercaseChar) }
    }
}

internal class BottleMatcher(label: BottleLabel) {
    private val codes = label.codes.filter { it.length in listOf(8, 12, 13, 14) && it.all(Char::isDigit) }.map(::gtin).toSet()
    private val size = labelSize(label.text)
    private val tokens = words(units.replace(label.text, " ").replace(Regex("""\d+\s*%"""), " "))
    private val query = labelQuery(label.text)
    private val brand = identity(query)
    private val variety = words(query).intersect(descriptors)
    fun match(p: Product): BottleMatch? {
        val exact = p.offers.firstOrNull { o -> o.barcode?.let { gtin(it) in codes } == true }
        if (exact != null) {
            val code = exact.barcode!!
            val same = p.offers.filter { o -> o.barcode?.let { gtin(it) == gtin(code) } == true }
            val v = same.mapNotNull { it.volume }.distinct().singleOrNull()
            return BottleMatch(p.copy(image = exact.image ?: p.image), v, code, 10000)
        }
        if (brand.isEmpty()) return null
        val name = words(p.name)
        if (!name.containsAll(brand) || !name.containsAll(variety)) return null
        val matches = name.intersect(tokens)
        if (matches.none { it.first().isLetter() }) return null
        val score = matches.sumOf { it.length + 6 } * 10 - (name.size - matches.size) * 12
        return BottleMatch(p, size?.takeIf { v -> p.offers.any { it.volume == v } }, null, score)
    }
}

internal suspend fun findBottles(repo: CatalogRepo, label: BottleLabel): BottleResults = withContext(Dispatchers.Default) {
    val index = repo.savedIndex() ?: repo.freshIndex()
    val matcher = BottleMatcher(label)
    val limit = Semaphore(3)
    val sections = index.categories.map { category ->
        async {
            limit.withPermit {
                try {
                    repo.products(category.id, index.at).mapNotNull(matcher::match)
                        .sortedByDescending { it.score }.take(10)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
            }
        }
    }.awaitAll()
    if (sections.all { it == null }) throw java.io.IOException("catalog")
    val ranked = sections.filterNotNull().flatten().sortedByDescending { it.score }
        .distinctBy { it.product.offers.firstOrNull()?.url }
    val hits = ranked.filter { it.code != null }.ifEmpty { ranked }
    BottleResults(hits.take(8), sections.any { it == null })
}
