package fr.roadly.feature.home

import app.cash.turbine.test
import fr.roadly.core.common.AppError
import fr.roadly.core.common.DispatcherProvider
import fr.roadly.core.common.Outcome
import fr.roadly.core.data.config.ProviderConfig
import fr.roadly.core.data.config.ProviderConfigRepository
import fr.roadly.core.data.connectivity.ConnectivityObserver
import fr.roadly.core.data.repository.FavoritesRepository
import fr.roadly.core.data.repository.LastGuidance
import fr.roadly.core.data.repository.VehicleProfileRepository
import fr.roadly.core.data.testing.FakeUserPreferencesRepository
import fr.roadly.core.geocoding.GeocodingProvider
import fr.roadly.core.location.LocationMode
import fr.roadly.core.location.PermissionEvents
import fr.roadly.core.location.testing.FakeLocationRepository
import fr.roadly.core.map.CameraMode
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.LocationFix
import fr.roadly.core.model.Place
import fr.roadly.core.model.PlaceKind
import fr.roadly.core.model.Route
import fr.roadly.core.model.RoutePreferences
import fr.roadly.core.model.RouteRequest
import fr.roadly.core.model.VehicleProfile
import fr.roadly.core.navigation.NavigationSession
import fr.roadly.core.navigation.NavigationState
import fr.roadly.core.navigation.NoopRainProvider
import fr.roadly.core.navigation.NoopSpeedLimitProvider
import fr.roadly.core.navigation.NoopTripRecorder
import fr.roadly.core.navigation.NoopVigilanceZoneProvider
import fr.roadly.core.navigation.testing.FakeNavigationServiceController
import fr.roadly.core.navigation.testing.FakeSpeechService
import fr.roadly.core.navigation.testing.TestRoutes
import fr.roadly.core.routing.RouteAlternativesUseCase
import fr.roadly.core.routing.RouteOption
import fr.roadly.core.routing.RoutingProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val location = FakeLocationRepository()
    private val reverseCalls = mutableListOf<GeoPoint>()
    private val geocoder = object : GeocodingProvider {
        override val id = "fake"
        override suspend fun search(query: String, near: GeoPoint?, limit: Int) = Outcome.Success(emptyList<Place>())
        override suspend fun reverse(point: GeoPoint): Outcome<Place?> { reverseCalls += point; return Outcome.Success(Place("r", "Rue Test", "75001 Paris", point, PlaceKind.ADDRESS, "fake")) }
    }
    private val favorites = object : FavoritesRepository {
        override fun observeAll() = flowOf(emptyList<Place>())
        override fun observeHome() = flowOf<Place?>(null)
        override fun observeWork() = flowOf<Place?>(null)
        override suspend fun isFavorite(id: String) = false
        override suspend fun toggle(place: Place) = Unit
        override suspend fun setHome(place: Place) = Unit
        override suspend fun setWork(place: Place) = Unit
        override suspend fun clear() = Unit
    }
    private val connectivity = object : ConnectivityObserver { override val isOnline = MutableStateFlow(true) }
    private val config = object : ProviderConfigRepository {
        override val config = flowOf(ProviderConfig.DEFAULT)
        override suspend fun override(config: ProviderConfig) = Unit
        override suspend fun reset() = Unit
    }

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun fix(lat: Double, lon: Double) = LocationFix(GeoPoint(lat, lon), 90f, 13.9f, 5f, 0L)
    /** Itinéraires renvoyés par le faux fournisseur (échec par défaut) et requêtes reçues. */
    private var routeResult: Outcome<List<Route>> = Outcome.Failure(AppError.Network)
    private val requests = mutableListOf<RouteRequest>()
    /** Si non nul, le calcul reste suspendu jusqu'à sa complétion (calcul en cours). */
    private var routeGate: CompletableDeferred<Unit>? = null
    private val routing = object : RoutingProvider {
        override val id = "fake"
        override suspend fun route(request: RouteRequest): Outcome<List<Route>> { requests += request; routeGate?.await(); return routeResult }
    }
    private val prefs = FakeUserPreferencesRepository()
    private val vehicles = object : VehicleProfileRepository {
        override val profile = flowOf<VehicleProfile?>(null)
        override suspend fun save(profile: VehicleProfile) = Unit
        override suspend fun clear() = Unit
    }

    /** Vraie session de guidage câblée sur des doubles (comme `NavigationViewModelTest`), mêmes préférences que le ViewModel. */
    private fun TestScope.session(): NavigationSession {
        val d = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = d; override val default: CoroutineDispatcher = d; override val main: CoroutineDispatcher = d
        }
        return NavigationSession(
            location, routing, NoopSpeedLimitProvider(), FakeSpeechService(), prefs,
            FakeNavigationServiceController(), { testScheduler.currentTime }, NoopVigilanceZoneProvider(), NoopRainProvider(), NoopTripRecorder(), dispatchers, backgroundScope,
        )
    }

    private fun TestScope.vm(session: NavigationSession = session()) =
        HomeViewModel(location, favorites, geocoder, connectivity, config, PermissionEvents(), session, NoopCommunity, prefs, RouteAlternativesUseCase(routing), vehicles, fr.roadly.core.data.testing.FakeDriveMemoryRepository())

    @Test fun `tapping a report opens its sheet and a vote reaches the community service`() = runTest {
        fun report(id: String, mine: Boolean) = fr.roadly.core.model.CommunityReport(id, fr.roadly.core.model.ReportKind.ACCIDENT, GeoPoint(48.85, 2.35), 0L, 1_800_000L, 1, 0, mine)
        val votes = mutableListOf<Pair<String, Boolean>>()
        var voteResult: Outcome<fr.roadly.core.model.CommunityReport> = Outcome.Success(report("r1", mine = false))
        val community = object : fr.roadly.core.data.community.CommunityRepository {
            override val isConfigured = kotlinx.coroutines.flow.flowOf(true)
            override suspend fun report(kind: fr.roadly.core.model.ReportKind, at: GeoPoint, headingDeg: Float?) = Outcome.Failure(AppError.Network)
            override suspend fun nearby(box: fr.roadly.core.model.BoundingBox) = Outcome.Success(listOf(report("r1", mine = false), report("r2", mine = true)))
            override suspend fun vote(reportId: String, confirm: Boolean): Outcome<fr.roadly.core.model.CommunityReport> { votes += reportId to confirm; return voteResult }
            override suspend fun profile() = Outcome.Failure(AppError.Network)
            override suspend fun leaderboard(limit: Int) = Outcome.Failure(AppError.Network)
        }
        val vm = HomeViewModel(location, favorites, geocoder, connectivity, config, PermissionEvents(), session(), community, prefs, RouteAlternativesUseCase(routing), vehicles, fr.roadly.core.data.testing.FakeDriveMemoryRepository())
        location.emit(fix(48.85, 2.35)); advanceUntilIdle()
        // La liste se rafraîchit en boucle : on avance sans attendre le repos.
        backgroundScope.launch { vm.reports.collect {} }; runCurrent()
        assertEquals(listOf("r1", "r2"), vm.reports.value.map { it.id })
        // Identifiant inconnu (signalement expiré entre-temps) : pas de fiche.
        vm.onReportTapped("disparu")
        assertNull(vm.pickedReport.value)
        vm.onReportTapped("r1")
        assertEquals("r1", vm.pickedReport.value?.id)
        vm.voteOnReport(confirm = false); runCurrent()
        assertEquals(listOf("r1" to false), votes)
        assertNull(vm.pickedReport.value)
        assertEquals("voted", vm.reportMessage.value)
        // Vote refusé par le serveur : le message le dit, sans confondre avec un envoi de signalement.
        voteResult = Outcome.Failure(AppError.RateLimited)
        vm.onReportTapped("r1"); vm.voteOnReport(confirm = true); runCurrent()
        assertEquals("vote-error:RateLimited", vm.reportMessage.value)
        // Sans fiche ouverte, un vote ne part pas.
        vm.voteOnReport(confirm = true); runCurrent()
        assertEquals(2, votes.size)
    }

    @Test fun `stations on the map load only when enabled, zoomed in, and after a real move`() = runTest {
        fun station(id: String, price: Double) = fr.roadly.core.model.FuelStation(
            id, "Station $id", null, GeoPoint(43.60, 1.44), listOf(fr.roadly.core.model.FuelPrice(fr.roadly.core.model.FuelType.DIESEL, price, null)), open24h = false, services = emptyList(),
        )
        var calls = 0
        var next: Outcome<List<fr.roadly.core.model.FuelStation>> = Outcome.Success(listOf(station("a", 1.72), station("b", 1.65)))
        val fuel = object : fr.roadly.core.data.fuel.FuelStationProvider {
            override val id = "fake"
            override suspend fun nearby(near: GeoPoint, radiusKm: Int, limit: Int): Outcome<List<fr.roadly.core.model.FuelStation>> { calls++; return next }
        }
        val vm = HomeViewModel(location, favorites, geocoder, connectivity, config, PermissionEvents(), session(), NoopCommunity, prefs, RouteAlternativesUseCase(routing), vehicles, fr.roadly.core.data.testing.FakeDriveMemoryRepository(), fuelStations = fuel)
        backgroundScope.launch { vm.mapStations.collect {} }
        val toulouse = GeoPoint(43.6045, 1.4440)
        // Bascule coupée : la source n'est pas interrogée.
        vm.onCameraSettled(toulouse, 14.0); advanceUntilIdle()
        assertEquals(0, calls)
        vm.toggleMapStations(); advanceUntilIdle()
        // Carte trop dézoomée : rien non plus.
        vm.onCameraSettled(toulouse, 9.0); advanceUntilIdle()
        assertEquals(0, calls)
        vm.onCameraSettled(toulouse, 14.0); advanceUntilIdle()
        assertEquals(1, calls)
        assertEquals(listOf("a", "b"), vm.stationTags.value.map { it.station.id })
        assertEquals("b", vm.stationTags.value.single { it.cheapest }.station.id)
        // Premier chargement après l'activation : cadrage proposé sur le centre et les stations les plus proches, une seule fois.
        assertEquals(listOf(toulouse, GeoPoint(43.60, 1.44), GeoPoint(43.60, 1.44)), vm.stationsToFrame.value)
        vm.consumeStationsFrame()
        assertNull(vm.stationsToFrame.value)
        // Même endroit : pas de nouvelle requête.
        vm.onCameraSettled(toulouse, 14.0); advanceUntilIdle()
        assertEquals(1, calls)
        // Carte déplacée de 6 km et source en panne : les étiquettes déjà affichées restent.
        next = Outcome.Failure(AppError.Network)
        vm.onCameraSettled(GeoPoint(43.6585, 1.4440), 14.0); advanceUntilIdle()
        assertEquals(2, calls)
        assertEquals(2, vm.stationTags.value.size)
        // La fiche d'une station retrouve ses prix ; un autre lieu n'en a pas.
        val picked = vm.stationTags.value.first().station
        assertEquals(picked, vm.stationFor(picked.toPlace()))
        assertNull(vm.stationFor(fr.roadly.core.model.Place("x", "Ailleurs", null, toulouse, fr.roadly.core.model.PlaceKind.POI, "local")))
        // Bascule coupée : la carte se vide.
        vm.toggleMapStations(); advanceUntilIdle()
        assertTrue(vm.stationTags.value.isEmpty())
    }

    @Test fun `walk to the parked car asks a pedestrian route from the current position`() = runTest {
        val memory = fr.roadly.core.data.testing.FakeDriveMemoryRepository()
        val vm = HomeViewModel(location, favorites, geocoder, connectivity, config, PermissionEvents(), session(), NoopCommunity, prefs, RouteAlternativesUseCase(routing), vehicles, memory, routing = routing)
        backgroundScope.launch { vm.parkedVehicle.collect {} }
        val car = GeoPoint(48.8600, 2.3600)
        memory.setParkedVehicle(fr.roadly.core.data.repository.ParkedVehicle(car, 0L, null))
        location.emit(fix(48.85, 2.35)); advanceUntilIdle()
        val walk = Route("w", fr.roadly.core.model.RouteCosting.FASTEST, 1_400.0, 1_080.0, listOf(GeoPoint(48.85, 2.35), car), emptyList(), false, "fake")
        routeResult = Outcome.Success(listOf(walk))
        vm.requestWalkToCar(); advanceUntilIdle()
        val req = requests.last()
        assertTrue(req.pedestrian)
        assertEquals(car, req.destination)
        assertEquals(GeoPoint(48.85, 2.35), req.origin)
        assertEquals(walk, (vm.walkToCar.value as WalkToCar.Ready).route)
        // Fiche fermée ou position oubliée : plus de trajet affiché.
        vm.onDismissPicked()
        assertNull(vm.walkToCar.value)
        routeResult = Outcome.Failure(AppError.Network)
        vm.requestWalkToCar(); advanceUntilIdle()
        assertTrue(vm.walkToCar.value is WalkToCar.Failed)
        // Voiture à quelques mètres : aucun calcul demandé.
        val before = requests.size
        memory.setParkedVehicle(fr.roadly.core.data.repository.ParkedVehicle(GeoPoint(48.85005, 2.35), 0L, null)); advanceUntilIdle()
        vm.requestWalkToCar(); advanceUntilIdle()
        assertEquals(WalkToCar.Nearby, vm.walkToCar.value)
        assertEquals(before, requests.size)
    }

    @Test fun `collecting state switches location to MAP mode and exposes speed in km per h`() = runTest {
        val vm = vm()
        vm.uiState.test {
            location.emit(fix(48.85, 2.35)); advanceUntilIdle()
            val s = expectMostRecentItem()
            assertEquals(LocationMode.MAP, location.mode)
            assertEquals(50.0, s.speedKmh!!, 0.1)
            assertEquals("Rue Test, 75001 Paris", s.address)
        }
    }

    @Test fun `reverse geocode only after moving more than 50 m`() = runTest {
        val vm = vm()
        vm.uiState.test {
            location.emit(fix(48.8500, 2.3500)); advanceUntilIdle()
            location.emit(fix(48.8501, 2.3500)); advanceUntilIdle() // ~11 m
            location.emit(fix(48.8510, 2.3500)); advanceUntilIdle() // ~111 m
            expectMostRecentItem()
            assertEquals(2, reverseCalls.size)
        }
    }

    @Test fun `user gesture frees camera and recenter cycles CENTERED then FOLLOW`() = runTest {
        val vm = vm()
        vm.uiState.test {
            vm.onUserGesture(); advanceUntilIdle()
            assertEquals(CameraMode.FREE, expectMostRecentItem().cameraMode)
            vm.onRecenter(); advanceUntilIdle()
            assertEquals(CameraMode.CENTERED, expectMostRecentItem().cameraMode)
            vm.onRecenter(); advanceUntilIdle()
            assertEquals(CameraMode.FOLLOW, expectMostRecentItem().cameraMode)
            assertEquals(LocationMode.FOLLOW, location.mode)
        }
    }

    @Test fun `isGuiding reflects the session state`() = runTest {
        val session = session()
        val vm = vm(session)
        val route = TestRoutes.straight()
        vm.isGuiding.test {
            assertEquals(false, awaitItem())
            session.start(RouteOption(route, "Le plus rapide", 0L, null, sameAsFastest = false), RoutePreferences()); runCurrent()
            assertEquals(true, awaitItem())
            session.stop(); runCurrent()
            assertEquals(false, awaitItem())
        }
    }

    @Test fun `an interrupted run is offered at home while idle, and hidden while guiding`() = runTest { // scénario 14 (E3)
        prefs.setLastGuidance(LastGuidance(GeoPoint(43.6045, 1.4440), "Capitole", "r-avant", 0L))
        val s = session()
        val vm = vm(s)
        vm.resumeCard.test {
            runCurrent()
            assertEquals(ResumeCardUi("Capitole"), expectMostRecentItem())
            s.start(RouteOption(TestRoutes.straight(), "Le plus rapide", 0L, null, sameAsFastest = false), RoutePreferences()); runCurrent()
            assertNull("un guidage en cours n'est pas une reprise", expectMostRecentItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `ignore forgets the interrupted run`() = runTest {
        prefs.setLastGuidance(LastGuidance(GeoPoint(43.6045, 1.4440), null, "r-avant", 0L))
        val vm = vm()
        vm.resumeCard.test {
            runCurrent()
            assertEquals("sans nom : « Reprendre le dernier guidage »", ResumeCardUi(null), expectMostRecentItem())
            vm.dismissResume(); runCurrent()
            assertNull(expectMostRecentItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertNull(prefs.last.value)
    }

    @Test fun `resume routes from the current position to the saved destination and starts guiding with its name`() = runTest {
        routeResult = Outcome.Success(listOf(TestRoutes.straight()))
        val saved = LastGuidance(TestRoutes.straight().geometry.last(), "Capitole", "r-avant", 0L)
        prefs.setLastGuidance(saved)
        location.lastKnown = fix(48.85, 2.35)
        val s = session()
        val vm = vm(s)
        vm.resumeCard.test {
            runCurrent()
            vm.resumeLastGuidance(); runCurrent()
            assertNull("guidage repris : plus de carte", expectMostRecentItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertTrue("nouvel itinéraire depuis la position actuelle, pas le tracé enregistré", requests.isNotEmpty() && requests.all { it.origin == GeoPoint(48.85, 2.35) && it.destination == saved.destination })
        assertEquals("la reprise ne demande que l'itinéraire le plus rapide (3 requêtes avant, VAL-2)", 1, requests.size)
        assertEquals(TestRoutes.straight().id, (s.state.value as NavigationState.Guiding).route.id)
        assertEquals("Capitole", prefs.last.value!!.destinationName)
    }

    @Test fun `a resume without route keeps the card, marked failed, and the remembered run`() = runTest {
        val saved = LastGuidance(GeoPoint(43.6045, 1.4440), "Capitole", "r-avant", 0L)
        prefs.setLastGuidance(saved)
        location.lastKnown = fix(43.60, 1.44)
        val vm = vm()
        vm.resumeCard.test {
            runCurrent()
            vm.resumeLastGuidance(); runCurrent()
            assertEquals(ResumeCardUi("Capitole", ResumePhase.FAILED), expectMostRecentItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(saved, prefs.last.value)
    }

    @Test fun `ignore during the route calculation cancels the resume`() = runTest { // revue E3
        routeResult = Outcome.Success(listOf(TestRoutes.straight()))
        val gate = CompletableDeferred<Unit>(); routeGate = gate
        prefs.setLastGuidance(LastGuidance(TestRoutes.straight().geometry.last(), "Capitole", "r-avant", 0L))
        location.lastKnown = fix(48.85, 2.35)
        val s = session()
        val vm = vm(s)
        vm.resumeCard.test {
            runCurrent()
            assertTrue(vm.resumeLastGuidance()); runCurrent()
            assertEquals(ResumeCardUi("Capitole", ResumePhase.ROUTING), expectMostRecentItem())
            vm.dismissResume(); runCurrent()
            gate.complete(Unit); runCurrent()
            assertNull(expectMostRecentItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals("« Ignorer » annule la reprise : aucun départ", NavigationState.Idle, s.state.value)
        assertNull(prefs.last.value)
    }

    @Test fun `without a position, resume does nothing and says so`() = runTest {
        prefs.setLastGuidance(LastGuidance(GeoPoint(43.6045, 1.4440), "Capitole", "r-avant", 0L))
        val vm = vm()
        vm.resumeCard.test {
            runCurrent()
            assertFalse(vm.resumeLastGuidance()); runCurrent()
            assertEquals(ResumeCardUi("Capitole"), expectMostRecentItem())
            cancelAndIgnoreRemainingEvents()
        }
        assertTrue(requests.isEmpty())
    }

    // ── Temps de trajet vers Domicile / Travail ──

    private val homePlace = Place("home", "Maison", "1 rue A", GeoPoint(48.90, 2.35), PlaceKind.ADDRESS, "fake")
    private val workPlace = Place("work", "Bureau", "2 rue B", GeoPoint(48.80, 2.35), PlaceKind.ADDRESS, "fake")
    private fun favoritesWith(home: Place?, work: Place?) = object : FavoritesRepository by favorites {
        override fun observeHome() = flowOf(home)
        override fun observeWork() = flowOf(work)
    }
    private fun TestScope.travelVm(home: Place? = homePlace, work: Place? = null, planner: fr.roadly.core.data.repository.DeparturePlanner? = null, reminders: fr.roadly.core.data.repository.DepartureReminders? = null) =
        HomeViewModel(
            location, favoritesWith(home, work), geocoder, connectivity, config, PermissionEvents(), session(), NoopCommunity, prefs, RouteAlternativesUseCase(routing), vehicles,
            fr.roadly.core.data.testing.FakeDriveMemoryRepository(), routing = routing, departurePlanner = planner, reminders = reminders,
        )
    private fun trip(seconds: Double = 1_080.0, meters: Double = 12_000.0) =
        Route("t", fr.roadly.core.model.RouteCosting.FASTEST, meters, seconds, listOf(GeoPoint(48.85, 2.35), homePlace.point), emptyList(), false, "fake")

    @Test fun `travel time to home is requested once and shown, work undefined asks nothing`() = runTest {
        routeResult = Outcome.Success(listOf(trip()))
        val vm = travelVm()
        backgroundScope.launch { vm.travelTimes.collect {} }
        location.emit(fix(48.85, 2.35)); runCurrent()
        assertEquals(1, requests.size)
        assertEquals(homePlace.point, requests.single().destination)
        assertEquals(RoutePreferences(), requests.single().preferences)
        assertEquals(TravelTimes(home = TravelTime(1_080.0, 12_000.0)), vm.travelTimes.value)
        // 700 m plus loin, quelques secondes après : moins de dix minutes, aucune nouvelle demande.
        location.emit(fix(48.8563, 2.35)); runCurrent()
        assertEquals(1, requests.size)
        assertEquals(TravelTime(1_080.0, 12_000.0), vm.travelTimes.value.home)
    }

    @Test fun `home and work are asked one after the other, never together`() = runTest {
        routeResult = Outcome.Success(listOf(trip()))
        routeGate = CompletableDeferred()
        val vm = travelVm(work = workPlace)
        backgroundScope.launch { vm.travelTimes.collect {} }
        location.emit(fix(48.85, 2.35)); runCurrent()
        assertEquals("une seule demande en vol", 1, requests.size)
        routeGate!!.complete(Unit); runCurrent()
        assertEquals(listOf(homePlace.point, workPlace.point), requests.map { it.destination })
        assertEquals(TravelTime(1_080.0, 12_000.0), vm.travelTimes.value.work)
    }

    @Test fun `a failed travel time shows nothing and is not retried at once`() = runTest {
        val vm = travelVm()
        backgroundScope.launch { vm.travelTimes.collect {} }
        location.emit(fix(48.85, 2.35)); runCurrent()
        location.emit(fix(48.8563, 2.35)); runCurrent()
        assertEquals(1, requests.size)
        assertEquals(TravelTimes(), vm.travelTimes.value)
    }

    @Test fun `a place closer than 500 m asks nothing`() = runTest {
        routeResult = Outcome.Success(listOf(trip()))
        val vm = travelVm()
        backgroundScope.launch { vm.travelTimes.collect {} }
        location.emit(fix(48.8975, 2.35)); runCurrent() // ≈ 280 m du domicile
        assertTrue(requests.isEmpty())
        assertEquals(TravelTimes(), vm.travelTimes.value)
    }

    @Test fun `leaving the screen cancels the request in flight and it still counts in the budget`() = runTest {
        routeResult = Outcome.Success(listOf(trip()))
        routeGate = CompletableDeferred()
        val vm = travelVm()
        val screen = backgroundScope.launch { vm.travelTimes.collect {} }
        location.emit(fix(48.85, 2.35)); runCurrent()
        assertEquals(1, requests.size)
        screen.cancel(); runCurrent()
        routeGate!!.complete(Unit); runCurrent()
        backgroundScope.launch { vm.travelTimes.collect {} }; runCurrent()
        assertEquals(1, requests.size)
        assertNull(vm.travelTimes.value.home)
    }

    // ── Rappel « Il est temps de partir » ──

    private class MemoryReminderStore : fr.roadly.core.data.repository.DepartureReminderStore {
        val state = MutableStateFlow<fr.roadly.core.data.repository.DepartureReminder?>(null)
        override val reminder = state
        override suspend fun save(reminder: fr.roadly.core.data.repository.DepartureReminder) { state.value = reminder }
        override suspend fun clear() { state.value = null }
    }
    private object NoScheduler : fr.roadly.core.data.repository.DepartureReminderScheduler {
        override fun schedule(reminder: fr.roadly.core.data.repository.DepartureReminder) = Unit
        override fun cancel() = Unit
    }

    @Test fun `arrive-by reminder needs the travel time, then departs one travel time before`() = runTest {
        val planner = fr.roadly.core.data.repository.DeparturePlanner()
        val store = MemoryReminderStore()
        val reminders = fr.roadly.core.data.repository.DepartureReminders(store, NoScheduler, planner, backgroundScope)
        val vm = travelVm(planner = planner, reminders = reminders)
        backgroundScope.launch { vm.travelTimes.collect {} }
        val arriveAt = System.currentTimeMillis() + 3 * 3_600_000L
        vm.setDeparturePlan(fr.roadly.core.data.repository.DeparturePlan(arriveAt, arrive = true))
        location.emit(fix(48.85, 2.35)); runCurrent() // échec du calcul : durée inconnue
        vm.enableDepartureReminder(Shortcut.HOME, "Domicile"); runCurrent()
        assertEquals(ReminderProblem.DURATION_UNKNOWN, vm.departureReminderProblem.value)
        assertNull(store.state.value)
    }

    @Test fun `reminder is armed from the shown travel time and cancelled when the plan changes`() = runTest {
        routeResult = Outcome.Success(listOf(trip(seconds = 1_800.0)))
        val planner = fr.roadly.core.data.repository.DeparturePlanner()
        val store = MemoryReminderStore()
        val reminders = fr.roadly.core.data.repository.DepartureReminders(store, NoScheduler, planner, backgroundScope)
        val vm = travelVm(planner = planner, reminders = reminders)
        backgroundScope.launch { vm.travelTimes.collect {} }
        val arriveAt = System.currentTimeMillis() + 3 * 3_600_000L
        vm.setDeparturePlan(fr.roadly.core.data.repository.DeparturePlan(arriveAt, arrive = true))
        location.emit(fix(48.85, 2.35)); runCurrent()
        vm.enableDepartureReminder(Shortcut.HOME, "Domicile"); runCurrent()
        val r = store.state.value!!
        assertNull(vm.departureReminderProblem.value)
        assertEquals("Domicile", r.destinationName)
        assertEquals(homePlace.point, r.destination)
        assertEquals(arriveAt - 1_800_000L, r.departAtEpochMs)
        assertEquals(arriveAt - 1_800_000L - 600_000L, r.notifyAtEpochMs)
        vm.setDeparturePlan(null); runCurrent()
        assertNull(store.state.value)
    }

    @Test fun `a departure in less than ten minutes is explained, nothing is armed`() = runTest {
        val planner = fr.roadly.core.data.repository.DeparturePlanner()
        val store = MemoryReminderStore()
        val reminders = fr.roadly.core.data.repository.DepartureReminders(store, NoScheduler, planner, backgroundScope)
        val vm = travelVm(planner = planner, reminders = reminders)
        backgroundScope.launch { vm.travelTimes.collect {} }
        vm.setDeparturePlan(fr.roadly.core.data.repository.DeparturePlan(System.currentTimeMillis() + 5 * 60_000L, arrive = false))
        location.emit(fix(48.85, 2.35)); runCurrent()
        vm.enableDepartureReminder(Shortcut.HOME, "Domicile"); runCurrent()
        assertEquals(ReminderProblem.TOO_SOON, vm.departureReminderProblem.value)
        assertNull(store.state.value)
    }
}

/** Service communautaire non configuré : aucun appel. */
private object NoopCommunity : fr.roadly.core.data.community.CommunityRepository {
    override val isConfigured = kotlinx.coroutines.flow.flowOf(false)
    override suspend fun report(kind: fr.roadly.core.model.ReportKind, at: GeoPoint, headingDeg: Float?) = Outcome.Failure(AppError.ProviderUnavailable("communauté"))
    override suspend fun nearby(box: fr.roadly.core.model.BoundingBox) = Outcome.Failure(AppError.ProviderUnavailable("communauté"))
    override suspend fun vote(reportId: String, confirm: Boolean) = Outcome.Failure(AppError.ProviderUnavailable("communauté"))
    override suspend fun profile() = Outcome.Failure(AppError.ProviderUnavailable("communauté"))
    override suspend fun leaderboard(limit: Int) = Outcome.Failure(AppError.ProviderUnavailable("communauté"))
}
