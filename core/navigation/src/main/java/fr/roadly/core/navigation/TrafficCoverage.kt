package fr.roadly.core.navigation

import fr.roadly.core.model.TrafficSpan

/** Longueur de l’union des tronçons renseignés devant la voiture, dans la fenêtre du ruban. */
fun measuredAhead(spans: List<TrafficSpan>, positionM: Double, horizonM: Double): Double {
    if (!positionM.isFinite() || !horizonM.isFinite() || horizonM <= 0) return 0.0
    var cursor = positionM
    val end = positionM + horizonM
    var total = 0.0
    for (span in spans.sortedBy { it.startM }) {
        if (span.startM >= end) break
        if (!span.startM.isFinite() || !span.endM.isFinite()) continue
        val from = maxOf(cursor, span.startM)
        val to = minOf(end, span.endM)
        if (to > from) {
            total += to - from
            cursor = to
        }
    }
    return total.coerceIn(0.0, horizonM)
}
