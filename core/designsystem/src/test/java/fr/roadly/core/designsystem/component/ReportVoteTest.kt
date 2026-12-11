package fr.roadly.core.designsystem.component

import fr.roadly.core.model.CommunityReport
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.ReportKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportVoteTest {
    private fun report(createdAt: Long, mine: Boolean = false) =
        CommunityReport("r1", ReportKind.ACCIDENT, GeoPoint(43.6, 1.44), createdAt, createdAt + 1_800_000L, confirmations = 2, denials = 1, mine = mine)

    @Test fun `l'âge se compte en minutes entières`() {
        assertEquals(0, ReportVote.ageMinutes(report(1_000_000L), 1_059_999L))
        assertEquals(1, ReportVote.ageMinutes(report(1_000_000L), 1_060_000L))
        assertEquals(12, ReportVote.ageMinutes(report(1_000_000L), 1_000_000L + 12 * 60_000L + 30_000L))
    }

    @Test fun `une horloge en retard sur le serveur ne donne pas un âge négatif`() {
        assertEquals(0, ReportVote.ageMinutes(report(2_000_000L), 1_000_000L))
    }

    @Test fun `on ne vote pas sur son propre signalement`() {
        assertTrue(ReportVote.canVote(report(0L)))
        assertFalse(ReportVote.canVote(report(0L, mine = true)))
    }

    @Test fun `un incident officiel ne se vote pas`() {
        assertFalse(ReportVote.canVote(report(0L).copy(id = "bf:123")))
    }
}