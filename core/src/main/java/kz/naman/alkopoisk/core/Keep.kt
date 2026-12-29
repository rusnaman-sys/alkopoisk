package kz.naman.alkopoisk.core

import java.time.Duration
import java.time.Instant

/**
 * Магазины, вместо сегодняшнего ответа которых лучше взять прошлый: товаров пришло меньше половины обычного.
 * Дольше трёх дней прошлые цены не держим: значит, магазин и правда изменился.
 */
fun keep(old: Map<String, List<Offer>>, fresh: Map<String, List<Offer>>, seen: Map<String, Instant>, now: Instant): Set<String> {
    val was = old.values.flatten().groupingBy { it.store }.eachCount()
    val got = fresh.values.flatten().groupingBy { it.store }.eachCount()
    return was.filter { (s, n) -> n >= 10 && (got[s] ?: 0) * 2 < n && Duration.between(seen[s] ?: now, now).toDays() < 3 }.keys
}
