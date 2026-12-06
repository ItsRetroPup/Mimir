package pup.app.mimir.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class DatImportResultTest {
    @Test fun resultsAddUpAcrossFiles() {
        val total = DatImportResult(added = 1) + DatImportResult(replaced = 1) + DatImportResult(rejected = 2) + DatImportResult(added = 1)
        assertEquals(DatImportResult(added = 2, replaced = 1, rejected = 2), total)
    }

    @Test fun summaryNamesEveryCount() {
        assertEquals("DATs added: 2, replaced: 1, rejected: 0", DatImportResult(2, 1, 0).summary())
    }
}
