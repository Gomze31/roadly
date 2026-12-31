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
