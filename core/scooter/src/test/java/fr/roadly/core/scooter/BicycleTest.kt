package fr.roadly.core.scooter

import fr.roadly.core.model.LightVehicle
import fr.roadly.core.model.ScooterRouteGoal
import fr.roadly.core.model.ScooterRoutePreferences
import fr.roadly.core.model.ScooterRouteRequest
import fr.roadly.core.scooter.Fixtures.edge
import fr.roadly.core.scooter.analysis.ScooterRouteAnalysisBuilder
import fr.roadly.core.scooter.analysis.ScooterWarningKind
import fr.roadly.core.scooter.guidance.ScooterNavigationCoordinator
import fr.roadly.core.scooter.guidance.ScooterPhrases
import fr.roadly.core.scooter.profile.ScooterPresets
import fr.roadly.core.scooter.regulation.AreaType
import fr.roadly.core.scooter.regulation.BicycleRegulations
import fr.roadly.core.scooter.regulation.FranceBicycleRegulation
import fr.roadly.core.scooter.regulation.FranceEdpmRegulation
import fr.roadly.core.scooter.regulation.LegalStatus
import fr.roadly.core.scooter.regulation.SegmentFacts
import fr.roadly.core.scooter.routing.BicycleRoutingProfile
import fr.roadly.core.scooter.routing.ScooterRoutingProfile
import fr.roadly.core.scooter.segment.WayCategory
import fr.roadly.core.scooter.valhalla.TraceAttributesResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BicycleTest {
    private val loose = ScooterRoutePreferences(preferCycleways = false, avoidBusyRoads = false, avoidUnpaved = false, avoidRoughSurfaces = false)
    private fun opts(goal: ScooterRouteGoal, prefs: ScooterRoutePreferences = ScooterRouteRequest.BICYCLE_DEFAULT_PREFERENCES) =
        ScooterRoutingProfile.costingOptions(ScooterRouteRequest.bicycle(prefs, goal))

    // ── Costing ──

    @Test fun defaultCostingIsAHybridBikeOnQuietWaysWithModerateSurfaceAvoidance() {
        val o = opts(ScooterRouteGoal.SAFEST)
        assertEquals("Hybrid", o["bicycle_type"])
        assertEquals(BicycleRoutingProfile.CYCLING_SPEED_KMH, o["cycling_speed"] as Double, 1e-9)
        assertTrue((o["use_roads"] as Double) <= 0.1)
        assertEquals(0.4, o["avoid_bad_surfaces"] as Double, 1e-9)
        assertEquals(setOf("bicycle_type", "cycling_speed", "use_roads", "use_hills", "avoid_bad_surfaces"), o.keys)
    }

    @Test fun nothingOfTheScooterReachesTheBicycleCosting() {
        // Même avec une fiche trottinette bridée à 25 km/h et de petites roues pleines : aucune de ses valeurs n'est lue.
        val scooterLike = ScooterRouteRequest(ScooterPresets.NINEBOT_MAX_G2.copy(maxSpeedKmh = 25.0, cruiseSpeedKmh = 25.0), ScooterRouteRequest.BICYCLE_DEFAULT_PREFERENCES, vehicle = LightVehicle.BICYCLE)
        val o = ScooterRoutingProfile.costingOptions(scooterLike)
        assertEquals(18.0, o["cycling_speed"] as Double, 1e-9)
        assertFalse(o.containsKey("steps_factor"))
        assertEquals(opts(ScooterRouteGoal.SAFEST), o)
    }

    @Test fun scooterCostingIsUnchanged() {
        val o = ScooterRoutingProfile.costingOptions(ScooterRouteRequest(ScooterPresets.NINEBOT_MAX_G2, ScooterRoutePreferences()))
        assertEquals(ScooterRoutingProfile.STEPS_FACTOR, o["steps_factor"] as Double, 1e-9)
        assertTrue((o["cycling_speed"] as Double) <= 25.0)
    }

    @Test fun goalsAndPreferencesChangeTheBicycleWeights() {
        assertTrue((opts(ScooterRouteGoal.SAFEST, loose)["use_roads"] as Double) < (opts(ScooterRouteGoal.FASTEST, loose)["use_roads"] as Double))
        assertTrue((opts(ScooterRouteGoal.COMFORT, loose)["use_hills"] as Double) < (opts(ScooterRouteGoal.FASTEST, loose)["use_hills"] as Double))
        assertEquals(true, opts(ScooterRouteGoal.SHORTEST)["shortest"])
        assertFalse(opts(ScooterRouteGoal.FASTEST).containsKey("shortest"))
        val strict = opts(ScooterRouteGoal.FASTEST, ScooterRoutePreferences(avoidSteepHills = true, avoidUnpaved = true, avoidRoughSurfaces = true))
        assertEquals(0.1, strict["use_roads"] as Double, 1e-9)
        assertEquals(0.1, strict["use_hills"] as Double, 1e-9)
        // Jamais 1 : Valhalla interdirait alors ces voies et pourrait ne plus trouver d'itinéraire.
        assertTrue((strict["avoid_bad_surfaces"] as Double) in 0.6..0.9)
    }

    // ── Réglementation ──

    private fun facts(c: WayCategory, roadClass: String? = "residential", speed: Int? = null, area: AreaType = AreaType.UNKNOWN, sev: String? = null, bicycle: String? = null, access: String? = null, motorroad: Boolean = false) =
        SegmentFacts(c, roadClass, speed, area, sev, bicycle, access, motorroad)
    private fun bike(f: SegmentFacts) = FranceBicycleRegulation.assess(f).status

    @Test fun theScooterRoadRuleDoesNotApplyToBicycles() {
        // R412-43-1 : interdit en trottinette hors agglomération ou au-delà de 50 km/h ; un vélo y roule légalement.
        val rural80 = facts(WayCategory.SHARED_ROAD, roadClass = "secondary", speed = 80, area = AreaType.RURAL)
        assertEquals(LegalStatus.FORBIDDEN, FranceEdpmRegulation.assess(rural80).status)
        assertEquals(LegalStatus.ALLOWED, bike(rural80))
        assertEquals(LegalStatus.ALLOWED, bike(facts(WayCategory.CYCLE_LANE, area = AreaType.RURAL)))
        assertEquals(LegalStatus.ALLOWED, bike(facts(WayCategory.SHARED_ROAD)))
    }

    @Test fun scooterOnlyTagIsIgnoredAndBicycleTagsDecide() {
        assertEquals(LegalStatus.ALLOWED, bike(facts(WayCategory.CYCLE_TRACK, sev = "no")))
        assertEquals(LegalStatus.FORBIDDEN, bike(facts(WayCategory.SHARED_ROAD, bicycle = "no")))
        assertEquals(LegalStatus.FORBIDDEN, bike(facts(WayCategory.SHARED_ROAD, bicycle = "use_sidepath")))
        assertEquals(LegalStatus.NOT_RIDABLE, bike(facts(WayCategory.PATH, bicycle = "dismount")))
        assertEquals(LegalStatus.ALLOWED, bike(facts(WayCategory.SHARED_ROAD, access = "private", bicycle = "yes")))
        assertEquals(LegalStatus.FORBIDDEN, bike(facts(WayCategory.SHARED_ROAD, access = "private")))
    }

    @Test fun motorwaysStepsAndRoadworksStayBlocking() {
        assertEquals(LegalStatus.FORBIDDEN, bike(facts(WayCategory.SHARED_ROAD, roadClass = "motorway")))
        assertEquals(LegalStatus.FORBIDDEN, bike(facts(WayCategory.SHARED_ROAD, roadClass = "trunk", motorroad = true)))
        assertEquals(LegalStatus.NOT_RIDABLE, bike(facts(WayCategory.STEPS)))
        assertEquals(LegalStatus.FORBIDDEN, bike(facts(WayCategory.CONSTRUCTION)))
    }

    @Test fun whatTheDataCannotEstablishIsNeverCalledAllowed() {
        assertEquals(LegalStatus.UNVERIFIED, bike(facts(WayCategory.SIDEWALK)))
        assertEquals(LegalStatus.UNVERIFIED, bike(facts(WayCategory.PATH)))
        assertEquals(LegalStatus.UNVERIFIED, bike(facts(WayCategory.UNKNOWN)))
        assertEquals(LegalStatus.UNVERIFIED, BicycleRegulations.forCountry("DE").assess(facts(WayCategory.SHARED_ROAD)).status)
        assertEquals(LegalStatus.FORBIDDEN, BicycleRegulations.forCountry("DE").assess(facts(WayCategory.SHARED_ROAD, roadClass = "motorway")).status)
    }

    @Test fun regulationIsChosenByVehicle() {
        assertEquals(FranceBicycleRegulation, ScooterRouteAnalysisBuilder.regulationFor(listOf("FR"), vehicle = LightVehicle.BICYCLE))
        assertEquals(FranceBicycleRegulation, ScooterRouteAnalysisBuilder.regulationFor(emptyList(), vehicle = LightVehicle.BICYCLE))
        assertEquals(FranceEdpmRegulation, ScooterRouteAnalysisBuilder.regulationFor(listOf("FR")))
        assertTrue(ScooterRouteAnalysisBuilder.regulationFor(listOf("FR", "ES"), vehicle = LightVehicle.BICYCLE).displayName.contains("FR/ES"))
    }

    // ── Analyse et guidage ──

    private val bikeProfile = ScooterRouteRequest.bicycle(ScooterRouteRequest.BICYCLE_DEFAULT_PREFERENCES).profile

    @Test fun aFastRuralRoadIsNotABlockingPortionForABicycle() {
        val edges = listOf(edge(400.0, use = "cycleway"), edge(600.0, roadClass = "secondary", speed = 80, wayId = 1))
        val tags = mapOf(1L to mapOf("highway" to "secondary", "maxspeed" to "80", "source:maxspeed" to "FR:rural"))
        val route = Fixtures.route(1000.0)
        val trace = TraceAttributesResult(edges, listOf("FR"))
        val scooter = ScooterRouteAnalysisBuilder.build(route, trace, tags, ScooterPresets.NINEBOT_MAX_G2)
        val bicycle = ScooterRouteAnalysisBuilder.build(route, trace, tags, bikeProfile, vehicle = LightVehicle.BICYCLE)
        assertTrue(scooter.hasBlockingPortion)
        assertFalse(bicycle.hasBlockingPortion)
        assertEquals("France (vélo)", bicycle.regulationName)
        // Même classification des voies et même part de pistes : seule la règle d'accès change.
        assertEquals(scooter.summary.cycleInfrastructureShare, bicycle.summary.cycleInfrastructureShare, 1e-9)
        assertEquals(scooter.segments.map { it.category }, bicycle.segments.map { it.category })
        // La circulation rapide reste signalée, sans être déclarée interdite.
        assertTrue(bicycle.warnings.any { it.kind == ScooterWarningKind.FAST_TRAFFIC })
        assertTrue(bicycle.warnings.none { it.kind == ScooterWarningKind.FORBIDDEN })
    }

    @Test fun spokenWarningsNeverMentionAScooterOnABicycle() {
        for (kind in ScooterWarningKind.entries) {
            val text = ScooterPhrases.warning(kind, 120.0, LightVehicle.BICYCLE) ?: continue
            assertFalse(kind.name, text.contains("trottinette", ignoreCase = true))
        }
        assertEquals("Dans 100 mètres, descendez du vélo pour ce passage.", ScooterPhrases.warning(ScooterWarningKind.NOT_RIDABLE, 100.0, LightVehicle.BICYCLE))
        assertNull(ScooterPhrases.warning(ScooterWarningKind.GRADE_ABOVE_CAPACITY, 100.0, LightVehicle.BICYCLE))
        // Trottinette : formulation d'origine.
        assertEquals("Dans 100 mètres, descendez de la trottinette pour ce passage.", ScooterPhrases.warning(ScooterWarningKind.NOT_RIDABLE, 100.0))
    }

    @Test fun bicycleGuidanceTracksLanesAndClimbButNoBatteryNorRange() {
        val edges = listOf(edge(300.0, use = "cycleway"), edge(500.0, grade = 4.0))
        val route = Fixtures.route(800.0)
        val analysis = ScooterRouteAnalysisBuilder.build(route, TraceAttributesResult(edges, listOf("FR")), null, bikeProfile, vehicle = LightVehicle.BICYCLE)
        val c = ScooterNavigationCoordinator(route, analysis, estimator = null, startBatteryPct = null, temperatureC = null, cruiseSpeedKmh = 18.0, vehicle = LightVehicle.BICYCLE)
        c.update(0.0, 18.0)
        val u = c.update(800.0, 18.0)
        assertNull(u.ui.range)
        assertNull(c.currentBatteryPct())
        assertEquals(0.0, c.energyUsedWh, 1e-9)
        assertEquals(20.0, c.ascentDone, 0.5)
        assertEquals(20.0, u.ui.traversedAscentM!!, 0.5)
        assertTrue(u.speech.none { it.contains("autonomie", ignoreCase = true) || it.contains("trottinette", ignoreCase = true) })
        assertEquals(WayCategory.CYCLE_TRACK, c.update(10.0, 18.0, extrapolated = true).ui.currentCategory)
    }
}
