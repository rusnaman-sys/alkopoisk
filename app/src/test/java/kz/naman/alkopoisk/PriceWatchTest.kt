package kz.naman.alkopoisk

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.work.*
import kotlinx.coroutines.runBlocking
import kz.naman.alkopoisk.core.Watch
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PriceWatchTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val shown get() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications

    @Test fun notifies() {
        val d = Drop("Виски Jameson 0,7 л", "XO", 8800, 1200, "Magnum" to 8500)
        PriceWatch.notify(app, listOf(d)); assertTrue(shown.isEmpty()) // разрешения ещё нет
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        PriceWatch.notify(app, emptyList()); assertTrue(shown.isEmpty())
        PriceWatch.notify(app, listOf(d))
        val n = shown.single()
        assertEquals("−${money(1200)}: Виски Jameson 0,7 л", n.extras.getCharSequence("android.title").toString())
        assertEquals("XO: ${money(10000)} → ${money(8800)}. Дешевле всего в Magnum: ${money(8500)}", n.extras.getCharSequence("android.text").toString())
        val i: Intent = shadowOf(n.contentIntent).savedIntent
        assertTrue(i.getBooleanExtra(PriceWatch.OPEN, false))
        PriceWatch.notify(app, List(8) { d })
        assertEquals("Подешевело в избранном: 8", shown.last().extras.getCharSequence("android.title").toString())
    }

    @Test fun remembersPrices() {
        val m = mapOf("https://a" to Watch(100, 5, 120))
        PriceWatch.save(app, m, "t"); assertEquals(m, PriceWatch.load(app)); assertEquals("t", PriceWatch.checked(app))
    }

    @Test fun schedulesOnce() {
        WorkManager.initialize(app, Configuration.Builder().build())
        PriceWatch.schedule(app); PriceWatch.schedule(app)
        val w = WorkManager.getInstance(app).getWorkInfosForUniqueWork("price_watch").get()
        assertEquals(WorkInfo.State.ENQUEUED, w.single().state)
    }
}
