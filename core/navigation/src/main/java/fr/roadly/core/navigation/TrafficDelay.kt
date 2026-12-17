package fr.roadly.core.navigation

import fr.roadly.core.data.traffic.SpeedSection
import kotlin.math.roundToInt

data class TrafficDelay(
    val seconds: Int = 0,
    val measuredM: Double = 0.0,
    val avoidAtM: Double? = null,
    val oldestMs: Long? = null,
) {
    val minutes get() = (seconds / 60.0).roundToInt()
    val label get() = when {
        measuredM <= 0 -> "Retard non mesuré"
        seconds < 60 -> "Retard estimé inférieur à 1 min"
        else -> "Retard estimé +$minutes min"
    }
}

internal fun estimateTraffic(tracker: RouteTracker, samples: List<SpeedSection>, along: Double, now: Long): TrafficDelay {
    var end = along
    var extra = 0.0
    var measured = 0.0
    var worst = 0.0
    var avoid: Double? = null
    var oldest: Long? = null
    for (s in samples.sortedBy { it.fromM }) {
        if (now - s.atMs !in -60_000L..900_000L || s.kmh !in 2.0..160.0) continue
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
        extra += loss
        end = b
    }
    return TrafficDelay(extra.roundToInt(), measured, avoid, oldest)
}

data class DetourOffer(val gainMinutes: Int, val expiresMs: Long, val routeId: String)

internal fun detourGain(currentS: Double, candidateS: Double, addsToll: Boolean): Int? {
    val saved = currentS - candidateS
    if (addsToll || saved < 180 || saved < currentS * 0.05 || candidateS <= 0) return null
    return (saved / 60).roundToInt()
}
