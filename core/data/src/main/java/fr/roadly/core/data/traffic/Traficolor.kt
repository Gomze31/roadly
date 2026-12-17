package fr.roadly.core.data.traffic

import fr.roadly.core.common.Outcome
import fr.roadly.core.data.network.ApiClient
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.TrafficLevel
import fr.roadly.core.model.TrafficSpan
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.OffsetDateTime

internal data class Station(val feed: String, val id: String, val road: String, val from: GeoPoint, val to: GeoPoint)
internal data class Section(val station: Station, val start: Double, val end: Double)
internal data class Reading(val level: TrafficLevel, val time: Long)

internal object Traficolor {
    private val stations by lazy {
        javaClass.getResourceAsStream("/roadly-traffic.csv")?.bufferedReader()?.useLines { rows ->
            rows.map { line ->
                val r = line.split(';')
                Station(r[0], r[1], r[2], GeoPoint(r[4].toDouble(), r[3].toDouble()), GeoPoint(r[6].toDouble(), r[5].toDouble()))
            }.toList()
        }.orEmpty()
    }

    fun sections(route: List<GeoPoint>, sites: List<Station> = stations, maxOffsetM: Double = 45.0): List<Section> {
        if (route.size < 2) return emptyList()
        val lat = route.minOf { it.lat } - .001..route.maxOf { it.lat } + .001
        val lon = route.minOf { it.lon } - .001..route.maxOf { it.lon } + .001
        val cum = DoubleArray(route.size)
        for (i in 1 until route.size) cum[i] = cum[i - 1] + route[i - 1].distanceTo(route[i])
        return sites.mapNotNull { site ->
            if (site.from.lat !in lat || site.from.lon !in lon || site.to.lat !in lat || site.to.lon !in lon) return@mapNotNull null
            val a = TrafficOnRoute.project(route, cum, site.from)
            if (a.offsetM > maxOffsetM) return@mapNotNull null
            val b = TrafficOnRoute.project(route, cum, site.to)
            val chord = site.from.distanceTo(site.to)
            // Les deux extrémités doivent être sur la route, dans le bon ordre et sans grand détour.
            if (b.offsetM > maxOffsetM || b.alongM - a.alongM !in chord * .75..chord * 1.45) return@mapNotNull null
            Section(site, a.alongM, b.alongM)
        }.sortedBy { it.start }
    }

    private val file = Regex("""href="([A-Za-z0-9_]+_DataTRT_\d{8}_\d{6}\.xml)"""")
    fun latest(html: String): String? = file.findAll(html).map { it.groupValues[1] }.maxByOrNull { it.takeLast(19) }

    private val block = Regex("<siteMeasurements>(.*?)</siteMeasurements>", RegexOption.DOT_MATCHES_ALL)
    private val id = Regex("""<measurementSiteReference\b[^>]*\bid="([^"]+)"""")
    private val date = Regex("<measurementTimeDefault>([^<]+)<")
    private val status = Regex("<trafficStatusValue>([^<]+)<")
    fun parse(xml: String): Map<String, Reading> = buildMap {
        for (match in block.findAll(xml)) {
            val body = match.groupValues[1]
            val key = id.find(body)?.groupValues?.get(1) ?: continue
            val stamp = date.find(body)?.groupValues?.get(1) ?: continue
            val time = runCatching { OffsetDateTime.parse(stamp).toInstant().toEpochMilli() }.getOrNull() ?: continue
            val level = when (status.find(body)?.groupValues?.get(1)) {
                "freeFlow" -> TrafficLevel.FREE
                "heavy" -> TrafficLevel.HEAVY
                "congested" -> TrafficLevel.CONGESTED
                "impossible" -> TrafficLevel.BLOCKED
                else -> continue
            }
            put(key, Reading(level, time))
        }
    }
}

internal class TrafficMeasurements(private val api: ApiClient) {
    private val mutex = Mutex()
    private val cache = mutableMapOf<String, Pair<Long, Map<String, Reading>>>()

    private suspend fun readings(feed: String): Map<String, Reading> = mutex.withLock {
        val now = System.currentTimeMillis()
        cache[feed]?.let { if (now - it.first in 0 until 110_000L) return it.second }
        val url = "https://tipi.bison-fute.gouv.fr/bison-fute-ouvert/publicationsDIR/TRAFICOLOR-DIR/$feed/"
        val listing = (api.get(url.toHttpUrl(), retryRateLimited = false) as? Outcome.Success)?.value
        val filename = listing?.let(Traficolor::latest)
        val xml = filename?.let { (api.get((url + it).toHttpUrl(), retryRateLimited = false) as? Outcome.Success)?.value }
        val values = xml?.let(Traficolor::parse).orEmpty()
        cache[feed] = now to values
        values
    }

    suspend fun measure(sections: List<Section>): List<TrafficSpan> =
        sections.groupBy { it.station.feed }.flatMap { (feed, group) ->
            val values = readings(feed)
            group.mapNotNull { s ->
                val r = values[s.station.id] ?: return@mapNotNull null
                TrafficSpan(s.start, s.end, s.station.road, r.level, r.time)
            }
        }.sortedBy { it.startM }
}
