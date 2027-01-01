package fr.roadly.core.navigation

import fr.roadly.core.common.AppError
import fr.roadly.core.common.Outcome
import fr.roadly.core.common.flatMap
import fr.roadly.core.data.network.ApiClient
import fr.roadly.core.model.GeoPoint
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import javax.inject.Inject
import javax.inject.Singleton

/** Pluie en cours à une position ; `null` = inconnue (jamais devinée). */
data class DrivingWeather(val wet: Boolean?, val code: Int? = null, val temperature: Int? = null)

interface RainProvider {
    suspend fun conditions(at: GeoPoint): DrivingWeather = DrivingWeather((isRaining(at) as? Outcome.Success)?.value)
    suspend fun isRaining(at: GeoPoint): Outcome<Boolean?>
}

class NoopRainProvider @Inject constructor() : RainProvider {
    override suspend fun isRaining(at: GeoPoint): Outcome<Boolean?> = Outcome.Success(null)
}

/** Open-Meteo (CC BY 4.0, sans clé) : `current=rain,precipitation`, pluie si ≥ 0,1 mm sur l'intervalle courant. */
@Singleton
class OpenMeteoRainProvider @Inject constructor(private val api: ApiClient, private val json: Json) : RainProvider {
    override suspend fun conditions(at: GeoPoint) = (fetch(at) as? Outcome.Success)?.value ?: DrivingWeather(null)
    override suspend fun isRaining(at: GeoPoint): Outcome<Boolean?> = fetch(at).flatMap { Outcome.Success(it.wet) }
    private suspend fun fetch(at: GeoPoint): Outcome<DrivingWeather> {
        val url = "https://api.open-meteo.com/v1/forecast".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("latitude", String.format(java.util.Locale.ROOT, "%.3f", at.lat))
            ?.addQueryParameter("longitude", String.format(java.util.Locale.ROOT, "%.3f", at.lon))
            ?.addQueryParameter("current", "rain,precipitation,weather_code,temperature_2m")
            ?.build() ?: return Outcome.Failure(AppError.ProviderUnavailable("open-meteo"))
        return api.get(url).flatMap { body ->
            try {
                val c = json.decodeFromString(OpenMeteoResponse.serializer(), body).current
                Outcome.Success(DrivingWeather(c?.let { (it.rain ?: 0.0) >= RAIN_MM || (it.precipitation ?: 0.0) >= RAIN_MM },
                    c?.weather_code, c?.temperature_2m?.takeIf { it in -90.0..65.0 }?.let { Math.round(it).toInt() }))
            } catch (e: Exception) {
                Outcome.Failure(AppError.Parse(e.message ?: "open-meteo"))
            }
        }
    }

    companion object { const val RAIN_MM = 0.1 }
}

@Serializable internal data class OpenMeteoResponse(val current: OpenMeteoCurrent? = null)
@Serializable internal data class OpenMeteoCurrent(val rain: Double? = null, val precipitation: Double? = null, val weather_code: Int? = null, val temperature_2m: Double? = null)

/** Règles de limitation : abaissement par temps de pluie (code de la route, art. R413-2). */
object SpeedLimitRules {
    fun rainReduced(limitKmh: Int): Int = when {
        limitKmh >= 130 -> 110
        limitKmh >= 110 -> 100
        limitKmh >= 90 -> 80
        else -> limitKmh
    }

    /**
     * Permis probatoire (art. R413-5) : 110 sur les sections à 130, 100 sur celles à 110, 80 sur celles à 90. Les paliers sont
     * ceux de la pluie et ne se cumulent pas avec elle ; une limitation déjà égale ou inférieure reste inchangée.
     */
    fun probationaryReduced(limitKmh: Int): Int = rainReduced(limitKmh)
}
