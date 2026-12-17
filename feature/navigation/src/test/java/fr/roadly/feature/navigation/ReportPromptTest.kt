package fr.roadly.feature.navigation

import fr.roadly.core.model.CommunityReport
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.ReportKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReportPromptTest {
    private fun ahead(id: String, distanceM: Double, mine: Boolean = false) =
        ReportAheadUi(CommunityReport(id, ReportKind.OBSTACLE, GeoPoint(43.6, 1.44), 0L, 1_800_000L, 0, 0, mine), distanceM, "${distanceM.toInt()} m")

    @Test fun `la question porte sur le signalement le plus proche à portée`() {
        assertEquals("b", ReportPrompt.next(listOf(ahead("a", 140.0), ahead("b", 60.0), ahead("c", 900.0)), emptySet())?.id)
    }

    @Test fun `trop loin, pas de question`() {
        assertNull(ReportPrompt.next(listOf(ahead("a", 150.1), ahead("b", 2_000.0)), emptySet()))
        assertEquals("a", ReportPrompt.next(listOf(ahead("a", 150.0)), emptySet())?.id)
    }

    @Test fun `un signalement déjà demandé n'est pas redemandé, le suivant oui`() {
        assertEquals("b", ReportPrompt.next(listOf(ahead("a", 50.0), ahead("b", 120.0)), setOf("a"))?.id)
        assertNull(ReportPrompt.next(listOf(ahead("a", 50.0)), setOf("a")))
    }

    @Test fun `ni son propre signalement, ni un incident officiel`() {
        assertNull(ReportPrompt.next(listOf(ahead("a", 50.0, mine = true), ahead("bf:42", 60.0)), emptySet()))
    }
}