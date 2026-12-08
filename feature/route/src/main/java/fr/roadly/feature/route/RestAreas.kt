package fr.roadly.feature.route

import fr.roadly.core.common.Outcome
import fr.roadly.core.geocoding.NearbyPoiProvider
import fr.roadly.core.geocoding.PoiCategory
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Place
import fr.roadly.core.model.Route
import fr.roadly.core.navigation.RouteGeometry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.abs

/**
 * Aire de repos ou de services le long du trajet : [alongM] depuis le départ, [offsetM] d'écart au tracé, [afterS] de conduite
 * avant d'y arriver (sans les arrêts), [etaEpochMs] = heure de passage estimée.
 */
data class RestAreaAhead(val place: Place, val alongM: Double, val offsetM: Double, val afterS: Double, val etaEpochMs: Long) {
    val name: String get() = RestStops.displayName(place)
}

/** Pause conseillée : [suggested] = l'aire la plus proche des deux heures de conduite ; [next] = elle, puis les aires suivantes. */
data class BreakSuggestion(val suggested: RestAreaAhead, val next: List<RestAreaAhead>)

/**
 * Temps de parcours en fonction de la distance, d'après les manœuvres du tracé (longueur et durée de chacune), recalé sur
 * [totalM] et la durée du tracé. Sans manœuvres exploitables : vitesse moyenne du trajet.
 */
class RouteTimeline(route: Route, totalM: Double = route.distanceMeters) {
    private val alongM: DoubleArray
    private val seconds: DoubleArray

    init {
        val duration = route.durationSeconds.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val total = totalM.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val parts = route.maneuvers.filter { it.lengthMeters > 0.0 && it.lengthMeters.isFinite() && it.durationSeconds >= 0.0 && it.durationSeconds.isFinite() }
        val length = parts.sumOf { it.lengthMeters }
        val time = parts.sumOf { it.durationSeconds }
        if (length < route.distanceMeters * 0.5 || time <= 0.0 || total <= 0.0 || duration <= 0.0) {
            alongM = doubleArrayOf(0.0, total)
            seconds = doubleArrayOf(0.0, duration)
        } else {
            alongM = DoubleArray(parts.size + 1)
            seconds = DoubleArray(parts.size + 1)
            parts.forEachIndexed { i, m ->
                alongM[i + 1] = alongM[i] + m.lengthMeters
                seconds[i + 1] = seconds[i] + m.durationSeconds
            }
            val kM = total / length
            val kS = duration / time
            for (i in alongM.indices) { alongM[i] *= kM; seconds[i] *= kS }
        }
    }

    /** Secondes de conduite pour atteindre l'abscisse [m] (bornée au tracé). */
    fun secondsAt(m: Double): Double = interpolate(alongM, seconds, m)

    /** Abscisse atteinte après [s] secondes de conduite (bornée au tracé). */
    fun alongAt(s: Double): Double = interpolate(seconds, alongM, s)

    private fun interpolate(xs: DoubleArray, ys: DoubleArray, x: Double): Double {
        if (!x.isFinite() || x <= xs.first()) return ys.first()
        if (x >= xs.last()) return ys.last()
        var i = 0
        while (i < xs.size - 2 && xs[i + 1] < x) i++
        val span = xs[i + 1] - xs[i]
        return if (span <= 0.0) ys[i + 1] else ys[i] + (ys[i + 1] - ys[i]) * (x - xs[i]) / span
    }
}

/**
 * Pause sur les longs trajets (Sécurité routière : une pause toutes les deux heures) : aires de repos et de services
 * (OSM `highway=rest_area|services`) à moins de [MAX_OFFSET_M] du tracé, et choix de l'aire la plus proche des deux heures de
 * conduite. Rien n'est inventé : sans aire connue dans la fenêtre [EARLIEST_S]..[LATEST_S], aucune suggestion.
 */
object RestStops {
    const val BREAK_EVERY_S = 2 * 3600.0
    /** Une aire atteinte avant 1 h 15 ou après 2 h 45 de conduite n'est pas « vers les deux heures ». */
    const val EARLIEST_S = 75 * 60.0
    const val LATEST_S = 165 * 60.0
    /** À moins d'un quart d'heure de l'arrivée, la pause n'a plus d'intérêt. */
    const val MIN_BEFORE_ARRIVAL_S = 15 * 60.0
    const val MAX_OFFSET_M = 1_500.0
    /** Aire collée au tracé et à gauche du sens de marche : elle dessert l'autre chaussée (même indice que pour les stations). */
    const val OTHER_SIDE_OFFSET_M = 500.0
    /** Un cercle de 30 km ([PoiCategory.REST_AREA]) tous les 40 km couvre le tracé sans trou. */
    const val SAMPLE_STEP_M = 40_000.0
    const val MAX_SAMPLES = 8
    const val PER_SAMPLE = 40
    const val MAX_LISTED = 12
    private const val SAME_AREA_M = 2_000.0
    private const val MAX_NAME_CHARS = 60

    fun needsBreak(route: Route): Boolean = route.durationSeconds.isFinite() && route.durationSeconds > BREAK_EVERY_S && route.geometry.size >= 2

    /** Centres des recherches : de [EARLIEST_S] de conduite jusqu'à [MAX_SAMPLES] × [SAMPLE_STEP_M] plus loin (ou la fin du tracé). */
    fun samplePoints(geo: RouteGeometry, timeline: RouteTimeline): List<GeoPoint> {
        val start = timeline.alongAt(EARLIEST_S)
        val end = minOf(geo.totalM, start + MAX_SAMPLES * SAMPLE_STEP_M)
        return generateSequence(start + SAMPLE_STEP_M / 2) { it + SAMPLE_STEP_M }.takeWhile { it - SAMPLE_STEP_M / 2 < end }
            .take(MAX_SAMPLES).map { geo.pointAt(minOf(it, end)) }.toList()
    }

    /** Aires retenues, dans l'ordre du trajet : nommées, aux coordonnées valides, près du tracé, du bon côté, sans doublon. */
    fun along(places: List<Place>, geo: RouteGeometry, timeline: RouteTimeline, departAtEpochMs: Long): List<RestAreaAhead> {
        val kept = ArrayList<RestAreaAhead>()
        places.asSequence()
            .filter { it.name.isNotBlank() && it.point.lat.isFinite() && it.point.lon.isFinite() && it.point.lat in -90.0..90.0 && it.point.lon in -180.0..180.0 }
            .distinctBy { it.id }
            .mapNotNull { p ->
                val proj = geo.project(p.point) ?: return@mapNotNull null
                if (proj.offsetM > MAX_OFFSET_M) return@mapNotNull null
                if (proj.offsetM <= OTHER_SIDE_OFFSET_M && geo.isLeftOf(proj.segmentIndex, p.point)) return@mapNotNull null
                val after = timeline.secondsAt(proj.alongM)
                RestAreaAhead(p, proj.alongM, proj.offsetM, after, departAtEpochMs + (after * 1000).toLong())
            }
            .sortedBy { it.alongM }
            // La même aire figure parfois deux fois dans OSM (point et contour) : une seule ligne.
            .forEach { a -> if (kept.none { it.name.equals(a.name, ignoreCase = true) && abs(it.alongM - a.alongM) < SAME_AREA_M }) kept += a }
        return kept
    }

    /** L'aire la plus proche des deux heures de conduite, dans la fenêtre admise ; null si aucune. [areas] dans l'ordre du trajet. */
    fun suggest(areas: List<RestAreaAhead>, routeDurationS: Double): BreakSuggestion? {
        val latest = minOf(LATEST_S, routeDurationS - MIN_BEFORE_ARRIVAL_S)
        val best = areas.filter { it.afterS in EARLIEST_S..latest }.minByOrNull { abs(it.afterS - BREAK_EVERY_S) } ?: return null
        val next = areas.filter { it.alongM >= best.alongM && it.afterS <= routeDurationS - MIN_BEFORE_ARRIVAL_S }.take(MAX_LISTED)
        return BreakSuggestion(best, next)
    }

    /**
     * Recherche le long de [route] et suggestion ; null si le trajet dure deux heures ou moins, si aucune aire n'est connue dans
     * la fenêtre, ou si la source ne répond pas (une recherche en échec parmi d'autres ne fait que raccourcir la liste).
     */
    suspend fun find(provider: NearbyPoiProvider, route: Route, departAtEpochMs: Long): BreakSuggestion? {
        if (!needsBreak(route)) return null
        val geo = RouteGeometry(route.geometry)
        val timeline = RouteTimeline(route, geo.totalM)
        val found = coroutineScope {
            samplePoints(geo, timeline).map { p ->
                async {
                    try { (provider.nearby(PoiCategory.REST_AREA, p, PER_SAMPLE) as? Outcome.Success)?.value.orEmpty() }
                    catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
                }
            }.awaitAll().flatten()
        }
        return suggest(along(found, geo, timeline, departAtEpochMs), route.durationSeconds)
    }

    /** Nom publié de l'aire, espaces et longueur bornés (rien n'est ajouté : pas de « Aire de » inventé). */
    fun displayName(place: Place): String = place.name.replace(Regex("\\s+"), " ").trim().take(MAX_NAME_CHARS).trim()
}
