package fr.roadly.app

import fr.roadly.core.data.repository.DeparturePlan
import fr.roadly.core.data.repository.DepartureReminder
import fr.roadly.core.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Test

/** Le lien de la notification de départ doit être lu par [ExternalIntents] comme une destination (écran d'itinéraires). */
class DepartureReminderLinkTest {
    private fun reminder(name: String, point: GeoPoint) =
        DepartureReminder(name, point, 2_000_000L, null, arrivalEstimated = true, notifyAtEpochMs = 1_400_000L, plan = DeparturePlan(2_000_000L, false))

    @Test fun `notification link opens the route screen for the destination`() {
        val uri = DepartureReminderNotification.geoUriText(reminder("Domicile", GeoPoint(43.604500, 1.444000)))
        assertEquals(ExternalRequest.Destination(43.6045, 1.444, "Domicile"), ExternalIntents.parse(ExternalIntents.ACTION_VIEW, uri))
    }

    @Test fun `names with spaces, accents, ampersands and parentheses survive the link`() {
        val name = "Café & Co (siège)"
        val uri = DepartureReminderNotification.geoUriText(reminder(name, GeoPoint(-33.9, -70.65)))
        assertEquals(ExternalRequest.Destination(-33.9, -70.65, name), ExternalIntents.parse(ExternalIntents.ACTION_VIEW, uri))
    }

    @Test fun `a nameless destination and tiny coordinates still parse`() {
        val uri = DepartureReminderNotification.geoUriText(reminder("", GeoPoint(0.00001, -0.00002)))
        assertEquals(ExternalRequest.Destination(0.00001, -0.00002, null), ExternalIntents.parse(ExternalIntents.ACTION_VIEW, uri))
    }
}
