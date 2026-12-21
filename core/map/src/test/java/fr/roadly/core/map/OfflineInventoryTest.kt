package fr.roadly.core.map

import org.junit.Assert.assertEquals
import org.junit.Test

class OfflineInventoryTest {
    @Test fun distinguishesDuplicateNamesAndUnknownSizes() {
        val entries = listOf(OfflineMapEntry(1, "Toulouse", 600L, true),
            OfflineMapEntry(2, "Toulouse", 80L, false), OfflineMapEntry(3, "Pau", null, null))
        val summary = OfflineMapsSummary(entries)
        assertEquals(3, summary.count)
        assertEquals(680L, summary.bytes)
        assertEquals(listOf(1L, 2L, 3L), summary.entries.map { it.id })
    }
}
