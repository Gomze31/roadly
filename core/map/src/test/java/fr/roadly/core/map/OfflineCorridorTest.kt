package fr.roadly.core.map

import fr.roadly.core.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineCorridorTest {
    /** Diagonale Toulouse → Lille, ~790 km à vol d'oiseau, un point tous les ~400 m. */
    private val diagonal = (0..2_000).map { i -> GeoPoint(43.60 + (50.63 - 43.60) * i / 2_000, 1.44 + (3.06 - 1.44) * i / 2_000) }

    private fun inside(p: GeoPoint, ring: List<GeoPoint>) =
        p.lat >= ring.minOf { it.lat } && p.lat <= ring.maxOf { it.lat } && p.lon >= ring.minOf { it.lon } && p.lon <= ring.maxOf { it.lon }

    @Test fun `the corridor covers every point of the route with its margin`() {
        val quads = OfflineCorridor.quads(diagonal)
        assertTrue(quads.isNotEmpty())
        assertTrue("chaque point du tracé est dans un segment du corridor", diagonal.all { p -> quads.any { inside(p, it) } })
        // Anneau fermé de quatre coins ; un coin est à 500 m de l'axe et 500 m au-delà du bout : ~707 m de l'extrémité.
        val first = quads.first()
        assertEquals(5, first.size)
        assertEquals(first.first(), first.last())
        assertEquals(707.0, first[0].distanceTo(diagonal.first()), 30.0)
    }

    @Test fun `a long route is sampled to a bounded number of segments`() {
        val sampled = OfflineCorridor.sample(diagonal)
        assertEquals(diagonal.first(), sampled.first())
        assertEquals(diagonal.last(), sampled.last())
        assertTrue("au plus ~1 500 segments, obtenu ${sampled.size}", sampled.size <= OfflineCorridor.MAX_SEGMENTS + 2)
        // Trajet court : pas de 250 m, donc bien plus fin que le tracé d'origine ne l'exige.
        val short = (0..100).map { i -> GeoPoint(43.60 + 0.0001 * i, 1.44) }
        assertTrue(OfflineCorridor.sample(short).size < short.size)
    }

    @Test fun `the corridor needs far fewer tiles than the bounding rectangle`() {
        val quads = OfflineCorridor.quads(diagonal)
        val corridor = OfflineCorridor.tiles(quads, 14)
        val rectangle = OfflineCorridor.tiles(listOf(listOf(GeoPoint(43.60, 1.44), GeoPoint(50.63, 1.44), GeoPoint(50.63, 3.06), GeoPoint(43.60, 3.06), GeoPoint(43.60, 1.44))), 14)
        assertTrue("corridor $corridor tuiles, rectangle $rectangle", corridor * 20 < rectangle)
        // Zoom plus bas : moins de tuiles, jamais zéro.
        assertTrue(OfflineCorridor.tiles(quads, 10) < corridor)
        assertTrue(OfflineCorridor.tiles(quads, 6) >= 1)
    }

    @Test fun `tile indices follow the web mercator scheme`() {
        assertEquals(0, OfflineCorridor.tileX(-180.0, 3))
        assertEquals(4, OfflineCorridor.tileX(0.0, 3))
        assertEquals(7, OfflineCorridor.tileX(180.0, 3))
        assertEquals(4, OfflineCorridor.tileY(0.0, 3))
        assertEquals(0, OfflineCorridor.tileY(89.0, 3))
        assertEquals(7, OfflineCorridor.tileY(-89.0, 3))
    }

    @Test fun `the plan keeps zoom 14 when the budget allows, lowers it otherwise, and refuses beyond`() {
        val full = OfflineCorridor.plan(diagonal)
        assertNotNull(full)
        assertEquals(OfflineCorridor.MIN_ZOOM, full!!.minZoom)
        assertEquals(OfflineCorridor.MAX_ZOOM, full.maxZoom)
        assertTrue("${full.tiles} tuiles", full.tiles in 1..OfflineCorridor.TILE_BUDGET)

        val tight = OfflineCorridor.plan(diagonal, budget = full.tiles - 1)
        assertNotNull(tight)
        assertTrue(tight!!.maxZoom < OfflineCorridor.MAX_ZOOM)
        assertTrue(tight.tiles < full.tiles)

        assertNull("même au zoom plancher, trop de tuiles", OfflineCorridor.plan(diagonal, budget = 10))
    }

    @Test fun `no corridor without a route`() {
        assertTrue(OfflineCorridor.quads(emptyList()).isEmpty())
        assertTrue(OfflineCorridor.quads(listOf(GeoPoint(43.6, 1.44))).isEmpty())
        assertNull(OfflineCorridor.plan(listOf(GeoPoint(43.6, 1.44))))
        // Deux points confondus : pas de segment à élargir.
        assertNull(OfflineCorridor.plan(listOf(GeoPoint(43.6, 1.44), GeoPoint(43.6, 1.44))))
    }
}
