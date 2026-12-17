package fr.roadly.core.data.traffic

import fr.roadly.core.common.Outcome
import fr.roadly.core.data.network.ApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import javax.inject.Inject
import javax.inject.Singleton

/** Événements de circulation officiels ; interface pour les doubles de test. */
data class IncidentFeed(val events: List<TrafficEvent>, val publishedAtMs: Long)

interface TrafficSource {
    suspend fun speeds(route: List<fr.roadly.core.model.GeoPoint>): List<SpeedSection> = emptyList()
    suspend fun incidents(): IncidentFeed? = IncidentFeed(events(), System.currentTimeMillis())
    suspend fun measurements(route: List<fr.roadly.core.model.GeoPoint>): List<fr.roadly.core.model.TrafficSpan> = emptyList()
    /** Événements actifs (cache de [TrafficRepository.MAX_AGE_MS]) ; dernière liste connue si le réseau échoue, vide sinon. */
    suspend fun events(): List<TrafficEvent>
}

/**
 * Bison Futé, événements des DIR sur le réseau routier national (DATEX II, données publiques). ~150 Ko compressés,
 * téléchargés au plus toutes les 5 minutes, seulement quand un écran en a besoin (itinéraires, guidage, Android Auto).
 */
@Singleton
class TrafficRepository @Inject constructor(private val api: ApiClient) : TrafficSource {
    private val mutex = Mutex()
    private var cached: List<TrafficEvent> = emptyList()
    private var fetchedAt = 0L
    private var publishedAt = 0L
    private val measurements = TrafficMeasurements(api)
    private val speedFeed = NationalSpeeds(api)
    private val metro = MetroTraffic(api)
    override suspend fun speeds(route: List<fr.roadly.core.model.GeoPoint>) = withContext(Dispatchers.Default) {
        (speedFeed.along(route) + metro.along(route).speeds).sortedBy { it.fromM }
    }
    override suspend fun measurements(route: List<fr.roadly.core.model.GeoPoint>) = withContext(Dispatchers.Default) {
        (measurements.measure(Traficolor.sections(route)) + metro.along(route).spans).sortedBy { it.startM }
    }

    override suspend fun incidents(): IncidentFeed? {
        events()
        return mutex.withLock { if (publishedAt == 0L) null else IncidentFeed(cached, publishedAt) }
    }

    override suspend fun events(): List<TrafficEvent> = mutex.withLock {
        val now = System.currentTimeMillis()
        if (now - fetchedAt in 0 until MAX_AGE_MS && fetchedAt != 0L) return active(now)
        when (val r = api.get(URL.toHttpUrl())) {
            is Outcome.Success -> {
                val parsed = withContext(Dispatchers.Default) { DatexParser.parse(r.value, now) }
                val stamp = Regex("<(?:[a-zA-Z0-9_]+:)?publicationTime>([^<]+)<").find(r.value)?.groupValues?.get(1)
                val time = runCatching { java.time.OffsetDateTime.parse(stamp).toInstant().toEpochMilli() }.getOrNull()
                if (time != null && "SituationPublication" in r.value && time >= publishedAt) {
                    cached = parsed
                    publishedAt = time
                    fetchedAt = now
                }
            }
            is Outcome.Failure -> Unit
        }
        return active(now)
    }

    private fun active(now: Long) = cached.filter { (it.endEpochMs ?: Long.MAX_VALUE) > now }

    companion object {
        const val URL = "https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/Evenementiel-DIR/grt/RRN/content.xml"
        const val MAX_AGE_MS = 5 * 60 * 1000L
    }
}
