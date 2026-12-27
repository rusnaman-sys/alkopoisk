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

    @Test fun producerAndVarietyMustMatch() {
        val text = "SANTA LUCIA\nVINEDOS\nSPECIAL RELEASE\nSAUVIGNON BLANC 2021\nVALLE CENTRAL CHILE"
        val reader = BottleMatcher(BottleLabel(emptySet(), text))
        assertEquals("Santa Lucia Sauvignon Blanc", labelQuery(text))
        for (name in listOf("Montes Reserva Sauvignon Blanc Valle Central DO",
            "Espiritu de Chile Sauvignon Blanc", "Santa Barbara Animale Celeste Sauvignon Blanc",
            "Santa Lucia Toscana bianco", "Castellani Santa Lucia Rosso", "Santa Lucia Cabernet Sauvignon")) {
            assertNull(name, reader.match(bottle.copy(name = name)))
        }
        assertNotNull(reader.match(bottle.copy(name = "Viñedos Santa Lucía Special Release Sauvignon Blanc")))
        assertEquals("", labelQuery("SAUVIGNON BLANC\nVALLE CENTRAL CHILE"))
        assertEquals("Santa Lucia Sauvignon Blanc", labelQuery("SANTA\nLUCIA\nSAUVIGNON BLANC"))
    }

    @Test fun twoLineVodkaWithMixedAlphabets() {
        val text = labelLines(listOf(LabelLine("SMA", 605, 52, 78),
            LabelLine("MOCKBA", 325, 845, 54), LabelLine("Cтapaa", 313, 791, 51),
            LabelLine("ORIGINAL VODKA", 327, 890, 18)), 692, 1536)
        assertEquals("Старая Москва", labelQuery(text))
        assertEquals("Старая Москва", labelQuery("СТАРАА\nМОСКВА"))
        assertEquals("Старая Москва", incompleteBrand("Cтapaa"))
        assertNull(incompleteBrand("Царская"))
        assertNull(incompleteBrand("СТАРАЯ МАРКА"))
        val reader = BottleMatcher(BottleLabel(emptySet(), text))
        assertNotNull(reader.match(bottle.copy(name = "Старая Москва")))
        assertNull(reader.match(bottle.copy(name = "Старая Марка")))
        assertEquals("Русский Стандарт", labelQuery("РУССКИЙ\nСТАНДАРТ"))
    }

    @Test fun volumeUnits() {
        for (s in listOf("0,7 л", "70 CL", "700ml", "700 МЛ", "0.7L")) assertEquals(s, 0.7, labelSize(s))
        assertNull(labelSize("40% 12 years"))
        assertNull(labelSize("700 ml 1 L"))
    }
}
