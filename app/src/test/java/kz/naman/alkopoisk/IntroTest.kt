package kz.naman.alkopoisk

import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IntroTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test fun cleanInstallOnlyOnceEvenWhenClosedEarly() {
        assertTrue(claimIntro(context, 100, 100))
        assertFalse(claimIntro(context, 100, 100))
        assertFalse(claimIntro(context, 100, 200))
    }

    @Test fun upgradingFromVersionWithoutIntroSkipsIt() {
        assertFalse(claimIntro(context, 100, 200))
    }

    @Test fun offlineVideoPackaged() {
        context.resources.openRawResource(R.raw.alkogo_intro).use {
            val header = ByteArray(8)
            java.io.DataInputStream(it).readFully(header)
            assertEquals("ftyp", String(header, 4, 4, Charsets.US_ASCII))
        }
    }
}
