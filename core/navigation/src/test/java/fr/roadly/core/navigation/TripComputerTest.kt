package fr.roadly.core.navigation

import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.LocationFix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripComputerTest {
    /** Trace synthétique plein nord : chaque appel avance de `speed × dt` et donne le fix d'arrivée. */
    private class Track(private val computer: TripComputer = TripComputer()) {
        var tMs = 1_000_000L
        var lat = 45.0
        var stats = TripStats()

        fun fix(
            speedMps: Double?, dtMs: Long = 1_000L, accuracyM: Float = 5f, altitudeM: Double? = null, verticalAccuracyM: Float? = null,
            speedAccuracyMps: Float? = 0.5f, moveMps: Double = speedMps ?: 0.0, jumpM: Double = 0.0,
        ): TripStats {
            tMs += dtMs
            lat += (moveMps * dtMs / 1000.0 + jumpM) / METERS_PER_DEGREE
            stats = computer.update(
                LocationFix(GeoPoint(lat, 2.0), 0f, speedMps?.toFloat(), accuracyM, tMs, tMs, altitudeM, verticalAccuracyM, speedAccuracyMps),
            )
            return stats
        }

        fun cruise(speedMps: Double, seconds: Int, altitudeM: (Int) -> Double? = { null }) {
            repeat(seconds) { fix(speedMps, altitudeM = altitudeM(it)) }
        }
    }

    @Test
    fun `distance, temps de roulage, temps d'arret et moyenne sur une trace synthetique`() {
        val t = Track()
        t.fix(0.0)
        t.cruise(20.0, 100)
        t.cruise(0.0, 30)
        t.cruise(10.0, 50)
        val s = t.stats
        assertEquals(2_500.0, s.distanceM, 2.0)
        assertEquals(150_000L, s.movingMs)
        assertEquals(30_000L, s.stoppedMs)
        assertEquals(180_000L, s.durationMs)
        assertEquals(60.0, s.averageMovingKmh!!, 0.1)
        assertEquals(72.0, s.maxSpeedKmh!!, 0.01)
        assertEquals(1, s.stops)
    }

    @Test
    fun `sous 3 km h le temps est a l'arret et le bruit de position ne fait pas de distance`() {
        val t = Track()
        t.fix(0.0)
        repeat(60) { t.fix(0.5, moveMps = if (it % 2 == 0) 2.0 else -2.0) }
        assertEquals(0.0, t.stats.distanceM, 0.0)
        assertEquals(0L, t.stats.movingMs)
        assertEquals(60_000L, t.stats.stoppedMs)
        assertNull(t.stats.averageMovingKmh)
        assertEquals(0, t.stats.stops)
    }

    @Test
    fun `l'arret final et un arret de moins de dix secondes ne sont pas comptes`() {
        val t = Track()
        t.fix(0.0)
        t.cruise(10.0, 20)
        t.cruise(0.0, 5)
        t.cruise(10.0, 20)
        t.cruise(0.0, 60)
        assertEquals(0, t.stats.stops)
        t.cruise(10.0, 5)
        assertEquals(1, t.stats.stops)
    }

    @Test
    fun `un fix imprecis est ignore et son temps revient au fix suivant`() {
        val t = Track()
        t.fix(20.0)
        t.cruise(20.0, 10)
        val before = t.stats
        // Position décalée de 400 m et vitesse folle, mais précision de 80 m : rien ne bouge.
        assertEquals(before, t.fix(70.0, accuracyM = 80f, moveMps = 20.0, jumpM = 400.0))
        t.fix(20.0, jumpM = -400.0)
        assertEquals(240.0, t.stats.distanceM, 1.0)
        assertEquals(12_000L, t.stats.movingMs)
        assertEquals(72.0, t.stats.maxSpeedKmh!!, 0.01)
    }

    @Test
    fun `un saut de position impossible ne compte ni distance ni vitesse`() {
        val t = Track()
        t.fix(20.0)
        t.cruise(20.0, 10)
        t.fix(20.0, jumpM = 5_000.0)
        assertEquals(200.0, t.stats.distanceM, 1.0)
        t.fix(20.0, jumpM = -5_000.0)
        t.cruise(20.0, 8)
        assertEquals(400.0, t.stats.distanceM, 1.0)
        assertEquals(20_000L, t.stats.movingMs)
    }

    @Test
    fun `apres trois sauts de suite on repart du fix courant sans compter la distance du saut`() {
        val t = Track()
        t.fix(20.0)
        t.cruise(20.0, 5)
        t.fix(20.0, jumpM = 50_000.0)
        t.cruise(20.0, 2)
        // Troisième fix « impossible » : nouvelle ancre, temps compté, distance non.
        assertEquals(100.0, t.stats.distanceM, 1.0)
        assertEquals(8_000L, t.stats.movingMs)
        t.cruise(20.0, 5)
        assertEquals(200.0, t.stats.distanceM, 1.0)
    }

    @Test
    fun `la vitesse maximale ignore une pointe isolee et une vitesse de precision mediocre`() {
        val t = Track()
        t.fix(20.0)
        t.cruise(20.0, 10)
        t.fix(60.0, moveMps = 20.0)
        t.cruise(20.0, 5)
        assertEquals(72.0, t.stats.maxSpeedKmh!!, 0.01)
        t.fix(24.0, moveMps = 20.0, speedAccuracyMps = 4f)
        assertEquals(72.0, t.stats.maxSpeedKmh!!, 0.01)
        // Accélération réaliste : retenue.
        t.fix(22.0)
        t.fix(24.0)
        assertEquals(86.4, t.stats.maxSpeedKmh!!, 0.01)
    }

    @Test
    fun `la vitesse maximale reste inconnue sans deux vitesses coherentes`() {
        val t = Track()
        assertNull(t.fix(30.0).maxSpeedKmh)
        assertNull(t.fix(null, moveMps = 30.0).maxSpeedKmh)
        assertEquals(30.0, t.stats.distanceM, 0.5)
    }

    @Test
    fun `l'altitude n'est donnee que si le fix la fournit avec une precision verticale de 15 m au plus`() {
        val t = Track()
        assertNull(t.fix(10.0).altitudeM)
        assertEquals(312.0, t.fix(10.0, altitudeM = 312.0, verticalAccuracyM = 15f).altitudeM!!, 0.0)
        assertNull(t.fix(10.0, altitudeM = 340.0, verticalAccuracyM = 15.5f).altitudeM)
        // Précision verticale non fournie : l'altitude du fix est donnée telle quelle.
        assertEquals(315.0, t.fix(10.0, altitudeM = 315.0).altitudeM!!, 0.0)
        assertNull(t.fix(10.0, altitudeM = Double.NaN).altitudeM)
    }

    @Test
    fun `le denivele positif ignore le bruit sous cinq metres`() {
        val t = Track()
        t.fix(10.0)
        assertNull(t.stats.elevationGainM)
        t.cruise(10.0, 300) { 200.0 + if (it % 2 == 0) 2.0 else -2.0 }
        assertEquals(0.0, t.stats.elevationGainM!!, 0.0)
    }

    @Test
    fun `le denivele positif suit une montee puis ne compte pas la descente`() {
        val t = Track()
        t.fix(10.0)
        t.cruise(10.0, 20) { 200.0 }
        t.cruise(10.0, 100) { 200.0 + (it + 1) }
        t.cruise(10.0, 40) { 300.0 }
        // L'hystérésis peut laisser jusqu'à 5 m non comptés en fin de montée.
        assertEquals(97.5, t.stats.elevationGainM!!, 3.0)
        val top = t.stats.elevationGainM!!
        t.cruise(10.0, 100) { 300.0 - (it + 1) }
        assertEquals(top, t.stats.elevationGainM!!, 0.0)
        t.cruise(10.0, 40) { 200.0 }
        // Remontée de 4 m seulement : sous l'hystérésis.
        t.cruise(10.0, 40) { 204.0 }
        assertEquals(top, t.stats.elevationGainM!!, 0.0)
        t.cruise(10.0, 40) { 215.0 }
        assertEquals(top + 12.5, t.stats.elevationGainM!!, 3.0)
    }

    @Test
    fun `l'altitude a l'arret ne fait pas de denivele`() {
        val t = Track()
        t.fix(10.0)
        t.cruise(10.0, 10) { 100.0 }
        t.cruise(0.0, 120) { 100.0 + it }
        assertEquals(0.0, t.stats.elevationGainM!!, 0.0)
    }

    @Test
    fun `un freinage a moins 3 m s2 tenu une seconde compte une fois`() {
        val t = Track()
        t.fix(20.0)
        t.cruise(20.0, 5)
        t.fix(17.0)
        assertEquals(1, t.stats.harshBrakings)
        t.fix(14.0)
        t.fix(11.0)
        assertEquals(1, t.stats.harshBrakings)
        t.cruise(11.0, 3)
        t.fix(7.5)
        assertEquals(2, t.stats.harshBrakings)
        assertEquals(0, t.stats.harshAccelerations)
    }

    @Test
    fun `un freinage a moins 2,9 m s2 n'est pas compte`() {
        val t = Track()
        t.fix(20.0)
        repeat(5) { t.fix(20.0 - 2.9 * (it + 1)) }
        assertEquals(0, t.stats.harshBrakings)
    }

    @Test
    fun `une acceleration a 2,5 m s2 est comptee, a 2,4 non`() {
        val soft = Track()
        soft.fix(5.0)
        repeat(4) { soft.fix(5.0 + 2.4 * (it + 1)) }
        assertEquals(0, soft.stats.harshAccelerations)
        val hard = Track()
        hard.fix(5.0)
        repeat(4) { hard.fix(5.0 + 2.5 * (it + 1)) }
        assertEquals(1, hard.stats.harshAccelerations)
        assertEquals(0, hard.stats.harshBrakings)
    }

    @Test
    fun `un freinage de moins d'une seconde n'est pas compte`() {
        val t = Track()
        t.fix(20.0)
        t.fix(20.0, dtMs = 500L)
        t.fix(18.0, dtMs = 500L)
        t.fix(18.0, dtMs = 500L)
        assertEquals(0, t.stats.harshBrakings)
        t.fix(16.0, dtMs = 500L)
        t.fix(14.0, dtMs = 500L)
        assertEquals(1, t.stats.harshBrakings)
    }

    @Test
    fun `sans un fix par seconde ou avec une vitesse douteuse rien n'est compte ni mesure`() {
        val slow = Track()
        slow.fix(30.0)
        repeat(4) { slow.fix(30.0 - 7.0 * (it + 1), dtMs = 2_000L) }
        assertEquals(0, slow.stats.harshBrakings)
        assertEquals(0L, slow.stats.harshObservedMs)
        val doubtful = Track()
        doubtful.fix(30.0, speedAccuracyMps = 3f)
        repeat(4) { doubtful.fix(30.0 - 4.0 * (it + 1), speedAccuracyMps = 3f) }
        assertEquals(0, doubtful.stats.harshBrakings)
        assertEquals(0L, doubtful.stats.harshObservedMs)
        assertFalse(doubtful.stats.harshMeasured)
    }

    @Test
    fun `une vitesse aberrante n'est pas un freinage`() {
        val t = Track()
        t.fix(25.0)
        t.cruise(25.0, 3)
        t.fix(0.0, moveMps = 25.0)
        t.fix(25.0)
        assertEquals(0, t.stats.harshBrakings)
        assertEquals(0, t.stats.harshAccelerations)
    }

    @Test
    fun `le taux pour 100 km n'est donne que sur dix kilometres mesures`() {
        val t = Track()
        t.fix(25.0)
        t.cruise(25.0, 100)
        t.fix(22.0)
        assertEquals(1, t.stats.harshBrakings)
        assertTrue(t.stats.harshMeasured)
        assertNull(t.stats.harshPer100Km)
        t.cruise(22.0, 400)
        val rate = t.stats.harshPer100Km
        assertNotNull(rate)
        assertEquals(100_000.0 / t.stats.distanceM, rate!!, 1e-9)
    }

    private companion object {
        /** Même rayon terrestre que `GeoPoint.distanceTo`. */
        const val METERS_PER_DEGREE = 6_371_000.0 * Math.PI / 180.0
    }
}
