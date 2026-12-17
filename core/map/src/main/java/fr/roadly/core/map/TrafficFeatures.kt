package fr.roadly.core.map

import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.TrafficSpan

object TrafficFeatures {
    const val EMPTY = DangerZoneFeatures.EMPTY

    fun build(points: List<GeoPoint>, spans: List<TrafficSpan>): String {
        if (points.size < 2 || spans.isEmpty()) return EMPTY
        val cum = DoubleArray(points.size)
        for (i in 1 until points.size) cum[i] = cum[i - 1] + points[i - 1].distanceTo(points[i])
        val features = spans.sortedBy { it.level.ordinal }.mapNotNull { span ->
            val line = DangerZoneFeatures.slice(points, cum, span.startM, span.endM)
            if (line.size < 2) return@mapNotNull null
            val coords = line.joinToString(",") { "[${it.lon},${it.lat}]" }
            """{"type":"Feature","properties":{"color":"${span.level.color}"},"geometry":{"type":"LineString","coordinates":[$coords]}}"""
        }
        return """{"type":"FeatureCollection","features":[${features.joinToString(",")}]}"""
    }
}
