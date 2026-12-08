package fr.roadly.feature.trips

import fr.roadly.core.model.GeoPoint
import java.util.PriorityQueue
import kotlin.math.cos
import kotlin.math.hypot

/** Simplification d'une trace à la manière de Douglas–Peucker, bornée en nombre de points (Kotlin pur). */
object TrackSimplifier {
    /** En dessous de cet écart (m) à la ligne déjà retenue, un point n'apporte rien : la trace est considérée droite. */
    const val MIN_DEVIATION_M = 30.0

    /**
     * Au plus [maxPoints] points de [points], dans l'ordre de la trace : toujours le premier et le dernier, puis, tant qu'il reste
     * de la place, le point le plus éloigné de la ligne déjà retenue (le plus significatif pour la forme du tracé).
     */
    fun simplify(points: List<GeoPoint>, maxPoints: Int, minDeviationM: Double = MIN_DEVIATION_M): List<GeoPoint> {
        if (points.size <= 2 || maxPoints <= 2) return if (points.size <= 1 || maxPoints <= 1) points.take(1) else listOf(points.first(), points.last())
        data class Split(val index: Int, val deviationM: Double, val from: Int, val to: Int)
        fun farthest(from: Int, to: Int): Split? {
            var best = -1
            var bestD = -1.0
            for (i in from + 1 until to) {
                val d = distanceToSegmentM(points[i], points[from], points[to])
                if (d > bestD) { bestD = d; best = i }
            }
            return if (best < 0) null else Split(best, bestD, from, to)
        }
        val queue = PriorityQueue<Split>(compareByDescending { it.deviationM })
        farthest(0, points.lastIndex)?.let(queue::add)
        val kept = sortedSetOf(0, points.lastIndex)
        while (kept.size < maxPoints) {
            val split = queue.poll() ?: break
            if (split.deviationM < minDeviationM) break
            kept += split.index
            farthest(split.from, split.index)?.let(queue::add)
            farthest(split.index, split.to)?.let(queue::add)
        }
        return kept.map { points[it] }
    }

    /** Distance (m) de [p] au segment [a]–[b], en projection plane locale (suffisant à l'échelle d'un trajet). */
    internal fun distanceToSegmentM(p: GeoPoint, a: GeoPoint, b: GeoPoint): Double {
        val kx = 111_320.0 * cos(Math.toRadians(a.lat))
        val ky = 110_540.0
        val bx = (b.lon - a.lon) * kx
        val by = (b.lat - a.lat) * ky
        val px = (p.lon - a.lon) * kx
        val py = (p.lat - a.lat) * ky
        val len2 = bx * bx + by * by
        val t = if (len2 <= 0.0) 0.0 else ((px * bx + py * by) / len2).coerceIn(0.0, 1.0)
        return hypot(px - t * bx, py - t * by)
    }
}

/** Itinéraire à calculer pour suivre une trace : destination = dernier point, [vias] = passages obligés, dans l'ordre. */
data class GpxRoutePlan(val destination: GeoPoint, val vias: List<GeoPoint>, val startsAtTrackStart: Boolean)

object GpxRoutePlanner {
    const val MAX_VIAS = 8
    /** Si la position connue est à moins de ceci (m) du début de la trace, le début n'est pas ajouté comme passage. */
    const val NEAR_START_M = 150.0

    /**
     * [origin] = position connue (null = inconnue). Le début de la trace est le premier passage, sauf si l'on s'y trouve déjà ;
     * les autres passages sont les points les plus significatifs de la trace. Jamais plus de [maxVias] passages.
     */
    fun plan(points: List<GeoPoint>, origin: GeoPoint?, maxVias: Int = MAX_VIAS): GpxRoutePlan? {
        if (points.isEmpty()) return null
        val destination = points.last()
        if (points.size == 1) return GpxRoutePlan(destination, emptyList(), startsAtTrackStart = false)
        val includeStart = origin == null || origin.distanceTo(points.first()) >= NEAR_START_M
        val simplified = TrackSimplifier.simplify(points, if (includeStart) maxVias + 1 else maxVias + 2)
        val vias = simplified.drop(if (includeStart) 0 else 1).dropLast(1)
        return GpxRoutePlan(destination, vias, startsAtTrackStart = includeStart && vias.isNotEmpty())
    }
}
