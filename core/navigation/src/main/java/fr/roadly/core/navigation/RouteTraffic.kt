package fr.roadly.core.navigation

import fr.roadly.core.common.Formatters
import fr.roadly.core.data.traffic.*
import fr.roadly.core.model.TrafficLevel
import fr.roadly.core.model.TrafficSpan
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class TrafficNotice(val label: String, val distanceM: Double, val level: TrafficLevel?, val stamp: Long) {
    val text: String get() = if (distanceM <= 0) label else "${Formatters.distance(distanceM)} · $label"
}

data class RouteTraffic(
    val routeId: String? = null,
    val spans: List<TrafficSpan> = emptyList(),
    val hits: List<TrafficHit> = emptyList(),
    val notices: List<TrafficNotice> = emptyList(),
    val incidentTime: Long? = null,
    val now: Long = 0,
    val positionM: Double = 0.0,
    val remainingM: Double = 0.0,
    val delay: TrafficDelay = TrafficDelay(),
    val deltaS: Int? = null,
    val offer: DetourOffer? = null,
    val automatic: Boolean = false,
    val usual: UsualJourney? = null,
    val usualDeltaS: Long? = null,
) {
    val headline: String get() = notices.firstOrNull()?.text ?: when {
        routeId == null -> "Recherche du trafic…"
        (deltaS ?: 0) >= 60 -> "Écart constaté +${(deltaS ?: 0) / 60} min"
        delay.measuredM > 0 -> "Vitesses sur ${Formatters.distance(delay.measuredM)}"
        incidentTime == null -> "Trafic indisponible"
        else -> "Aucun incident signalé"
    }
}

private fun TrafficHit.label(): String {
    val what = when (event.kind) {
        TrafficKind.JAM -> "Bouchon"
        TrafficKind.SLOW -> "Ralentissement"
        TrafficKind.ACCIDENT -> "Accident"
        TrafficKind.CLOSURE -> "Route fermée"
        TrafficKind.BROKEN_DOWN -> "Véhicule en panne"
        TrafficKind.WEATHER -> "Intempéries"
        TrafficKind.OBSTACLE -> "Obstacle"
        TrafficKind.LANE_CLOSURE -> "Voie fermée"
        TrafficKind.ROADWORK -> "Travaux"
    }
    val queue = event.queueLengthM?.takeIf { it > 0 }?.let { " sur ${Formatters.distance(it.toDouble())}" }.orEmpty()
    return listOfNotNull(what + queue, event.road).joinToString(" · ")
}

internal fun trafficAhead(id: String, along: Double, spans: List<TrafficSpan>, incidents: List<TrafficHit>, stamp: Long?, now: Long): RouteTraffic {
    val valid = spans.filter { it.endM > along && now - it.measuredAtMs in -60_000L..900_000L }
    val published = stamp?.takeIf { now - it in -60_000L..900_000L }
    val hits = if (published == null) emptyList() else incidents.filter {
        it.alongM >= along && (it.event.startEpochMs ?: 0) <= now && (it.event.endEpochMs ?: Long.MAX_VALUE) > now
    }
    val alerts = hits.map { TrafficNotice(it.label(), it.alongM - along, null, requireNotNull(published)) }
    val sections = valid.filterIndexed { i, s ->
        val prev = valid.getOrNull(i - 1)
        prev == null || prev.level != s.level || prev.road != s.road || s.startM - prev.endM > 50
    }.map { TrafficNotice("${it.level.label} · ${it.road}", (it.startM - along).coerceAtLeast(0.0), it.level, it.measuredAtMs) }
    val ordered = (alerts + sections).sortedBy { it.distanceM }
    // Une mesure fluide ne doit pas masquer un incident proche.
    val priority = ordered.firstOrNull { it.level != TrafficLevel.FREE && it.distanceM <= 5000 }
    val notices = if (priority == null) ordered else listOf(priority) + (ordered - priority)
    return RouteTraffic(id, valid, hits, notices, published, now)
}

private fun <T> polling(period: Long, fallback: T, fetch: suspend () -> T) = flow {
    emit(fallback)
    while (true) {
        val value = try { fetch() } catch (e: CancellationException) { throw e } catch (_: Exception) { fallback }
        emit(value)
        delay(period)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
fun routeTraffic(states: StateFlow<NavigationState>, source: TrafficSource): Flow<RouteTraffic> =
    states.map { (it as? NavigationState.Guiding)?.route }.distinctUntilChanged().flatMapLatest { route ->
        if (route == null || route.scooterGoal != null) return@flatMapLatest flowOf(RouteTraffic())
        val incidents = polling(TrafficRepository.MAX_AGE_MS, Pair<Long?, List<TrafficHit>>(null, emptyList())) {
            val feed = source.incidents()
            feed?.publishedAtMs to TrafficOnRoute.along(route.geometry, feed?.events.orEmpty())
        }
        val sections = polling(120_000L, emptyList<TrafficSpan>()) { source.measurements(route.geometry) }
        val clock = flow { while (true) { emit(Unit); delay(30_000L) } }
        combine(states, incidents, sections, clock) { state, feed, spans, _ ->
            val g = state as? NavigationState.Guiding
            if (g == null || g.route != route || g.rerouting || g.gpsLost) RouteTraffic()
            else trafficAhead(route.id, g.progress.distanceAlongM, spans, feed.second, feed.first, System.currentTimeMillis())
                .copy(positionM = g.progress.distanceAlongM, remainingM = g.progress.remainingDistanceM,
                    delay = g.trafficDelay, deltaS = g.scheduleDeltaS, offer = g.detour, automatic = g.automaticDetours, usual = g.usual, usualDeltaS = g.usualDeltaS)
        }
    }.flowOn(Dispatchers.Default)

/** Union des intervalles mesurés pour ne pas additionner deux fois les raccords de stations. */
internal fun trafficSummary(data: RouteTraffic): String {
    fun length(list: List<TrafficSpan>): Double {
        var end = 0.0
        return list.sortedBy { it.startM }.sumOf {
            val covered = (it.endM - maxOf(end, it.startM)).coerceAtLeast(0.0)
            end = maxOf(end, it.endM)
            covered
        }
    }
    val measured = length(data.spans)
    val slow = length(data.spans.filter { it.level != TrafficLevel.FREE })
    val coverage = when {
        measured <= 0 -> "Circulation non mesurée"
        slow <= 0 -> "Fluide sur ${Formatters.distance(measured)} mesurés"
        else -> "Trafic dense ou bloqué sur ${Formatters.distance(slow)} / ${Formatters.distance(measured)} mesurés"
    }
    val incidents = when {
        data.incidentTime == null -> "incidents indisponibles"
        data.hits.isEmpty() -> "aucun incident signalé"
        data.hits.size == 1 -> data.hits.first().label()
        else -> "${data.hits.size} incidents"
    }
    return "$coverage · $incidents"
}

suspend fun compareTraffic(source: TrafficSource, route: fr.roadly.core.model.Route): String =
    withContext(Dispatchers.Default) {
        try {
            withTimeoutOrNull(6000L) {
                val points = route.geometry
                val delay = estimateTraffic(RouteTracker(route), source.speeds(points), 0.0, System.currentTimeMillis())
                val feed = source.incidents()
                val hits = TrafficOnRoute.along(points, feed?.events.orEmpty())
                val spans = source.measurements(points)
                val info = trafficSummary(trafficAhead("", 0.0, spans, hits, feed?.publishedAtMs, System.currentTimeMillis()))
                if (delay.measuredM > 0) "${delay.label} · ${Formatters.duration(route.durationSeconds + delay.seconds)} avec trafic mesuré\n$info" else info
            } ?: "Trafic indisponible"
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            "Trafic indisponible"
        }
    }
