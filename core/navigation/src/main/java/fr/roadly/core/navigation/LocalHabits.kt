package fr.roadly.core.navigation

import fr.roadly.core.data.repository.TripRepository
import fr.roadly.core.model.Route
import fr.roadly.core.model.TravelMode
import fr.roadly.core.model.Trip
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

data class UsualJourney(val count: Int, val medianS: Long, val slowZones: List<SlowZone> = emptyList())
data class SlowZone(val atM: Double, val slow: Int, val samples: Int)

/** Votes par trajet, sur des sections de 500 m parcourues dans le même sens. */
internal fun habitualSlows(route: Route, histories: List<List<fr.roadly.core.model.TripPoint>>): List<SlowZone> {
    if (histories.size < 3) return emptyList()
    val geo = RouteGeometry(route.geometry)
    val result = mutableListOf<SlowZone>()
    val cursors = IntArray(histories.size)
    for (i in 0 until minOf((geo.totalM / 500).toInt(), 400)) {
        val a = geo.pointAt(i * 500.0)
        val b = geo.pointAt(i * 500.0 + 500)
        if (a.distanceTo(b) < 280) continue
        var valid = 0
        var slow = 0
        histories.forEachIndexed { index, trace ->
            var start = -1L
            val cursor = cursors[index]
            for (j in cursor until minOf(trace.size, cursor + 900)) {
                val p = trace[j]
                if (start < 0 && abs(p.point.lat - a.lat) < .0004 && abs(p.point.lon - a.lon) < .001 &&
                    p.point.distanceTo(a) <= 35) start = p.tMs
                if (start >= 0 && p.tMs - start > 300000L) break
                if (start >= 0 && abs(p.point.lat - b.lat) < .0004 && p.point.distanceTo(b) <= 35) {
                    val duration = p.tMs - start
                    if (duration in 10000L..300000L) {
                        valid++
                        if (duration >= 100000L) slow++
                    }
                    cursors[index] = j
                    break
                }
            }
        }
        if (valid >= 3 && slow * 3 >= valid * 2) result += SlowZone(i * 500.0, slow, valid)
    }
    return result
}

/** L’historique existant reste sur le téléphone. Aucune table de lieux fréquentés. */
suspend fun usualJourney(repo: TripRepository, route: Route, now: Long, zone: ZoneId = ZoneId.systemDefault()): UsualJourney? {
    val departures = repo.trips.first().asSequence().filter { it.arrived && it.travelMode == TravelMode.CAR &&
        it.durationS > 0 && now - it.startedAtEpochMs in 1..90L * 86400000 &&
        abs(it.distanceM - route.distanceMeters) <= route.distanceMeters * .15 &&
        similarTime(it, now, zone)
    }.take(16).toList()
    val durations = mutableListOf<Long>()
    val traces = mutableListOf<List<fr.roadly.core.model.TripPoint>>()
    for (trip in departures) {
        val points = repo.byId(trip.id)?.points ?: continue
        if (points.size < 2 || points.first().point.distanceTo(route.geometry.first()) > 300 ||
            points.last().point.distanceTo(route.geometry.last()) > 300) continue
        durations += trip.durationS
        traces += points
    }
    return typicalDuration(durations)?.let { typical ->
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            typical.copy(slowZones = habitualSlows(route, traces))
        }
    }
}

internal fun similarTime(trip: Trip, now: Long, zone: ZoneId): Boolean {
    val a = Instant.ofEpochMilli(trip.startedAtEpochMs).atZone(zone)
    val b = Instant.ofEpochMilli(now).atZone(zone)
    val diff = abs(a.toLocalTime().toSecondOfDay() - b.toLocalTime().toSecondOfDay())
    return (a.dayOfWeek.value >= 6) == (b.dayOfWeek.value >= 6) && minOf(diff, 86400 - diff) <= 5400
}

internal fun typicalDuration(seconds: List<Long>): UsualJourney? {
    if (seconds.size < 3) return null
    val sorted = seconds.sorted()
    val middle = sorted.size / 2
    return UsualJourney(sorted.size, (sorted[middle] + sorted[(sorted.size - 1) / 2]) / 2)
}
