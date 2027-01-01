package fr.roadly.core.map

import fr.roadly.core.model.GeoPoint
import kotlin.math.*

/** Portion réelle de la route devant la position recalée. Aucun déplacement GPS simulé. */
object RoadAhead {
    fun slice(points: List<GeoPoint>, segment: Int, here: GeoPoint, meters: Double): List<GeoPoint> {
        if (segment !in 0 until points.lastIndex || !meters.isFinite() || meters <= 0) return emptyList()
        val out = mutableListOf(here)
        var left = meters
        for (i in segment + 1..minOf(segment + 96, points.lastIndex)) {
            val a = out.last()
            val b = points[i]
            val d = a.distanceTo(b)
            if (!d.isFinite() || abs(a.lon - b.lon) > 180) break
            if (d < 0.01) continue
            if (d >= left) {
                val k = left / d
                out.add(GeoPoint(a.lat + k * (b.lat - a.lat), a.lon + k * (b.lon - a.lon)))
                break
            }
            left -= d
            out.add(b)
        }
        return if (out.size >= 2) out else emptyList()
    }

    /** Variation cumulée du cap, même en S. Ne pas interpoler de terrain absent. */
    fun curvature(line: List<GeoPoint>): Double {
        var previous: Double? = null
        var sum = 0.0
        var start = line.firstOrNull() ?: return 0.0
        for (i in 1 until line.size) {
            val end = line[i]
            if (start.distanceTo(end) < 8.0) continue
            val angle = Math.toDegrees(atan2((end.lon - start.lon) * cos(Math.toRadians(start.lat)), end.lat - start.lat))
            previous?.let { sum += (abs(Bearings.delta(it, angle)) - 3.0).coerceAtLeast(0.0) }
            previous = angle
            start = end
        }
        return (sum / 90.0).coerceIn(0.0, 1.0)
    }

    fun grade(samples: List<Double>?, interval: Double?, distance: Double): Double {
        if (samples == null || interval == null || interval !in 5.0..500.0 || !distance.isFinite() || distance < 0) return 0.0
        val index = (distance / interval).toInt()
        if (index !in 0 until samples.lastIndex) return 0.0
        val a = samples[index]
        val b = samples[index + 1]
        if (a !in -450.0..9000.0 || b !in -450.0..9000.0) return 0.0
        return Math.toDegrees(atan((b - a) / interval)).coerceIn(-7.0, 7.0)
    }

    /** Oriente légèrement la caméra dans les courbes. Le curseur conserve le cap mesuré. */
    fun look(raw: Float?, speed: Double?, line: List<GeoPoint>): Float? {
        if (raw == null || !raw.isFinite() || speed == null || !speed.isFinite() || speed < 8 || line.size < 2) return raw
        val a = line.first()
        val b = line.last()
        if (a.distanceTo(b) < 6.0) return raw
        val bearing = Math.toDegrees(atan2((b.lon - a.lon) * cos(Math.toRadians(a.lat)), b.lat - a.lat))
        val delta = Bearings.delta(raw.toDouble(), bearing)
        if (abs(delta) > 85.0) return raw
        return Bearings.normalize(raw + (delta * 0.32).coerceIn(-12.0, 12.0)).toFloat()
    }
}
