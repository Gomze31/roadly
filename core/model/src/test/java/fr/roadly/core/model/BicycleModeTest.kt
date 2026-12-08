package fr.roadly.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BicycleModeTest {
    @Test fun everyModeIncludingBicycleIsOffered() {
        assertTrue(TravelMode.entries.all { it.available })
        assertTrue(TravelMode.BICYCLE.available)
    }

    @Test fun bicycleNeverUsesAMotorVehicleNorAFuelCost() {
        val car = VehicleProfile(VehicleType.SUV, FuelType.DIESEL, 6.5, 1.8)
        assertNull(TravelMode.BICYCLE.motorVehicle(car))
        val trip = Trip(0, 0, 1, "x", 1000.0, 300, 20.0, null, true, emptyList(), TravelMode.BICYCLE)
        assertFalse(trip.expectsFuelCost)
    }

    @Test fun bicycleRequestCarriesNoScooterCharacteristic() {
        val r = ScooterRouteRequest.bicycle(ScooterRouteRequest.BICYCLE_DEFAULT_PREFERENCES, ScooterRouteGoal.COMFORT)
        assertEquals(LightVehicle.BICYCLE, r.vehicle)
        assertEquals(ScooterRouteGoal.COMFORT, r.goal)
        assertNull(r.profile.batteryWh)
        assertNull(r.profile.claimedRangeKm)
        assertNull(r.profile.maxGradePct)
        assertEquals(0L, r.profile.id)
    }

    @Test fun scooterRequestsStayScooterByDefault() {
        val r = ScooterRouteRequest(ElectricScooterProfile(name = "x"), ScooterRoutePreferences())
        assertEquals(LightVehicle.ELECTRIC_SCOOTER, r.vehicle)
    }

    @Test fun bicycleDefaultsPreferCyclewaysWithoutTheSmallWheelRestrictions() {
        val p = ScooterRouteRequest.BICYCLE_DEFAULT_PREFERENCES
        assertTrue(p.preferCycleways && p.avoidBusyRoads)
        assertFalse(p.avoidUnpaved || p.avoidRoughSurfaces || p.avoidSteepHills)
    }
}
