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
        for (label in listOf("JAMESON 1 L", "JAMESON")) {
            val found = BottleMatcher(BottleLabel(emptySet(), label)).match(bottle)!!
            assertEquals("Jameson", found.product.name)
            assertNull(found.volume)
        }
        assertNull(BottleMatcher(BottleLabel(emptySet(), "IRISH WHISKEY 40%")).match(bottle))
    }

    @Test fun barcodeOverridesMisreadText() {
        val hit = BottleMatcher(BottleLabel(setOf("5011007003005"), "Other 1 L")).match(bottle)!!
        assertEquals("5011007003005", hit.code)
        assertEquals(0.7, hit.volume!!, 0.001)
        assertFalse(compatibleCode(hit.code, "5099873089798"))
        assertTrue(compatibleCode(hit.code, "05011007003005"))
    }

    @Test fun keepOtherSizesWhenBarcodeDiffers() {
        val original = bottle.offers.first()
        val large = original.copy(volume = 1.0, barcode = "5011007003043", url = "large")
        val p = bottle.copy(offers = listOf(original, large))
        val match = BottleMatcher(BottleLabel(setOf("5011007003005"), "")).match(p)!!
        val offers = p.offers.filter(match::includes)
        assertEquals(2, offers.size)
        val state = ProductState(p, offers, emptyList(), pickedVolume = 1.0, volumeTouched = true)
        assertEquals(listOf(large), state.shown)
    }

    @Test fun volumeUnits() {
        for (s in listOf("0,7 л", "70 CL", "700ml", "700 МЛ", "0.7L")) assertEquals(s, 0.7, labelSize(s))
        assertNull(labelSize("40% 12 years"))
        assertNull(labelSize("700 ml 1 L"))
    }
}
