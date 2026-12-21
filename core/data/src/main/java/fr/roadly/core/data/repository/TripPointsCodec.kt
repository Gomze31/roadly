package fr.roadly.core.data.repository

import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.TripPoint
import java.util.Locale

/** Points sérialisés en `t,lat,lon,v;…` : compact, lisible, sans dépendance JSON dans la base. */
object TripPointsCodec {
    fun encode(points: List<TripPoint>): String = points.joinToString(";") { p ->
        String.format(Locale.ROOT, "%d,%.5f,%.5f,%s", p.tMs, p.point.lat, p.point.lon, p.speedKmh?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "")
    }

    fun decode(csv: String): List<TripPoint> = csv.splitToSequence(';').mapNotNull { row ->
        val c = row.split(',')
        if (c.size < 3) return@mapNotNull null
        val t = c[0].toLongOrNull() ?: return@mapNotNull null
        val lat = c[1].toDoubleOrNull() ?: return@mapNotNull null
        val lon = c[2].toDoubleOrNull() ?: return@mapNotNull null
        if (t < 0 || lat !in -90.0..90.0 || lon !in -180.0..180.0) return@mapNotNull null
        TripPoint(t, GeoPoint(lat, lon), c.getOrNull(3)?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 })
    }.toList()
}
