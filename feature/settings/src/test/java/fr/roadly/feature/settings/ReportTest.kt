package fr.roadly.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class ReportTest {
    @Test fun minimal() = assertEquals("Bug\nRoadly 1\n\nTests", reportBody("Bug", "1", null, " Tests "))
    @Test fun optedIn() = assertEquals("Bug\nRoadly 1\nModèle\n\nTests", reportBody("Bug", "1", "Modèle", "Tests"))
}
