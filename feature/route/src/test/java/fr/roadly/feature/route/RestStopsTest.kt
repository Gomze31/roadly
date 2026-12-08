package fr.roadly.feature.route

import fr.roadly.core.common.AppError
import fr.roadly.core.common.Outcome
import fr.roadly.core.geocoding.NearbyPoiProvider
import fr.roadly.core.geocoding.PoiCategory
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Maneuver
import fr.roadly.core.model.ManeuverType
import fr.roadly.core.model.Place
import fr.roadly.core.model.PlaceKind
import fr.roadly.core.model.Route
import fr.roadly.core.model.RouteCosting
import fr.roadly.core.navigation.RouteGeometry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pause conseillée : aires retenues le long du tracé et choix de celle des deux heures de conduite. */
class RestStopsTest {
    /** ~[km] km plein est (un point par kilomètre) ; tronçons (part du trajet, km/h). */
    private fun route(km: Int, vararg legs: Pair<Double, Double> = arrayOf(1.0 to 100.0)): Route {
        val geometry = (0..km).map { GeoPoint(45.0, 1.0 + it * 0.0127) }
        val total = RouteGeometry(geometry).totalM
        val maneuvers = legs.map { (share, kmh) -> Maneuver(ManeuverType.CONTINUE, "x", null, total * share, total * share / (kmh / 3.6), 0, null) }
        return Route("r", RouteCosting.FASTEST, total, maneuvers.sumOf { it.durationSeconds }, geometry, maneuvers, false, "fake")
    }

    private val long = route(400)                       // 4 h à 100 km/h : les deux heures tombent à mi-parcours
    private val geo = RouteGeometry(long.geometry)
    private val timeline = RouteTimeline(long, geo.totalM)
    private val depart = 1_800_000_000_000L

    /** Aire à [km] du départ, [southM] mètres au sud du tracé (à droite en roulant vers l'est ; négatif = au nord, à gauche). */
    private fun area(id: String, name: String, km: Double, southM: Double = 200.0): Place {
        val on = geo.pointAt(geo.totalM * km / 400.0)
        return Place(id, name, null, GeoPoint(on.lat - southM / 111_320.0, on.lon), PlaceKind.POI, "photon")
    }

    private fun provider(places: List<Place>, calls: MutableList<Pair<PoiCategory, GeoPoint>> = ArrayList(), fail: Boolean = false) = object : NearbyPoiProvider {
        override val id = "fake"
        override suspend fun nearby(category: PoiCategory, near: GeoPoint, limit: Int): Outcome<List<Place>> {
            synchronized(calls) { calls += category to near }
            if (fail) return Outcome.Failure(AppError.Network)
            return Outcome.Success(places.filter { it.point.distanceTo(near) <= category.radiusKm * 1000.0 }.take(limit))
        }
    }

    @Test fun `areas are kept near the route, on the driving side, once, in route order`() {
        val out = RestStops.along(
            listOf(
                area("late", "Aire de Fin", 300.0), area("south", "Aire du Sud", 190.0), area("north", "Aire du Nord", 205.0, southM = -200.0),
                area("far", "Aire Lointaine", 210.0, southM = 3_000.0), area("blank", "  ", 200.0), area("twin", "aire du  sud", 190.5),
                area("south", "Doublon", 150.0), area("b", "Aire B", 215.0, southM = 1_200.0),
                Place("nan", "Faux", null, GeoPoint(Double.NaN, 2.0), PlaceKind.POI, "photon"),
            ),
            geo, timeline, depart,
        )
        assertEquals(listOf("south", "b", "late"), out.map { it.place.id })
        assertEquals(geo.totalM * 190 / 400, out[0].alongM, 50.0)
        assertEquals(200.0, out[0].offsetM, 20.0)
        // 190/400 du trajet (le tracé ne fait pas exactement 400 km) ; projection à quelques dizaines de mètres près.
        assertEquals(long.durationSeconds * 190 / 400, out[0].afterS, 30.0)
        assertEquals(depart + (out[0].afterS * 1000).toLong(), out[0].etaEpochMs)
        assertEquals("Aire du Sud", out[0].name)
    }

    @Test fun `the suggested area is the closest to two hours of driving, the following ones are listed`() {
        val areas = RestStops.along(listOf(area("a", "Aire A", 130.0), area("b", "Aire B", 190.0), area("c", "Aire C", 215.0), area("d", "Aire D", 300.0), area("e", "Aire E", 395.0)), geo, timeline, depart)
        val s = RestStops.suggest(areas, long.durationSeconds)!!
        assertEquals("b", s.suggested.place.id)
        // « Aire E » est à trois minutes de l'arrivée : elle n'est pas proposée.
        assertEquals(listOf("b", "c", "d"), s.next.map { it.place.id })
        // Sans l'aire B, l'aire C (2 h 09) l'emporte sur l'aire A (1 h 18).
        assertEquals("c", RestStops.suggest(areas.filter { it.place.id != "b" }, long.durationSeconds)!!.suggested.place.id)
    }

    @Test fun `nothing is suggested without an area around the two-hour mark`() {
        // 1 h 12 et 2 h 51 de conduite : hors de la fenêtre 1 h 15 – 2 h 45.
        val areas = RestStops.along(listOf(area("early", "Aire Tôt", 120.0), area("late", "Aire Tard", 285.0)), geo, timeline, depart)
        assertEquals(2, areas.size)
        assertNull(RestStops.suggest(areas, long.durationSeconds))
        assertNull(RestStops.suggest(emptyList(), long.durationSeconds))
        // Trajet de 2 h 10 : une aire à 2 h de route est à dix minutes de l'arrivée.
        val short = RestStops.along(listOf(area("b", "Aire B", 200.0)), geo, timeline, depart)
        assertNull(RestStops.suggest(short, 130 * 60.0))
    }

    @Test fun `the two-hour mark follows the speed of each part of the route`() {
        // Premier quart à 50 km/h (2 h), le reste à 150 km/h (2 h).
        val r = route(400, 0.25 to 50.0, 0.75 to 150.0)
        val g = RouteGeometry(r.geometry)
        val t = RouteTimeline(r, g.totalM)
        val half = r.durationSeconds / 2
        assertEquals(2 * 3600.0, half, 30.0)
        assertEquals(g.totalM * 0.25, t.alongAt(half), 1.0)
        assertEquals(half * 1.25, t.secondsAt(g.totalM * 0.4375), 1.0)
        assertEquals(0.0, t.secondsAt(-10.0), 0.0)
        assertEquals(r.durationSeconds, t.secondsAt(1e9), 1e-6)
        // Sans manœuvres : vitesse moyenne du trajet.
        val bare = RouteTimeline(r.copy(maneuvers = emptyList()), g.totalM)
        assertEquals(g.totalM / 2, bare.alongAt(half), 1.0)
    }

    @Test fun `the search asks for rest areas along the route, in a bounded number of requests`() = runTest {
        val calls = ArrayList<Pair<PoiCategory, GeoPoint>>()
        val places = listOf(area("a", "Aire A", 60.0), area("b", "Aire B", 190.0), area("c", "Aire C", 330.0))
        val s = RestStops.find(provider(places, calls), long, depart)!!
        assertEquals("b", s.suggested.place.id)
        assertEquals(listOf("b", "c"), s.next.map { it.place.id })
        assertTrue(calls.all { it.first == PoiCategory.REST_AREA })
        assertEquals(7, calls.size)   // de 1 h 15 de conduite à l'arrivée, un cercle tous les 40 km
        assertTrue(RestStops.samplePoints(RouteGeometry(route(1500).geometry), RouteTimeline(route(1500))).size <= RestStops.MAX_SAMPLES)
    }

    @Test fun `no search for a trip of two hours or less, and no suggestion when the source fails`() = runTest {
        val calls = ArrayList<Pair<PoiCategory, GeoPoint>>()
        val places = listOf(area("b", "Aire B", 190.0))
        assertNull(RestStops.find(provider(places, calls), route(199), depart))   // un peu moins de 2 h
        assertTrue(calls.isEmpty())
        assertNull(RestStops.find(provider(places, fail = true), long, depart))
        val throwing = object : NearbyPoiProvider {
            override val id = "boom"
            override suspend fun nearby(category: PoiCategory, near: GeoPoint, limit: Int): Outcome<List<Place>> = throw IllegalStateException("boom")
        }
        assertNull(RestStops.find(throwing, long, depart))
    }
}
