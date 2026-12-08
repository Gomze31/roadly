package fr.roadly.core.routing

import fr.roadly.core.common.DispatcherProvider
import fr.roadly.core.common.Outcome
import fr.roadly.core.data.config.ProviderConfig
import fr.roadly.core.data.config.ProviderConfigRepository
import fr.roadly.core.data.network.ApiClient
import fr.roadly.core.model.FuelType
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.LightVehicle
import fr.roadly.core.model.Maneuver
import fr.roadly.core.model.ManeuverType
import fr.roadly.core.model.Route
import fr.roadly.core.model.RouteCosting
import fr.roadly.core.model.RoutePreferences
import fr.roadly.core.model.RouteRequest
import fr.roadly.core.model.ScooterRouteGoal
import fr.roadly.core.model.ScooterRouteRequest
import fr.roadly.core.model.VehicleProfile
import fr.roadly.core.model.VehicleType
import fr.roadly.core.scooter.regulation.LegalStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BicycleRoutingTest {
    private val server = MockWebServer()
    private val json = Json { ignoreUnknownKeys = true }
    private lateinit var api: ApiClient
    private lateinit var config: ProviderConfigRepository
    private val origin = GeoPoint(48.8566, 2.3522)
    private val dest = GeoPoint(48.8738, 2.2950)
    private val prefs = ScooterRouteRequest.BICYCLE_DEFAULT_PREFERENCES
    private fun fixture() = javaClass.classLoader!!.getResource("fixtures/valhalla_route.json")!!.readText()

    @Before fun setUp() {
        server.start()
        val d = object : DispatcherProvider { override val io = Dispatchers.Unconfined; override val default = Dispatchers.Unconfined; override val main = Dispatchers.Unconfined }
        val base = server.url("/").toString().trimEnd('/')
        config = object : ProviderConfigRepository {
            override val config = flowOf(ProviderConfig.DEFAULT.copy(valhallaBaseUrl = base, overpassBaseUrl = base))
            override suspend fun override(config: ProviderConfig) = Unit
            override suspend fun reset() = Unit
        }
        api = ApiClient(OkHttpClient(), d)
    }
    @After fun tearDown() = server.shutdown()

    @Test fun `a bicycle request sends the bicycle costing and never a car preference`() = runTest {
        server.enqueue(MockResponse().setBody(fixture()))
        val truck = VehicleProfile(VehicleType.TRUCK, FuelType.DIESEL, 28.0, null)
        val req = RouteRequest(
            origin, dest, costing = RouteCosting.FASTEST, vehicle = truck,
            preferences = RoutePreferences(avoidTolls = true, avoidHighways = true, avoidFerries = true, avoidTunnels = true, avoidUnpaved = true),
            scooter = ScooterRouteRequest.bicycle(prefs, ScooterRouteGoal.SAFEST),
        )
        val route = (ValhallaRoutingProvider(api, config, json).route(req) as Outcome.Success).value.single()
        val body = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("bicycle", body["costing"]!!.jsonPrimitive.content)
        val options = body["costing_options"]!!.jsonObject
        assertEquals(setOf("bicycle"), options.keys)
        val bike = options["bicycle"]!!.jsonObject
        assertEquals("Hybrid", bike["bicycle_type"]!!.jsonPrimitive.content)
        assertEquals(18.0, bike["cycling_speed"]!!.jsonPrimitive.content.toDouble(), 1e-9)
        assertTrue(bike["use_roads"]!!.jsonPrimitive.content.toDouble() <= 0.1)
        assertEquals(0.4, bike["avoid_bad_surfaces"]!!.jsonPrimitive.content.toDouble(), 1e-9)
        // Aucune préférence ni option automobile (péage, autoroute, bac, tunnel, non revêtu, gabarit, voies).
        assertEquals(setOf("bicycle_type", "cycling_speed", "use_roads", "use_hills", "avoid_bad_surfaces"), bike.keys)
        assertNull(body["turn_lanes"])
        assertNull(body["alternates"])
        assertEquals("30", body["elevation_interval"]!!.jsonPrimitive.content)
        assertEquals("fr-FR", body["language"]!!.jsonPrimitive.content)
        assertEquals(ScooterRouteGoal.SAFEST, route.scooterGoal)
    }

    @Test fun `the lane analysis of a bicycle route uses the bicycle costing and the bicycle rules`() = runTest {
        // Route hors agglomération à 80 km/h : interdite en trottinette, ouverte aux vélos.
        server.enqueue(MockResponse().setBody("""{"edges":[{"length":0.5,"use":"road","cycle_lane":"none","road_class":"secondary","speed_limit":80,"way_id":12}],"admins":[{"country_code":"FR"}]}"""))
        server.enqueue(MockResponse().setBody("""{"elements":[{"type":"way","id":12,"tags":{"highway":"secondary","maxspeed":"80","source:maxspeed":"FR:rural"}}]}"""))
        val route = Route("r", RouteCosting.FASTEST, 500.0, 100.0, listOf(origin, GeoPoint(48.8590, 2.3500), dest), emptyList(), false, "valhalla")
        val a = (ValhallaScooterRouteAnalyzer(api, config, json).analyze(route, ScooterRouteRequest.bicycle(prefs), withOsmTags = true) as Outcome.Success).value
        val trace = json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("bicycle", trace["costing"]!!.jsonPrimitive.content)
        assertEquals("Hybrid", trace["costing_options"]!!.jsonObject["bicycle"]!!.jsonObject["bicycle_type"]!!.jsonPrimitive.content)
        assertEquals(LegalStatus.ALLOWED, a.segments.single().legal.status)
        assertFalse(a.hasBlockingPortion)
        assertEquals("France (vélo)", a.regulationName)
    }

    @Test fun `bicycle options carry no range estimate and keep the vehicle on every request`() = runTest {
        val requests = mutableListOf<RouteRequest>()
        val routing = object : RoutingProvider {
            override val id = "fake"
            override suspend fun route(request: RouteRequest): Outcome<List<Route>> {
                requests += request
                val n = 2 + (request.scooter?.goal?.ordinal ?: 0)
                val pts = (0..n).map { GeoPoint(43.6, 1.44 + it * 0.001) }
                return Outcome.Success(listOf(Route("${request.scooter?.goal}", request.costing, 1000.0 + n, 240.0, pts,
                    listOf(Maneuver(ManeuverType.DEPART, "Départ", null, 0.0, 0.0, 0, null), Maneuver(ManeuverType.ARRIVE, "Arrivée", null, 0.0, 0.0, n, null)), false, "fake")))
            }
        }
        val request = ScooterRouteRequest.bicycle(prefs)
        val options = (ScooterRouteOptionsUseCase(routing, NoScooterRouteAnalyzer)(
            // Une batterie fournie par erreur ne doit produire aucune autonomie à vélo.
            ScooterRouteOptionsUseCase.Params(origin, dest, request.profile, prefs, 0L, batteryPct = 80.0, temperatureC = 5.0, vehicle = LightVehicle.BICYCLE),
        ) as Outcome.Success).value
        assertEquals(3, options.size)
        assertTrue(requests.all { it.scooter?.vehicle == LightVehicle.BICYCLE && it.vehicle == null })
        for (o in options) {
            val info = o.scooter!!
            assertEquals(LightVehicle.BICYCLE, info.vehicle)
            assertSame(ScooterRouteOptionsUseCase.NO_RANGE, info.range)
            assertNull(info.range.arrivalBatteryPct)
            assertTrue(info.range.assumptions.isEmpty())
            assertNull(o.cost)
        }
    }
}
