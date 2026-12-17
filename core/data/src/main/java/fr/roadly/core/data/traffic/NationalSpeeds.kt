package fr.roadly.core.data.traffic

import fr.roadly.core.common.Outcome
import fr.roadly.core.data.network.ApiClient
import fr.roadly.core.model.GeoPoint
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.OffsetDateTime

data class SpeedSection(val fromM: Double, val toM: Double, val kmh: Double, val atMs: Long)

internal object QtvParser {
    private val block = Regex("<siteMeasurements>(.*?)</siteMeasurements>", RegexOption.DOT_MATCHES_ALL)
    private val id = Regex("""<measurementSiteReference\b[^>]*\bid="([^"]+)"""")
    private val date = Regex("<measurementTimeDefault>([^<]+)<")
    private val speed = Regex("""<averageVehicleSpeed\s+[^>]*numberOfInputValuesUsed="([0-9]+)"[^>]*>\s*<speed>([0-9.]+)<""")

    fun parse(xml: String): Map<String, Pair<Long, Double>> = buildMap {
        for (m in block.findAll(xml)) {
            val body = m.groupValues[1]
            val sample = speed.find(body)?.groupValues ?: continue
            if ((sample[1].toIntOrNull() ?: 0) < 3) continue
            val kmh = sample[2].toDoubleOrNull()?.takeIf { it in 2.0..160.0 } ?: continue
            val site = id.find(body)?.groupValues?.get(1) ?: continue
            val stamp = date.find(body)?.groupValues?.get(1) ?: continue
            val at = runCatching { OffsetDateTime.parse(stamp).toInstant().toEpochMilli() }.getOrNull() ?: continue
            put(site, at to kmh)
        }
    }
}

internal class NationalSpeeds(private val api: ApiClient) {
    private val mutex = Mutex()
    private var last = 0L
    private var samples = emptyMap<String, Pair<Long, Double>>()

    suspend fun along(points: List<GeoPoint>): List<SpeedSection> {
        val sections = Traficolor.sections(points)
        if (sections.isEmpty()) return emptyList()
        val values = mutex.withLock {
            val now = System.currentTimeMillis()
            if (now - last !in 0L until 115_000L) {
                val url = "https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/QTV-DIR/qtvDir.xml"
                val result = api.get(url.toHttpUrl(), retryRateLimited = false)
                if (result is Outcome.Success) samples = QtvParser.parse(result.value)
                last = now
            }
            samples
        }
        return sections.mapNotNull { s ->
            val (time, speed) = values[s.station.id] ?: return@mapNotNull null
            SpeedSection(s.start, s.end, speed, time)
        }
    }
}
