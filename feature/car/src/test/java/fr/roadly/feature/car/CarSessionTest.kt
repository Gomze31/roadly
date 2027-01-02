package fr.roadly.feature.car

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import androidx.car.app.CarContext
import androidx.car.app.SessionInfo
import androidx.car.app.model.MessageTemplate
import androidx.car.app.testing.SessionController
import androidx.car.app.testing.TestAppManager
import androidx.car.app.testing.TestScreenManager
import androidx.car.app.testing.navigation.TestNavigationManager
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.Lifecycle
import fr.roadly.core.common.AppError
import fr.roadly.core.location.LocationPermissionState
import fr.roadly.core.navigation.NavigationState
import fr.roadly.core.navigation.CarRequest
import fr.roadly.core.model.Place
import fr.roadly.core.model.PlaceKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/** Session et service Android Auto (TST-5), démarrage du service de localisation (AA-3), demande « Navigue vers » (SEC-5). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CarSessionTest {
    private var world: CarTestWorld? = null

    private fun world(permission: LocationPermissionState = LocationPermissionState.GRANTED) = CarTestWorld(permission).also { world = it }

    @Test fun assistantDuringOverlayResumesOnlyOnceAndExpires() {
        val w = world()
        w.location.lastKnown = w.fixAtPoint(0)
        val (main, controller) = w.session()
        val link = w.deps.carScreen
        val command = navigate("geo:43.6111,1.4536?entry=assistant")
        w.moveTo(controller, Lifecycle.State.CREATED)
        assertFalse(link.relayHiddenAssistant(Intent.ACTION_VIEW, command.dataString))
        assertFalse(link.relayHiddenAssistant(command.action, "geo.action:?act=exit_navigation&entry=assistant"))
        assertTrue(link.relayHiddenAssistant(command.action, command.dataString))
        assertTrue(w.routeRequests.isEmpty())
        w.moveTo(controller, Lifecycle.State.STARTED)
        main.onNewIntent(navigate("geo:43.6111,1.4536"))
        w.idle()
        assertEquals(1, w.routeRequests.size)
        assertFalse(link.diagnostic().contains("43.6111"))
        w.moveTo(controller, Lifecycle.State.CREATED)
        assertTrue(link.relayHiddenAssistant(command.action, "geo:43.62,1.46?entry=assistant"))
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(6))
        w.moveTo(controller, Lifecycle.State.STARTED)
        assertEquals(1, w.routeRequests.size)
        assertFalse(w.screens.top is CarSearchScreen)
    }

    @Test fun projectedNotificationReturnsToCurrentInstructionsWithoutRestart() {
        val w = world()
        val (session, _) = w.session()
        val open = Intent(fr.roadly.core.navigation.NavigationService.ACTION_OPEN_NAVIGATION)
        session.onNewIntent(open)
        assertTrue(w.screens.top is CarHomeScreen)
        w.startGuidance()
        w.screens.pop()
        w.idle()
        val before = w.nav.tripsSent.size
        session.onNewIntent(open)
        w.idle()
        assertTrue(w.screens.top is CarGuidanceScreen)
        assertEquals(1, w.nav.navigationStartedCount)
        assertEquals(before+1, w.nav.tripsSent.size)
    }

    @Test fun lateClusterAttachmentGetsCurrentTurnEvenWhenStationary() {
        val w = world()
        val (_, controller) = w.session()
        w.startGuidance()
        val link = w.deps.carScreen
        val before = w.nav.tripsSent.size
        link.clusterChanged(true)
        w.idle()
        assertEquals(before + 1, w.nav.tripsSent.size)
        assertEquals(1, w.nav.navigationStartedCount)
        link.clusterChanged(false)
        w.moveTo(controller, Lifecycle.State.DESTROYED)
        link.clusterChanged(true)
        assertEquals(before + 1, w.nav.tripsSent.size)
    }

    @Test fun sequenceProfileIsUsedOnTheFirstPacketAndSurvivesSerialization() {
        val w = world()
        kotlinx.coroutines.runBlocking { w.prefs.setClusterProfile(4) }
        w.startGuidance()
        w.session()
        val first = w.nav.tripsSent.first()
        assertEquals(2, first.steps.size)
        assertTrue(first.steps.all { it.maneuver?.icon != null && it.lanes.isEmpty() })
        assertTrue(first.stepTravelEstimates.all { it.remainingDistance?.displayUnit == androidx.car.app.model.Distance.UNIT_METERS })
        assertTrue(w.deps.carScreen.packet.value.orEmpty().contains("enchaînement"))
        assertEquals(90, circulationAngle(350, 80))
        assertEquals(270, circulationAngle(80, 350))
        assertNull(circulationAngle(null, 80))
        val s = CarStep(fr.roadly.core.model.ManeuverType.ROUNDABOUT_ENTER, 0, 3, "Sortie 3", "D14")
        val packet = step(s, circulation = 270)
        val restored = androidx.car.app.serialization.Bundleable.create(packet).get() as androidx.car.app.navigation.model.Step
        assertEquals(270, restored.maneuver?.roundaboutExitAngle)
        assertEquals(3, restored.maneuver?.roundaboutExitNumber)
    }

    @Test fun voiceAddressWithAvoidanceAndPhoneSearchAreDistinct() {
        val w = world()
        w.location.lastKnown = w.fixAtPoint(0)
        w.results = listOf(w.address())
        w.session(navigate("geo:0,0?q=" + Uri.encode("Hey Gemini, lance le guidage vers dix rue de la Paix Toulouse sans péages et sans autoroutes avec Roadly") + "&entry=assistant"))
        assertEquals("10 rue de la Paix Toulouse", w.searches.single())
        assertTrue(w.routeRequests.single().preferences.avoidTolls)
        val link = w.deps.carScreen
        assertFalse(link.handOffSearch(Intent.ACTION_VIEW, "geo.action:?act=exit_navigation"))
        assertTrue(link.handOffSearch(Intent.ACTION_VIEW, "geo:0,0?q=parking&entry=assistant"))
        w.idle()
        assertTrue(w.screens.top is CarSearchScreen)
        assertEquals(1, w.routeRequests.size)
        assertTrue(w.navigation.state.value is NavigationState.Guiding)
        w.screens.pop()
        w.idle()
        assertTrue(w.screens.top is CarGuidanceScreen)
    }

    @Test fun cameraOpensForQueuesButKeepsAnImmediateTurn() {
        val turn = fr.roadly.core.model.ManeuverType.TURN_RIGHT
        fun shot(distance: Double, queue: Boolean) = CarCameraPolicy.guidance(12.0, distance, turn, null, queued = queue)
        assertTrue(shot(900.0, true).zoom < shot(900.0, false).zoom)
        assertEquals(shot(24.0, false), shot(24.0, true))
    }

    @Test fun frameLimitRespectsHeatAndSecondaryDisplay() {
        assertEquals(60, CarFramePolicy.limit(false, 80.0, false, 0))
        assertEquals(30, CarFramePolicy.limit(true, 80.0, false, 0))
        assertEquals(24, CarFramePolicy.limit(false, 10.0, true, 0))
        assertEquals(15, CarFramePolicy.limit(false, 110.0, false, 3))
    }

    @Test fun mixedLaneOnlyHighlightsActualTurn() {
        val left = fr.roadly.core.model.LaneDirection.LEFT
        val through = fr.roadly.core.model.LaneDirection.STRAIGHT
        val lane = fr.roadly.core.model.Lane(setOf(left, through), true)
        val turn = fr.roadly.core.model.ManeuverType.TURN_LEFT
        assertTrue(CarLanes.indicated(lane, left, turn, false))
        assertFalse(CarLanes.indicated(lane, through, turn, false))
        assertFalse(CarLanes.indicated(lane.copy(valid = false), left, turn, false))
    }

    @Test fun commandsNeverBecomeGeocodingRequests() {
        val w = world()
        val (session, _) = w.session()
        w.startGuidance()
        val before = w.routeRequests.size
        for (text in listOf("Combien de temps je vais perdre", "Évite les bouchons", "Coupe le son", "Remets le son")) {
            session.onNewIntent(navigate("geo:0,0?q=" + Uri.encode(text)))
            w.idle()
            assertEquals(CarRequest.CONTROL, w.deps.carScreen.request.value)
        }
        assertEquals(before, w.routeRequests.size)
        assertTrue(w.searches.isEmpty())
        assertNull(wheelCommand("parking a destination de paris"))
    }

    @Test fun frenchAssistantRequestAndClusterRecovery() {
        val w = world()
        w.location.lastKnown = w.fixAtPoint(0)
        w.results = listOf(w.address())
        w.session(navigate("geo:0,0?q=Emm%C3%A8ne-moi+au+10+rue+de+la+Paix+Toulouse+avec+Roadly&entry=assistant"))
        assertEquals(w.address().point, w.routeRequests.single().destination)
        val link = w.deps.carScreen
        assertTrue(link.diagnostic().contains("assistant"))
        assertFalse(link.diagnostic().contains("Paix"))
        kotlinx.coroutines.runBlocking { w.prefs.setClusterProfile(3) }
        w.idle()
        val before = w.nav.tripsSent.size
        val current = w.navigation.state.value
        link.reconnectDirections()
        w.idle()
        assertEquals(2, w.nav.navigationStartedCount)
        assertEquals(1, w.nav.navigationEndedCount)
        assertEquals(before + 1, w.nav.tripsSent.size)
        val trip = w.nav.tripsSent.last()
        assertNotNull(trip.steps.single().maneuver?.icon)
        assertTrue(trip.steps.single().lanes.isEmpty())
        assertEquals(androidx.car.app.model.Distance.UNIT_METERS, trip.stepTravelEstimates.single().remainingDistance?.displayUnit)
        assertEquals(current, w.navigation.state.value)
        assertEquals(1, w.routeRequests.size)
    }

    @Test fun phoneAcceptsNavigationActionWithGoogleNavigationCoordinates() {
        val w = world()
        w.location.lastKnown = w.fixAtPoint(0)
        w.session()
        assertTrue(w.deps.carScreen.handOff(CarContext.ACTION_NAVIGATE, "google.navigation:q=43.61,1.45"))
        w.idle()
        assertEquals(1, w.routeRequests.size)
        assertEquals(CarRequest.STARTED, w.deps.carScreen.request.value)
    }

    @Test fun explicitPhoneNavigationStartsButAnOrdinaryMapLinkDoesNot() {
        val w = world()
        w.location.lastKnown = w.fixAtPoint(0)
        w.session()
        val link = w.deps.carScreen
        assertFalse(link.handOff(Intent.ACTION_VIEW, "geo:48.85,2.32?q=Paris"))
        assertFalse(link.handOff(Intent.ACTION_VIEW, "geo:48.85,2.32?intent=navigation&intent=search"))
        assertTrue(link.handOff(Intent.ACTION_VIEW, "geo:48.85,2.32?intent=navigation"))
        w.idle()
        assertEquals(1, w.routeRequests.size)
        assertEquals(CarRequest.STARTED, link.request.value)
    }

    @Test fun reconnectedHostOwnsTheTripAndManualRefresh() {
        val w = world()
        val (_, controller) = w.session()
        w.startGuidance()
        val link = w.deps.carScreen
        assertNotNull(link.packet.value)
        val count = w.nav.tripsSent.size
        link.resendDirections()
        assertEquals(count + 1, w.nav.tripsSent.size)
        assertEquals(1, w.nav.navigationStartedCount)
        val next = link.startSession()
        w.moveTo(controller, Lifecycle.State.DESTROYED)
        assertTrue(link.ownsSession(next))
        assertEquals(0, w.nav.navigationEndedCount)
        assertNull(link.packet.value)
    }

    @Test fun geminiDirectionsPreviewsWithoutReplacingTheActiveTrip() {
        val w = world()
        w.location.lastKnown = w.fixAtPoint(0)
        val (session, _) = w.session()
        w.startGuidance()
        val before = w.navigation.state.value
        session.onNewIntent(navigate("geo:43.61,1.45?intent=directions&mode=d&avoid=t&entry=assistant"))
        w.idle()
        assertTrue(w.screens.top is CarRoutePreviewScreen)
        assertEquals(CarRequest.PREVIEW, w.deps.carScreen.request.value)
        assertEquals(before, w.navigation.state.value)
        assertEquals(1, w.nav.navigationStartedCount)
    }

    @Test fun minimalClusterOnlySendsOneStepAndHistoryIsBounded() {
        val w = world()
        w.session()
        w.startGuidance()
        kotlinx.coroutines.runBlocking { w.prefs.setClusterProfile(2) }
        w.idle()
        val trip = w.nav.tripsSent.last()
        assertTrue(trip.destinations.isEmpty())
        assertNull(trip.steps.single().road)
        assertNotNull(trip.steps.single().maneuver)
        val link = w.deps.carScreen
        repeat(50) { link.commandFromPhone(false) }
        assertEquals(32, link.events.value.size)
        link.clearHistory()
        assertTrue(link.events.value.isEmpty())
    }

    @Test fun secondaryNavigationIsRelayedOnceOnlyToActivePrimary() {
        val w = world()
        w.location.lastKnown = w.fixAtPoint(0)
        w.results = listOf(w.address())
        val cluster = ClusterSession(w.deps)
        val command = navigate("geo:0,0?q=10+rue+de+la+Paix+Toulouse&entry=assistant")
        cluster.onNewIntent(command)
        val (main, controller) = w.session()
        assertTrue(w.routeRequests.isEmpty())
        cluster.onNewIntent(command)
        w.idle()
        assertEquals(1, w.routeRequests.size)
        main.onNewIntent(command)
        w.idle()
        assertEquals(1, w.routeRequests.size)
        w.moveTo(controller, Lifecycle.State.CREATED)
        cluster.onNewIntent(navigate("geo:43.61,1.45"))
        w.idle()
        assertEquals(1, w.routeRequests.size)
    }

    @Test fun wheelControlsPreservePreviousAvoidanceAndDoNotGeocode() {
        val w = world()
        val (session, _) = w.session()
        w.startGuidance()
        session.onNewIntent(navigate("geo:0,0?q=Evite+les+peages"))
        w.idle()
        assertTrue(w.routeRequests.last().preferences.avoidTolls)
        session.onNewIntent(Intent(Intent.ACTION_VIEW, Uri.parse("geo.action:?act=avoid_highways")))
        w.idle()
        assertTrue(w.routeRequests.last().preferences.avoidTolls)
        assertTrue(w.routeRequests.last().preferences.avoidHighways)
        assertTrue(w.searches.isEmpty())
        assertEquals("la boulangerie", CarDestination.stop("Ajoute un arrêt à la boulangerie"))
        assertNull(CarDestination.stop("Rue de la boulangerie"))
        assertTrue(w.deps.carScreen.turns.value.isNotEmpty())
    }

    @Test fun questionsFromWheelKeepTheActiveRoute() {
        val w = world()
        val (session, _) = w.session()
        w.startGuidance()
        val g = w.navigation.state.value as NavigationState.Guiding
        for (action in listOf("distance_to_destination", "distance_to_next_turn", "time_to_next_turn",
                "time_to_destination", "query_destination", "query_current_road", "query_next_turn", "eta")) {
            session.onNewIntent(Intent(Intent.ACTION_VIEW, Uri.parse("geo.action:?act=$action")))
            w.idle()
            assertEquals(CarRequest.CONTROL, w.deps.carScreen.request.value)
            assertNotNull(TripQuestions.answer(action, g, null))
        }
        session.onNewIntent(navigate("geo:0,0?q=Roadly,+quelle+est+la+prochaine+manœuvre&entry=assistant"))
        w.idle()
        assertEquals(CarRequest.CONTROL, w.deps.carScreen.request.value)
        assertEquals("Position GPS indisponible", TripQuestions.answer("eta", g.copy(gpsLost = true), null))
        assertEquals(1, w.nav.navigationStartedCount)
        assertTrue(w.routeRequests.isEmpty())
    }

    @Test fun fordAnticipatesOnlyShortNeutralLegs() {
        val w = world()
        w.session()
        w.startGuidance()
        val g = w.navigation.state.value as NavigationState.Guiding
        val steps = g.route.maneuvers
        val short = steps.first().copy(lengthMeters = 35.0)
        val state = g.copy(route = g.route.copy(maneuvers = listOf(short) + steps.drop(1)),
            progress = g.progress.copy(nextManeuverIndex = 0, distanceToNextManeuverM = 5.0))
        val next = requireNotNull(fordDirection(state))
        assertEquals(steps[1].type, next.current.type)
        assertEquals(40.0, next.distanceToCurrentM, 0.01)
        val sign = state.copy(route = state.route.copy(maneuvers = listOf(short.copy(exitNumber = "7")) + steps.drop(1)))
        assertEquals(steps.first().type, fordDirection(sign)?.current?.type)
        assertEquals(steps.first().type, fordDirection(state.copy(gpsLost = true))?.current?.type)
    }

    @Test fun fordCompactResendsOneLightweightStep() {
        val w = world()
        w.session()
        w.startGuidance()
        val normal = w.nav.tripsSent.last()
        w.prefs.fordCompact.value = true
        w.idle()
        val simple = w.nav.tripsSent.last()
        assertEquals(1, simple.steps.size)
        assertNull(simple.steps.single().maneuver?.icon)
        assertEquals(normal.steps.first().maneuver?.type, simple.steps.single().maneuver?.type)
        val raw = (w.navigation.state.value as NavigationState.Guiding).progress.distanceToNextManeuverM
        val distance = requireNotNull(simple.stepTravelEstimates.single().remainingDistance)
        assertEquals(androidx.car.app.model.Distance.UNIT_METERS, distance.displayUnit)
        assertEquals(raw.toLong().toDouble(), distance.displayDistance, 0.0)
        w.prefs.fordCompact.value = false
        w.idle()
        assertEquals(normal.steps, w.nav.tripsSent.last().steps)
        assertEquals(1, w.nav.navigationStartedCount)
    }

    @Test fun delayedDisconnectDoesNotUnbindTheNewCar() {
        val link = fr.roadly.core.navigation.CarScreenPresence()
        val old: (String) -> Unit = { error("ancienne session") }
        var deliveries = 0
        val current: (String) -> Unit = { deliveries++ }
        link.bindNavigation(old)
        link.set(true)
        link.bindNavigation(current)
        assertFalse(link.unbindNavigation(old))
        assertTrue(link.handOff(CarContext.ACTION_NAVIGATE, "geo:43,1"))
        assertEquals(1, deliveries)
        assertTrue(link.unbindNavigation(current))
    }

    @After fun tearDown() { world?.close() }

    private fun CarTestWorld.session(
        intent: Intent = Intent(Intent.ACTION_MAIN),
        state: Lifecycle.State = Lifecycle.State.STARTED,
    ): Pair<RoadlyCarSession, SessionController> = openSession(intent, state)

    private val CarTestWorld.screens get() = carContext.getCarService(TestScreenManager::class.java)
    private val CarTestWorld.nav get() = carContext.getCarService(TestNavigationManager::class.java)

    private fun navigate(uri: String) = Intent(CarContext.ACTION_NAVIGATE, Uri.parse(uri))

    @Test fun `return to the car republishes a stationary maneuver without restarting navigation`() {
        val w = world()
        val (_, controller) = w.session()
        w.startGuidance()
        val first = w.nav.tripsSent.single()
        assertTrue(first.stepTravelEstimates.first().remainingTimeSeconds >= 0)
        w.moveTo(controller, Lifecycle.State.CREATED)
        w.moveTo(controller, Lifecycle.State.STARTED)
        assertEquals(2, w.nav.tripsSent.size)
        assertEquals(first.steps, w.nav.tripsSent.last().steps)
        assertEquals(1, w.nav.navigationStartedCount)
        assertEquals(2, w.deps.carScreen.sent.value)
    }

    @Test fun `standard navigate intent reaches the car with an active session`() {
        val w = world()
        w.location.lastKnown = w.fixAtPoint(0)
        val (session, _) = w.session()
        w.results = listOf(w.address())
        session.onNewIntent(Intent("android.intent.action.NAVIGATE", Uri.parse("geo:0,0?q=10+rue+de+la+Paix+Toulouse&entry=assistant")))
        w.idle()
        assertEquals(CarRequest.STARTED, w.deps.carScreen.request.value)
        assertEquals(w.address().point, w.routeRequests.single().destination)
        assertTrue(w.nav.tripsSent.last().steps.isNotEmpty())
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun `unchanged trip refreshes on a later update and loses the arrow without GPS`() {
        val w = world()
        w.session()
        w.startGuidance()
        val g = w.navigation.state.value as NavigationState.Guiding
        val publisher = CarTripPublisher(w.carContext, w.deps, w.nav)
        publisher.update(g)
        val count = w.nav.tripsSent.size
        publisher.update(g)
        assertEquals(count, w.nav.tripsSent.size)
        w.scheduler.advanceTimeBy(10_000L)
        val before = w.nav.tripsSent.size
        publisher.update(g)
        assertEquals(before + 1, w.nav.tripsSent.size)
        publisher.update(g.copy(gpsLost = true))
        assertTrue(w.nav.tripsSent.last().isLoading)
        assertTrue(w.nav.tripsSent.last().steps.isEmpty())
        publisher.update(g)
        assertFalse(w.nav.tripsSent.last().isLoading)
        assertTrue(w.nav.tripsSent.last().steps.isNotEmpty())
    }

    @Test fun clusterTripCanBeSerializedForTheHost() {
        val w = world()
        w.session()
        w.startGuidance()
        val sent = w.nav.tripsSent.single()
        val copy = androidx.car.app.serialization.Bundleable.create(sent).get() as androidx.car.app.navigation.model.Trip
        assertEquals(sent.steps.size, copy.steps.size)
        assertEquals(sent.steps.first().maneuver!!.type, copy.steps.first().maneuver!!.type)
        assertEquals(sent.steps.first().road.toString(), copy.steps.first().road.toString())
        assertEquals(sent.stepTravelEstimates.first().remainingDistance, copy.stepTravelEstimates.first().remainingDistance)
    }

    @Test fun clusterDoesNotOwnGuidanceOrReplaceMainSession() {
        val w = world()
        val service = service(debuggable = true).apply { deps = w.deps }
        val cluster = service.onCreateSession(SessionInfo(SessionInfo.DISPLAY_TYPE_CLUSTER, "instruments"))
        assertTrue(cluster is ClusterSession)
        val controller = SessionController(cluster, w.carContext, Intent(Intent.ACTION_MAIN))
        w.moveTo(controller, Lifecycle.State.STARTED)
        assertTrue(w.screens.top.onGetTemplate() is androidx.car.app.navigation.model.NavigationTemplate)
        assertNotNull(w.carContext.getCarService(TestAppManager::class.java).surfaceCallback)
        w.startGuidance()
        assertEquals(0, w.nav.navigationStartedCount)
        assertFalse(w.deps.carScreen.active.value)
        w.moveTo(controller, Lifecycle.State.DESTROYED)
        assertTrue(w.navigation.state.value is NavigationState.Guiding)
    }

    @Test fun phoneHandoffIsBoundedAndNeverReplayed() {
        val w = world()
        val link = w.deps.carScreen
        w.location.lastKnown = w.fixAtPoint(0)
        w.results = listOf(w.address())
        val nav = "androidx.car.app.action.NAVIGATE"
        val uri = "geo:0,0?q=10+rue+de+la+Paix+Toulouse&entry=assistant"
        assertFalse(link.handOff(nav, uri))
        val (_, controller) = w.session()
        assertFalse(link.handOff(Intent.ACTION_VIEW, uri))
        assertFalse(link.handOff(nav, "geo:0,0?q=" + "a".repeat(2001)))
        assertFalse(link.handOff(nav, "geo.action:?act=exit_navigation"))
        assertTrue(link.handOff(nav, uri))
        w.idle()
        assertEquals(w.address().point, w.routeRequests.single().destination)
        assertEquals(CarRequest.STARTED, link.request.value)
        assertTrue(link.phoneCommand.value)
        assertEquals(1, w.nav.navigationStartedCount)
        w.moveTo(controller, Lifecycle.State.CREATED)
        assertFalse(link.handOff(nav, uri))
        w.moveTo(controller, Lifecycle.State.STARTED)
        assertEquals(1, w.routeRequests.size)
    }

    @Test fun externalPhoneIntentDoesNotSilentlyReplaceAnActiveTrip() {
        val w = world()
        w.session()
        w.startGuidance()
        assertTrue(w.deps.carScreen.handOff(Intent.ACTION_VIEW, "google.navigation:q=48.85,2.32"))
        w.idle()
        assertTrue(w.screens.top is CarSearchScreen)
        assertTrue(w.routeRequests.isEmpty())
        assertEquals(CarRequest.CHOOSE, w.deps.carScreen.request.value)
        assertTrue(w.navigation.state.value is NavigationState.Guiding)
    }

    @Test fun noRoutingForMalformedSpokenAddress() {
        val w = world()
        w.session(navigate("geo:0,0?q=Paris%00Lyon"))
        assertTrue(w.routeRequests.isEmpty())
        assertTrue(w.searches.isEmpty())
        assertEquals(CarRequest.FAILED, w.deps.carScreen.request.value)
    }

    @Test fun legacyGoogleNavigationAndExplicitViewNavigationReplaceDestination() {
        val w = world()
        w.location.lastKnown = w.fixAtPoint(0)
        val (s, _) = w.session(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=48.85,2.32&mode=d")))
        assertEquals(2.32, w.routeRequests.single().destination.lon, 0.00001)
        s.onNewIntent(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=48.84,2.31&intent=navigation")))
        w.idle()
        assertEquals(2.31, w.routeRequests.last().destination.lon, 0.00001)
        assertEquals(2, w.routeRequests.size)
    }

    @Test fun carRibbonUsesOnlyRealUpcomingLightsAndStopsOnLostGps() {
        val w = world()
        w.startGuidance()
        val g = w.navigation.state.value as NavigationState.Guiding
        val light = fr.roadly.core.model.HazardKind.TRAFFIC_LIGHT
        val state = g.copy(hazards = listOf(-1.0, 60.0, 401.0).map { fr.roadly.core.model.RouteHazard(light, it, it) })
        val ribbon = requireNotNull(RoadRibbon.from(state))
        assertEquals(g.progress.snapped, ribbon.line.first())
        assertEquals(60.0, g.progress.snapped.distanceTo(ribbon.lights.single()), 0.5)
        assertNull(RoadRibbon.from(state.copy(gpsLost = true)))
        assertNull(RoadRibbon.from(state.copy(rerouting = true)))
    }

    // --- Création ---

    @Test fun `the session opens on the home screen and gives the host its map surface`() {
        val w = world()
        w.session(state = Lifecycle.State.CREATED)
        assertEquals(1, w.screens.screensPushed.size)
        assertTrue(w.screens.top is CarHomeScreen)
        assertNotNull(w.carContext.getCarService(TestAppManager::class.java).surfaceCallback)
        assertEquals(0, w.nav.navigationStartedCount)
    }

    @Test fun `a session opened during guidance shows the guidance screen over the home screen`() {
        val w = world()
        w.startGuidance()
        w.session()
        assertEquals(listOf(CarHomeScreen::class, CarGuidanceScreen::class), w.screens.screensPushed.map { it::class })
        assertTrue(w.screens.top is CarGuidanceScreen)
        assertEquals(1, w.nav.navigationStartedCount)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun `directions continue when the central guidance screen is popped and clear on arrival`() {
        val w = world()
        w.session(state = Lifecycle.State.RESUMED)
        w.startGuidance()
        val first = w.nav.tripsSent.single()
        assertEquals("Rue d'Essai", first.steps.first().road.toString())
        assertEquals(2, first.steps.size)
        assertEquals(androidx.car.app.navigation.model.Maneuver.TYPE_DESTINATION, first.steps.last().maneuver!!.type)
        assertTrue(first.stepTravelEstimates.last().remainingTimeSeconds >= first.stepTravelEstimates.first().remainingTimeSeconds)
        assertEquals(null, first.currentRoad)
        assertEquals(fr.roadly.core.navigation.CarDirections.SENT, w.deps.carScreen.directions.value)
        w.screens.pop()
        w.idle()
        assertTrue(w.screens.top is CarHomeScreen)
        w.emit(w.fixAtPoint(2))
        assertTrue(w.nav.tripsSent.size > 1)
        assertTrue(w.nav.tripsSent.last().stepTravelEstimates.first().remainingDistance!!.displayDistance <
            first.stepTravelEstimates.first().remainingDistance!!.displayDistance)
        for (index in 3..w.route.geometry.lastIndex) {
            w.scheduler.advanceTimeBy(7300L)
            w.emit(w.fixAtPoint(index))
        }
        assertEquals(NavigationState.Arrived(w.route), w.navigation.state.value)
        assertEquals(fr.roadly.core.navigation.CarDirections.IDLE, w.deps.carScreen.directions.value)
        assertEquals(1, w.nav.navigationEndedCount)
    }

    // --- AA-3 : service de premier plan `location` jamais démarré sans l'autorisation ---

    @Test fun `with the location permission the visible car screen starts the location service`() {
        val w = world()
        val (_, controller) = w.session(state = Lifecycle.State.CREATED)
        assertEquals(0, w.service.starts)
        w.moveTo(controller, Lifecycle.State.STARTED)
        assertEquals(1, w.service.starts)
    }

    @Test fun `without the location permission nothing is started and the home screen asks for it`() {
        for (state in listOf(LocationPermissionState.UNKNOWN, LocationPermissionState.DENIED, LocationPermissionState.DENIED_FOREVER)) {
            val w = world(state)
            w.session()
            assertEquals("$state", 0, w.service.starts)
            assertTrue("$state", w.screens.top.onGetTemplate() is MessageTemplate)
            w.close()
        }
    }

    @Test fun `the location service starts when the permission is granted while the car screen is shown`() {
        val w = world(LocationPermissionState.DENIED)
        w.session()
        assertEquals(0, w.service.starts)
        w.location.permission.value = LocationPermissionState.GRANTED
        w.idle()
        assertEquals(1, w.service.starts)
    }

    @Test fun `a permission granted while the car screen is hidden starts nothing until it is shown again`() {
        val w = world(LocationPermissionState.DENIED)
        val (_, controller) = w.session()
        w.moveTo(controller, Lifecycle.State.CREATED)
        w.location.permission.value = LocationPermissionState.GRANTED
        w.idle()
        assertEquals(0, w.service.starts)
        w.moveTo(controller, Lifecycle.State.STARTED)
        assertEquals(1, w.service.starts)
    }

    @Test fun `a navigate request without the location permission starts neither the service nor a navigation`() {
        val w = world(LocationPermissionState.DENIED)
        w.location.lastKnown = w.fixAtPoint(0)
        w.session(navigate("geo:48.85,2.32"))
        assertEquals(0, w.service.starts)
        assertEquals(0, w.nav.navigationStartedCount)
        assertEquals(NavigationState.Failed(AppError.PermissionDenied), w.navigation.state.value)
        assertFalse(w.screens.top is CarGuidanceScreen)
    }

    private fun CarTestWorld.address(index: Int = 16) =
        Place("test-$index", "10 Rue de la Paix", "31000 Toulouse", route.geometry[index], PlaceKind.ADDRESS, "ban")

    @Test fun `Gemini starts a full spoken address without touching the screen and avoids tolls for this route`() {
        val w = world()
        w.location.lastKnown = w.fixAtPoint(0)
        w.results = listOf(w.address(), w.address(19).copy(address = "75002 Paris"))
        w.session(navigate("geo:0,0?q=10+rue+de+la+Paix%2C+Toulouse&intent=navigation&mode=d&avoid=tf&entry=assistant"))
        assertEquals(w.address().point, w.routeRequests.single().destination)
        assertTrue(w.routeRequests.single().preferences.avoidTolls)
        assertTrue(w.routeRequests.single().preferences.avoidFerries)
        assertTrue(w.screens.top is CarGuidanceScreen)
        assertEquals(CarRequest.STARTED, w.deps.carScreen.request.value)
    }

    @Test fun `a spoken address replaces active guidance and keeps a single navigation session`() {
        val w = world()
        val (session, _) = w.session()
        w.startGuidance()
        w.results = listOf(w.address())
        session.onNewIntent(navigate("geo:0,0?q=10+rue+de+la+paix+%C3%A0+toulouse"))
        w.idle()
        assertEquals(w.address().point, w.routeRequests.single().destination)
        assertEquals(1, w.nav.navigationStartedCount)
        assertEquals(w.address().name, w.guidance.destinationName)
        assertTrue(w.screens.top is CarGuidanceScreen)
    }

    @Test fun `Gemini add stop uses address rather than current coordinates and retains destination`() {
        val w = world()
        val (session, _) = w.session()
        w.startGuidance()
        w.results = listOf(w.address())
        session.onNewIntent(navigate("geo:48.85,2.3?q=10+rue+de+la+paix+Toulouse&intent=add_a_stop"))
        w.idle()
        assertEquals(listOf(w.address().point), w.routeRequests.single().waypoints)
        assertEquals(w.route.geometry.last(), w.routeRequests.single().destination)
        assertEquals(CarRequest.ADDED, w.deps.carScreen.request.value)
    }

    @Test fun `homonyms and missing street numbers never select the first hit`() {
        val w = world()
        w.location.lastKnown = w.fixAtPoint(0)
        w.results = listOf(w.address(), w.address(19).copy(address = "75002 Paris"))
        val (session, _) = w.session(navigate("geo:0,0?q=10+rue+de+la+paix"))
        assertTrue(w.screens.top is CarSearchScreen)
        assertEquals(CarRequest.CHOOSE, w.deps.carScreen.request.value)
        w.results = listOf(w.address().copy(kind = PlaceKind.STREET, name = "Rue de la Paix"))
        session.onNewIntent(navigate("geo:0,0?q=10+rue+de+la+paix+%C3%A0+toulouse"))
        w.idle()
        assertTrue(w.routeRequests.isEmpty())
        assertEquals(2, w.searches.size)
    }

    @Test fun `a new destination cancels a pending search and the first GPS fix releases navigation`() {
        val w = world()
        w.delayedQuery = "Toulouse"
        val (session, _) = w.session(navigate("geo:0,0?q=Toulouse"))
        assertEquals(CarRequest.RESOLVING, w.deps.carScreen.request.value)
        session.onNewIntent(navigate("geo:48.85,2.32?q=Destination"))
        w.idle()
        assertEquals(CarRequest.LOCATING, w.deps.carScreen.request.value)
        w.emit(w.fixAtPoint(0))
        assertEquals(2.32, w.routeRequests.single().destination.lon, .00001)
        assertEquals("Destination", w.guidance.destinationName)
    }

    @Test fun `search only commands controls and a saved favorite stay distinct`() {
        val w = world()
        w.location.lastKnown = w.fixAtPoint(0)
        w.home.value = w.address()
        w.results = listOf(w.address())
        val (session, _) = w.session(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=10+rue+de+la+paix")))
        assertTrue(w.screens.top is CarSearchScreen)
        assertTrue(w.routeRequests.isEmpty())
        session.onNewIntent(navigate("geo:0,0?q=domicile"))
        w.idle()
        assertTrue(w.screens.top is CarGuidanceScreen)
        assertEquals(w.home.value!!.point, w.routeRequests.single().destination)
        session.onNewIntent(Intent(Intent.ACTION_VIEW, Uri.parse("geo.action:?act=mute")))
        assertTrue(w.navigation.muted.value)
        session.onNewIntent(Intent(Intent.ACTION_VIEW, Uri.parse("geo.action:?act=exit_navigation")))
        w.idle()
        assertEquals(NavigationState.Idle, w.navigation.state.value)
    }

    @Test fun `a French civic address resolves among similar results without picking a different house`() {
        val w = world()
        val correct = w.address().copy(address = "75002 Paris")
        val results = listOf(
            w.address(19).copy(address = "95240 Cormeilles-en-Parisis"),
            w.address(6).copy(name = "10 Rue d’Aix", address = "75010 Paris"),
            w.address(4).copy(name = "10 bis Rue de la Paix", address = "75002 Paris"),
            correct,
        )
        assertEquals(correct, CarDestination.resolve("10 rue de la Paix à Paris", results))
        assertEquals(null, CarDestination.resolve("12 rue de la Paix à Paris", results))
        assertEquals(null, CarDestination.resolve("10", results))
    }

    @Test fun `asking for a stop without guidance or a walking route cannot start car navigation`() {
        val w = world()
        w.location.lastKnown = w.fixAtPoint(0)
        val (session, _) = w.session(navigate("geo:48.85,2.32?intent=add_a_stop"))
        assertEquals(CarRequest.FAILED, w.deps.carScreen.request.value)
        session.onNewIntent(navigate("geo:48.85,2.32?mode=w"))
        w.idle()
        assertEquals(CarRequest.UNSUPPORTED, w.deps.carScreen.request.value)
        assertTrue(w.routeRequests.isEmpty())
    }

    // --- « Navigue vers » ---

    @Test fun `a navigate request with coordinates starts guidance and shows the guidance screen`() {
        val w = world()
        w.location.lastKnown = w.fixAtPoint(0)
        w.session(navigate("geo:0,0?q=48.85,2.32(Rue d'Essai)"))
        assertTrue(w.navigation.state.value is NavigationState.Guiding)
        assertEquals("Rue d'Essai", w.guidance.destinationName)
        assertEquals(48.85, w.routeRequests.first().destination.lat, 1e-9)
        assertEquals(2.32, w.routeRequests.first().destination.lon, 1e-9)
        assertTrue(w.screens.top is CarGuidanceScreen)
        assertEquals(1, w.nav.navigationStartedCount)
    }

    @Test fun `a navigate request with an address opens the search with the text, on creation and on a new intent`() {
        val w = world()
        val (session, _) = w.session(navigate("geo:0,0?q=gare+de+Lyon"))
        assertEquals(Lifecycle.State.STARTED, w.screens.top.lifecycle.currentState)
        assertTrue(w.screens.top is CarSearchScreen)
        assertEquals(listOf("gare de Lyon"), w.searches)
        assertTrue(w.navigation.state.value is NavigationState.Idle)
        session.onNewIntent(navigate("geo:0,0?q=Bellecour"))
        w.idle()
        assertTrue(w.screens.top is CarSearchScreen)
        assertEquals(listOf("gare de Lyon", "Bellecour"), w.searches)
        assertEquals(listOf(CarHomeScreen::class, CarSearchScreen::class, CarSearchScreen::class), w.screens.screensPushed.map { it::class })
    }

    @Test fun `an oversized or unreadable navigate request does nothing, an oversized text is cut before the search`() {
        val w = world()
        w.location.lastKnown = w.fixAtPoint(0)
        val (session, _) = w.session(navigate("geo:48.85,2.32?z=" + "1".repeat(CarNavigateIntent.MAX_URI)))
        session.onNewIntent(navigate("geo:0,0"))
        session.onNewIntent(Intent(CarContext.ACTION_NAVIGATE))
        session.onNewIntent(Intent(Intent.ACTION_VIEW, Uri.parse("geo:48.85,2.32")))
        w.idle()
        assertTrue(w.screens.top is CarHomeScreen)
        assertTrue(w.navigation.state.value is NavigationState.Idle)
        assertTrue(w.routeRequests.isEmpty())
        session.onNewIntent(navigate("geo:0,0?q=" + "a".repeat(CarNavigateIntent.MAX_TEXT + 300)))
        w.idle()
        assertEquals(listOf("a".repeat(CarNavigateIntent.MAX_TEXT)), w.searches)
    }

    // --- navigationStarted / navigationEnded ---

    @Test fun `navigation started and ended stay balanced through arrival, stop, restart and the end of the session`() {
        val w = world()
        val (_, controller) = w.session()
        w.startGuidance()
        assertEquals(1 to 0, w.nav.navigationStartedCount to w.nav.navigationEndedCount)
        // Changement d'itinéraire pendant le guidage : même navigation.
        w.startGuidance()
        assertEquals(1 to 0, w.nav.navigationStartedCount to w.nav.navigationEndedCount)
        w.emit(w.fixAtPoint(w.route.geometry.lastIndex))
        assertEquals(NavigationState.Arrived(w.route), w.navigation.state.value)
        assertEquals(1 to 1, w.nav.navigationStartedCount to w.nav.navigationEndedCount)
        assertTrue(w.screens.top is CarGuidanceScreen)
        w.guidance.stop()
        w.idle()
        assertEquals(1 to 1, w.nav.navigationStartedCount to w.nav.navigationEndedCount)
        assertTrue(w.screens.top is CarHomeScreen)
        // Le véhicule est reparti du départ (la dernière position connue, rejouée au nouveau guidage, n'est plus l'arrivée).
        w.emit(w.fixAtPoint(0))
        w.startGuidance()
        assertTrue(w.navigation.state.value is NavigationState.Guiding)
        assertEquals(2 to 1, w.nav.navigationStartedCount to w.nav.navigationEndedCount)
        w.moveTo(controller, Lifecycle.State.DESTROYED)
        assertEquals(2 to 2, w.nav.navigationStartedCount to w.nav.navigationEndedCount)
    }

    @Test fun `the host asking to stop navigation stops the guidance`() {
        val w = world()
        w.session()
        w.startGuidance()
        w.nav.navigationManagerCallback!!.onStopNavigation()
        w.idle()
        assertTrue(w.navigation.state.value is NavigationState.Idle)
        assertEquals(1 to 1, w.nav.navigationStartedCount to w.nav.navigationEndedCount)
    }

    // --- Service ---

    private fun service(debuggable: Boolean): RoadlyCarAppService {
        val app = RuntimeEnvironment.getApplication()
        app.applicationInfo.flags = if (debuggable) app.applicationInfo.flags or ApplicationInfo.FLAG_DEBUGGABLE
        else app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE.inv()
        // Contexte attaché sans `onCreate` : l'injection Hilt (application de test non Hilt) n'est pas sollicitée.
        return RoadlyCarAppService().also {
            ReflectionHelpers.callInstanceMethod<Any?>(ContextWrapper::class.java, it, "attachBaseContext", ClassParameter.from(Context::class.java, app))
        }
    }

    @Test fun `the service creates the Roadly session`() {
        val w = world()
        val service = service(debuggable = true).apply { deps = w.deps }
        assertTrue(service.onCreateSession(SessionInfo.DEFAULT_SESSION_INFO) is RoadlyCarSession)
    }

    @Test fun `only a debuggable build accepts every host`() {
        assertSame(HostValidator.ALLOW_ALL_HOSTS_VALIDATOR, service(debuggable = true).createHostValidator())
        val release = service(debuggable = false).createHostValidator()
        assertNotSame(HostValidator.ALLOW_ALL_HOSTS_VALIDATOR, release)
        assertTrue(release.allowedHosts.isNotEmpty())
    }
}
