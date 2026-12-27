package kz.naman.alkopoisk

import kz.naman.alkopoisk.core.*
import org.junit.Assert.*
import org.junit.Test

class BottleMatcherTest {
    private val bottle = Product("Jameson", setOf("jameson"), null,
        listOf(Offer("XO", "Jameson 0.7", 10690, null, 0.7, "url", null, "5011007003005")))

    @Test fun byLabel() {
        val reader = BottleMatcher(BottleLabel(emptySet(), "JAMESON Irish Whiskey 40% 70cl"))
        val hit = reader.match(bottle)!!
        assertEquals(0.7, hit.volume!!, 0.001)
        assertNull(hit.code)
        assertNull(reader.match(bottle.copy(name = "Jack Daniel's")))
        assertTrue(hit.score > reader.match(bottle.copy(name = "Jameson Black Barrel"))!!.score)
        assertNull(BottleMatcher(BottleLabel(emptySet(), "JAMESON 1 L")).match(bottle))
        assertNull(BottleMatcher(BottleLabel(emptySet(), "IRISH WHISKEY 40%")).match(bottle))
    }

    @Test fun barcodeOverridesMisreadText() {
        val hit = BottleMatcher(BottleLabel(setOf("5011007003005"), "Other 1 L")).match(bottle)!!
        assertEquals("5011007003005", hit.code)
        assertEquals(0.7, hit.volume!!, 0.001)
        assertFalse(compatibleCode(hit.code, "5099873089798"))
        assertTrue(compatibleCode(hit.code, "05011007003005"))
    }

    @Test fun volumeUnits() {
        for (s in listOf("0,7 л", "70 CL", "700ml", "700 МЛ", "0.7L")) assertEquals(0.7, labelSize(s)!!, 0.001)
        assertNull(labelSize("40% 12 years"))
        assertNull(labelSize("700 ml 1 L"))
    }
}
