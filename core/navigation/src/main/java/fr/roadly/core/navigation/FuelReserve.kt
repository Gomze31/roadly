package fr.roadly.core.navigation

import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.VehicleProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Lecture ponctuelle, effacée à la fin du processus. Aucune adresse Bluetooth. */
data class RangeReading(val vehicle: VehicleProfile, val rangeKm: Int, val atMs: Long) {
    fun usefulRange(profile: VehicleProfile?, now: Long): Int? =
        if (profile != vehicle || now - atMs !in 0L..1_800_000L || rangeKm < 0) null
        else (rangeKm * .8).toInt()
}

object FuelReserve {
    private val last = MutableStateFlow<RangeReading?>(null)
    val reading = last.asStateFlow()
    fun clear() { last.value = null }
    fun use(vehicle: VehicleProfile, km: Int) {
        last.value = RangeReading(vehicle, km, android.os.SystemClock.elapsedRealtime())
    }

    /** Centre de recherche en amont de la réserve, sans extrapoler hors du tracé. */
    fun searchCenter(shape: List<GeoPoint>, rangeKm: Int): GeoPoint? {
        var left = (rangeKm * 1000.0 - 12000.0).coerceAtLeast(0.0)
        if (shape.isEmpty()) return null
        for (i in 1 until shape.size) {
            val a = shape[i - 1]
            val b = shape[i]
            val length = a.distanceTo(b)
            if (length > 0 && length >= left) {
                val k = left / length
                return GeoPoint(a.lat + k * (b.lat - a.lat), a.lon + k * (b.lon - a.lon))
            }
            left -= length
        }
        return shape.last()
    }
}
