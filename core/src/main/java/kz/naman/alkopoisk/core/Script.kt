package kz.naman.alkopoisk.core

/** «Сhivas» с русской С и «Bиски» с латинской B: приводим слово к той азбуке, которой в нём больше. */
internal fun oneScript(t: String) = Regex("\\p{L}+").replace(t) { m ->
    val w = m.value
    val cyr = w.count { it in 'А'..'я' }
    if (cyr == 0 || cyr == w.length) w
    else if (cyr * 2 > w.length) w.map { c -> LAT.indexOf(c).let { if (it >= 0) CYR[it] else c } }.joinToString("")
    else w.map { c -> CYR.indexOf(c).let { if (it >= 0) LAT[it] else c } }.joinToString("")
}
private const val CYR = "АВЕКМНОРСТХаеорсху"
private const val LAT = "ABEKMHOPCTXaeopcxy"
