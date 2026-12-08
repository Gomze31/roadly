package fr.roadly.feature.route

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import fr.roadly.core.common.AppError
import fr.roadly.core.common.DispatcherProvider
import fr.roadly.core.common.Outcome
import fr.roadly.core.data.charging.ChargingStation
import fr.roadly.core.data.charging.ChargingStationProvider
import fr.roadly.core.data.charging.Connector
import fr.roadly.core.data.charging.Occupancy
import fr.roadly.core.data.charging.PdcStatus
import fr.roadly.core.data.config.ProviderConfig
import fr.roadly.core.data.config.ProviderConfigRepository
import fr.roadly.core.data.repository.VehicleProfileRepository
import fr.roadly.core.data.testing.FakeUserPreferencesRepository
import fr.roadly.core.geocoding.NearbyPoiProvider
import fr.roadly.core.geocoding.PoiCategory
import fr.roadly.core.location.testing.FakeLocationRepository
import fr.roadly.core.model.BoundingBox
import fr.roadly.core.model.FuelType
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.LocationFix
import fr.roadly.core.model.Maneuver
import fr.roadly.core.model.ManeuverType
import fr.roadly.core.model.Place
import fr.roadly.core.model.PlaceKind
import fr.roadly.core.model.Route
import fr.roadly.core.model.RouteRequest
import fr.roadly.core.model.VehicleProfile
import fr.roadly.core.model.VehicleType
import fr.roadly.core.navigation.ChargersAlongRoute
import fr.roadly.core.navigation.GuidanceActions
import fr.roadly.core.navigation.NavigationClock
import fr.roadly.core.navigation.NavigationSession
import fr.roadly.core.navigation.NoopRainProvider
import fr.roadly.core.navigation.NoopSpeedLimitProvider
import fr.roadly.core.navigation.NoopTripRecorder
import fr.roadly.core.navigation.NoopVigilanceZoneProvider
import fr.roadly.core.navigation.RouteGeometry
import fr.roadly.core.navigation.testing.FakeNavigationServiceController
import fr.roadly.core.navigation.testing.FakeSpeechService
import fr.roadly.core.routing.RouteAlternativesUseCase
import fr.roadly.core.routing.RoutingProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Plan de recharge et pause conseillée de l'écran d'itinéraires, sur un trajet de ~400 km plein est à 90 km/h. */
@OptIn(ExperimentalCoroutinesApi::class)
class RoutePlanTest {
    private val dispatcher = StandardTestDispatcher()
    private val location = FakeLocationRepository()
    private val vehicle = object : VehicleProfileRepository {
        val p = MutableStateFlow<VehicleProfile?>(VehicleProfile(VehicleType.SEDAN, FuelType.ELECTRIC, 18.0, null))
        override val profile = p
        override suspend fun save(profile: VehicleProfile) { p.value = profile }
        override suspend fun clear() { p.value = null }
    }
    private val config = object : ProviderConfigRepository {
        override val config = flowOf(ProviderConfig.DEFAULT)
        override suspend fun override(config: ProviderConfig) = Unit
        override suspend fun reset() = Unit
    }
    private val geometry = (0..400).map { GeoPoint(45.0, 1.0 + it * 0.0127) }
    private val geo = RouteGeometry(geometry)
    /** Le même tracé pour toutes les variantes : 90 km/h, facteur de consommation électrique 1,0. */
    private val routing = object : RoutingProvider {
        override val id = "fake"
        override suspend fun route(request: RouteRequest): Outcome<List<Route>> = Outcome.Success(listOf(
            Route(
                request.costing.name, request.costing, geo.totalM, geo.totalM / 25.0, geometry,
                listOf(Maneuver(ManeuverType.DEPART, "Conduisez.", null, geo.totalM, geo.totalM / 25.0, 0, null), Maneuver(ManeuverType.ARRIVE, "Arrivée.", null, 0.0, 0.0, 1, null)),
                false, "fake",
            ),
        ))
    }
    private val prefs = FakeUserPreferencesRepository()
    private val handle = SavedStateHandle(mapOf("destLat" to geometry.last().lat, "destLon" to geometry.last().lon, "destName" to "Lyon"))

    private fun at(km: Double) = geo.pointAt(geo.totalM * km / 400.0)
    private fun station(id: String, km: Double, kw: Int) = ChargingStation(id, "Borne $id", null, null, at(km), kw, 2, setOf(Connector.CCS), false, null, null, null, pdcIds = listOf("${id}1"))

    private class Stations(var all: List<ChargingStation>, var fail: Boolean = false, var down: Set<String> = emptySet()) : ChargingStationProvider {
        override suspend fun fastIn(box: BoundingBox, minKw: Int): Outcome<List<ChargingStation>> {
            if (fail) return Outcome.Failure(AppError.Network)
            return Outcome.Success(all.filter { it.point.lat in box.south..box.north && it.point.lon in box.west..box.east && it.maxKw >= minKw })
        }
        override suspend fun status(pdcIds: List<String>) = Outcome.Success(pdcIds.filter { it in down }.associateWith { PdcStatus(false, Occupancy.UNKNOWN, null) })
    }

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        location.lastKnown = LocationFix(geometry.first(), null, null, 5f, 0L)
    }
    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.vm(stations: ChargingStationProvider? = null, poi: NearbyPoiProvider? = null): RouteViewModel {
        val d = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = d; override val default: CoroutineDispatcher = d; override val main: CoroutineDispatcher = d
        }
        val session = NavigationSession(location, routing, NoopSpeedLimitProvider(), FakeSpeechService(), prefs, FakeNavigationServiceController(), { testScheduler.currentTime }, NoopVigilanceZoneProvider(), NoopRainProvider(), NoopTripRecorder(), dispatchers, backgroundScope)
        return RouteViewModel(
            handle, RouteAlternativesUseCase(routing), vehicle, location, config, prefs,
            GuidanceActions(session, RouteAlternativesUseCase(routing), routing, location, prefs, vehicle, NavigationClock { testScheduler.currentTime }), routing,
            chargersAlong = stations?.let { ChargersAlongRoute(it) }, nearbyPoi = poi,
        )
    }

    private suspend fun battery(kwh: Double, pct: Int) { prefs.setEvBatteryKwh(kwh); prefs.setEvChargePct(pct) }

    @Test fun `a charge plan is proposed when the arrival is under the reserve, and its stops are added in one go`() = runTest {
        battery(60.0, 80)   // 48 kWh : 233 km avant la réserve, 400 km à parcourir
        val stations = Stations(listOf(station("near", 100.0, 150), station("far", 220.0, 150), station("down", 228.0, 300)), down = setOf("down1"))
        val vm = vm(stations)
        vm.uiState.test {
            advanceUntilIdle()
            val s = expectMostRecentItem().phase as RouteUiState.Content
            assertTrue(s.ev!!.arrivals.getValue(s.activeId).arrivalPct < 10)
            val plan = s.chargePlan.getValue(s.activeId) as ChargePlanUi.Plan
            assertEquals(setOf(s.activeId), s.chargePlan.keys)
            val stop = plan.stops.single()
            assertEquals("far", stop.charger.station.id)   // « down » est plus loin et plus puissante, mais hors service
            assertEquals(14, stop.stop.arrivalPct)
            assertTrue("${stop.stop.targetPct}", stop.stop.targetPct in 68..70)
            assertTrue("${stop.stop.minutes}", stop.stop.minutes in 19..21)
            assertEquals(15, plan.arrivalPct)
            assertTrue(!plan.allIn(s.stops) && plan.fitsIn(s.stops))
            vm.addChargePlan(); advanceUntilIdle()
            val after = expectMostRecentItem().phase as RouteUiState.Content
            assertEquals(listOf("irve:far"), after.stops.map { it.id })
            // Le plan recalculé s'en tient à la borne déjà ajoutée : la carte dit « ajouté », sans proposer d'autres arrêts.
            val again = after.chargePlan.getValue(after.activeId) as ChargePlanUi.Plan
            assertEquals(listOf("far"), again.stops.map { it.charger.station.id })
            assertTrue(again.allIn(after.stops))
            vm.addChargePlan(); advanceUntilIdle()
            assertEquals(1, (vm.uiState.value.phase as RouteUiState.Content).stops.size)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `no plan is faked - unreachable chargers are said, a failing source or a sufficient battery shows nothing`() = runTest {
        battery(60.0, 80)
        val stations = Stations(listOf(station("too-far", 300.0, 150)))
        val vm = vm(stations)
        vm.uiState.test {
            advanceUntilIdle()
            val s = expectMostRecentItem().phase as RouteUiState.Content
            assertEquals(ChargePlanUi.Infeasible, s.chargePlan[s.activeId])
            vm.addChargePlan(); advanceUntilIdle()
            assertTrue((vm.uiState.value.phase as RouteUiState.Content).stops.isEmpty())
            // Source en échec : ni plan, ni « aucune borne » (on ne sait pas).
            stations.fail = true
            battery(60.0, 75); advanceUntilIdle()
            assertTrue((expectMostRecentItem().phase as RouteUiState.Content).chargePlan.isEmpty())
            // Batterie suffisante : 150 kWh à 100 %.
            stations.fail = false
            battery(150.0, 100); advanceUntilIdle()
            val ok = expectMostRecentItem().phase as RouteUiState.Content
            assertTrue(ok.ev!!.arrivals.getValue(ok.activeId).arrivalPct >= 10)
            assertTrue(ok.chargePlan.isEmpty())
            // Véhicule thermique : jamais de plan.
            battery(60.0, 80)
            vehicle.p.value = VehicleProfile(VehicleType.SEDAN, FuelType.DIESEL, 6.0, null); advanceUntilIdle()
            assertTrue((expectMostRecentItem().phase as RouteUiState.Content).chargePlan.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `a break is suggested near two hours of driving and the area is added as a stop at its place on the route`() = runTest {
        battery(60.0, 80)
        fun area(id: String, name: String, km: Double) = Place(id, name, null, GeoPoint(at(km).lat - 200 / 111_320.0, at(km).lon), PlaceKind.POI, "photon")
        val areas = listOf(area("a1", "Aire du Lauragais", 170.0), area("a2", "Aire de Fin", 300.0))
        val poi = object : NearbyPoiProvider {
            override val id = "fake"
            override suspend fun nearby(category: PoiCategory, near: GeoPoint, limit: Int): Outcome<List<Place>> =
                if (category == PoiCategory.REST_AREA) Outcome.Success(areas.filter { it.point.distanceTo(near) <= 30_000.0 }) else Outcome.Success(emptyList())
        }
        val vm = vm(Stations(listOf(station("far", 220.0, 150))), poi)
        vm.uiState.test {
            advanceUntilIdle()
            val s = expectMostRecentItem().phase as RouteUiState.Content
            val b = s.restBreak.getValue(s.activeId)
            assertEquals("Aire du Lauragais", b.suggested.name)   // 170 km à 90 km/h : 1 h 53
            assertEquals(listOf("a1", "a2"), b.next.map { it.place.id })
            assertTrue(kotlin.math.abs(b.suggested.etaEpochMs - s.departAtEpochMs - 6_800_000L) < 30_000L)
            // La borne du plan (220 km) d'abord, puis l'aire (170 km) : elle se place avant, dans l'ordre du trajet.
            vm.addChargePlan(); advanceUntilIdle()
            vm.addRestArea(b.suggested); advanceUntilIdle()
            assertEquals(listOf("a1", "irve:far"), (expectMostRecentItem().phase as RouteUiState.Content).stops.map { it.id })
            cancelAndIgnoreRemainingEvents()
        }
    }
}
