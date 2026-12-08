package fr.roadly.feature.home

import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.RouteCosting
import fr.roadly.core.model.RoutePreferences
import fr.roadly.core.model.TravelMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TravelTimePolicyTest {
    private val origin = GeoPoint(48.85, 2.35)
    private val home = GeoPoint(48.90, 2.35) // ≈ 5,6 km
    private val settings = TravelSettings()
    private val key = TravelTimePolicy.key(home, settings)
    private val min = 60_000L
    private val time = TravelTime(1_080.0, 12_000.0)

    /** [meters] plus au nord (1° de latitude ≈ 111 km). */
    private fun north(p: GeoPoint, meters: Double) = GeoPoint(p.lat + meters / 111_195.0, p.lon)
    private fun attempt(at: Long = 0L, from: GeoPoint = origin, result: TravelTime? = time) = TravelAttempt(key, from, at, result)

    @Test fun `first request is allowed`() {
        assertTrue(TravelTimePolicy.shouldRequest(null, key, origin, home, 0L, guiding = false))
    }

    @Test fun `never while guiding`() {
        assertFalse(TravelTimePolicy.shouldRequest(null, key, origin, home, 0L, guiding = true))
        assertFalse(TravelTimePolicy.shouldRequest(attempt(), key, north(origin, 2_000.0), home, 60 * min, guiding = true))
    }

    @Test fun `never for a place within 500 m`() {
        assertFalse(TravelTimePolicy.shouldRequest(null, key, north(home, -400.0), home, 0L, guiding = false))
        assertTrue(TravelTimePolicy.shouldRequest(null, key, north(home, -600.0), home, 0L, guiding = false))
    }

    @Test fun `time gate - nothing before ten minutes even after moving`() {
        val moved = north(origin, 1_000.0)
        assertFalse(TravelTimePolicy.shouldRequest(attempt(), key, moved, home, 9 * min, guiding = false))
        assertTrue(TravelTimePolicy.shouldRequest(attempt(), key, moved, home, 10 * min, guiding = false))
    }

    @Test fun `distance gate - nothing before 500 m even after a long time`() {
        assertFalse(TravelTimePolicy.shouldRequest(attempt(), key, north(origin, 400.0), home, 60 * min, guiding = false))
        assertTrue(TravelTimePolicy.shouldRequest(attempt(), key, north(origin, 600.0), home, 60 * min, guiding = false))
    }

    @Test fun `a failed attempt consumes the budget like a success`() {
        assertFalse(TravelTimePolicy.shouldRequest(attempt(result = null), key, north(origin, 1_000.0), home, 5 * min, guiding = false))
    }

    @Test fun `another destination or other settings is another question`() {
        val moved = GeoPoint(48.91, 2.35)
        assertTrue(TravelTimePolicy.shouldRequest(attempt(), TravelTimePolicy.key(moved, settings), origin, moved, 1 * min, guiding = false))
        val noTolls = settings.copy(preferences = RoutePreferences(avoidTolls = true))
        assertNotEquals(key, TravelTimePolicy.key(home, noTolls))
        assertTrue(TravelTimePolicy.shouldRequest(attempt(), TravelTimePolicy.key(home, noTolls), origin, home, 1 * min, guiding = false))
        assertNull("l'ancienne valeur ne répond plus à la question", TravelTimePolicy.shown(attempt(), TravelTimePolicy.key(home, noTolls), origin, home))
    }

    @Test fun `shown value - same question, still near where it was computed`() {
        assertEquals(time, TravelTimePolicy.shown(attempt(), key, north(origin, 1_500.0), home))
        assertNull(TravelTimePolicy.shown(attempt(), key, north(origin, 2_500.0), home))
        assertNull(TravelTimePolicy.shown(attempt(result = null), key, origin, home))
        assertNull(TravelTimePolicy.shown(null, key, origin, home))
        assertNull("sur place : rien", TravelTimePolicy.shown(attempt(from = north(home, -300.0)), key, north(home, -300.0), home))
    }

    @Test fun `request follows the travel mode`() {
        val prefs = RoutePreferences(avoidTolls = true)
        val car = TravelTimePolicy.request(origin, home, settings.copy(preferences = prefs), 5L)!!
        assertEquals(RouteCosting.FASTEST, car.costing)
        assertEquals(prefs, car.preferences)
        assertEquals(0, car.alternatives)
        assertNull(car.scooter)
        val moto = TravelTimePolicy.request(origin, home, settings.copy(mode = TravelMode.MOTORCYCLE), 5L)!!
        assertEquals(fr.roadly.core.model.VehicleType.MOTORCYCLE, moto.vehicle?.type)
        val bike = TravelTimePolicy.request(origin, home, settings.copy(mode = TravelMode.BICYCLE), 5L)!!
        assertEquals(fr.roadly.core.model.LightVehicle.BICYCLE, bike.scooter?.vehicle)
        assertNull("trottinette : rien plutôt qu'une durée fausse", TravelTimePolicy.request(origin, home, settings.copy(mode = TravelMode.ELECTRIC_SCOOTER), 5L))
    }
}
