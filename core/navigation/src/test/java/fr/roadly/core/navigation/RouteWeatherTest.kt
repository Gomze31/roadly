package fr.roadly.core.navigation

import fr.roadly.core.common.DispatcherProvider
import fr.roadly.core.data.network.ApiClient
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Route
import fr.roadly.core.model.RouteCosting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class RouteWeatherTest {
    @Test fun crosswindUsesTheRoadDirection() {
        val w = HourlyWeather(10.0, 0.0, weatherCode = 0, windKmh = 45.0, windFrom = 90.0)
        val a = RouteWeatherSample(fr.roadly.core.model.GeoPoint(43.0,1.0),0.0,0.0,1000L,0.0)
        val report = RouteWeather.report(listOf(a,a.copy(course = 90.0)),listOf(w,w))!!
        assertEquals(45, report.points.first().crosswind)
        assertEquals(0, report.points.last().crosswind)
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val server = MockWebServer()
    /** 2027-01-15 08:00 UTC, heure pleine : première échéance du jeu d'essai. */
    private val t0 = 1_800_000_000_000L
    private val hour = 3_600_000L
    private fun fixture() = javaClass.classLoader!!.getResource("fixtures/open_meteo_route_weather.json")!!.readText()

    /** Plein nord, quatre tronçons égaux : les parts 25 / 50 / 75 % tombent sur les sommets. 200 km en 4 h. */
    private val long = Route(
        "long", RouteCosting.FASTEST, 200_000.0, 14_400.0,
        listOf(GeoPoint(43.0, 1.23456), GeoPoint(43.5, 1.23456), GeoPoint(44.0, 1.23456), GeoPoint(44.5, 1.23456), GeoPoint(45.0, 1.23456)),
        emptyList(), false, "test",
    )
    private val short = long.copy(id = "short", distanceMeters = 12_000.0, durationSeconds = 1_200.0, geometry = listOf(GeoPoint(43.0, 1.0), GeoPoint(43.1, 1.0)))

    @After fun tearDown() { runCatching { server.shutdown() } }

    // ── Échantillonnage et heures de passage ──

    @Test fun `a long route is sampled at start, quarters and arrival`() {
        val s = RouteWeather.samples(long, t0)
        assertEquals(listOf(0.0, 0.25, 0.5, 0.75, 1.0), s.map { it.fraction })
        assertEquals(listOf(0.0, 50_000.0, 100_000.0, 150_000.0, 200_000.0), s.map { it.alongM })
        assertEquals(listOf(43.0, 43.5, 44.0, 44.5, 45.0), s.map { Math.round(it.point.lat * 1000) / 1000.0 })
    }

    @Test fun `a route under 30 km only asks for start and arrival`() {
        assertEquals(listOf(0.0, 1.0), RouteWeather.samples(short, t0).map { it.fraction })
        assertEquals(listOf(0.0, 1.0), RouteWeather.fractions(29_999.0))
        assertEquals(5, RouteWeather.fractions(30_000.0).size)
    }

    @Test fun `an unusable route gives no sample`() {
        assertTrue(RouteWeather.samples(long.copy(geometry = listOf(GeoPoint(43.0, 1.0))), t0).isEmpty())
        assertTrue(RouteWeather.samples(long.copy(durationSeconds = Double.NaN), t0).isEmpty())
    }

    @Test fun `passing time is departure plus the share of the duration`() {
        assertEquals(listOf(t0, t0 + hour, t0 + 2 * hour, t0 + 3 * hour, t0 + 4 * hour), RouteWeather.samples(long, t0).map { it.passingEpochMs })
        assertEquals(t0 + 600_000L, RouteWeather.passingTime(t0, 1_200.0, 0.5))
        assertEquals(t0, RouteWeather.passingTime(t0, -5.0, 0.5))
    }

    @Test fun `the forecast hour is the nearest full hour`() {
        assertEquals(t0 / 1000, RouteWeather.forecastHourEpochS(t0 + 29 * 60_000L))
        assertEquals(t0 / 1000 + 3600, RouteWeather.forecastHourEpochS(t0 + 30 * 60_000L))
    }

    // ── Aléas ──

    private fun fromFixture(): RouteWeatherReport {
        val samples = RouteWeather.samples(long, t0)
        val locations = RouteWeather.parse(fixture(), json)!!
        assertEquals(5, locations.size)
        return RouteWeather.report(samples, samples.mapIndexed { i, s -> locations[i][RouteWeather.forecastHourEpochS(s.passingEpochMs)] })!!
    }

    @Test fun `hazards are classified from the fixture at each passing hour`() {
        val p = fromFixture().points
        assertEquals(emptyList<WeatherHazard>(), p[0].hazards)
        assertEquals(listOf(WeatherHazard.RAIN), p[1].hazards)
        assertEquals("0,5 °C avec précipitations et neige", listOf(WeatherHazard.ICE, WeatherHazard.SNOW), p[2].hazards)
        assertEquals("code 45, visibilité 250 m, rafales 75 km/h", listOf(WeatherHazard.FOG, WeatherHazard.STRONG_GUSTS), p[3].hazards)
        assertEquals("code 95 et 5 mm/h", listOf(WeatherHazard.STORM, WeatherHazard.HEAVY_RAIN), p[4].hazards)
        assertEquals(6.4, p[4].weather.temperatureC!!, 1e-9)
    }

    @Test fun `thresholds are explicit`() {
        fun w(t: Double = 10.0, p: Double = 0.0, snow: Double = 0.0, code: Int = 0, gusts: Double = 10.0, vis: Double = 10_000.0) =
            RouteWeather.hazards(HourlyWeather(t, p, snow, code, gusts, vis))
        assertEquals(emptyList<WeatherHazard>(), w(p = 0.49))
        assertEquals(listOf(WeatherHazard.RAIN), w(p = 0.5))
        assertEquals(listOf(WeatherHazard.RAIN), w(p = 3.99))
        assertEquals(listOf(WeatherHazard.HEAVY_RAIN), w(p = 4.0))
        assertEquals(listOf(WeatherHazard.SNOW), w(t = 2.0, p = 1.0, snow = 0.1))
        assertEquals(listOf(WeatherHazard.ICE, WeatherHazard.RAIN), w(t = 1.0, p = 0.6))
        assertEquals(emptyList<WeatherHazard>(), w(t = 1.0, p = 0.0))
        assertEquals(listOf(WeatherHazard.RAIN), w(t = 1.1, p = 0.6))
        for (code in listOf(56, 57, 66, 67)) assertEquals("code $code", listOf(WeatherHazard.ICE), w(t = 3.0, code = code))
        for (code in listOf(45, 48)) assertEquals("code $code", listOf(WeatherHazard.FOG), w(code = code))
        assertEquals(listOf(WeatherHazard.FOG), w(vis = 399.0))
        assertEquals(emptyList<WeatherHazard>(), w(vis = 400.0))
        assertEquals(listOf(WeatherHazard.STRONG_GUSTS), w(gusts = 70.0))
        assertEquals(emptyList<WeatherHazard>(), w(gusts = 69.9))
        for (code in 95..99) assertEquals("code $code", listOf(WeatherHazard.STORM), w(code = code))
        assertEquals("données absentes : aucun aléa déduit", emptyList<WeatherHazard>(), RouteWeather.hazards(HourlyWeather()))
    }

    @Test fun `an unreadable answer or a missing hour gives no report`() {
        assertNull(RouteWeather.parse("<html>", json))
        assertNull(RouteWeather.parse("42", json))
        val samples = RouteWeather.samples(long, t0 + 40 * hour)
        val locations = RouteWeather.parse(fixture(), json)!!
        assertNull("hors des échéances rendues", RouteWeather.report(samples, samples.mapIndexed { i, s -> locations[i][RouteWeather.forecastHourEpochS(s.passingEpochMs)] }))
    }

    @Test fun `out of range values are ignored and a single location is an object`() {
        val one = RouteWeather.parse("""{"hourly":{"time":[1800000000],"temperature_2m":[999],"precipitation":[-1],"weather_code":[3]}}""", json)!!
        val w = one.single().getValue(1_800_000_000L)
        assertNull(w.temperatureC); assertNull(w.precipitationMm); assertEquals(3, w.weatherCode)
        assertTrue(!w.usable)
    }

    // ── Phrase de résumé ──

    private fun point(fraction: Double, t: Double, p: Double = 0.0, snow: Double = 0.0, code: Int = 1, vis: Double = 10_000.0): RouteWeatherPoint {
        val w = HourlyWeather(t, p, snow, code, 10.0, vis)
        return RouteWeatherPoint(240_000.0 * fraction, fraction, t0 + (4 * hour * fraction).toLong(), w, RouteWeather.hazards(w))
    }
    private fun summary(vararg points: RouteWeatherPoint) = RouteWeather.summary(RouteWeatherReport(points.toList()), ZoneOffset.UTC)

    @Test fun `the worst hazard wins and is placed at the arrival when it is forecast there`() {
        assertEquals("Orage à l'arrivée · 6 °C", RouteWeather.summary(fromFixture(), ZoneOffset.UTC))
        assertEquals("Pluie à l'arrivée · 6 °C", summary(point(0.0, 9.0), point(0.5, 8.0, p = 1.0), point(1.0, 6.0, p = 1.0)))
    }

    @Test fun `a worse hazard on the way is placed by hour and distance`() {
        assertEquals("Neige vers 10 h, à 120 km", summary(point(0.0, 9.0), point(0.5, 3.0, p = 1.0, snow = 0.5), point(1.0, 6.0, p = 1.0)))
    }

    @Test fun `start, whole trip and dry sentences`() {
        assertEquals("Brouillard au départ · 4 °C", summary(point(0.0, 4.0, vis = 200.0), point(1.0, 9.0)))
        assertEquals("Pluie sur tout le trajet · 6 °C à l'arrivée", summary(point(0.0, 9.0, p = 0.6), point(1.0, 6.0, p = 2.0)))
        assertEquals("Temps sec sur le trajet · 14 °C à l'arrivée", summary(point(0.0, 11.0), point(1.0, 14.2)))
        assertEquals("Pluie faible par endroits · 14 °C à l'arrivée", summary(point(0.0, 11.0, p = 0.3), point(1.0, 14.2)))
    }

    @Test fun `temperatures, hours, conditions and place hints read in French`() {
        assertEquals("−3 °C", RouteWeather.temperature(-3.4))
        assertEquals("0 °C", RouteWeather.temperature(-0.4))
        assertEquals("15 h", RouteWeather.aroundHour(t0 + 7 * hour + 20 * 60_000L, ZoneOffset.UTC))
        val p = fromFixture().points
        assertEquals(listOf("Départ", "à 50 km", "à 100 km", "à 150 km", "Arrivée"), p.map { RouteWeather.placeHint(it) })
        assertEquals("Couvert", RouteWeather.condition(p[0]))
        assertEquals("Verglas possible · Neige", RouteWeather.condition(p[2]))
    }

    // ── Requête ──

    private fun provider(now: Long): OpenMeteoRouteWeatherProvider {
        val dispatchers = object : DispatcherProvider {
            override val io = Dispatchers.Unconfined; override val default = Dispatchers.Unconfined; override val main = Dispatchers.Unconfined
        }
        return OpenMeteoRouteWeatherProvider(ApiClient(OkHttpClient(), dispatchers), json, { now }, server.url("/v1/forecast").toString())
    }

    @Test fun `one request for all points, coordinates rounded to two decimals, then served from the cache`() = runTest {
        server.start()
        server.enqueue(MockResponse().setBody(fixture()))
        val provider = provider(t0 - 10 * 60_000L)
        val report = provider.along(long, t0)
        assertEquals("Orage à l'arrivée · 6 °C", RouteWeather.summary(report!!, ZoneOffset.UTC))
        val url = server.takeRequest().requestUrl!!
        assertEquals("43.00,43.50,44.00,44.50,45.00", url.queryParameter("latitude"))
        assertEquals("1.23,1.23,1.23,1.23,1.23", url.queryParameter("longitude"))
        assertEquals(OpenMeteoRouteWeatherProvider.HOURLY, url.queryParameter("hourly"))
        assertEquals("unixtime", url.queryParameter("timeformat"))
        assertEquals("1", url.queryParameter("forecast_days"))
        // Même tracé, même heure : aucune nouvelle requête.
        assertNotNull(provider.along(long, t0))
        assertEquals(1, server.requestCount)
    }

    @Test fun `a failure or a wrong number of locations gives nothing`() = runTest {
        server.start()
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(MockResponse().setBody("""[{"hourly":{"time":[1800000000]}}]"""))
        val provider = provider(t0)
        assertNull(provider.along(long, t0))
        assertNull(provider.along(long, t0))
    }

    @Test fun `beyond the model horizon nothing is requested`() = runTest {
        server.start()
        assertNull(provider(t0).along(long, t0 + 20 * 24 * hour))
        assertEquals(0, server.requestCount)
        assertNull(OpenMeteoRouteWeatherProvider.forecastDays(t0, t0 + 16 * 24 * hour))
        assertEquals(16, OpenMeteoRouteWeatherProvider.forecastDays(t0, t0 + 15 * 24 * hour))
        assertEquals("08 h UTC + 16 h = minuit : le lendemain est demandé", 2, OpenMeteoRouteWeatherProvider.forecastDays(t0, t0 + 16 * hour))
        assertNull("trajet déjà terminé", OpenMeteoRouteWeatherProvider.forecastDays(t0, t0 - 2 * hour))
    }
}
