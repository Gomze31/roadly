package fr.roadly.feature.route

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import fr.roadly.core.common.AppError
import fr.roadly.core.common.DispatcherProvider
import fr.roadly.core.common.Outcome
import fr.roadly.core.data.config.ProviderConfig
import fr.roadly.core.data.config.ProviderConfigRepository
import fr.roadly.core.data.repository.VehicleProfileRepository
import fr.roadly.core.data.testing.FakeUserPreferencesRepository
import fr.roadly.core.geocoding.NearbyPoiProvider
import fr.roadly.core.geocoding.PoiCategory
import fr.roadly.core.location.testing.FakeLocationRepository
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
import fr.roadly.core.navigation.GuidanceActions
import fr.roadly.core.navigation.HourlyWeather
import fr.roadly.core.navigation.NavigationClock
import fr.roadly.core.navigation.NavigationSession
import fr.roadly.core.navigation.NoopRainProvider
import fr.roadly.core.navigation.NoopSpeedLimitProvider
import fr.roadly.core.navigation.NoopTripRecorder
import fr.roadly.core.navigation.NoopVigilanceZoneProvider
import fr.roadly.core.navigation.RouteWeather
import fr.roadly.core.navigation.RouteWeatherProvider
import fr.roadly.core.navigation.RouteWeatherReport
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Météo sur le trajet, CO₂ par variante et parkings à l'arrivée de l'écran d'itinéraires. */
@OptIn(ExperimentalCoroutinesApi::class)
class RouteExtrasTest {
    private val dispatcher = StandardTestDispatcher()
    private val location = FakeLocationRepository()
    private val vehicle = object : VehicleProfileRepository {
        val p = MutableStateFlow<VehicleProfile?>(null)
        override val profile = p
        override suspend fun save(profile: VehicleProfile) { p.value = profile }
        override suspend fun clear() { p.value = null }
    }
    private val config = object : ProviderConfigRepository {
        override val config = flowOf(ProviderConfig.DEFAULT)
        override suspend fun override(config: ProviderConfig) = Unit
        override suspend fun reset() = Unit
    }
    private val destinations = ArrayList<GeoPoint>()
    /** 10 km en 10 min (60 km/h : facteur de consommation 1,0), un tracé distinct par variante. */
    private val routing = object : RoutingProvider {
        override val id = "fake"
        override suspend fun route(request: RouteRequest): Outcome<List<Route>> {
            destinations += request.destination
            return Outcome.Success(listOf(
                Route(
                    request.costing.name, request.costing, 10_000.0, 600.0,
                    listOf(request.origin, GeoPoint(request.origin.lat, request.origin.lon + 0.001 * (request.costing.ordinal + 1)), request.destination),
                    listOf(
                        Maneuver(ManeuverType.DEPART, "Conduisez.", null, 10_000.0, 600.0, 0, null),
                        Maneuver(ManeuverType.ARRIVE, "Vous êtes arrivé.", null, 0.0, 0.0, 1, null),
                    ),
                    false, "fake",
                ),
            ))
        }
    }
    private val prefs = FakeUserPreferencesRepository()
    private val destination = GeoPoint(48.9, 2.4)
    private val handle = SavedStateHandle(mapOf("destLat" to destination.lat, "destLon" to destination.lon, "destName" to "Mairie"))

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        location.lastKnown = LocationFix(GeoPoint(48.8, 2.3), null, null, 5f, 0L)
    }
    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.vm(weather: RouteWeatherProvider? = null, poi: NearbyPoiProvider? = null): RouteViewModel {
        val d = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = d; override val default: CoroutineDispatcher = d; override val main: CoroutineDispatcher = d
        }
        val session = NavigationSession(location, routing, NoopSpeedLimitProvider(), FakeSpeechService(), prefs, FakeNavigationServiceController(), { testScheduler.currentTime }, NoopVigilanceZoneProvider(), NoopRainProvider(), NoopTripRecorder(), dispatchers, backgroundScope)
        return RouteViewModel(
            handle, RouteAlternativesUseCase(routing), vehicle, location, config, prefs,
            GuidanceActions(session, RouteAlternativesUseCase(routing), routing, location, prefs, vehicle, NavigationClock { testScheduler.currentTime }), routing,
            routeWeather = weather, nearbyPoi = poi,
        )
    }

    private fun place(id: String, name: String, lat: Double, lon: Double = destination.lon) = Place(id, name, null, GeoPoint(lat, lon), PlaceKind.POI, "photon")

    // ── Parkings : tri et libellés ──

    @Test fun `car parks are sorted by distance to the destination, without duplicates, unnamed or far places`() {
        val far = place("far", "Parking Lointain", destination.lat + 0.05)        // ≈ 5,5 km
        val near = place("near", "Indigo Capitole", destination.lat + 0.001)      // ≈ 110 m
        val mid = place("mid", "Parking Relais", destination.lat - 0.005)         // ≈ 550 m
        val out = ArrivalParking.sorted(listOf(far, mid, place("blank", "  ", destination.lat), near, near.copy(name = "Doublon"), place("nan", "Faux", Double.NaN)), destination)
        assertEquals(listOf("near", "mid"), out.map { it.place.id })
        assertEquals(111.0, out[0].distanceM, 2.0)
        assertTrue(out[0].distanceM < out[1].distanceM)
        assertEquals("au plus ${ArrivalParking.MAX_RESULTS}", ArrivalParking.MAX_RESULTS, ArrivalParking.sorted((1..40).map { place("p$it", "P$it", destination.lat + it * 0.0001) }, destination).size)
    }

    @Test fun `the name says Parking once, and the trip keeps the original destination`() {
        assertEquals("Parking Indigo Capitole", ArrivalParking.displayName(place("a", "Indigo  Capitole ", 48.9)))
        assertEquals("Parking Relais", ArrivalParking.displayName(place("b", "parking Relais", 48.9)))
        assertEquals("Parking Relais, pour Mairie", ArrivalParking.tripName(place("b", "Parking Relais", 48.9), "Mairie"))
        assertEquals("Parking Relais", ArrivalParking.tripName(place("b", "Parking Relais", 48.9), " "))
        assertEquals(60 + "Parking ".length, ArrivalParking.displayName(place("c", "x".repeat(300), 48.9)).length)
    }

    @Test fun `choosing a car park makes it the arrival, remembers the destination and recalculates`() = runTest {
        val park = place("p1", "Indigo Capitole", destination.lat + 0.002)
        val asked = ArrayList<Pair<PoiCategory, GeoPoint>>()
        val poi = object : NearbyPoiProvider {
            override val id = "fake"
            override suspend fun nearby(category: PoiCategory, near: GeoPoint, limit: Int): Outcome<List<Place>> {
                asked += category to near
                return Outcome.Success(listOf(place("p2", "Parking Loin", destination.lat + 0.01), park))
            }
        }
        val vm = vm(poi = poi)
        vm.uiState.test {
            advanceUntilIdle()
            assertEquals("Mairie", (expectMostRecentItem().phase as RouteUiState.Content).destinationName)
            assertTrue(vm.parkingsAvailable)
            vm.loadParkings(); advanceUntilIdle()
            val list = vm.parkingUi.value as ParkingUi.Content
            assertEquals(listOf("p1", "p2"), list.parkings.map { it.place.id })
            assertNull(list.chosenId)
            destinations.clear()
            vm.chooseParking(list.parkings.first()); advanceUntilIdle()
            val s = expectMostRecentItem().phase as RouteUiState.Content
            assertEquals("Parking Indigo Capitole, pour Mairie", s.destinationName)
            assertTrue("variantes recalculées vers le parking : $destinations", destinations.isNotEmpty() && destinations.all { it == park.point })
            assertEquals(park.point, vm.destinationPoint)
            assertEquals(destination, vm.parkedFor!!.point)
            assertEquals(ParkingUi.Hidden, vm.parkingUi.value)
            // Nouvelle recherche : toujours autour de la destination demandée, le parking retenu est signalé.
            vm.loadParkings(); advanceUntilIdle()
            assertEquals(listOf(PoiCategory.PARKING to destination, PoiCategory.PARKING to destination), asked)
            assertEquals("p1", (vm.parkingUi.value as ParkingUi.Content).chosenId)
            destinations.clear()
            vm.clearParking(); advanceUntilIdle()
            assertEquals("Mairie", (expectMostRecentItem().phase as RouteUiState.Content).destinationName)
            assertTrue(destinations.isNotEmpty() && destinations.all { it == destination })
            assertNull(vm.parkedFor)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `a failed car park search is an error state, and without provider the action is absent`() = runTest {
        val poi = object : NearbyPoiProvider {
            override val id = "fake"
            override suspend fun nearby(category: PoiCategory, near: GeoPoint, limit: Int): Outcome<List<Place>> = Outcome.Failure(AppError.Network)
        }
        val vm = vm(poi = poi)
        vm.loadParkings(); advanceUntilIdle()
        assertEquals(ParkingUi.Error(AppError.Network), vm.parkingUi.value)
        val none = vm()
        assertTrue(!none.parkingsAvailable)
        none.loadParkings(); advanceUntilIdle()
        assertEquals(ParkingUi.Hidden, none.parkingUi.value)
    }

    // ── CO₂ ──

    @Test fun `CO2 is given per route for a diesel car with a consumption, and never for an electric one`() = runTest {
        vehicle.p.value = VehicleProfile(VehicleType.SEDAN, FuelType.DIESEL, 6.0, null)
        val vm = vm()
        vm.uiState.test {
            advanceUntilIdle()
            val s = expectMostRecentItem().phase as RouteUiState.Content
            assertEquals(s.options.map { it.route.id }.toSet(), s.co2Kg.keys)
            // 10 km à 6 l/100 km = 0,6 l de gazole × 3,07 kg/l.
            assertEquals(0.6 * 3.07, s.co2Kg.getValue(s.activeId), 1e-6)
            vehicle.p.value = VehicleProfile(VehicleType.SEDAN, FuelType.ELECTRIC, 18.0, null); advanceUntilIdle()
            assertTrue((expectMostRecentItem().phase as RouteUiState.Content).co2Kg.isEmpty())
            vehicle.p.value = null; advanceUntilIdle()
            assertTrue((expectMostRecentItem().phase as RouteUiState.Content).co2Kg.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }

    // ── Météo ──

    @Test fun `weather is shown for the chosen route and asked again when the route or the departure changes`() = runTest {
        val calls = ArrayList<Pair<String, Long>>()
        var fail = false
        val weather = object : RouteWeatherProvider {
            override suspend fun along(route: Route, departAtEpochMs: Long): RouteWeatherReport? {
                calls += route.id to departAtEpochMs
                if (fail) return null
                val samples = RouteWeather.samples(route, departAtEpochMs)
                return RouteWeather.report(samples, samples.map { HourlyWeather(12.0, 1.0, 0.0, 61, 10.0, 10_000.0) })
            }
        }
        val vm = vm(weather = weather)
        vm.uiState.test {
            advanceUntilIdle()
            val s = expectMostRecentItem().phase as RouteUiState.Content
            assertEquals(setOf(s.activeId), s.weather.keys)
            assertEquals("Pluie sur tout le trajet · 12 °C à l'arrivée", RouteWeather.summary(s.weather.getValue(s.activeId)))
            assertEquals(listOf(s.activeId to s.departAtEpochMs), calls.distinct())
            val other = s.options.first { it.route.id != s.activeId }.route.id
            vm.selectRoute(other); advanceUntilIdle()
            assertEquals(setOf(other), (expectMostRecentItem().phase as RouteUiState.Content).weather.keys)
            assertEquals(other to s.departAtEpochMs, calls.last())
            val later = s.departAtEpochMs + 3 * 3_600_000L
            vm.setDepartAt(later); advanceUntilIdle()
            assertEquals(later, calls.last().second)
            // Échec : rien n'est affiché.
            fail = true
            vm.setDepartAt(later + 3_600_000L); advanceUntilIdle()
            assertTrue((expectMostRecentItem().phase as RouteUiState.Content).weather.isEmpty())
            cancelAndIgnoreRemainingEvents()
        }
    }
}
