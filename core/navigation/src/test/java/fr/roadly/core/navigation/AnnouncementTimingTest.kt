package fr.roadly.core.navigation

import fr.roadly.core.data.repository.AnnouncementTiming
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.RouteProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Réglage « Moment des annonces » : seuils par valeur et par classe de vitesse, ordre des paliers, valeur par défaut inchangée. */
class AnnouncementTimingTest {
    private val maneuvers = ParisRoute.route().maneuvers
    private fun progress(dist: Double) = RouteProgress("paris", 0, 0.0, 0.0, 1, dist, 1000.0, 100.0, GeoPoint(48.85, 2.35), null, false)
    private fun tier(d: Double, kmh: Double?, timing: AnnouncementTiming, scooter: Boolean = false) =
        AnnouncementPolicy.next(progress(d), maneuvers, kmh, emptySet(), scooter = scooter, timing = timing)?.tier

    @Test fun `normal keeps the original thresholds of every speed band`() {
        assertEquals(AnnouncementPolicy.Thresholds(40.0, 80.0, 300.0), AnnouncementPolicy.thresholds(null))
        assertEquals(AnnouncementPolicy.Thresholds(40.0, 80.0, 300.0), AnnouncementPolicy.thresholds(30.0))
        assertEquals(AnnouncementPolicy.Thresholds(4 * 70 / 3.6, 150.0, 600.0), AnnouncementPolicy.thresholds(70.0))
        assertEquals(AnnouncementPolicy.Thresholds(4 * 130 / 3.6, 300.0, 2000.0), AnnouncementPolicy.thresholds(130.0))
        assertEquals(AnnouncementPolicy.Thresholds(20.0, 80.0, 200.0), AnnouncementPolicy.thresholds(20.0, scooter = true))
        // La valeur par défaut du paramètre est « Normal ».
        assertEquals(AnnouncementPolicy.thresholds(70.0, timing = AnnouncementTiming.NORMAL), AnnouncementPolicy.thresholds(70.0))
    }

    @Test fun `earlier multiplies every threshold by 1,3`() {
        val city = AnnouncementPolicy.thresholds(30.0, timing = AnnouncementTiming.EARLIER)
        assertEquals(52.0, city.nowM, 1e-9); assertEquals(104.0, city.nearM, 1e-9); assertEquals(390.0, city.farM, 1e-9)
        val road = AnnouncementPolicy.thresholds(70.0, timing = AnnouncementTiming.EARLIER)
        assertEquals(1.3 * 4 * 70 / 3.6, road.nowM, 1e-9); assertEquals(195.0, road.nearM, 1e-9); assertEquals(780.0, road.farM, 1e-9)
        val highway = AnnouncementPolicy.thresholds(130.0, timing = AnnouncementTiming.EARLIER)
        assertEquals(1.3 * 4 * 130 / 3.6, highway.nowM, 1e-9); assertEquals(390.0, highway.nearM, 1e-9); assertEquals(2600.0, highway.farM, 1e-9)
    }

    @Test fun `later multiplies by 0,75 but now never drops below its floor`() {
        val city = AnnouncementPolicy.thresholds(30.0, timing = AnnouncementTiming.LATER)
        assertEquals("plancher de 40 m", 40.0, city.nowM, 1e-9); assertEquals(60.0, city.nearM, 1e-9); assertEquals(225.0, city.farM, 1e-9)
        val road = AnnouncementPolicy.thresholds(70.0, timing = AnnouncementTiming.LATER)
        assertEquals(0.75 * 4 * 70 / 3.6, road.nowM, 1e-9); assertEquals(112.5, road.nearM, 1e-9); assertEquals(450.0, road.farM, 1e-9)
        val highway = AnnouncementPolicy.thresholds(130.0, timing = AnnouncementTiming.LATER)
        assertEquals(0.75 * 4 * 130 / 3.6, highway.nowM, 1e-9); assertEquals(225.0, highway.nearM, 1e-9); assertEquals(1500.0, highway.farM, 1e-9)
        // Trottinette : le seuil fixe de 20 m est son plancher.
        val scooter = AnnouncementPolicy.thresholds(20.0, scooter = true, timing = AnnouncementTiming.LATER)
        assertEquals(20.0, scooter.nowM, 1e-9); assertEquals(60.0, scooter.nearM, 1e-9); assertEquals(150.0, scooter.farM, 1e-9)
    }

    @Test fun `tiers stay ordered and now stays at or above the floor at every speed`() {
        for (timing in AnnouncementTiming.entries) for (scooter in listOf(false, true)) for (kmh in listOf<Double?>(null) + (0..250).map { it.toDouble() }) {
            val t = AnnouncementPolicy.thresholds(kmh, scooter, timing)
            val label = "$timing, $kmh km/h, trottinette=$scooter : $t"
            assertTrue(label, t.nowM <= t.nearM && t.nearM <= t.farM)
            assertTrue(label, t.nowM >= if (scooter) 20.0 else GuidanceConstants.NOW_MIN_M)
        }
    }

    @Test fun `later is never earlier than normal, earlier never later`() {
        for (kmh in (0..250).map { it.toDouble() }) {
            val normal = AnnouncementPolicy.thresholds(kmh)
            val earlier = AnnouncementPolicy.thresholds(kmh, timing = AnnouncementTiming.EARLIER)
            val later = AnnouncementPolicy.thresholds(kmh, timing = AnnouncementTiming.LATER)
            assertTrue("$kmh", earlier.nowM >= normal.nowM && earlier.nearM >= normal.nearM && earlier.farM >= normal.farM)
            assertTrue("$kmh", later.nowM <= normal.nowM && later.nearM <= normal.nearM && later.farM <= normal.farM)
        }
    }

    @Test fun `the policy applies the setting to the tier it picks`() {
        // Ville, 350 m : hors portée en « Normal » (300 m), annoncé en « Plus tôt » (390 m).
        assertNull(tier(350.0, 30.0, AnnouncementTiming.NORMAL))
        assertEquals(Tier.FAR, tier(350.0, 30.0, AnnouncementTiming.EARLIER))
        // Ville, 250 m : annoncé en « Normal », pas encore en « Plus tard » (225 m).
        assertEquals(Tier.FAR, tier(250.0, 30.0, AnnouncementTiming.NORMAL))
        assertNull(tier(250.0, 30.0, AnnouncementTiming.LATER))
        // Ville, 70 m : « dans 70 mètres » en « Normal », encore le palier lointain en « Plus tard » (60 m).
        assertEquals(Tier.NEAR, tier(70.0, 30.0, AnnouncementTiming.NORMAL))
        assertEquals(Tier.FAR, tier(70.0, 30.0, AnnouncementTiming.LATER))
        // « Maintenant » en ville : 39 m dans les deux cas (plancher), 50 m seulement en « Plus tôt ».
        assertEquals(Tier.NOW, tier(39.0, 30.0, AnnouncementTiming.LATER))
        assertEquals(Tier.NEAR, tier(50.0, 30.0, AnnouncementTiming.NORMAL))
        assertEquals(Tier.NOW, tier(50.0, 30.0, AnnouncementTiming.EARLIER))
    }

    @Test fun `an unknown stored value falls back to normal`() {
        assertEquals(AnnouncementTiming.NORMAL, AnnouncementTiming.fromKey(null))
        assertEquals(AnnouncementTiming.NORMAL, AnnouncementTiming.fromKey("n'importe quoi"))
        for (t in AnnouncementTiming.entries) assertEquals(t, AnnouncementTiming.fromKey(t.key))
        assertEquals(1.0, AnnouncementTiming.NORMAL.factor, 0.0)
    }
}
