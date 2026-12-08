package fr.roadly.core.navigation

import fr.roadly.core.common.DispatcherProvider
import fr.roadly.core.common.Outcome
import fr.roadly.core.data.testing.FakeUserPreferencesRepository
import fr.roadly.core.location.testing.FakeLocationRepository
import fr.roadly.core.model.LightVehicle
import fr.roadly.core.model.LocationFix
import fr.roadly.core.model.Route
import fr.roadly.core.model.RoutePreferences
import fr.roadly.core.model.RouteRequest
import fr.roadly.core.model.ScooterRouteRequest
import fr.roadly.core.model.TravelMode
import fr.roadly.core.navigation.testing.FakeNavigationServiceController
import fr.roadly.core.navigation.testing.FakeSpeechService
import fr.roadly.core.navigation.testing.TestRoutes
import fr.roadly.core.routing.RouteOption
import fr.roadly.core.routing.RoutingProvider
import fr.roadly.core.routing.ScooterOptionInfo
import fr.roadly.core.routing.ScooterRouteAnalyzer
import fr.roadly.core.routing.ScooterRouteOptionsUseCase
import fr.roadly.core.scooter.analysis.ScooterRouteAnalysis
import fr.roadly.core.scooter.analysis.ScooterRouteAnalysisBuilder
import fr.roadly.core.scooter.segment.EdgeAttributes
import fr.roadly.core.scooter.segment.WayCategory
import fr.roadly.core.scooter.valhalla.TraceAttributesResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Guidage vélo sur la session commune : mêmes annonces par type de voie que la trottinette, sans batterie ni autonomie. */
@OptIn(ExperimentalCoroutinesApi::class)
class BicycleNavigationSessionTest {
    private val location = FakeLocationRepository()
    private val speech = FakeSpeechService()
    private val route = TestRoutes.straight()
    private val tracker = RouteTracker(route)
    private val turnAt = tracker.maneuverStartM[1]
    private val config = ScooterGuidanceConfig.bicycle(ScooterRouteRequest.BICYCLE_DEFAULT_PREFERENCES, withOsmTags = false)
    private val requests = mutableListOf<RouteRequest>()
    private val analyzedWith = mutableListOf<ScooterRouteRequest>()
    private val contexts = mutableListOf<TripContext>()

    /** Route partagée jusqu'au virage, puis piste cyclable. */
    private fun analysisOf(r: Route): ScooterRouteAnalysis {
        val t = RouteTracker(r).maneuverStartM[1]
        val edges = listOf(EdgeAttributes(t, "road", "none", "residential", speedLimitKmh = 30), EdgeAttributes(r.distanceMeters - t, "cycleway"))
        return ScooterRouteAnalysisBuilder.build(r, TraceAttributesResult(edges, listOf("FR")), null, config.request.profile, vehicle = LightVehicle.BICYCLE)
    }

    private val routing = object : RoutingProvider {
        override val id = "fake"
        override suspend fun route(request: RouteRequest): Outcome<List<Route>> { requests += request; return Outcome.Success(listOf(TestRoutes.straight("rerouted"))) }
    }
    private val analyzer = object : ScooterRouteAnalyzer {
        override suspend fun analyze(route: Route, request: ScooterRouteRequest, withOsmTags: Boolean): Outcome<ScooterRouteAnalysis> { analyzedWith += request; return Outcome.Success(analysisOf(route)) }
    }
    private val recorder = object : TripRecorder {
        override fun begin(destinationName: String, startedAtMs: Long) = Unit
        override fun onFix(fix: LocationFix, nowMs: Long) = Unit
        override suspend fun end(arrived: Boolean, nowMs: Long) = Unit
        override fun setContext(context: TripContext) { contexts += context }
    }

    private fun TestScope.session(): NavigationSession {
        val d = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = d; override val default: CoroutineDispatcher = d; override val main: CoroutineDispatcher = d
        }
        return NavigationSession(location, routing, NoopSpeedLimitProvider(), speech, FakeUserPreferencesRepository(), FakeNavigationServiceController(), { testScheduler.currentTime },
            NoopVigilanceZoneProvider(), NoopRainProvider(), recorder, dispatchers, backgroundScope, analyzer)
    }

    private fun option() = RouteOption(
        route, "Sécurisé", 0L, null, false,
        ScooterOptionInfo(config.request.goal, analysisOf(route), ScooterRouteOptionsUseCase.NO_RANGE, emptyList(), vehicle = LightVehicle.BICYCLE),
    )
    private fun fixAt(along: Double, northM: Double = 0.0) = LocationFix(TestRoutes.north(tracker.pointAt(along), northM), if (northM > 0.0) 20f else 90f, 5f, 5f, 0L)
    private fun guiding(s: NavigationSession) = s.state.value as NavigationState.Guiding

    @Test fun `a bicycle ride gets the lane phrasing and close tiers, a bicycle trip, and no battery nor range`() = runTest {
        val s = session()
        s.start(option(), RoutePreferences(), scooter = config); runCurrent()
        location.emit(fixAt(turnAt - 70.0)); runCurrent()
        // Palier proche (80 m) des véhicules légers : en voiture, ce virage serait annoncé plus tôt et sans le type de voie.
        assertTrue(speech.spoken.toString(), speech.spoken.contains("Dans 70 mètres, prenez la piste cyclable à droite."))
        val ui = guiding(s).scooter!!
        assertEquals(WayCategory.SHARED_ROAD, ui.currentCategory)
        assertEquals(WayCategory.CYCLE_TRACK, ui.nextCycleInfrastructure!!.category)
        assertNull(ui.range)
        // Trajet enregistré comme vélo, sans fiche trottinette ni batterie de départ.
        assertEquals(TripContext(TravelMode.BICYCLE, null, null), contexts.single())
        assertTrue(speech.spoken.none { it.contains("autonomie", ignoreCase = true) || it.contains("trottinette", ignoreCase = true) })
    }

    @Test fun `a new battery level is ignored on a bicycle`() = runTest {
        val s = session()
        s.start(option(), RoutePreferences(), scooter = config); runCurrent()
        s.setScooterBattery(1.0); runCurrent()
        location.emit(fixAt(50.0)); runCurrent()
        assertNull(guiding(s).scooter!!.range)
        assertTrue(speech.spoken.none { it.contains("autonomie", ignoreCase = true) })
    }

    @Test fun `reroute after a wrong turn keeps the bicycle costing and the bicycle analysis`() = runTest {
        val s = session()
        s.start(option(), RoutePreferences(), scooter = config); runCurrent()
        repeat(5) { location.emit(fixAt(300.0 + it * 5, northM = 60.0)); runCurrent() }
        assertEquals(LightVehicle.BICYCLE, requests.single().scooter!!.vehicle)
        assertNull(requests.single().vehicle)
        assertEquals(LightVehicle.BICYCLE, analyzedWith.single().vehicle)
        location.emit(fixAt(330.0)); runCurrent()
        assertEquals("rerouted", guiding(s).route.id)
        assertTrue(guiding(s).scooter!!.analysisAvailable)
        assertNull(guiding(s).scooter!!.range)
    }
}
