package fr.roadly.core.navigation

import fr.roadly.core.navigation.DrivingCoach.Advice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrivingCoachTest {
    private val min = 60_000L

    @Test fun `only confirmed drops are announced`() {
        val c = DrivingCoach()
        var t = 0L
        fun tick(limit: Int?) = c.update(t.also { t += 1_000 }, limit, 50.0).filterIsInstance<Advice.LimitDropped>()
        assertTrue(tick(90).isEmpty())
        assertTrue(tick(90).isEmpty()) // première limitation connue : rien
        assertTrue(tick(70).isEmpty()) // pas encore confirmée
        assertEquals(listOf(Advice.LimitDropped(70)), tick(70))
        assertTrue(tick(70).isEmpty()) // une seule fois
        assertTrue(tick(90).isEmpty())
        assertTrue(tick(90).isEmpty()) // hausse : silence
        assertTrue(tick(50).isEmpty())
        assertTrue(tick(90).isEmpty()) // 50 fugace (une position) : ignoré
        assertTrue(tick(null).isEmpty())
        assertTrue(tick(null).isEmpty()) // inconnue : rien
        assertTrue(tick(80).isEmpty())
        assertEquals(listOf(Advice.LimitDropped(80)), tick(80))
    }

    @Test fun `a drop on the route is announced ahead, once, and not repeated on entry`() {
        val c = DrivingCoach()
        var t = 0L
        fun tick(limit: Int?) = c.update(t.also { t += 1_000 }, limit, 90.0).filterIsInstance<Advice.LimitDropped>()
        tick(90); tick(90)
        // 90 km/h : préavis de 8 s = 200 m. À 500 m, trop tôt.
        assertNull(c.limitAhead(t, 90, SpeedLimitChange(70, 500.0), alongM = 1_000.0, speedKmh = 90.0))
        assertEquals(DrivingCoach.LimitAhead(70, 190.0), c.limitAhead(t, 90, SpeedLimitChange(70, 190.0), alongM = 1_310.0, speedKmh = 90.0))
        // Même changement, 40 m plus loin : déjà dit.
        assertNull(c.limitAhead(t, 90, SpeedLimitChange(70, 150.0), alongM = 1_350.0, speedKmh = 90.0))
        // Entrée dans la zone : « Limitation 70. » ne redit pas ce qui vient d'être annoncé.
        assertTrue(tick(70).isEmpty())
        assertTrue(tick(70).isEmpty())
        // La baisse suivante, non annoncée en amont (trop proche), est dite à l'entrée comme avant.
        assertNull(c.limitAhead(t, 70, SpeedLimitChange(50, 30.0), alongM = 2_000.0, speedKmh = 70.0))
        assertTrue(tick(50).isEmpty())
        assertEquals(listOf(Advice.LimitDropped(50)), tick(50))
    }

    @Test fun `nothing is announced ahead for a rise, an unknown limit or a crawl`() {
        val c = DrivingCoach()
        assertNull("hausse", c.limitAhead(0, 50, SpeedLimitChange(70, 100.0), alongM = 0.0, speedKmh = 50.0))
        assertNull("limitation courante inconnue", c.limitAhead(0, null, SpeedLimitChange(50, 100.0), alongM = 0.0, speedKmh = 50.0))
        assertNull("pas de changement devant", c.limitAhead(0, 50, null, alongM = 0.0, speedKmh = 50.0))
        assertNull("vitesse inconnue", c.limitAhead(0, 50, SpeedLimitChange(30, 100.0), alongM = 0.0, speedKmh = null))
        assertNull("au pas", c.limitAhead(0, 50, SpeedLimitChange(30, 100.0), alongM = 0.0, speedKmh = 12.0))
        // En ville à 50 km/h : 8 s = 111 m, relevé au plancher de 150 m.
        assertEquals(DrivingCoach.LimitAhead(30, 140.0), c.limitAhead(0, 50, SpeedLimitChange(30, 140.0), alongM = 0.0, speedKmh = 50.0))
    }

    @Test fun `a stale advance notice does not silence a later drop`() {
        val c = DrivingCoach()
        var t = 0L
        fun tick(limit: Int?) = c.update(t.also { t += 1_000 }, limit, 90.0).filterIsInstance<Advice.LimitDropped>()
        tick(90); tick(90)
        assertEquals(DrivingCoach.LimitAhead(70, 190.0), c.limitAhead(t, 90, SpeedLimitChange(70, 190.0), alongM = 0.0, speedKmh = 90.0))
        // Recalcul : la zone à 70 n'est jamais atteinte. Cinq minutes plus tard, une autre baisse à 70 est dite à l'entrée.
        t += 5 * min
        assertTrue(tick(70).isEmpty())
        assertEquals(listOf(Advice.LimitDropped(70)), tick(70))
    }

    @Test fun `break after two hours, then every thirty minutes, reset by a real stop`() {
        val c = DrivingCoach()
        fun breaks(now: Long, speed: Double) = c.update(now, null, speed).count { it == Advice.TakeABreak }
        assertEquals(0, breaks(0, 90.0))
        assertEquals(0, breaks(119 * min, 90.0))
        assertEquals(1, breaks(120 * min, 90.0))
        assertEquals(0, breaks(121 * min, 90.0))
        assertEquals(1, breaks(150 * min, 90.0))
        // Feu rouge de 2 min : le compteur continue.
        assertEquals(0, breaks(151 * min, 0.0))
        assertEquals(0, breaks(153 * min, 90.0))
        assertEquals(1, breaks(180 * min, 90.0))
        // Vraie pause de 20 min : nouveau départ.
        assertEquals(0, breaks(181 * min, 0.0))
        assertEquals(0, breaks(201 * min, 0.0))
        assertEquals(0, breaks(202 * min, 90.0))
        assertEquals(0, breaks(321 * min, 90.0))
        assertEquals(1, breaks(322 * min, 90.0))
    }
}
