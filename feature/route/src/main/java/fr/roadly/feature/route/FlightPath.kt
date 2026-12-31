package fr.roadly.feature.route

import fr.roadly.core.model.GeoPoint
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.log2

/** Index en mètres de la géométrie routière, indépendant de la fréquence GPS et du nombre de sommets. */
internal class FlightPath(private val points: List<GeoPoint>) {
    private val distances = DoubleArray(points.size)
    init {
        require(points.size >= 2)
        for (i in 1..points.lastIndex) distances[i] = distances[i - 1] + points[i - 1].distanceTo(points[i])
    }
    val length = distances.last()
    val durationMs = (length * 9).coerceIn(12_000.0, 40_000.0).toLong()
    private val speed = length * 1000 / durationMs
    val zoom = (17.55 - log2(maxOf(1.0, speed / 55))).coerceIn(5.0, 17.55)
    fun distanceAt(index: Int) = distances[index.coerceIn(points.indices)]

    fun pointAt(meters: Double): GeoPoint {
        if (meters <= 0) return points.first()
        if (meters >= length) return points.last()
        val found = distances.binarySearch(meters)
        if (found >= 0) return points[found]
        val next = -found - 1
        val a = points[next - 1]
        val b = points[next]
        val f = (meters - distances[next - 1]) / (distances[next] - distances[next - 1])
        val lonDelta = (b.lon - a.lon + 540) % 360 - 180
        return GeoPoint(a.lat + (b.lat - a.lat) * f, (a.lon + lonDelta * f + 540) % 360 - 180)
    }

    /** Limite la rotation entre deux prises de vue à 100 ms et évite un tour complet au nord. */
    fun smoothHeading(previous: Double?, raw: Double): Double {
        if (previous == null) return raw
        val delta = (raw - previous + 540) % 360 - 180
        return (previous + (delta * 0.48).coerceIn(-10.0, 10.0) + 360) % 360
    }

    /** Visée légèrement en avant pour lisser les petits changements de cap. */
    fun bearing(meters: Double): Double {
        val window = maxOf(12.0, speed * 0.48)
        val a = pointAt(meters - window * 0.45)
        val b = pointAt(meters + window)
        val east = ((b.lon - a.lon + 540) % 360 - 180) * cos(Math.toRadians(a.lat))
        return (Math.toDegrees(atan2(east, b.lat - a.lat)) + 360) % 360
    }
}
