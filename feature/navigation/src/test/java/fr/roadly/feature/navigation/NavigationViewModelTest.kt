package fr.roadly.feature.navigation

import app.cash.turbine.test
import fr.roadly.core.common.AppError
import fr.roadly.core.common.DispatcherProvider
import fr.roadly.core.common.Formatters
import fr.roadly.core.common.Outcome
import fr.roadly.core.data.config.ProviderConfig
import fr.roadly.core.data.config.ProviderConfigRepository
import fr.roadly.core.data.repository.LastGuidance
import fr.roadly.core.data.testing.FakeUserPreferencesRepository
import fr.roadly.core.location.LocationPermissionState
import fr.roadly.core.model.CameraMode3D
import fr.roadly.core.map.CameraSnapshot
import fr.roadly.core.location.testing.FakeLocationRepository
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Lane
import fr.roadly.core.model.LaneDirection
import fr.roadly.core.model.LocationFix
import fr.roadly.core.model.ManeuverType
import fr.roadly.core.model.MapDetail
import fr.roadly.core.model.PitchPreset
import fr.roadly.core.model.PowerSaveMode
import fr.roadly.core.model.Route
import fr.roadly.core.model.RoutePreferences
import fr.roadly.core.model.RouteRequest
import fr.roadly.core.navigation.GuidanceActions
import fr.roadly.core.navigation.NavigationClock
import fr.roadly.core.navigation.NavigationSession
import fr.roadly.core.navigation.NavigationState
import fr.roadly.core.navigation.NoopRainProvider
import fr.roadly.core.navigation.NoopSpeedLimitProvider
import fr.roadly.core.navigation.NoopTripRecorder
import fr.roadly.core.navigation.NoopVigilanceZoneProvider
import fr.roadly.core.navigation.RouteTracker
import fr.roadly.core.navigation.testing.FakeNavigationServiceController
import fr.roadly.core.navigation.testing.FakeSpeechService
import fr.roadly.core.navigation.testing.TestRoutes
import fr.roadly.core.routing.RouteAlternativesUseCase
import fr.roadly.core.routing.RouteOption
import fr.roadly.core.routing.RoutingProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NavigationViewModelTest {
    @Test fun sharingStopsAtThirtyMinutesAndRevokesTheCode() = runTest {
        val point = fr.roadly.core.data.community.FamilyPoint(GeoPoint(43.6, 1.44), 90000, 0)
        var sends = 0
        var deletes = 0
        val backend = object : fr.roadly.core.data.community.CommunityRepository by NoopCommunity {
            override val familyServer = flowOf("https://example.test")
            override suspend fun family(code: String, writer: String?, fix: fr.roadly.core.data.community.FamilyPoint?, server: String):
                Outcome<fr.roadly.core.data.community.FamilyPoint?> {
                check(writer != null && writer != code)
                if (fix == null) deletes++ else sends++
                return Outcome.Success(fix)
            }
        }
        val share = FamilyShare(backend, backgroundScope) { point }
        runCurrent()
        check(sends == 0)
        share.start()
        runCurrent()
        check(share.status.value.code != null && sends == 1)
        testScheduler.advanceTimeBy(1_801_000L)
        runCurrent()
        check(!share.status.value.active && share.status.value.code == null)
        check(sends == 60 && deletes == 1)
    }

    private val main = StandardTestDispatcher()
    private val location = FakeLocationRepository()
    private val prefs = FakeUserPreferencesRepository()
    private val config = object : ProviderConfigRepository {
        override val config = flowOf(ProviderConfig.DEFAULT)
        override suspend fun override(config: ProviderConfig) = Unit
        override suspend fun reset() = Unit
    }
    private val routing = object : RoutingProvider {
        override val id = "fake"
        override suspend fun route(request: RouteRequest): Outcome<List<Route>> = Outcome.Failure(AppError.Network)
    }
    private val route = TestRoutes.straight()
    private val tracker = RouteTracker(route)
    private val option = RouteOption(route, "Le plus rapide", 0L, null, sameAsFastest = false)

    @Before fun setUp() = Dispatchers.setMain(main)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.session(): NavigationSession {
        val d = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = d; override val default: CoroutineDispatcher = d; override val main: CoroutineDispatcher = d
        }
        return NavigationSession(location, routing, NoopSpeedLimitProvider(), FakeSpeechService(), prefs, FakeNavigationServiceController(), { testScheduler.currentTime }, NoopVigilanceZoneProvider(), NoopRainProvider(), NoopTripRecorder(), dispatchers, backgroundScope)
    }

    private val fakeVehicle = object : fr.roadly.core.data.repository.VehicleProfileRepository {
        override val profile = flowOf<fr.roadly.core.model.VehicleProfile?>(null)
        override suspend fun save(profile: fr.roadly.core.model.VehicleProfile) = Unit
        override suspend fun clear() = Unit
    }

    private fun fixAt(along: Double) = LocationFix(tracker.pointAt(along), 90f, 10f, 5f, 0L)

    private fun TestScope.NavigationViewModel(s: NavigationSession, p: FakeUserPreferencesRepository, c: ProviderConfigRepository, r: RoutingProvider = routing) =
        NavigationViewModel(s, p, c, GuidanceActions(s, RouteAlternativesUseCase(r), r, location, p, fakeVehicle, NavigationClock { testScheduler.currentTime }), NoopCommunity)

    @Test fun `alternatives are computed from the snapped position and switching restarts guidance on the chosen route`() = runTest {
        val okRouting = object : RoutingProvider {
            override val id = "ok"
            val origins = mutableListOf<fr.roadly.core.model.GeoPoint>()
            override suspend fun route(request: RouteRequest): Outcome<List<Route>> { origins += request.origin; return Outcome.Success(listOf(route.copy(id = "alt-" + request.costing.name, geometry = route.geometry + GeoPoint(0.001 * (request.costing.ordinal + 1), 0.0)))) }
        }
        val s = session()
        val vm = NavigationViewModel(s, prefs, config, okRouting)
        vm.uiState.test {
            s.start(option, RoutePreferences()); runCurrent()
            location.emit(fixAt(300.0)); runCurrent()
            vm.loadAlternatives(); runCurrent()
            val alt = vm.alternativesUi.value as AlternativesUi.Content
            assertEquals(3, alt.options.size)
            assertEquals(route.id, alt.currentRouteId)
            assertEquals((s.state.value as NavigationState.Guiding).progress.snapped, okRouting.origins.first())
            vm.switchTo(alt.options[1]); runCurrent()
            assertEquals("alt-SHORTEST", (s.state.value as NavigationState.Guiding).route.id)
            assertEquals(AlternativesUi.Hidden, vm.alternativesUi.value)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `fuel along the route lists stations by price, an electric car gets an explanation, and a pick becomes a stop`() = runTest {
        val near = tracker.pointAt(900.0)
        val stationsSource = object : fr.roadly.core.data.fuel.FuelStationProvider {
            override val id = "fake"
            override suspend fun nearby(near: GeoPoint, radiusKm: Int, limit: Int) = Outcome.Success(listOf(
                fr.roadly.core.model.FuelStation("s1", "Relais", null, near, listOf(fr.roadly.core.model.FuelPrice(fr.roadly.core.model.FuelType.DIESEL, 1.70, null)), false, emptyList()),
            ))
        }
        val vehicles = object : fr.roadly.core.data.repository.VehicleProfileRepository {
            val p = kotlinx.coroutines.flow.MutableStateFlow<fr.roadly.core.model.VehicleProfile?>(null)
            override val profile = p
            override suspend fun save(profile: fr.roadly.core.model.VehicleProfile) { p.value = profile }
            override suspend fun clear() { p.value = null }
        }
        val s = session()
        val vm = NavigationViewModel(
            s, prefs, config, GuidanceActions(s, RouteAlternativesUseCase(routing), routing, location, prefs, fakeVehicle, NavigationClock { testScheduler.currentTime }), NoopCommunity,
            fuelAlong = fr.roadly.core.navigation.FuelAlongRoute(stationsSource), vehicles = vehicles,
        )
        vm.uiState.test {
            s.start(option, RoutePreferences()); runCurrent()
            location.emit(fixAt(100.0)); runCurrent()
            vm.loadFuelAhead(); runCurrent()
            val content = vm.fuelAheadUi.value as FuelAheadUi.Content
            assertEquals(listOf("s1"), content.stations.map { it.station.id })
            assertEquals(fr.roadly.core.model.FuelType.DIESEL, content.fuel)
            assertEquals(1.70, content.stations.single().priceEur!!, 1e-9)
            vm.dismissFuelAhead()
            vehicles.p.value = fr.roadly.core.model.VehicleProfile(fr.roadly.core.model.VehicleType.CITY, fr.roadly.core.model.FuelType.ELECTRIC, 15.0, null)
            vm.loadFuelAhead(); runCurrent()
            assertEquals(FuelAheadUi.Electric, vm.fuelAheadUi.value)
            vm.addFuelStop(content.stations.single()); runCurrent()
            assertEquals(FuelAheadUi.Hidden, vm.fuelAheadUi.value)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `electric car - the panel offers fast chargers along the route and a pick becomes a stop`() = runTest {
        val vehicles = object : fr.roadly.core.data.repository.VehicleProfileRepository {
            val p = kotlinx.coroutines.flow.MutableStateFlow<fr.roadly.core.model.VehicleProfile?>(
                fr.roadly.core.model.VehicleProfile(fr.roadly.core.model.VehicleType.SEDAN, fr.roadly.core.model.FuelType.ELECTRIC, 18.0, null),
            )
            override val profile = p
            override suspend fun save(profile: fr.roadly.core.model.VehicleProfile) { p.value = profile }
            override suspend fun clear() { p.value = null }
        }
        val near = tracker.pointAt(900.0)
        val provider = object : fr.roadly.core.data.charging.ChargingStationProvider {
            override suspend fun fastIn(box: fr.roadly.core.model.BoundingBox, minKw: Int) = Outcome.Success(listOf(
                fr.roadly.core.data.charging.ChargingStation("c1", "Ionity", null, null, near, 350, 6, emptySet(), false, null, null, null),
            ))
        }
        val s = session()
        val vm = NavigationViewModel(
            s, prefs, config, GuidanceActions(s, RouteAlternativesUseCase(routing), routing, location, prefs, fakeVehicle, NavigationClock { testScheduler.currentTime }), NoopCommunity,
            vehicles = vehicles, chargersAlong = fr.roadly.core.navigation.ChargersAlongRoute(provider),
        )
        vm.uiState.test {
            s.start(option, RoutePreferences()); runCurrent()
            location.emit(fixAt(100.0)); runCurrent()
            assertTrue(vm.isElectric.value)
            vm.loadFuelAhead(); runCurrent()
            val ui = vm.fuelAheadUi.value as FuelAheadUi.Chargers
            assertEquals(listOf("c1"), ui.chargers.map { it.station.id })
            vm.addChargerStop(ui.chargers.single()); runCurrent()
            assertEquals(FuelAheadUi.Hidden, vm.fuelAheadUi.value)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `guiding state is formatted for the banner, the upcoming strip and the ETA`() = runTest {
        val s = session()
        val vm = NavigationViewModel(s, prefs, config)
        vm.uiState.test {
            s.start(option, RoutePreferences()); runCurrent()
            location.emit(fixAt(300.0)); runCurrent()
            val ui = vm.uiState.value
            val g = s.state.value as NavigationState.Guiding
            assertEquals(NavigationPhase.GUIDING, ui.phase)
            assertEquals(ManeuverType.TURN_RIGHT, ui.banner!!.type)
            assertEquals(Formatters.maneuverDistance(g.progress.distanceToNextManeuverM), ui.banner!!.distanceText)
            assertEquals(route.maneuvers[1].instruction, ui.banner!!.instruction)
            assertEquals("Rue d'Essai", ui.banner!!.street)
            assertEquals(1, ui.upcoming.size)
            assertEquals(ManeuverType.ARRIVE, ui.upcoming[0].type)
            assertEquals(Formatters.maneuverDistance(g.progress.distancesToManeuversM[0]), ui.upcoming[0].distanceText)
            assertEquals(Formatters.clockTime(g.etaEpochMs), ui.etaClock)
            assertEquals(Formatters.duration(g.progress.remainingDurationS), ui.remainingDuration)
            assertEquals(Formatters.distance(g.progress.remainingDistanceM), ui.remainingDistance)
            assertEquals(36.0, ui.speedKmh!!, 1e-9)
            assertNull("limitation inconnue sur l'instance publique", ui.speedLimitKmh)
            assertEquals(5, ui.toleranceKmh)
            assertEquals(ProviderConfig.DEFAULT.mapStyleDarkUrl, ui.styleUrl)
            assertTrue(ui.following)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `lanes and exit number of the next maneuver reach the screen`() = runTest {
        val withLanes = route.copy(maneuvers = route.maneuvers.mapIndexed { i, m ->
            if (i == 1) m.copy(lanes = listOf(Lane(setOf(LaneDirection.STRAIGHT), false), Lane(setOf(LaneDirection.RIGHT), true)), exitNumber = "12") else m
        })
        val s = session()
        val vm = NavigationViewModel(s, prefs, config)
        vm.uiState.test {
            s.start(option.copy(route = withLanes), RoutePreferences()); runCurrent()
            location.emit(fixAt(300.0)); runCurrent()
            assertEquals(2, vm.uiState.value.lanes.size)
            assertTrue(vm.uiState.value.lanes[1].valid)
            assertEquals("12", vm.uiState.value.banner!!.exitNumber)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `approach is flagged within 150 m of a turn and the exit direction reaches the banner`() = runTest {
        val withSign = route.copy(maneuvers = route.maneuvers.mapIndexed { i, m -> if (i == 1) m.copy(exitNumber = "12", exitToward = "Lyon · Mâcon") else m })
        val s = session()
        val vm = NavigationViewModel(s, prefs, config)
        vm.uiState.test {
            s.start(option.copy(route = withSign), RoutePreferences()); runCurrent()
            location.emit(fixAt(300.0)); runCurrent()
            assertNull(vm.uiState.value.approach)
            assertEquals("Lyon · Mâcon", vm.uiState.value.banner!!.exitToward)
            location.emit(fixAt(650.0)); runCurrent()
            val approach = vm.uiState.value.approach!!
            assertEquals(ManeuverType.TURN_RIGHT, approach.type)
            assertEquals("12", approach.exitNumber)
            assertEquals("Lyon · Mâcon", approach.exitToward)
            assertEquals(10, approach.maneuverShapeIndex)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `the vigilance button switches the danger zone alerts setting off and back on`() = runTest {
        val vm = NavigationViewModel(session(), prefs, config)
        runCurrent()
        val initial = vm.vigilanceEnabled.value
        vm.toggleVigilance(); runCurrent()
        assertEquals(!initial, prefs.vigilanceEnabled.first())
        assertEquals(!initial, vm.vigilanceEnabled.value)
        vm.toggleVigilance(); runCurrent()
        assertEquals(initial, prefs.vigilanceEnabled.first())
        assertEquals(initial, vm.vigilanceEnabled.value)
    }

    @Test fun `mute toggles the session and stop ends in IDLE`() = runTest {
        val s = session()
        val vm = NavigationViewModel(s, prefs, config)
        vm.uiState.test {
            s.start(option, RoutePreferences()); runCurrent()
            vm.toggleMute(); runCurrent()
            assertTrue(s.muted.value)
            assertTrue(vm.uiState.value.muted)
            vm.toggleMute(); runCurrent()
            assertFalse(vm.uiState.value.muted)
            vm.stop(); runCurrent()
            assertEquals(NavigationPhase.IDLE, vm.uiState.value.phase)
            assertEquals(NavigationState.Idle, s.state.value)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `a map gesture suspends follow for 8 s and recenter restores it at once`() = runTest {
        val s = session()
        val vm = NavigationViewModel(s, prefs, config)
        vm.uiState.test {
            s.start(option, RoutePreferences()); runCurrent()
            vm.onUserGesture(); runCurrent()
            assertFalse(vm.uiState.value.following)
            advanceTimeBy(NavigationViewModel.RECENTER_AFTER_MS - 1); runCurrent()
            assertFalse(vm.uiState.value.following)
            advanceTimeBy(1); runCurrent()
            assertTrue(vm.uiState.value.following)
            vm.onUserGesture(); runCurrent()
            vm.recenter(); runCurrent()
            assertTrue(vm.uiState.value.following)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `arrival is exposed`() = runTest {
        val s = session()
        val vm = NavigationViewModel(s, prefs, config)
        vm.uiState.test {
            s.start(option, RoutePreferences()); runCurrent()
            location.emit(fixAt(tracker.totalGeometryM)); runCurrent()
            assertEquals(NavigationPhase.ARRIVED, vm.uiState.value.phase)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `failure is exposed and retry restarts guidance`() = runTest {
        location.permission.value = LocationPermissionState.DENIED
        val s = session()
        val vm = NavigationViewModel(s, prefs, config)
        vm.uiState.test {
            s.start(option, RoutePreferences()); runCurrent()
            assertEquals(NavigationPhase.FAILED, vm.uiState.value.phase)
            assertEquals(AppError.PermissionDenied, vm.uiState.value.error)
            location.permission.value = LocationPermissionState.GRANTED
            vm.retry(); runCurrent()
            assertEquals(NavigationPhase.GUIDING, vm.uiState.value.phase)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `tolerance preference is exposed for the badge`() = runTest {
        prefs.setSpeedAlertToleranceKmh(10)
        val s = session()
        val vm = NavigationViewModel(s, prefs, config)
        vm.uiState.test {
            s.start(option, RoutePreferences()); runCurrent()
            assertEquals(10, vm.uiState.value.toleranceKmh)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `the auto recenter countdown ticks every second and can be cancelled`() = runTest {
        val s = session()
        val vm = NavigationViewModel(s, prefs, config)
        vm.uiState.test {
            s.start(option, RoutePreferences()); runCurrent()
            assertNull(vm.recenterInSeconds.value)
            vm.onUserGesture(); runCurrent()
            assertEquals(8, vm.recenterInSeconds.value)
            advanceTimeBy(1_000); runCurrent()
            assertEquals(7, vm.recenterInSeconds.value)
            advanceTimeBy(6_000); runCurrent()
            assertEquals(1, vm.recenterInSeconds.value)
            advanceTimeBy(1_000); runCurrent()
            assertNull(vm.recenterInSeconds.value)
            assertTrue(vm.uiState.value.following)
            vm.onUserGesture(); runCurrent()
            advanceTimeBy(3_000); runCurrent()
            assertEquals(5, vm.recenterInSeconds.value)
            vm.cancelAutoRecenter(); runCurrent()
            assertNull(vm.recenterInSeconds.value)
            advanceTimeBy(10_000); runCurrent()
            assertFalse("annulé : la carte reste libre", vm.uiState.value.following)
            vm.recenter(); runCurrent()
            assertTrue(vm.uiState.value.following)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `map detail follows the setting and is reduced above 90 km per h`() = runTest {
        val s = session()
        val vm = NavigationViewModel(s, prefs, config)
        vm.mapDetail.test {
            s.start(option, RoutePreferences()); runCurrent()
            location.emit(LocationFix(tracker.pointAt(300.0), 90f, 10f, 5f, 0L)); runCurrent()   // 36 km/h
            assertEquals(MapDetail.NORMAL, vm.mapDetail.value)
            prefs.setMapDetail(MapDetail.REDUCED); runCurrent()
            assertEquals(MapDetail.REDUCED, vm.mapDetail.value)
            prefs.setMapDetail(MapDetail.NORMAL); runCurrent()
            assertEquals(MapDetail.NORMAL, vm.mapDetail.value)
            location.emit(LocationFix(tracker.pointAt(330.0), 90f, (100 / 3.6).toFloat(), 5f, 0L)); runCurrent()   // 100 km/h
            assertEquals(MapDetail.REDUCED, vm.mapDetail.value)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun `the camera mode starts from the 3d setting and the buttons change it for the session`() = runTest {
        val vm = NavigationViewModel(session(), prefs, config); runCurrent()
        assertEquals(CameraMode3D.FOLLOW_3D, vm.cameraMode.value)
        vm.toggleCameraMode(); runCurrent()
        assertEquals(CameraMode3D.FOLLOW_2D, vm.cameraMode.value)
        vm.toggleNorthUp(); runCurrent()
        assertEquals(CameraMode3D.NORTH_UP, vm.cameraMode.value)
        vm.toggleNorthUp(); runCurrent()
        assertEquals("retour au mode d'avant", CameraMode3D.FOLLOW_2D, vm.cameraMode.value)
        vm.toggleNorthUp(); vm.toggleCameraMode(); runCurrent()
        assertEquals("depuis le nord en haut, le bouton 3D repasse en 3D", CameraMode3D.FOLLOW_3D, vm.cameraMode.value)
        prefs.setMap3dEnabled(false); runCurrent()
        assertEquals("le choix de la session prime sur le réglage", CameraMode3D.FOLLOW_3D, vm.cameraMode.value)
    }

    @Test fun `with the 3d setting off the session starts in 2d, and the last camera is remembered`() = runTest {
        prefs.setMap3dEnabled(false)
        val vm = NavigationViewModel(session(), prefs, config); runCurrent()
        assertEquals(CameraMode3D.FOLLOW_2D, vm.cameraMode.value)
        vm.rememberCamera(null)
        assertNull(vm.lastCamera)
        val snap = CameraSnapshot(48.8, 2.3, 17.0, 90.0, tilt = 58.0)
        vm.rememberCamera(snap)
        assertEquals(snap, vm.lastCamera)
    }

    @Test fun `sheets, the bottom panel and its measured height are kept by the view model`() = runTest {
        val vm = NavigationViewModel(session(), prefs, config); runCurrent()
        assertEquals(GuidanceSheet.NONE, vm.guidanceSheet.value)
        vm.openManeuverPreview()
        assertEquals(GuidanceSheet.MANEUVER_PREVIEW, vm.guidanceSheet.value)
        vm.openTripDetails()
        assertEquals(GuidanceSheet.TRIP_DETAILS, vm.guidanceSheet.value)
        vm.closeSheet()
        assertEquals(GuidanceSheet.NONE, vm.guidanceSheet.value)
        assertFalse(vm.bottomPanelExpanded.value)
        vm.toggleBottomPanel(); assertTrue(vm.bottomPanelExpanded.value)
        vm.toggleBottomPanel(); assertFalse(vm.bottomPanelExpanded.value)
        // Fin du guidage : le panneau est replié pour que le guidage suivant reparte replié (idempotent).
        vm.toggleBottomPanel(); vm.collapseBottomPanel(); assertFalse(vm.bottomPanelExpanded.value)
        vm.collapseBottomPanel(); assertFalse(vm.bottomPanelExpanded.value)
        assertNull(vm.bottomPanelFraction.value)
        vm.setBottomPanelFraction(0.3f)
        assertEquals(0.3f, vm.bottomPanelFraction.value!!, 0f)
        // Passe appareil : hauteur du bloc du bas (colonne d'actions portrait) et part de la pile du haut (marge haute de la caméra).
        assertEquals(0, vm.bottomBlockHeightDp.value)
        vm.setBottomBlockHeightDp(240)
        assertEquals(240, vm.bottomBlockHeightDp.value)
        assertNull(vm.topStackFraction.value)
        vm.setTopStackFraction(0.36f)
        assertEquals(0.36f, vm.topStackFraction.value!!, 0f)
    }

    @Test fun `the destination name comes from the remembered guidance`() = runTest {
        val vm = NavigationViewModel(session(), prefs, config)
        vm.destinationName.test {
            assertNull(awaitItem())
            prefs.setLastGuidance(LastGuidance(GeoPoint(43.6045, 1.4440), "Capitole", "r1", 0L))
            assertEquals("Capitole", awaitItem())
            prefs.setLastGuidance(null)
            assertNull(awaitItem())
        }
    }

    @Test fun `the start view and north up come from the settings, the session choice still wins`() = runTest {
        prefs.setDefaultCameraMode(CameraMode3D.FOLLOW_2D)
        val vm = NavigationViewModel(session(), prefs, config); runCurrent()
        assertEquals(CameraMode3D.FOLLOW_2D, vm.cameraMode.value)
        prefs.setAutoRotate(false); runCurrent()
        assertEquals(CameraMode3D.NORTH_UP, vm.cameraMode.value)
        vm.toggleNorthUp(); runCurrent()
        assertEquals("nord en haut quitté : vue au départ", CameraMode3D.FOLLOW_2D, vm.cameraMode.value)
        prefs.setAutoRotate(true); prefs.setDefaultCameraMode(CameraMode3D.FOLLOW_3D); runCurrent()
        assertEquals("le choix de la session prime sur les réglages", CameraMode3D.FOLLOW_2D, vm.cameraMode.value)
    }

    @Test fun `zoom, pitch, the then row and power save settings are exposed for the screen`() = runTest {
        val vm = NavigationViewModel(session(), prefs, config); runCurrent()
        assertEquals(0, vm.zoomOffset.value)
        assertEquals(PitchPreset.STANDARD, vm.pitchPreset.value)
        assertTrue(vm.showNextManeuverPreview.value)
        assertEquals(PowerSaveMode.AUTO, vm.powerSaveMode.value)
        prefs.setZoomOffset(1); prefs.setPitchPreset(PitchPreset.LOW); prefs.setShowNextManeuverPreview(false); prefs.setPowerSaveMode(PowerSaveMode.ON); runCurrent()
        assertEquals(1, vm.zoomOffset.value)
        assertEquals(PitchPreset.LOW, vm.pitchPreset.value)
        assertFalse(vm.showNextManeuverPreview.value)
        assertEquals(PowerSaveMode.ON, vm.powerSaveMode.value)
    }

    @Test fun `without the next maneuver preview only the then row is dropped`() {
        val s = NavigationUiState(then = ThenUi(ManeuverType.TURN_RIGHT, "Rue Médiane"))
        assertNull(s.withNextManeuverPreview(false).then)
        assertEquals(s.copy(then = null), s.withNextManeuverPreview(false))
        assertEquals(s, s.withNextManeuverPreview(true))
    }
}

private object NoopCommunity : fr.roadly.core.data.community.CommunityRepository {
    override val isConfigured = flowOf(false)
    override suspend fun report(kind: fr.roadly.core.model.ReportKind, at: fr.roadly.core.model.GeoPoint, headingDeg: Float?) = Outcome.Failure(AppError.ProviderUnavailable("communauté"))
    override suspend fun nearby(box: fr.roadly.core.model.BoundingBox) = Outcome.Failure(AppError.ProviderUnavailable("communauté"))
    override suspend fun vote(reportId: String, confirm: Boolean) = Outcome.Failure(AppError.ProviderUnavailable("communauté"))
    override suspend fun profile() = Outcome.Failure(AppError.ProviderUnavailable("communauté"))
    override suspend fun leaderboard(limit: Int) = Outcome.Failure(AppError.ProviderUnavailable("communauté"))
}
