package fr.roadly.core.navigation

import fr.roadly.core.model.HazardKind
import fr.roadly.core.model.RouteHazard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteOutlookTest {
    /** 100 km : 50 jusqu'à 2 km, 90 jusqu'à 30 km, limitation inconnue jusqu'à 40 km, puis 130. */
    private val profile = RouteAttributes(
        routeId = "r", totalM = 100_000.0,
        speedLimits = listOf(SpeedLimitSpan(0.0, 2_000.0, 50), SpeedLimitSpan(2_000.0, 30_000.0, 90), SpeedLimitSpan(40_000.0, 100_000.0, 130)),
        tollGantries = listOf(TollGantry(45_000.0, "A 79", "FR")),
        tollBooths = listOf(20_000.0, 90_000.0),
        trafficSignals = listOf(500.0, 1_200.0, 99_000.0),
    )
    private val zones = listOf(
        RouteHazard(HazardKind.VIGILANCE_ZONE, 10_000.0, 12_000.0),
        RouteHazard(HazardKind.VIGILANCE_ZONE, 60_000.0, 61_000.0),
        // Autres dangers du tracé : ils ne comptent pas comme zones de danger.
        RouteHazard(HazardKind.CURVE, 5_000.0, 5_000.0),
        RouteHazard(HazardKind.TOLL_BOOTH, 20_000.0, 20_000.0),
    )

    @Test fun `at the start everything on the route is ahead`() {
        val o = RouteOutlook.of(profile, zones, alongM = 0.0)
        assertTrue(o.profileKnown)
        assertEquals(SpeedLimitChange(90, 2_000.0), o.nextLimit)
        assertEquals(2, o.tollBooths); assertEquals(20_000.0, o.nextTollBoothM!!, 1e-6)
        assertEquals(1, o.freeFlowGantries); assertEquals(45_000.0, o.nextGantryM!!, 1e-6)
        assertEquals(3, o.tolls); assertEquals(20_000.0, o.nextTollM!!, 1e-6)
        assertEquals(2, o.dangerZones); assertEquals(10_000.0, o.nextDangerZoneM!!, 1e-6)
        assertEquals(3, o.trafficLights)
    }

    @Test fun `what is already behind is no longer counted`() {
        val o = RouteOutlook.of(profile, zones, alongM = 25_000.0)
        // La limitation suivante est au-delà d'une portion inconnue : c'est bien 130, à 15 km.
        assertEquals(SpeedLimitChange(130, 15_000.0), o.nextLimit)
        assertEquals(1, o.tollBooths); assertEquals(65_000.0, o.nextTollBoothM!!, 1e-6)
        assertEquals(1, o.freeFlowGantries); assertEquals(20_000.0, o.nextGantryM!!, 1e-6)
        assertEquals("le portique vient avant la gare", 20_000.0, o.nextTollM!!, 1e-6)
        assertEquals(1, o.dangerZones); assertEquals(35_000.0, o.nextDangerZoneM!!, 1e-6)
        assertEquals(1, o.trafficLights)
    }

    @Test fun `inside a danger zone the next one is here, at zero metres`() {
        val o = RouteOutlook.of(profile, zones, alongM = 11_000.0)
        assertEquals(2, o.dangerZones)
        assertEquals(0.0, o.nextDangerZoneM!!, 0.0)
    }

    @Test fun `near the end nothing is left and no limit change is invented`() {
        val o = RouteOutlook.of(profile, zones, alongM = 99_500.0)
        assertNull(o.nextLimit)
        assertEquals(0, o.tolls); assertNull(o.nextTollM)
        assertEquals(0, o.dangerZones); assertNull(o.nextDangerZoneM)
        assertEquals(0, o.trafficLights)
    }

    @Test fun `without a profile, tolls and limits are unknown but danger zones are still counted`() {
        val o = RouteOutlook.of(null, zones, alongM = 0.0)
        assertFalse("péages et limitations inconnus, pas « aucun »", o.profileKnown)
        assertNull(o.nextLimit)
        assertEquals(0, o.tolls)
        assertEquals(2, o.dangerZones)
        assertEquals(10_000.0, o.nextDangerZoneM!!, 1e-6)
    }
}
