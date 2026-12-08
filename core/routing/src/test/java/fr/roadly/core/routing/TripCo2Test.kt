package fr.roadly.core.routing

import fr.roadly.core.model.FuelType
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Route
import fr.roadly.core.model.RouteCosting
import fr.roadly.core.model.VehicleProfile
import fr.roadly.core.model.VehicleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TripCo2Test {
    /** 100 km sans manœuvres exploitables : la distance réelle sert de base (facteur de vitesse 1). */
    private val route = Route("r", RouteCosting.FASTEST, 100_000.0, 3_600.0, listOf(GeoPoint(43.0, 1.0), GeoPoint(43.9, 1.0)), emptyList(), false, "test")
    private fun car(fuel: FuelType, per100: Double = 6.0) = VehicleProfile(VehicleType.SEDAN, fuel, per100, null)

    @Test fun `litres come from the entered consumption, even without a fuel price`() {
        assertEquals(6.0, TripCo2.litres(route, car(FuelType.SP95))!!, 1e-9)
    }

    @Test fun `diesel uses 3,07 kg per litre and petrol 2,71`() {
        assertEquals(6.0 * 3.07, TripCo2.kg(route, car(FuelType.DIESEL))!!, 1e-9)
        for (f in listOf(FuelType.SP95, FuelType.SP98, FuelType.E10)) assertEquals(f.name, 6.0 * 2.71, TripCo2.kg(route, car(f))!!, 1e-9)
    }

    @Test fun `no figure for E85, LPG or electric vehicles`() {
        for (f in listOf(FuelType.E85, FuelType.LPG, FuelType.ELECTRIC)) assertNull(f.name, TripCo2.kg(route, car(f)))
    }

    @Test fun `no figure without a vehicle or without a consumption`() {
        assertNull(TripCo2.kg(route, null))
        assertNull(TripCo2.kg(route, car(FuelType.DIESEL, per100 = 0.0)))
        assertNull(TripCo2.kg(route, car(FuelType.DIESEL, per100 = Double.NaN)))
        assertNull(TripCo2.kg(null, FuelType.DIESEL))
    }

    @Test fun `grams under one kilogram, kilograms with one decimal and a French comma above`() {
        assertEquals("≈ 850 g CO₂", TripCo2.format(0.85))
        assertEquals("≈ 999 g CO₂", TripCo2.format(0.9994))
        assertEquals("≈ 1,0 kg CO₂", TripCo2.format(0.9996))
        assertEquals("≈ 12,4 kg CO₂", TripCo2.format(12.44))
        assertEquals("≈ 16,3 kg CO₂", TripCo2.format(6.0 * 2.71))
    }
}
