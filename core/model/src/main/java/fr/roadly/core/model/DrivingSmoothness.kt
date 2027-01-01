package fr.roadly.core.model

import kotlin.math.abs
import kotlin.math.roundToInt

/** Part du temps observé en mouvement avec variation de vitesse modérée, sans extrapoler les trous GPS. */
fun drivingSmoothness(points: List<TripPoint>): Int? {
    var observed = 0L
    var steady = 0L
    for (i in 1 until points.size) {
        val a = points[i - 1]
        val b = points[i]
        val dt = b.tMs - a.tMs
        if (dt !in 750L..6000L) continue
        val from = a.speedKmh ?: continue
        val to = b.speedKmh ?: continue
        if (from !in 0.0..250.0 || to !in 0.0..250.0 || maxOf(from, to) < 5) continue
        val acceleration = abs(to - from) / 3.6 * 1000 / dt
        if (acceleration > 10) continue
        observed += dt
        if (acceleration <= 1.5) steady += dt
    }
    return if (observed >= 60000) (100.0 * steady / observed).roundToInt() else null
}
