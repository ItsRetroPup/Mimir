package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class DatStorageKeyTest {
    private fun head(text: String) = text.toByteArray()

    @Test fun recognisesProvidersFromTheDatHeader() {
        assertEquals("redump", DatStorageKey.provider(head("<header><homepage>Redump.info</homepage></header>"), "Some file.dat"))
        assertEquals("no-intro", DatStorageKey.provider(head("<header><homepage>No-Intro</homepage></header>"), "Some file.dat"))
        assertEquals("other", DatStorageKey.provider(head("<header><name>x</name></header>"), "Some file.dat"))
    }

    @Test fun fallsBackToTheSourceLabel() {
        assertEquals("redump", DatStorageKey.provider(head("<header/>"), "https://redump.info/datfile/gc/"))
    }

    @Test fun sameSystemFromDifferentProvidersDoesNotShareAFile() {
        val system = "Sony - PlayStation"
        assertNotEquals(DatStorageKey.stem("redump", system), DatStorageKey.stem("no-intro", system))
    }

    @Test fun newerDatFromTheSameProviderReusesTheFile() {
        assertEquals(DatStorageKey.stem("redump", "Sony - PlayStation"), DatStorageKey.stem("redump", "Sony - PlayStation"))
    }

    @Test fun stemIsSafeAndBounded() {
        val stem = DatStorageKey.stem("redump", "A/B:C?" + "x".repeat(300))
        assertEquals(false, stem.any { it in "/\\:?" })
        assertEquals(true, stem.length <= 120)
    }
}
