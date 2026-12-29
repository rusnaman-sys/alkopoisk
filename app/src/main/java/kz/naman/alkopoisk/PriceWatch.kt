package kz.naman.alkopoisk

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import kz.naman.alkopoisk.core.City
import kz.naman.alkopoisk.core.Watch
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/** Снижение, о котором надо сказать. [better] — где этот напиток сейчас ещё дешевле. */
data class Drop(val title: String, val store: String, val price: Int, val by: Int, val better: Pair<String, Int>? = null) {
    val text get() = "$store: ${money(price + by)} → ${money(price)}" + (better?.let { (s, p) -> ". Дешевле всего в $s: ${money(p)}" } ?: "")
}

object PriceWatch {
    const val CHANNEL = "price_drops"
    const val OPEN = "favorites"
    const val CITY = "city"
    private const val PREFS = "price_watch"

    /** Сверяет избранное со свежими ценами. Новое предложение берём под наблюдение молча. На один напиток — одно сообщение, о самом большом снижении. */
    fun compare(rows: List<SavedDrink>, latest: Map<String, Int>, old: Map<String, Watch>, day: Int): Pair<Map<String, Watch>, List<Drop>> {
        val next = HashMap<String, Watch>()
        val drops = rows.mapNotNull { row ->
            val offers = row.item.product.offers.filter { it.volume == row.item.volume }
            val found = offers.mapNotNull { o ->
                val now = latest[o.url]
                val w = old[o.url] ?: Watch(o.price)
                if (now == null) { next[o.url] = w; return@mapNotNull null }
                val (n, by) = w.next(now, day)
                next[o.url] = n
                if (by > 0) Drop(row.item.offer.title, o.store, now, by) else null
            }
            found.maxByOrNull { it.by }?.let { d ->
                val best = offers.mapNotNull { o -> latest[o.url]?.let { o.store to it } }.minByOrNull { it.second }
                d.copy(better = best?.takeIf { it.second < d.price })
            }
        }
        return next to drops.sortedByDescending { it.by }
    }

    fun load(c: Context, city: City = City.now): Map<String, Watch> = runCatching {
        JSONObject(prefs(c, city).getString("v1", "{}")!!).let { j -> j.keys().asSequence().associateWith { k -> j.getJSONArray(k).let { Watch(it.getInt(0), it.getInt(1), it.getInt(2)) } } }
    }.getOrDefault(emptyMap())

    fun save(c: Context, m: Map<String, Watch>, at: String, city: City = City.now) {
        val j = JSONObject()
        m.forEach { (u, w) -> j.put(u, org.json.JSONArray(listOf(w.ref, w.upSince, w.upMin))) }
        prefs(c, city).edit().putString("v1", j.toString()).putString("at", at).commit()
    }

    fun checked(c: Context, city: City = City.now): String = prefs(c, city).getString("at", "")!!
    private fun prefs(c: Context, city: City) = c.getSharedPreferences(city.key(PREFS), Context.MODE_PRIVATE)

    fun schedule(c: Context) {
        if (!WorkManager.isInitialized()) return // только в тестах: на телефоне его запускает система ещё до приложения
        val r = PeriodicWorkRequestBuilder<PriceWorker>(4, TimeUnit.HOURS)
            .setConstraints(Constraints(requiredNetworkType = NetworkType.CONNECTED)).build()
        WorkManager.getInstance(c).enqueueUniquePeriodicWork(PREFS, ExistingPeriodicWorkPolicy.KEEP, r)
    }

    fun allowed(c: Context) = NotificationManagerCompat.from(c).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
        c.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE

    fun channel(c: Context) = c.getSystemService(NotificationManager::class.java).createNotificationChannel(
        NotificationChannel(CHANNEL, "Снижение цен в избранном", NotificationManager.IMPORTANCE_DEFAULT))

    fun notify(c: Context, drops: List<Drop>, city: City = City.now) {
        if (drops.isEmpty() || !allowed(c)) return
        channel(c)
        val tap = PendingIntent.getActivity(c, 1 + city.ordinal, Intent(c, MainActivity::class.java).putExtra(OPEN, true).putExtra(CITY, city.id).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val one = drops.singleOrNull()
        val lines = drops.take(6).joinToString("\n") { "${it.title}: −${money(it.by)}, ${it.store}" } + if (drops.size > 6) "\nи ещё ${drops.size - 6}" else ""
        val n = NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_price_drop).setColor(0xFF944000.toInt())
            .apply { if (city != CityPref.load(c)) setSubText(city.title) }
            .setContentTitle(if (one != null) "−${money(one.by)}: ${one.title}" else "Подешевело в избранном: ${drops.size}")
            .setContentText(one?.text ?: lines.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(one?.text ?: lines))
            .setContentIntent(tap).setAutoCancel(true).build()
        try { NotificationManagerCompat.from(c).notify(1 + city.ordinal, n) } catch (_: SecurityException) { }
    }
}

/** Несколько раз в день смотрит, не пересобран ли каталог, и только тогда сверяет цены. Магазины сам не опрашивает. */
class PriceWorker(c: Context, p: WorkerParameters) : CoroutineWorker(c, p) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        if (LocalTime.now().hour !in 9..21) return Result.success() // ночью не будим, проверим в следующий раз
        // Без разрешения снижение не «съедаем»: сообщим, когда уведомления включат
        if (PriceWatch.allowed(c)) City.entries.forEach { check(c, it) }
        return Result.success()
    }

    private suspend fun check(c: Context, city: City) {
        val rows = readDrinks(c.getSharedPreferences(city.key("favorite_drinks"), 0).getString("v1", "[]") ?: "[]")
        if (rows.isEmpty()) return
        try {
            val repo = CatalogRepo(c, city)
            val at = repo.freshIndex().at
            if (at == PriceWatch.checked(c, city)) return
            val (next, drops) = PriceWatch.compare(rows, repo.latest(at), PriceWatch.load(c, city), LocalDate.now().toEpochDay().toInt())
            PriceWatch.save(c, next, at, city)
            PriceWatch.notify(c, drops, city)
        } catch (e: CancellationException) { throw e } catch (_: Exception) { } // нет связи: через четыре часа повторим
    }
}
