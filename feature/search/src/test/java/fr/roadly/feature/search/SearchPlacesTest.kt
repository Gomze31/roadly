package fr.roadly.feature.search

import app.cash.turbine.test
import fr.roadly.core.common.AppError
import fr.roadly.core.common.Outcome
import fr.roadly.core.geocoding.NearbyPoiProvider
import fr.roadly.core.geocoding.PlaceDetails
import fr.roadly.core.geocoding.PlaceDetailsProvider
import fr.roadly.core.geocoding.PoiCategory
import fr.roadly.core.location.testing.FakeLocationRepository
import fr.roadly.core.model.FuelPrice
import fr.roadly.core.model.FuelStation
import fr.roadly.core.model.FuelType
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.LocationFix
import fr.roadly.core.model.Place
import fr.roadly.core.model.PlaceKind
import fr.roadly.core.navigation.RouteGeometry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Fiche de lieu (horaires, téléphone, site) et recherche « sur mon trajet ». */
@OptIn(ExperimentalCoroutinesApi::class)
class SearchPlacesTest {
    private val dispatcher = StandardTestDispatcher()
    private val location = FakeLocationRepository()
    private val fuel = FakeFuel()
    private val recents = FakeRecents()

    // Tracé plein est d'environ 20 km ; la position est à 2 km du départ.
    private val geometry = listOf(GeoPoint(43.6, 1.40), GeoPoint(43.6, 1.65))
    private val geo = RouteGeometry(geometry)
    private fun at(alongKm: Double, northKm: Double = 0.2) = geo.pointAt(alongKm * 1000).let { GeoPoint(it.lat + northKm * 0.009, it.lon) }
    private fun place(id: String, alongKm: Double, northKm: Double = 0.2) = Place(id, "Lieu $id", null, at(alongKm, northKm), PlaceKind.POI, "photon")

    private class FakeDetails : PlaceDetailsProvider {
        var next: PlaceDetails? = null
        val asked = ArrayList<String>()
        override suspend fun details(place: Place): PlaceDetails? { asked += place.id; return next }
    }

    private class FakeRoute(var route: ActiveRoute?) : ActiveRouteSource {
        override val active = MutableStateFlow(route != null)
        var addResult: Outcome<Unit> = Outcome.Success(Unit)
        val added = ArrayList<String>()
        override fun current() = route
        override suspend fun addStop(place: Place): Outcome<Unit> { added += place.id; return addResult }
    }

    private class RecordingNearby : NearbyPoiProvider {
        override val id = "fake"
        var places: List<Place> = emptyList()
        var failing = false
        val plain = ArrayList<PoiCategory>()
        val within = ArrayList<Pair<GeoPoint, Int>>()
        override suspend fun nearby(category: PoiCategory, near: GeoPoint, limit: Int): Outcome<List<Place>> { plain += category; return Outcome.Success(places) }
        override suspend fun nearbyWithin(category: PoiCategory, near: GeoPoint, radiusKm: Int, limit: Int): Outcome<List<Place>> {
            within += near to radiusKm
            return if (failing) Outcome.Failure(AppError.Network) else Outcome.Success(places)
        }
    }

    private val nearby = RecordingNearby()
    private val details = FakeDetails()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun vm(route: ActiveRouteSource? = null) = SearchViewModel(
        FakeGeocoder(), recents, FakeFavorites(), location, FakeConnectivity(), nearby, fuel, FakeVehicle(), placeDetails = details, route = route,
    )

    @Test fun `details of the selected place are fetched, shown, and dropped with the sheet`() = runTest {
        details.next = PlaceDetails("Mo-Sa 07:00-19:30", "05 61 00 00 00", null)
        val vm = vm()
        vm.uiState.test {
            vm.onPlaceSelected(place("N1", 3.0)); advanceTimeBy(10)
            assertEquals(details.next, expectMostRecentItem().selectedDetails)
            vm.onDismissPlace(); advanceTimeBy(10)
            assertNull(expectMostRecentItem().selectedDetails)
            // Aucune étiquette utile, ou source indisponible : rien n'est montré.
            details.next = PlaceDetails()
            vm.onPlaceSelected(place("N2", 3.0)); advanceTimeBy(10)
            assertNull(expectMostRecentItem().selectedDetails)
            details.next = null
            vm.onPlaceSelected(place("N3", 3.0)); advanceTimeBy(10)
            val s = expectMostRecentItem()
            assertNull(s.selectedDetails)
            assertEquals("N3", s.selected?.id)
            assertEquals(listOf("N1", "N2", "N3"), details.asked)
        }
    }

    @Test fun `along the route keeps places near the remaining route in route order`() = runTest {
        location.lastKnown = LocationFix(at(2.0, 0.0), null, null, 5f, 0L)
        nearby.places = listOf(place("c", 15.0), place("off", 8.0, 3.0), place("a", 4.0), place("behind", 1.0), place("b", 9.0, -1.0))
        val route = FakeRoute(ActiveRoute(geometry, 2_000.0))
        val vm = vm(route)
        vm.uiState.test {
            vm.onCategory(PoiCategory.PHARMACY); advanceTimeBy(10)
            var s = expectMostRecentItem()
            assertTrue(s.routeActive)
            assertEquals(false, s.alongRoute)
            assertEquals(listOf(PoiCategory.PHARMACY), nearby.plain)
            assertEquals(false, (s.results as SearchResults.Content).alongRoute)

            vm.onAlongRoute(true); advanceTimeBy(10)
            s = expectMostRecentItem()
            assertTrue(s.alongRoute)
            val content = s.results as SearchResults.Content
            assertTrue(content.alongRoute)
            assertEquals(listOf("a", "b", "c"), content.places.map { it.id })
            assertEquals(2_000.0, content.ahead.getValue("a").aheadM, 60.0)
            assertEquals(2_000.0, content.ahead.getValue("b").detourM, 120.0)
            assertEquals(AlongRoute.samples(geometry, 2_000.0).size, nearby.within.size)
            assertTrue(nearby.within.all { it.second == AlongRoute.SAMPLE_RADIUS_KM })
            assertEquals(1, nearby.plain.size)

            // Fin du guidage : la puce disparaît et la catégorie est de nouveau cherchée autour de soi.
            route.route = null; route.active.value = false; advanceTimeBy(10)
            s = expectMostRecentItem()
            assertEquals(false, s.routeActive)
            assertEquals(false, s.alongRoute)
            assertEquals(false, (s.results as SearchResults.Content).alongRoute)
            assertEquals(2, nearby.plain.size)
        }
    }

    @Test fun `along the route reports the failure when no circle answered`() = runTest {
        nearby.failing = true
        val vm = vm(FakeRoute(ActiveRoute(geometry, 2_000.0)))
        vm.uiState.test {
            vm.onAlongRoute(true); vm.onCategory(PoiCategory.CAFE); advanceTimeBy(10)
            assertEquals(SearchResults.Error(AppError.Network), expectMostRecentItem().results)
        }
    }

    @Test fun `fuel along the route uses published prices, in route order`() = runTest {
        fun station(id: String, alongKm: Double, diesel: Double) =
            FuelStation(id, "Station $id", null, at(alongKm), listOf(FuelPrice(FuelType.DIESEL, diesel, 1L)), false, emptyList())
        fuel.next = Outcome.Success(listOf(station("far", 12.0, 1.60), station("near", 5.0, 1.90), station("behind", 1.0, 1.50)))
        val vm = vm(FakeRoute(ActiveRoute(geometry, 2_000.0)))
        vm.uiState.test {
            vm.onAlongRoute(true); vm.onCategory(PoiCategory.FUEL); advanceTimeBy(10)
            val content = expectMostRecentItem().results as SearchResults.Content
            assertTrue(content.alongRoute)
            assertEquals(listOf("fuel:near", "fuel:far"), content.places.map { it.id })
            assertEquals(1.90, content.stations.getValue("fuel:near").price(FuelType.DIESEL)!!.eurPerLitre, 1e-9)
            assertEquals(3_000.0, content.ahead.getValue("fuel:near").aheadM, 60.0)
            assertTrue(nearby.within.isEmpty())
        }
    }

    @Test fun `adding a stop goes through the guidance, and a failure is reported`() = runTest {
        val route = FakeRoute(ActiveRoute(geometry, 2_000.0))
        val vm = vm(route)
        var done = 0
        vm.uiState.test {
            vm.onAddStop(place("a", 4.0)) { done++ }; advanceTimeBy(10)
            var s = expectMostRecentItem()
            assertEquals(1, done)
            assertEquals(listOf("a"), route.added)
            assertNull(s.addingStopId)
            assertEquals(false, s.addStopFailed)
            assertEquals(listOf("a"), recents.items.value.map { it.id })

            route.addResult = Outcome.Failure(AppError.Network)
            vm.onAddStop(place("b", 6.0)) { done++ }; advanceTimeBy(10)
            s = expectMostRecentItem()
            assertEquals(1, done)
            assertTrue(s.addStopFailed)
            assertNull(s.addingStopId)
        }
    }
}
