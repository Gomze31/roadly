package fr.roadly.core.navigation

import fr.roadly.core.common.Formatters
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Route
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Aléa météo pour la conduite, du moins grave au plus grave (l'ordre de déclaration sert de classement : le pire l'emporte
 * dans le résumé). Seuils : voir [RouteWeather.hazards].
 */
enum class WeatherHazard(val label: String) {
    RAIN("Pluie"),
    STRONG_GUSTS("Rafales fortes"),
    FOG("Brouillard"),
    HEAVY_RAIN("Forte pluie"),
    SNOW("Neige"),
    ICE("Verglas possible"),
    STORM("Orage"),
}

/** Valeurs horaires Open-Meteo à un point ; chaque champ est null quand la prévision ne le donne pas (jamais deviné). */
data class HourlyWeather(
    val temperatureC: Double? = null,
    /** Cumul de l'heure (mm). */
    val precipitationMm: Double? = null,
    /** Cumul de l'heure (cm). */
    val snowfallCm: Double? = null,
    /** Code temps WMO. */
    val weatherCode: Int? = null,
    val gustsKmh: Double? = null,
    val visibilityM: Double? = null,
    val windKmh: Double? = null,
    val windFrom: Double? = null,
) {
    /** Assez de données pour décrire le temps : température, précipitations et code temps connus. */
    val usable: Boolean get() = temperatureC != null && precipitationMm != null && weatherCode != null
}

/** Point du tracé où la météo est demandée : position, distance depuis le départ, heure de passage. */
data class RouteWeatherSample(val point: GeoPoint, val alongM: Double, val fraction: Double, val passingEpochMs: Long, val course: Double? = null)

/** Prévision à un point du trajet, à l'heure où l'on y passe ; [hazards] du plus grave au moins grave. */
data class RouteWeatherPoint(
    val alongM: Double,
    val fraction: Double,
    val passingEpochMs: Long,
    val weather: HourlyWeather,
    val hazards: List<WeatherHazard>,
    val crosswind: Int? = null,
    val location: GeoPoint? = null,
    val sunset: Long? = null,
    val lowSun: Boolean = false,
) {
    val isStart: Boolean get() = fraction <= 0.0
    val isArrival: Boolean get() = fraction >= 1.0
}

/** Météo le long d'un tracé : du départ ([points] en tête) à l'arrivée (en queue), dans l'ordre du trajet. */
data class RouteWeatherReport(val points: List<RouteWeatherPoint>)

/** Logique pure de la météo sur le trajet : échantillonnage, heures de passage, aléas, phrase de résumé. */
object RouteWeather {
    /** Sous cette longueur, seuls le départ et l'arrivée sont interrogés. */
    const val SHORT_ROUTE_M = 30_000.0
    const val RAIN_MM_H = 0.5
    const val HEAVY_RAIN_MM_H = 4.0
    const val ICE_MAX_TEMP_C = 1.0
    const val FOG_VISIBILITY_M = 400.0
    const val STRONG_GUSTS_KMH = 70.0
    /** Sous ce cumul horaire, le temps est dit sec. */
    const val DRY_MM_H = 0.1
    private val FOG_CODES = setOf(45, 48)
    private val FREEZING_CODES = setOf(56, 57, 66, 67)
    private val STORM_CODES = 95..99
    private const val HOUR_MS = 3_600_000L

    /** Parts du trajet interrogées : départ, 25 %, 50 %, 75 %, arrivée ; départ et arrivée seulement sous 30 km. */
    fun fractions(distanceM: Double): List<Double> =
        if (distanceM < SHORT_ROUTE_M) listOf(0.0, 1.0) else listOf(0.0, 0.25, 0.5, 0.75, 1.0)

    /** Heure de passage à la part [fraction] du trajet : départ + durée × part (vitesse supposée régulière). */
    fun passingTime(departAtEpochMs: Long, durationSeconds: Double, fraction: Double): Long =
        departAtEpochMs + (durationSeconds.coerceAtLeast(0.0) * 1000.0 * fraction.coerceIn(0.0, 1.0)).toLong()

    /** Points à interroger ; vide si le tracé est inexploitable. */
    fun samples(route: Route, departAtEpochMs: Long): List<RouteWeatherSample> {
        if (route.geometry.size < 2 || !route.durationSeconds.isFinite() || !route.distanceMeters.isFinite()) return emptyList()
        val geo = RouteGeometry(route.geometry)
        if (geo.totalM <= 0.0) return emptyList()
        return fractions(route.distanceMeters).map { f ->
            val m = geo.totalM * f
            val a = geo.pointAt(m - 60.0)
            val b = geo.pointAt(m + 60.0)
            val course = if (a.distanceTo(b) < 15) null else Math.toDegrees(kotlin.math.atan2(
                (b.lon - a.lon) * kotlin.math.cos(Math.toRadians(a.lat)), b.lat - a.lat))
            RouteWeatherSample(geo.pointAt(m), route.distanceMeters * f, f, passingTime(departAtEpochMs, route.durationSeconds, f), course)
        }
    }

    /** Heure pleine la plus proche (secondes Unix) : c'est l'échéance horaire lue dans la prévision. */
    fun forecastHourEpochS(epochMs: Long): Long = Math.floorDiv(epochMs + HOUR_MS / 2, HOUR_MS) * 3600L

    /**
     * Aléas à un point, du plus grave au moins grave :
     * - orage : codes 95 à 99 ;
     * - verglas possible : température ≤ 1 °C avec précipitations, ou codes 56, 57, 66, 67 (bruine ou pluie verglaçante) ;
     * - neige : chute de neige > 0 ;
     * - forte pluie : précipitations ≥ 4 mm/h ; pluie : ≥ 0,5 mm/h (ni l'une ni l'autre quand il neige : le cumul est alors de la neige) ;
     * - brouillard : codes 45, 48 ou visibilité < 400 m ;
     * - rafales fortes : ≥ 70 km/h.
     */
    fun hazards(w: HourlyWeather): List<WeatherHazard> {
        val out = ArrayList<WeatherHazard>()
        val precipitation = w.precipitationMm ?: 0.0
        val snowing = (w.snowfallCm ?: 0.0) > 0.0
        val code = w.weatherCode
        if (code != null && code in STORM_CODES) out += WeatherHazard.STORM
        if ((w.temperatureC != null && w.temperatureC <= ICE_MAX_TEMP_C && precipitation > 0.0) || (code != null && code in FREEZING_CODES)) out += WeatherHazard.ICE
        if (snowing) out += WeatherHazard.SNOW
        if (!snowing && precipitation >= HEAVY_RAIN_MM_H) out += WeatherHazard.HEAVY_RAIN
        else if (!snowing && precipitation >= RAIN_MM_H) out += WeatherHazard.RAIN
        if ((code != null && code in FOG_CODES) || (w.visibilityM != null && w.visibilityM < FOG_VISIBILITY_M)) out += WeatherHazard.FOG
        if (w.gustsKmh != null && w.gustsKmh >= STRONG_GUSTS_KMH) out += WeatherHazard.STRONG_GUSTS
        return out.sortedDescending()
    }

    /**
     * Prévisions par lieu, dans l'ordre de la requête : pour chaque lieu, échéance (secondes Unix) → valeurs. Un seul lieu :
     * Open-Meteo rend un objet ; plusieurs : un tableau. Null si la réponse est illisible. Valeurs hors bornes physiques : ignorées.
     */
    fun parse(body: String, json: Json): List<Map<Long, HourlyWeather>>? = try {
        val locations = when (val root = json.parseToJsonElement(body)) {
            is JsonArray -> root.map { json.decodeFromJsonElement(OpenMeteoForecast.serializer(), it) }
            is JsonObject -> listOf(json.decodeFromJsonElement(OpenMeteoForecast.serializer(), root))
            else -> null
        }
        locations?.map { loc ->
            val h = loc.hourly
            val out = HashMap<Long, HourlyWeather>()
            h?.time?.forEachIndexed { i, t ->
                if (t == null) return@forEachIndexed
                out[t] = HourlyWeather(
                    temperatureC = h.temperature.at(i, -90.0, 60.0),
                    precipitationMm = h.precipitation.at(i, 0.0, 500.0),
                    snowfallCm = h.snowfall.at(i, 0.0, 500.0),
                    weatherCode = h.weatherCode.at(i, 0.0, 99.0)?.roundToInt(),
                    gustsKmh = h.gusts.at(i, 0.0, 500.0),
                    windKmh = h.windSpeed.at(i, 0.0, 500.0),
                    windFrom = h.direction.at(i, 0.0, 360.0),
                    visibilityM = h.visibility.at(i, 0.0, 1_000_000.0),
                )
            }
            out
        }
    } catch (e: Exception) {
        null
    }

    private fun List<Double?>?.at(i: Int, min: Double, max: Double): Double? = this?.getOrNull(i)?.takeIf { it.isFinite() && it in min..max }

    /** Rapport à partir des valeurs lues à chaque point ; null dès qu'un point n'a pas de prévision exploitable (hors horizon). */
    fun report(samples: List<RouteWeatherSample>, weather: List<HourlyWeather?>): RouteWeatherReport? {
        if (samples.size < 2 || samples.size != weather.size) return null
        val points = samples.zip(weather).map { (s, w) ->
            if (w == null || !w.usable) return null
            val cross = if (s.course != null && w.windFrom != null && w.windKmh != null)
                (abs(kotlin.math.sin(Math.toRadians(w.windFrom - s.course))) * w.windKmh).roundToInt() else null
            val start = samples.first().passingEpochMs
            val end = samples.last().passingEpochMs
            val sunset = if (s.fraction != 1.0 || end <= start) null else {
                fun night(t: Long) = fr.roadly.core.common.SunTimes.isNight(s.point.lat, s.point.lon, t)
                if (night(start) || !night(end)) null else {
                    var lo = start
                    var hi = end
                    repeat(16) {
                        val mid = lo + (hi - lo) / 2
                        if (night(mid)) hi = mid else lo = mid
                    }
                    hi
                }
            }
            RouteWeatherPoint(s.alongM, s.fraction, s.passingEpochMs, w, hazards(w), cross, s.point, sunset,
                s.course != null && w.weatherCode in 0..2 && fr.roadly.core.common.SunTimes.facingLowSun(
                    s.point.lat, s.point.lon, s.passingEpochMs, s.course))
        }
        return RouteWeatherReport(points)
    }

    /** « 6 °C », « −3 °C » (arrondi au degré). */
    fun temperature(celsius: Double): String {
        val t = celsius.roundToInt()
        return if (t < 0) "−${abs(t)} °C" else "$t °C"
    }

    /** « 15 h » : heure pleine la plus proche du passage, à l'heure locale. */
    fun aroundHour(epochMs: Long, zone: ZoneId): String =
        "${Instant.ofEpochSecond(forecastHourEpochS(epochMs)).atZone(zone).hour} h"

    /**
     * Phrase de la pastille. L'aléa le plus grave du trajet l'emporte ; il est situé à l'arrivée s'il y est prévu
     * (« Pluie à l'arrivée · 6 °C »), sinon au premier point concerné (« Neige vers 15 h, à 120 km », « Brouillard au départ · 4 °C »),
     * ou « sur tout le trajet » s'il l'est partout. Sans aléa : « Temps sec sur le trajet · 14 °C à l'arrivée ».
     */
    fun summary(report: RouteWeatherReport, zone: ZoneId = ZoneId.systemDefault()): String {
        val points = report.points
        val arrival = points.last()
        val arrivalTemp = arrival.weather.temperatureC?.let(::temperature)
        val worst = points.flatMap { it.hazards }.maxOrNull()
        if (worst == null) {
            val dry = points.all { (it.weather.precipitationMm ?: 0.0) < DRY_MM_H }
            val head = if (dry) "Temps sec sur le trajet" else "Pluie faible par endroits"
            return if (arrivalTemp != null) "$head · $arrivalTemp à l'arrivée" else head
        }
        val hit = points.filter { worst in it.hazards }
        val first = hit.first()
        return when {
            hit.size == points.size -> listOfNotNull("${worst.label} sur tout le trajet", arrivalTemp?.let { "$it à l'arrivée" }).joinToString(" · ")
            arrival in hit -> listOfNotNull("${worst.label} à l'arrivée", arrivalTemp).joinToString(" · ")
            first.isStart -> listOfNotNull("${worst.label} au départ", first.weather.temperatureC?.let(::temperature)).joinToString(" · ")
            else -> "${worst.label} vers ${aroundHour(first.passingEpochMs, zone)}, à ${Formatters.distance(first.alongM)}"
        }
    }

    /** Temps à un point, en clair : ses aléas, sinon l'état du ciel d'après le code temps. */
    fun condition(p: RouteWeatherPoint): String {
        if (p.hazards.isNotEmpty()) return p.hazards.joinToString(" · ") { it.label }
        if ((p.weather.precipitationMm ?: 0.0) >= DRY_MM_H) return "Pluie faible"
        return when (p.weather.weatherCode) {
            0 -> "Ciel dégagé"
            1, 2 -> "Peu nuageux"
            3 -> "Couvert"
            else -> "Temps sec"
        }
    }

    /** Repère du point dans la liste : « Départ », « à 80 km », « Arrivée ». */
    fun placeHint(p: RouteWeatherPoint): String = when {
        p.isStart -> "Départ"
        p.isArrival -> "Arrivée"
        else -> "à ${Formatters.distance(p.alongM)}"
    }
}

@Serializable
internal data class OpenMeteoForecast(val hourly: OpenMeteoHourly? = null)

@Serializable
internal data class OpenMeteoHourly(
    val time: List<Long?> = emptyList(),
    @SerialName("temperature_2m") val temperature: List<Double?>? = null,
    val precipitation: List<Double?>? = null,
    val snowfall: List<Double?>? = null,
    @SerialName("weather_code") val weatherCode: List<Double?>? = null,
    @SerialName("wind_gusts_10m") val gusts: List<Double?>? = null,
    @SerialName("wind_speed_10m") val windSpeed: List<Double?>? = null,
    @SerialName("wind_direction_10m") val direction: List<Double?>? = null,
    val visibility: List<Double?>? = null,
)
