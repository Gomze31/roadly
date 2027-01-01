package fr.roadly.core.navigation

import fr.roadly.core.data.traffic.SpeedSection
import kotlin.math.roundToInt

data class SectionDelay(val distanceM: Double, val lengthM: Double, val seconds: Int,
    val arrivalS: Int, val speedKmh: Int, val projectedKmh: Int?)

data class TrafficDelay(
    val seconds: Int = 0,
    val measuredM: Double = 0.0,
    val avoidAtM: Double? = null,
    val oldestMs: Long? = null,
    val sections: List<SectionDelay> = emptyList(),
) {
    fun coverageLabel(distanceM: Double, now: Long): String {
        val stamp = oldestMs ?: return "Sans mesure de vitesse"
        if (!distanceM.isFinite() || distanceM <= 0 || measuredM <= 0) return "Sans mesure de vitesse"
        val pct = (100 * measuredM / distanceM).roundToInt().coerceIn(0, 100)
        val age = now - stamp
        return when {
            age !in -60_000L..900_000L -> "Mesures périmées"
            age > 300_000L -> "Mesures de plus de 5 min · $pct % du trajet"
            pct < 50 -> "Couverture limitée · $pct % du trajet"
            else -> "Mesures récentes · $pct % du trajet"
        }
    }

    // Estimation indicative au passage. La décision de détour conserve les seules mesures réelles.
    val projectedSeconds: Int? get() {
        var change = 0.0
        var valid = false
        for (s in sections) {
            val speed = s.projectedKmh ?: continue
            if (speed <= 0 || s.speedKmh <= 0 || s.lengthM <= 0) continue
            valid = true
            change += (3.6 * s.lengthM * (1.0 / speed - 1.0 / s.speedKmh)).coerceAtLeast(-s.seconds.toDouble())
        }
        return if (valid) (seconds + change).roundToInt().coerceAtLeast(0) else null
    }

    val minutes get() = (seconds / 60.0).roundToInt()
    val label get() = when {
        measuredM <= 0 -> "Retard non mesuré"
        seconds < 60 -> "Retard estimé inférieur à 1 min"
        else -> "Retard estimé +$minutes min"
    }
}

fun estimateTraffic(tracker: RouteTracker, samples: List<SpeedSection>, along: Double, now: Long,
    prior: Map<Pair<Double, Double>, SpeedSection> = emptyMap()): TrafficDelay {
    val sections = mutableListOf<SectionDelay>()
    var end = along
    var extra = 0.0
    var measured = 0.0
    var worst = 0.0
    var avoid: Double? = null
    var oldest: Long? = null
    for (s in samples.sortedWith(compareBy<SpeedSection> { it.fromM }.thenByDescending { it.atMs })) {
        if (now - s.atMs !in -60_000L..900_000L || s.kmh !in 2.0..160.0) continue
        if (!s.fromM.isFinite() || !s.toM.isFinite()) continue
        val a = maxOf(end, s.fromM)
        val b = minOf(tracker.totalGeometryM, s.toM)
        if (b <= a) continue
        val planned = tracker.plannedSeconds(a, b)
        if (planned <= 0) continue
        val loss = ((b - a) * 3.6 / s.kmh - planned).coerceAtLeast(0.0)
        if (loss > worst && a - along >= 500 && a - along <= 30_000) {
            worst = loss
            avoid = (a + b) / 2
        }
        oldest = minOf(oldest ?: s.atMs, s.atMs)
        measured += b - a
        if (loss >= 15 && sections.size < 12) {
            val arrival = (tracker.plannedSeconds(along, a) + extra).roundToInt()
            val old = prior[s.fromM to s.toM]
            val forecast = if (old != null && old.kmh in 2.0..160.0 && s.atMs - old.atMs in 60_000..600_000 &&
                now - s.atMs in 0..180_000 && arrival in 1..600) {
                // Extrapolation locale bornée. Jamais utilisée pour décider un détour.
                val horizon = (arrival * 1000L + now - s.atMs).coerceAtMost(300_000L)
                val change = (s.kmh - old.kmh) * horizon / (s.atMs - old.atMs)
                (s.kmh + change.coerceIn(-s.kmh * .2, s.kmh * .2)).coerceIn(2.0, 160.0).roundToInt()
            } else null
            sections += SectionDelay(a - along, b - a, loss.roundToInt(), arrival, s.kmh.roundToInt(), forecast)
        }
        extra += loss
        end = b
    }
    return TrafficDelay(extra.roundToInt(), measured, avoid, oldest, sections)
}

data class DetourOffer(val gainMinutes: Int, val expiresMs: Long, val routeId: String)

internal fun detourGain(currentS: Double, candidateS: Double, addsToll: Boolean,
                        extraMeters: Double = 0.0, extraTurns: Int = 0, extraCost: Double = 0.0): Int? {
    if (!currentS.isFinite() || !candidateS.isFinite() || !extraMeters.isFinite() || !extraCost.isFinite()) return null
    val saved = currentS - candidateS
    // Exiger un bénéfice supérieur sur une variante longue, coûteuse ou sinueuse.
    // Le temps affiché reste le gain brut, sans cette marge de décision.
    val margin = maxOf(0.0, extraMeters * 0.025, extraCost * 90.0) + maxOf(0, extraTurns) * 15
    if (addsToll || saved < 180 + margin || saved < currentS * 0.05 || candidateS <= 0) return null
    return (saved / 60).roundToInt()
}
