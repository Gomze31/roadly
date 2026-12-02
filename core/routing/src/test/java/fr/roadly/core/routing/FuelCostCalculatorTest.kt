package fr.roadly.core.routing

import fr.roadly.core.model.FuelType
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.TripPoint
import fr.roadly.core.model.VehicleProfile
import fr.roadly.core.model.VehicleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FuelCostCalculatorTest {
    @Test fun `100 km at 6 L per 100 and 1,80 euro gives 10,80`() {
        val c = FuelCostCalculator.estimate(100_000.0, VehicleProfile(VehicleType.SEDAN, FuelType.SP95, 6.0, 1.80))!!
        assertEquals(10.80, c.fuelEur, 0.001); assertEquals(10.80, c.totalEur, 0.001); assertEquals(0.108, c.perKmEur, 0.0001); assertNull(c.tollEur)
    }
    private val sedan = VehicleProfile(VehicleType.SEDAN, FuelType.SP95, 6.0, 1.80)

    /** Tracé rectiligne vers le nord, un point tous les [stepM] mètres, roulé à [kmh]. */
    private fun track(kmh: Double, lengthM: Double, stepM: Double = 100.0): List<TripPoint> {
        val n = (lengthM / stepM).toInt()
        return (0..n).map { i -> TripPoint((i * stepM / (kmh / 3.6) * 1000).toLong(), GeoPoint(43.0 + i * stepM / 111_320.0, 1.0), kmh) }
    }

    @Test fun `a recorded trip costs more on the motorway at 130 than at 80, and more again in town traffic`() {
        val flat = FuelCostCalculator.estimate(100_000.0, sedan)!!.fuelEur
        val at80 = FuelCostCalculator.estimate(track(80.0, 100_000.0), 100_000.0, sedan)!!
        val at130 = FuelCostCalculator.estimate(track(130.0, 100_000.0), 100_000.0, sedan)!!
        val at20 = FuelCostCalculator.estimate(track(20.0, 10_000.0), 10_000.0, sedan)!!
        assertEquals("80 km/h : facteur 0,95", flat * 0.95, at80.fuelEur, flat * 0.01)
        assertEquals("130 km/h : facteur 1,30", flat * 1.30, at130.fuelEur, flat * 0.01)
        assertEquals("20 km/h : facteur 1,45, sur 10 km", flat / 10 * 1.45, at20.fuelEur, flat * 0.002)
        // Le coût au km reste rapporté à la distance réellement parcourue.
        assertEquals(at130.fuelEur / 100.0, at130.perKmEur, 1e-9)
    }

    @Test fun `without a usable track the recorded trip falls back to the plain distance`() {
        val flat = FuelCostCalculator.estimate(50_000.0, sedan)!!.fuelEur
        assertEquals(flat, FuelCostCalculator.estimate(emptyList(), 50_000.0, sedan)!!.fuelEur, 1e-9)
        assertEquals("un seul point", flat, FuelCostCalculator.estimate(track(90.0, 0.0), 50_000.0, sedan)!!.fuelEur, 1e-9)
        // Tracé qui couvre moins de la moitié du trajet (reprise après une coupure) : pas d'extrapolation.
        assertEquals(flat, FuelCostCalculator.estimate(track(130.0, 10_000.0), 50_000.0, sedan)!!.fuelEur, 1e-9)
        assertNull(FuelCostCalculator.estimate(track(90.0, 10_000.0), 10_000.0, sedan.copy(fuelPriceEur = null)))
    }

    @Test fun `a GPS jump is ignored instead of being priced as a 900 km per hour stretch`() {
        val steady = track(90.0, 20_000.0)
        // Un point aberrant à 5 km de là, une seconde plus tard, puis retour sur le tracé.
        val jumped = steady.take(100) + TripPoint(steady[99].tMs + 1_000, GeoPoint(43.5, 1.0), null) + steady.drop(100)
        val clean = FuelCostCalculator.estimate(steady, 20_000.0, sedan)!!.fuelEur
        assertEquals(clean, FuelCostCalculator.estimate(jumped, 20_000.0, sedan)!!.fuelEur, clean * 0.02)
    }

    @Test fun `no price gives null`() = assertNull(FuelCostCalculator.estimate(1000.0, VehicleProfile(VehicleType.SEDAN, FuelType.DIESEL, 5.0, null)))
    @Test fun `zero consumption gives null`() = assertNull(FuelCostCalculator.estimate(1000.0, VehicleProfile(VehicleType.SEDAN, FuelType.DIESEL, 0.0, 1.7)))
}
