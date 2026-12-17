package fr.roadly.feature.navigation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RainLockTest {
    @Test fun `réglage coupé, jamais de verrou`() {
        assertFalse(RainLock.engaged(enabled = false, raining = true, speedKmh = 90.0, wasEngaged = false))
        assertFalse(RainLock.engaged(enabled = false, raining = true, speedKmh = 90.0, wasEngaged = true))
    }

    @Test fun `pas de pluie, ou pluie inconnue, pas de verrou`() {
        assertFalse(RainLock.engaged(enabled = true, raining = false, speedKmh = 50.0, wasEngaged = false))
        assertFalse(RainLock.engaged(enabled = true, raining = null, speedKmh = 50.0, wasEngaged = true))
    }

    @Test fun `à l'arrêt ou vitesse inconnue, l'écran reste libre`() {
        assertFalse(RainLock.engaged(enabled = true, raining = true, speedKmh = 0.0, wasEngaged = false))
        assertFalse(RainLock.engaged(enabled = true, raining = true, speedKmh = null, wasEngaged = true))
    }

    @Test fun `il pleut et on roule, le verrou s'enclenche à 15`() {
        assertFalse(RainLock.engaged(enabled = true, raining = true, speedKmh = 14.9, wasEngaged = false))
        assertTrue(RainLock.engaged(enabled = true, raining = true, speedKmh = 15.0, wasEngaged = false))
    }

    @Test fun `une fois enclenché, il tient jusqu'à 10 pour ne pas clignoter autour de 15`() {
        assertTrue(RainLock.engaged(enabled = true, raining = true, speedKmh = 12.0, wasEngaged = true))
        assertTrue(RainLock.engaged(enabled = true, raining = true, speedKmh = 10.0, wasEngaged = true))
        assertFalse(RainLock.engaged(enabled = true, raining = true, speedKmh = 9.9, wasEngaged = true))
        // Relâché, il ne se réenclenche pas à 12.
        assertFalse(RainLock.engaged(enabled = true, raining = true, speedKmh = 12.0, wasEngaged = false))
    }
}
