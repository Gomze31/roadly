package fr.roadly.feature.navigation

import fr.roadly.core.model.FuelType
import fr.roadly.core.navigation.StationAhead

/** Réutilise une recherche explicite, sans suivi réseau en arrière-plan. */
internal data class StationScan(
    val routeId: String,
    val startM: Double,
    val fuel: FuelType,
    val stations: List<StationAhead>,
    val timeMs: Long,
) {
    fun nearest(route: String?, along: Double, now: Long): Pair<StationAhead, Double>? {
        if (route != routeId || now - timeMs !in 0L..900_000L || along < startM) return null
        return stations.asSequence().filter {
            val info = it.station.price(fuel)
            val date = info?.updatedAtEpochMs
            date != null && now - date in 0L..604_800_000L && info.eurPerLitre.isFinite() &&
                info.eurPerLitre > 0 && info.eurPerLitre == it.priceEur && it.offsetM in 0.0..150.0
        }.map { it to (startM + it.aheadM - along) }
            .filter { it.second in 20.0..5000.0 }.minByOrNull { it.second }
    }
}
