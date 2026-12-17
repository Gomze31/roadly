package fr.roadly.feature.route

import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Maneuver
import fr.roadly.core.model.ManeuverType
import fr.roadly.core.model.Route
import fr.roadly.core.model.RouteCosting
import fr.roadly.core.routing.RouteOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DefaultRouteChoiceTest {
    private fun option(costing: RouteCosting) = RouteOption(
        Route(costing.name, costing, 1000.0, 600.0, listOf(GeoPoint(0.0, 0.0), GeoPoint(0.0, 0.01)), listOf(Maneuver(ManeuverType.ARRIVE, "", null, 0.0, 0.0, 1, null)), false, "fake"),
        costing.name, 0L, null, sameAsFastest = false,
    )
    private val all = listOf(option(RouteCosting.FASTEST), option(RouteCosting.SHORTEST), option(RouteCosting.NO_TOLL))

    @Test fun `par défaut, la première variante, la plus rapide`() {
        assertEquals(RouteCosting.FASTEST, DefaultRouteChoice.pick(all, preferShortest = false)?.route?.costing)
    }

    @Test fun `réglage le plus court, la variante la plus courte`() {
        assertEquals(RouteCosting.SHORTEST, DefaultRouteChoice.pick(all, preferShortest = true)?.route?.costing)
    }

    @Test fun `pas de variante courte rendue par le serveur, on garde la première`() {
        val withoutShortest = listOf(option(RouteCosting.FASTEST), option(RouteCosting.NO_TOLL))
        assertEquals(RouteCosting.FASTEST, DefaultRouteChoice.pick(withoutShortest, preferShortest = true)?.route?.costing)
    }

    @Test fun `aucune variante, rien`() {
        assertNull(DefaultRouteChoice.pick(emptyList(), preferShortest = true))
    }
}