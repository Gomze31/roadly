package fr.roadly.core.navigation

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import fr.roadly.core.common.Outcome
import fr.roadly.core.data.network.ApiClient
import fr.roadly.core.model.Route
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/** Météo prévue le long d'un tracé, à l'heure où l'on passe à chaque point ; `null` = inconnue (échec, hors horizon) : rien n'est affiché. */
interface RouteWeatherProvider {
    suspend fun along(route: Route, departAtEpochMs: Long): RouteWeatherReport?
}

/**
 * Open-Meteo (CC BY 4.0, sans clé) : une seule requête `forecast` pour tous les points (coordonnées séparées par des virgules),
 * variables horaires `temperature_2m, precipitation, snowfall, weather_code, wind_gusts_10m, visibility`.
 *
 * Vie privée : les coordonnées envoyées sont arrondies à deux décimales (≈ 1 km). Chaque valeur lue est gardée 15 minutes par
 * coordonnées arrondies et par échéance horaire : changer de variante ou rouvrir l'écran ne refait pas la requête.
 */
@Singleton
class OpenMeteoRouteWeatherProvider(
    private val api: ApiClient,
    private val json: Json,
    private val nowMs: () -> Long,
    private val baseUrl: String,
) : RouteWeatherProvider {
    @Inject constructor(api: ApiClient, json: Json) : this(api, json, System::currentTimeMillis, BASE_URL)

    private class Cached(val weather: HourlyWeather, val storedAtMs: Long)
    private val cache = LinkedHashMap<String, Cached>()

    override suspend fun along(route: Route, departAtEpochMs: Long): RouteWeatherReport? {
        val samples = RouteWeather.samples(route, departAtEpochMs)
        if (samples.size < 2) return null
        val now = nowMs()
        val days = forecastDays(now, samples.last().passingEpochMs) ?: return null
        val keys = samples.map { key(it) }
        cached(keys, now)?.let { return RouteWeather.report(samples, it) }
        val url = url(samples, days) ?: return null
        val body = (api.get(url) as? Outcome.Success)?.value ?: return null
        if (body.length > MAX_BODY_CHARS) return null
        val locations = RouteWeather.parse(body, json) ?: return null
        if (locations.size != samples.size) return null
        val weather = samples.mapIndexed { i, s -> locations[i][RouteWeather.forecastHourEpochS(s.passingEpochMs)] }
        store(keys, weather, now)
        return RouteWeather.report(samples, weather)
    }

    internal fun url(samples: List<RouteWeatherSample>, days: Int): HttpUrl? = baseUrl.toHttpUrlOrNull()?.newBuilder()
        ?.addQueryParameter("latitude", samples.joinToString(",") { rounded(it.point.lat) })
        ?.addQueryParameter("longitude", samples.joinToString(",") { rounded(it.point.lon) })
        ?.addQueryParameter("hourly", HOURLY)
        ?.addQueryParameter("timeformat", "unixtime")
        ?.addQueryParameter("forecast_days", days.toString())
        ?.build()

    private fun key(s: RouteWeatherSample) = "${rounded(s.point.lat)},${rounded(s.point.lon)},${RouteWeather.forecastHourEpochS(s.passingEpochMs)}"

    private fun cached(keys: List<String>, now: Long): List<HourlyWeather>? = synchronized(cache) {
        keys.map { k -> cache[k]?.takeIf { now - it.storedAtMs in 0..CACHE_MS }?.weather ?: return@synchronized null }
    }

    private fun store(keys: List<String>, weather: List<HourlyWeather?>, now: Long) = synchronized(cache) {
        keys.zip(weather).forEach { (k, w) -> if (w != null && w.usable) { cache.remove(k); cache[k] = Cached(w, now) } }
        val it = cache.entries.iterator()
        while (cache.size > MAX_CACHE_ENTRIES && it.hasNext()) { it.next(); it.remove() }
    }

    companion object {
        const val BASE_URL = "https://api.open-meteo.com/v1/forecast"
        const val HOURLY = "temperature_2m,precipitation,snowfall,weather_code,wind_gusts_10m,visibility,wind_speed_10m,wind_direction_10m"
        /** Horizon maximal de la prévision Open-Meteo (jours, aujourd'hui compris). */
        const val MAX_FORECAST_DAYS = 16
        const val CACHE_MS = 15 * 60_000L
        private const val MAX_CACHE_ENTRIES = 200
        /** Réponse attendue : ≈ 100 Ko pour 5 lieux sur 16 jours ; au-delà, elle est ignorée. */
        private const val MAX_BODY_CHARS = 1_000_000
        private const val DAY_MS = 86_400_000L

        /** Coordonnée arrondie à deux décimales (≈ 1 km) : c'est tout ce qui est envoyé. */
        fun rounded(degrees: Double): String = String.format(Locale.ROOT, "%.2f", degrees)

        /**
         * Nombre de jours de prévision à demander (jours UTC, aujourd'hui compris) pour couvrir [lastPassingMs] ; null si le
         * passage est déjà passé de plus d'une heure ou au-delà de l'horizon du modèle : pas de requête, pas de résultat.
         */
        fun forecastDays(nowMs: Long, lastPassingMs: Long): Int? {
            if (lastPassingMs < nowMs - 3_600_000L) return null
            // L'échéance lue est l'heure pleine la plus proche : elle peut tomber le lendemain à 00 h.
            val lastHourMs = RouteWeather.forecastHourEpochS(lastPassingMs) * 1000L
            val days = (Math.floorDiv(lastHourMs, DAY_MS) - Math.floorDiv(nowMs, DAY_MS)).toInt() + 1
            return days.coerceAtLeast(1).takeIf { it <= MAX_FORECAST_DAYS }
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RouteWeatherModule {
    @Binds abstract fun routeWeather(impl: OpenMeteoRouteWeatherProvider): RouteWeatherProvider
}
