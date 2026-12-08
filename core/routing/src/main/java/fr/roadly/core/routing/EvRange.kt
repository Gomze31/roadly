package fr.roadly.core.routing

import fr.roadly.core.model.FuelType
import fr.roadly.core.model.Route
import kotlin.math.roundToInt

/** Batterie estimée à l'arrivée : [usedKwh] consommés, [arrivalPct] restant (peut être négatif : l'autonomie ne suffit pas). */
data class EvArrival(val usedKwh: Double, val arrivalPct: Int) {
    val level: Level get() = when {
        arrivalPct < EvRange.CRITICAL_PCT -> Level.CRITICAL
        arrivalPct < EvRange.LOW_PCT -> Level.LOW
        else -> Level.OK
    }
    enum class Level { OK, LOW, CRITICAL }
}

/**
 * Autonomie d'un véhicule électrique sur un tracé : consommation du profil (kWh/100 km) pondérée par la vitesse de chaque tronçon
 * ([FuelSpeedModel], courbe électrique). Estimation : le froid, le relief, la charge et le style de conduite la font varier.
 */
object EvRange {
    const val LOW_PCT = 20
    const val CRITICAL_PCT = 10

    fun arrival(route: Route, consumptionKwhPer100: Double, batteryKwh: Double, startPct: Int): EvArrival? {
        if (consumptionKwhPer100 <= 0.0 || batteryKwh <= 0.0 || startPct !in 0..100) return null
        val used = FuelSpeedModel.equivalentMeters(route, FuelType.ELECTRIC) / 100_000.0 * consumptionKwhPer100
        val left = batteryKwh * startPct / 100.0 - used
        return EvArrival(used, (left / batteryKwh * 100).roundToInt())
    }

    /**
     * Énergie consommée en fonction de la distance parcourue sur [route] : même modèle que [arrival] (le total est identique),
     * réparti manœuvre par manœuvre selon la vitesse de chacune. Sans durées exploitables : répartition linéaire.
     */
    fun profile(route: Route, consumptionKwhPer100: Double): EvEnergyProfile? {
        if (consumptionKwhPer100 <= 0.0 || !consumptionKwhPer100.isFinite() || route.distanceMeters <= 0.0 || !route.distanceMeters.isFinite()) return null
        val totalKwh = FuelSpeedModel.equivalentMeters(route, FuelType.ELECTRIC) / 100_000.0 * consumptionKwhPer100
        val linear = EvEnergyProfile(doubleArrayOf(0.0, route.distanceMeters), doubleArrayOf(0.0, totalKwh))
        val parts = route.maneuvers.filter { it.lengthMeters > 0.0 && it.lengthMeters.isFinite() }
        val timed = parts.filter { it.durationSeconds > 0.0 }.sumOf { it.lengthMeters }
        if (parts.isEmpty() || timed < route.distanceMeters * 0.5) return linear
        val along = ArrayList<Double>(parts.size + 2).apply { add(0.0) }
        val weighted = ArrayList<Double>(parts.size + 2).apply { add(0.0) }
        for (m in parts) {
            val factor = if (m.durationSeconds > 0.0) FuelSpeedModel.factor(m.lengthMeters / m.durationSeconds * 3.6, FuelType.ELECTRIC) else 1.0
            along += along.last() + m.lengthMeters
            weighted += weighted.last() + m.lengthMeters * factor
        }
        // Manœuvres plus courtes que le tracé : le reste compte à consommation nominale.
        if (along.last() < route.distanceMeters) {
            weighted += weighted.last() + (route.distanceMeters - along.last())
            along += route.distanceMeters
        }
        if (along.last() <= 0.0 || weighted.last() <= 0.0) return linear
        // Recalage : abscisses sur la longueur du tracé, énergie sur le total de [arrival].
        val kM = route.distanceMeters / along.last()
        val kE = totalKwh / weighted.last()
        return EvEnergyProfile(DoubleArray(along.size) { along[it] * kM }, DoubleArray(weighted.size) { weighted[it] * kE })
    }
}

/** Énergie cumulée (kWh) le long d'un tracé : [kwhAt] à une abscisse (m), bornée au tracé. */
class EvEnergyProfile internal constructor(private val alongM: DoubleArray, private val kwh: DoubleArray) {
    val totalM: Double get() = alongM.last()
    val totalKwh: Double get() = kwh.last()

    fun kwhAt(m: Double): Double {
        if (!m.isFinite() || m <= 0.0) return 0.0
        if (m >= totalM) return totalKwh
        var i = java.util.Arrays.binarySearch(alongM, m).let { if (it >= 0) it else -it - 2 }.coerceIn(0, alongM.size - 2)
        while (i < alongM.size - 2 && alongM[i + 1] < m) i++
        val len = alongM[i + 1] - alongM[i]
        return if (len <= 0.0) kwh[i] else kwh[i] + (kwh[i + 1] - kwh[i]) * (m - alongM[i]) / len
    }
}
