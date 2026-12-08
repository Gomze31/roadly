package fr.roadly.feature.trips

import fr.roadly.core.model.GeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpxRoutePlannerTest {
    /** Trace en dents de scie : 1 point tous les ~110 m vers l'est, un écart nord de ~1,1 km tous les 10 points. */
    private val zigzag = (0..200).map { i -> GeoPoint(45.0 + if (i % 20 == 10) 0.01 else 0.0, 5.0 + i * 0.0014) }

    @Test fun `simplification keeps first and last and the original order`() {
        val out = TrackSimplifier.simplify(zigzag, 9)
        assertEquals(9, out.size)
        assertEquals(zigzag.first(), out.first())
        assertEquals(zigzag.last(), out.last())
        val indices = out.map { zigzag.indexOf(it) }
        assertEquals(indices.sorted(), indices)
        assertEquals(indices.distinct(), indices)
    }

    @Test fun `the most significant shape points are picked first`() {
        // Aller-retour : le point de demi-tour est le plus significatif.
        val outAndBack = (0..50).map { GeoPoint(45.0, 5.0 + it * 0.001) } + (49 downTo 0).map { GeoPoint(45.0, 5.0 + it * 0.001) }
        assertEquals(listOf(outAndBack.first(), GeoPoint(45.0, 5.05), outAndBack.last()), TrackSimplifier.simplify(outAndBack, 3))
        // Escalier : seuls les angles comptent, les points alignés entre deux angles ne sont jamais retenus.
        val corners = listOf(GeoPoint(45.0, 5.0), GeoPoint(45.0, 5.1), GeoPoint(45.1, 5.1), GeoPoint(45.1, 5.2), GeoPoint(45.2, 5.2))
        val stairs = corners.zipWithNext().flatMap { (a, b) -> (0 until 50).map { GeoPoint(a.lat + (b.lat - a.lat) * it / 50, a.lon + (b.lon - a.lon) * it / 50) } } + corners.last()
        assertEquals(corners, TrackSimplifier.simplify(stairs, 9))
        assertEquals(4, TrackSimplifier.simplify(stairs, 4).size)
    }

    @Test fun `a straight track needs no intermediate point`() {
        val straight = (0..1_000).map { GeoPoint(45.0, 5.0 + it * 0.0001) }
        assertEquals(listOf(straight.first(), straight.last()), TrackSimplifier.simplify(straight, 9))
    }

    @Test fun `tiny inputs are returned as they are`() {
        assertEquals(emptyList<GeoPoint>(), TrackSimplifier.simplify(emptyList(), 9))
        assertEquals(listOf(GeoPoint(1.0, 1.0)), TrackSimplifier.simplify(listOf(GeoPoint(1.0, 1.0)), 9))
        assertEquals(listOf(GeoPoint(1.0, 1.0), GeoPoint(2.0, 2.0)), TrackSimplifier.simplify(listOf(GeoPoint(1.0, 1.0), GeoPoint(2.0, 2.0)), 9))
    }

    @Test fun `a large track is simplified to the budget`() {
        val big = (0 until 200_000).map { i -> GeoPoint(45.0 + 0.2 * Math.sin(i / 3_000.0), 5.0 + i * 0.00001) }
        val out = TrackSimplifier.simplify(big, 9)
        assertEquals(9, out.size)
        assertEquals(big.first(), out.first())
        assertEquals(big.last(), out.last())
    }

    @Test fun `plan ends at the last point with at most eight ordered vias starting at the track start`() {
        val plan = GpxRoutePlanner.plan(zigzag, origin = GeoPoint(46.0, 6.0))!!
        assertEquals(zigzag.last(), plan.destination)
        assertEquals(8, plan.vias.size)
        assertEquals(zigzag.first(), plan.vias.first())
        assertTrue(plan.startsAtTrackStart)
        assertTrue(zigzag.last() !in plan.vias)
        val indices = plan.vias.map { zigzag.indexOf(it) }
        assertEquals(indices.sorted(), indices)
    }

    @Test fun `the track start is not a via when the driver is already there`() {
        val plan = GpxRoutePlanner.plan(zigzag, origin = GeoPoint(45.0003, 5.0))!!
        assertEquals(8, plan.vias.size)
        assertTrue(zigzag.first() !in plan.vias)
        assertEquals(false, plan.startsAtTrackStart)
        // Position inconnue : on ne suppose pas être au départ.
        assertEquals(zigzag.first(), GpxRoutePlanner.plan(zigzag, origin = null)!!.vias.first())
    }

    @Test fun `degenerate tracks give a plain destination`() {
        assertNull(GpxRoutePlanner.plan(emptyList(), null))
        val single = GpxRoutePlanner.plan(listOf(GeoPoint(45.0, 5.0)), null)!!
        assertEquals(GeoPoint(45.0, 5.0), single.destination)
        assertTrue(single.vias.isEmpty())
    }
}
