package fr.roadly.feature.search

import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Place
import fr.roadly.core.model.PlaceKind
import fr.roadly.core.navigation.RouteGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlongRouteTest {
    // Tracé plein est d'environ 20 km à la latitude de Toulouse (1° de longitude ≈ 80,6 km) ; 0,009° de latitude ≈ 1 km.
    private val route = listOf(GeoPoint(43.6, 1.40), GeoPoint(43.6, 1.52), GeoPoint(43.6, 1.65))
    private val geo = RouteGeometry(route)
    private fun place(id: String, alongKm: Double, northKm: Double) =
        Place(id, "Lieu $id", null, geo.pointAt(alongKm * 1000).let { GeoPoint(it.lat + northKm * 0.009, it.lon) }, PlaceKind.POI, "photon")

    @Test fun `keeps places ahead and near the route, in route order, without duplicates`() {
        val places = listOf(
            place("far", 10.0, 0.1), place("near", 5.0, 0.5), place("behind", 1.0, 0.0), place("off", 12.0, -2.2),
            place("far", 10.0, 0.1), place("edge", 15.0, -1.4),
        )
        val ahead = AlongRoute.ahead(route, fromAlongM = 2_000.0, places = places)
        assertEquals(listOf("near", "far", "edge"), ahead.map { it.place.id })
        assertEquals(3_000.0, ahead[0].aheadM, 50.0)
        assertEquals(500.0, ahead[0].offsetM, 30.0)
        assertEquals(2 * ahead[0].offsetM, ahead[0].detourM, 1e-9)
        assertEquals(8_000.0, ahead[1].aheadM, 50.0)
    }

    @Test fun `range and offset bounds apply, and a route without geometry gives nothing`() {
        val places = listOf(place("a", 5.0, 0.5), place("b", 15.0, 0.2))
        assertEquals(listOf("a"), AlongRoute.ahead(route, 2_000.0, places, rangeM = 6_000.0).map { it.place.id })
        assertEquals(listOf("b"), AlongRoute.ahead(route, 2_000.0, places, maxOffsetM = 300.0).map { it.place.id })
        assertEquals(emptyList<PlaceAhead>(), AlongRoute.ahead(listOf(route.first()), 0.0, places))
        assertEquals(emptyList<GeoPoint>(), AlongRoute.samples(listOf(route.first()), 0.0))
    }

    @Test fun `sample circles cover the whole corridor of the remaining route`() {
        val from = 2_000.0
        val samples = AlongRoute.samples(route, from)
        assertTrue("au plus dix requêtes", samples.size in 1..10)
        var along = from
        while (along <= geo.totalM) {
            for (side in listOf(-1.5, 1.5)) {
                val p = geo.pointAt(along).let { GeoPoint(it.lat + side * 0.009, it.lon) }
                assertTrue("couvert à ${along.toInt()} m", samples.any { it.distanceTo(p) <= AlongRoute.SAMPLE_RADIUS_KM * 1000.0 })
            }
            along += 250.0
        }
    }

    @Test fun `a long route is sampled on the next kilometres only, a short one at least once`() {
        val long = listOf(GeoPoint(43.6, 1.40), GeoPoint(43.6, 4.40))
        val samples = AlongRoute.samples(long, 10_000.0)
        assertEquals((AlongRoute.RANGE_M / AlongRoute.SAMPLE_STEP_M).toInt(), samples.size)
        assertTrue(samples.all { RouteGeometry(long).project(it)!!.alongM <= 10_000.0 + AlongRoute.RANGE_M })
        assertEquals(1, AlongRoute.samples(route, geo.totalM - 500.0).size)
    }
}
