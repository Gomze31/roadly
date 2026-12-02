package fr.roadly.core.routing

import fr.roadly.core.model.CostEstimate
import fr.roadly.core.model.Route
import fr.roadly.core.model.TripPoint
import fr.roadly.core.model.VehicleProfile

object FuelCostCalculator {
    /** Null si le profil ne permet pas d'estimer (pas de prix saisi ou consommation nulle). Péages : Phase 3, toujours null ici. */
    fun estimate(distanceMeters: Double, profile: VehicleProfile): CostEstimate? {
        val price = profile.fuelPriceEur ?: return null
        if (profile.consumptionPer100 <= 0.0 || price <= 0.0) return null
        val km = distanceMeters / 1000.0
        val fuel = km * profile.consumptionPer100 / 100.0 * price
        return CostEstimate(fuelEur = fuel, tollEur = null, totalEur = fuel, perKmEur = if (km > 0) fuel / km else 0.0)
    }

    /** Coût d'un tracé selon la vitesse de ses tronçons ([FuelSpeedModel]) ; le coût au km reste rapporté à la distance réelle. */
    fun estimate(route: Route, profile: VehicleProfile): CostEstimate? {
        val base = estimate(FuelSpeedModel.equivalentMeters(route, profile.fuel), profile) ?: return null
        val km = route.distanceMeters / 1000.0
        return base.copy(perKmEur = if (km > 0) base.fuelEur / km else 0.0)
    }

    /**
     * Coût d'un trajet roulé, d'après les vitesses réellement enregistrées ([FuelSpeedModel]) : un trajet à 130 km/h ou dans
     * les bouchons coûte plus au kilomètre qu'à 80 km/h. Toujours une estimation, jamais une mesure de consommation.
     */
    fun estimate(points: List<TripPoint>, distanceMeters: Double, profile: VehicleProfile): CostEstimate? {
        val base = estimate(FuelSpeedModel.equivalentMeters(points, distanceMeters, profile.fuel), profile) ?: return null
        val km = distanceMeters / 1000.0
        return base.copy(perKmEur = if (km > 0) base.fuelEur / km else 0.0)
    }
}
