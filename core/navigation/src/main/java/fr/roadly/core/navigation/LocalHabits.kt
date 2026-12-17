package fr.roadly.core.navigation

import fr.roadly.core.data.repository.TripRepository
import fr.roadly.core.model.Route
import fr.roadly.core.model.TravelMode
import fr.roadly.core.model.Trip
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

data class UsualJourney(val count: Int, val medianS: Long)

/** L’historique existant reste sur le téléphone. Aucune table de lieux fréquentés. */
internal suspend fun usualJourney(repo: TripRepository, route: Route, now: Long, zone: ZoneId = ZoneId.systemDefault()): UsualJourney? {
    val departures = repo.trips.first().asSequence().filter { it.arrived && it.travelMode == TravelMode.CAR &&
        it.durationS > 0 && now - it.startedAtEpochMs in 1..90L * 86400000 &&
        abs(it.distanceM - route.distanceMeters) <= route.distanceMeters * .15 &&
        similarTime(it, now, zone)
    }.take(16).toList()
    val durations = mutableListOf<Long>()
    for (trip in departures) {
        val points = repo.byId(trip.id)?.points ?: continue
        if (points.size < 2 || points.first().point.distanceTo(route.geometry.first()) > 300 ||
            points.last().point.distanceTo(route.geometry.last()) > 300) continue
        durations += trip.durationS
    }
    return typicalDuration(durations)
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
