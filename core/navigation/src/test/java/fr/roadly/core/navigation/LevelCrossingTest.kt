package fr.roadly.core.navigation

import fr.roadly.core.common.AppError
import fr.roadly.core.common.DispatcherProvider
import fr.roadly.core.common.Outcome
import fr.roadly.core.data.config.ProviderConfig
import fr.roadly.core.data.config.ProviderConfigRepository
import fr.roadly.core.data.network.ApiClient
import fr.roadly.core.data.repository.AnnouncementTiming
import fr.roadly.core.data.testing.FakeDriveMemoryRepository
import fr.roadly.core.data.testing.FakeUserPreferencesRepository
import fr.roadly.core.location.testing.FakeLocationRepository
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.HazardKind
import fr.roadly.core.model.LocationFix
import fr.roadly.core.model.Route
import fr.roadly.core.model.RoutePreferences
import fr.roadly.core.model.RouteRequest
import fr.roadly.core.navigation.testing.FakeNavigationServiceController
import fr.roadly.core.navigation.testing.FakeSpeechService
import fr.roadly.core.navigation.testing.TestRoutes
import fr.roadly.core.routing.NoScooterRouteAnalyzer
import fr.roadly.core.routing.RouteOption
import fr.roadly.core.routing.RoutingProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList

/** Passages à niveau : même requête Overpass que les ralentisseurs, lecture des deux natures, fusion, annonce unique. */
@OptIn(ExperimentalCoroutinesApi::class)
class LevelCrossingTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val route = TestRoutes.straight()
    private val geometry = RouteGeometry(route.geometry)
    private val total = geometry.totalM

    private fun node(p: GeoPoint, tags: String?) =
        """{"type":"node","id":1,"lat":${p.lat},"lon":${p.lon}${if (tags == null) "" else ""","tags":{$tags}"""}}"""
    private fun body(vararg nodes: String) = """{"elements":[${nodes.joinToString(",")}]}"""

    // ---- Requête et lecture ----

    @Test fun `one query asks bumps on slow ways and level crossings on every way`() {
        val q = SpeedBumpQuery.query(listOf(11L, 33L), listOf(22L))
        assertTrue(q, q.contains("way(id:11,33);node(w)[traffic_calming~"))
        assertTrue(q, q.contains("way(id:11,33,22);node(w)[railway=level_crossing]"))
        assertTrue("les étiquettes sont demandées", q.endsWith("out body;"))
        assertFalse("la traversée piétonne n'est pas demandée", q.contains("railway=crossing") || q.contains("railway~"))
        // Tracé sans voie lente : les passages à niveau seuls, sans liste de voies vide.
        val fastOnly = SpeedBumpQuery.query(emptyList(), listOf(22L))
        assertEquals("[out:json][timeout:25];way(id:22);node(w)[railway=level_crossing];out body;", fastOnly)
    }

    @Test fun `fast ways are kept apart from slow ways in the route profile`() {
        val a = RouteAttributesBuilder.build("r", 400.0, listOf(
            RouteEdge(100.0, 30, null, emptyList(), "FR", wayId = 11), RouteEdge(100.0, 130, null, emptyList(), "FR", wayId = 22),
            RouteEdge(100.0, 110, null, emptyList(), "FR", wayId = 22), RouteEdge(100.0, 50, null, emptyList(), "FR", wayId = 33),
        ))!!
        assertEquals(listOf(11L, 33L), a.slowWayIds)
        assertEquals(listOf(22L), a.fastWayIds)
    }

    @Test fun `the response is read into bumps and level crossings, pedestrian crossings and other nodes dropped`() {
        val p = geometry.pointAt(300.0)
        val nodes = SpeedBumpQuery.parseNodes(json, body(
            node(geometry.pointAt(100.0), """"traffic_calming":"table""""),
            node(geometry.pointAt(200.0), """"railway":"level_crossing","crossing:barrier":"full""""),
            node(p, """"railway":"crossing""""),
            node(p, """"traffic_calming":"choker""""),
            node(p, """"highway":"crossing""""),
            node(geometry.pointAt(400.0), null),
            """{"type":"node","id":9,"lat":"x","lon":2.3,"tags":{"railway":"level_crossing"}}""",
            """{"type":"node","id":9,"lat":95.0,"lon":2.3,"tags":{"railway":"level_crossing"}}""",
            """{"type":"way","id":2}""",
        ))!!
        assertEquals(listOf(geometry.pointAt(100.0), geometry.pointAt(400.0)), nodes.bumps)
        assertEquals(listOf(geometry.pointAt(200.0)), nodes.levelCrossings)
        assertEquals(nodes.bumps, SpeedBumpQuery.parse(json, body(
            node(geometry.pointAt(100.0), """"traffic_calming":"table""""), node(geometry.pointAt(200.0), """"railway":"level_crossing""""), node(geometry.pointAt(400.0), null),
        )))
        assertEquals(null, SpeedBumpQuery.parseNodes(json, "<html>erreur</html>"))
        assertEquals(null, SpeedBumpQuery.parseNodes(json, """{"remark":"runtime error"}"""))
    }

    @Test fun `the two tracks of one level crossing are merged, a second crossing further is kept`() {
        val firstTrack = geometry.pointAt(500.0)
        val secondTrack = geometry.pointAt(512.0)
        val thirdTrack = geometry.pointAt(545.0)
        val other = geometry.pointAt(900.0)
        val parallelStreet = GeoPoint(other.lat + 0.001, other.lon)
        val along = SpeedBumpQuery.along(route.geometry, listOf(other, secondTrack, firstTrack, thirdTrack, parallelStreet, firstTrack), SpeedBumpQuery.CROSSING_MERGE_M)
        assertEquals(2, along.size)
        assertEquals(500.0, along[0], 2.0)
        assertEquals(900.0, along[1], 2.0)
    }

    // ---- Fournisseur : une seule requête pour les deux natures ----

    private class Seen(val body: String)
    private class FakeHttp(var answer: (Seen) -> Pair<Int, String>) {
        val seen = CopyOnWriteArrayList<Seen>()
        val client: OkHttpClient = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val s = Seen(URLDecoder.decode(Buffer().also { request.body?.writeTo(it) }.readUtf8(), "UTF-8"))
            seen += s
            val (code, text) = answer(s)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("fake")
                .body(text.toResponseBody("application/json".toMediaType())).build()
        }.build()
    }
    private val unconfined = object : DispatcherProvider {
        override val io = Dispatchers.Unconfined; override val default = Dispatchers.Unconfined; override val main = Dispatchers.Unconfined
    }
    private fun provider(scope: TestScope, http: FakeHttp) = OverpassSpeedBumpProvider(
        ApiClient(http.client, unconfined),
        object : ProviderConfigRepository {
            override val config = flowOf(ProviderConfig.DEFAULT)
            override suspend fun override(config: ProviderConfig) = Unit
            override suspend fun reset() = Unit
        },
        json, NavigationClock { scope.testScheduler.currentTime },
    )
    private fun attributes(r: Route, slow: List<Long>, fast: List<Long>) =
        RouteAttributes(r.id, total, emptyList(), emptyList(), slowWayIds = slow, fastWayIds = fast)

    @Test fun `bumps and level crossings come from a single request, then from memory`() = runTest {
        val http = FakeHttp { 200 to body(
            node(geometry.pointAt(300.0), """"traffic_calming":"bump""""),
            node(geometry.pointAt(700.0), """"railway":"level_crossing""""),
            node(geometry.pointAt(708.0), """"railway":"level_crossing""""),
            node(geometry.pointAt(900.0), """"railway":"crossing""""),
        ) }
        val p = provider(this, http)
        val points = (p.points(route, attributes(route, listOf(1L, 2L), listOf(3L))) as Outcome.Success).value
        assertEquals(1, points.bumps.size); assertEquals(300.0, points.bumps[0], 2.0)
        assertEquals(1, points.levelCrossings.size); assertEquals(700.0, points.levelCrossings[0], 2.0)
        assertEquals(1, http.seen.size)
        assertTrue(http.seen[0].body, "way(id:1,2);node(w)[traffic_calming~" in http.seen[0].body && "way(id:1,2,3);node(w)[railway=level_crossing]" in http.seen[0].body)
        // Même tracé, puis recalcul sur les mêmes voies : aucune requête de plus, et les ralentisseurs seuls restent lisibles.
        assertEquals(points.bumps, (p.bumps(route, attributes(route, listOf(1L, 2L), listOf(3L))) as Outcome.Success).value)
        val rerouted = route.copy(id = "recalcul")
        assertEquals(points, (p.points(rerouted, attributes(rerouted, listOf(2L), listOf(3L))) as Outcome.Success).value)
        assertEquals(1, http.seen.size)
    }

    @Test fun `a route on fast ways only still asks for its level crossings, without bumps`() = runTest {
        val http = FakeHttp { 200 to body(node(geometry.pointAt(700.0), """"railway":"level_crossing"""")) }
        val p = provider(this, http)
        val points = (p.points(route, attributes(route, emptyList(), listOf(7L, 8L))) as Outcome.Success).value
        assertEquals(emptyList<Double>(), points.bumps)
        assertEquals(1, points.levelCrossings.size)
        assertEquals(1, http.seen.size)
        assertFalse(http.seen[0].body, "traffic_calming" in http.seen[0].body)
        // Un tracé sans aucune voie connue n'envoie rien.
        val empty = route.copy(id = "vide")
        assertEquals(Outcome.Success(RoadPoints()), p.points(empty, attributes(empty, emptyList(), emptyList())))
        assertEquals(1, http.seen.size)
    }

    @Test fun `a failed request gives no crossing at all`() = runTest {
        val http = FakeHttp { 504 to "" }
        val p = provider(this, http)
        assertTrue(p.points(route, attributes(route, listOf(1L), listOf(2L))) is Outcome.Failure)
    }

    // ---- Guidage : Horizon et voix ----

    private val location = FakeLocationRepository()
    private val prefs = FakeUserPreferencesRepository()
    private val speech = FakeSpeechService()
    private val tracker = RouteTracker(route)
    private val option = RouteOption(route, "Le plus rapide", 0L, null, sameAsFastest = false)
    private val crossingAt = total - 250.0

    private fun TestScope.session(points: Outcome<RoadPoints> = Outcome.Success(RoadPoints(levelCrossings = listOf(crossingAt)))): NavigationSession {
        val d = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val io: CoroutineDispatcher = d; override val default: CoroutineDispatcher = d; override val main: CoroutineDispatcher = d
        }
        return NavigationSession(
            location,
            object : RoutingProvider {
                override val id = "fake"
                override suspend fun route(request: RouteRequest): Outcome<List<Route>> = Outcome.Failure(AppError.NoResult)
            },
            object : SpeedLimitProvider { override suspend fun speedLimitKmh(recent: List<LocationFix>): Outcome<Int?> = Outcome.Success(null) },
            speech, prefs, FakeNavigationServiceController(), { testScheduler.currentTime },
            NoopVigilanceZoneProvider(), NoopRainProvider(), NoopTripRecorder(), dispatchers, backgroundScope,
            NoScooterRouteAnalyzer,
            object : RouteAttributesProvider {
                override suspend fun attributes(route: Route): Outcome<RouteAttributes> = Outcome.Success(RouteAttributes(route.id, total, emptyList(), emptyList()))
            },
            FakeDriveMemoryRepository(),
            speedBumps = object : SpeedBumpProvider {
                override suspend fun bumps(route: Route, attributes: RouteAttributes): Outcome<List<Double>> = Outcome.Success(emptyList())
                override suspend fun points(route: Route, attributes: RouteAttributes) = points
            },
        )
    }

    private fun fixAt(along: Double, mps: Float = 15f) = LocationFix(tracker.pointAt(along), 90f, mps, 5f, 0L)
    private fun guiding(s: NavigationSession) = s.state.value as NavigationState.Guiding
    private fun said() = speech.spoken.filter { it.startsWith("Passage à niveau") }

    @Test fun `a level crossing is in the horizon and announced once with its distance`() = runTest {
        val s = session()
        s.start(option, RoutePreferences()); runCurrent()
        // 54 km/h : 8 s = 120 m, porté au minimum de 150 m.
        location.emit(fixAt(crossingAt - 300.0)); runCurrent()
        assertTrue(guiding(s).hazards.any { it.kind == HazardKind.LEVEL_CROSSING && it.startAlongM == crossingAt })
        assertEquals(emptyList<String>(), said())
        location.emit(fixAt(crossingAt - 140.0)); runCurrent()
        // Distance arrondie comme les autres annonces (50 m près).
        assertEquals(listOf("Passage à niveau dans 150 mètres."), said())
        location.emit(fixAt(crossingAt - 100.0)); runCurrent()
        location.emit(fixAt(crossingAt - 50.0)); runCurrent()
        assertEquals(1, said().size)
    }

    @Test fun `the announcement distance follows the speed, 8 seconds ahead and at most 400 m`() = runTest {
        val s = session()
        s.start(option, RoutePreferences()); runCurrent()
        // 144 km/h : 8 s = 320 m.
        location.emit(fixAt(crossingAt - 420.0, mps = 40f)); runCurrent()
        assertEquals(emptyList<String>(), said())
        location.emit(fixAt(crossingAt - 300.0, mps = 40f)); runCurrent()
        assertEquals(listOf("Passage à niveau dans 300 mètres."), said())
    }

    @Test fun `no announcement at 20 km per hour or less`() = runTest {
        val s = session()
        s.start(option, RoutePreferences()); runCurrent()
        for (ahead in listOf(140.0, 120.0, 100.0, 80.0, 60.0)) { location.emit(fixAt(crossingAt - ahead, mps = 5f)); runCurrent() }
        assertEquals(emptyList<String>(), said())
        // Toujours dans l'Horizon : seule la voix dépend de la vitesse.
        assertTrue(guiding(s).hazards.any { it.kind == HazardKind.LEVEL_CROSSING })
    }

    @Test fun `kept in the less talkative voice`() = runTest {
        prefs.brief.value = true
        val s = session()
        s.start(option, RoutePreferences()); runCurrent()
        location.emit(fixAt(crossingAt - 140.0)); runCurrent()
        assertEquals(1, said().size)
    }

    @Test fun `silenced by the road hazard toggle, still in the horizon`() = runTest {
        prefs.roadHazards.value = false
        val s = session()
        s.start(option, RoutePreferences()); runCurrent()
        location.emit(fixAt(crossingAt - 140.0)); runCurrent()
        location.emit(fixAt(crossingAt - 100.0)); runCurrent()
        assertEquals(emptyList<String>(), said())
        assertTrue("l'Horizon ne dépend pas du réglage de la voix", guiding(s).hazards.any { it.kind == HazardKind.LEVEL_CROSSING })
    }

    @Test fun `an unknown answer shows and says nothing`() = runTest {
        val s = session(points = Outcome.Failure(AppError.RateLimited))
        s.start(option, RoutePreferences()); runCurrent()
        location.emit(fixAt(crossingAt - 140.0)); runCurrent()
        assertTrue(guiding(s).hazards.none { it.kind == HazardKind.LEVEL_CROSSING })
        assertEquals(emptyList<String>(), said())
    }

    // ---- « Moment des annonces » lu en direct par le guidage ----

    @Test fun `the guidance reads the announcement timing live`() = runTest {
        val turnAt = geometry.cumulative[route.maneuvers[1].beginShapeIndex]
        fun turnSaid() = speech.spoken.count { it.startsWith("Dans") && "Rue d'Essai" in it }
        prefs.timing.value = AnnouncementTiming.LATER
        val s = session(points = Outcome.Success(RoadPoints()))
        s.start(option, RoutePreferences()); runCurrent()
        // 54 km/h (route) : annonce lointaine à 600 m en « Normal », à 450 m en « Plus tard ».
        location.emit(fixAt(turnAt - 520.0)); runCurrent()
        assertEquals(speech.spoken.joinToString(" | "), 0, turnSaid())
        prefs.timing.value = AnnouncementTiming.NORMAL
        location.emit(fixAt(turnAt - 510.0)); runCurrent()
        assertEquals(speech.spoken.joinToString(" | "), 1, turnSaid())
    }
}
