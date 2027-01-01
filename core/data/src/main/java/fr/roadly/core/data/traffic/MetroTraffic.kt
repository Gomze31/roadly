package fr.roadly.core.data.traffic

import fr.roadly.core.common.Outcome
import fr.roadly.core.data.network.ApiClient
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.TrafficLevel
import fr.roadly.core.model.TrafficSpan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.time.OffsetDateTime

internal enum class Metro(val base: String, val lat: ClosedFloatingPointRange<Double>, val lon: ClosedFloatingPointRange<Double>) {
    STRASBOURG("https://data.strasbourg.eu/api/explore/v2.1/catalog/datasets/sirac_flux_trafic", 48.35..48.80, 7.45..7.98),
    NANTES("https://data.nantesmetropole.fr/api/explore/v2.1/catalog/datasets/244400404_fluidite-axes-routiers-nantes-metropole", 47.05..47.42, -1.90..-1.30),
    RENNES("https://data.rennesmetropole.fr/api/explore/v2.1/catalog/datasets/etat-du-trafic-en-temps-reel", 47.89..48.37, -2.05..-1.36),
    BORDEAUX("https://datahub.bordeaux-metropole.fr/api/explore/v2.1/catalog/datasets/ci_trafi_l", 44.65..45.10, -0.91..-0.31),
}

internal data class MetroReading(val site: Station, val level: TrafficLevel, val time: Long, val kmh: Double?)
internal data class MetroResult(val spans: List<TrafficSpan>, val speeds: List<SpeedSection>)

internal object MetroParser {
    fun parse(city: Metro, json: String): List<MetroReading> = Json.parseToJsonElement(json).jsonArray.mapNotNull { item ->
        runCatching { reading(city, item.jsonObject) }.getOrNull()
    }

    private fun reading(city: Metro, row: JsonObject): MetroReading? {
        fun value(key: String) = row[key]?.jsonPrimitive?.contentOrNull
        if (city == Metro.STRASBOURG && value("name")?.trim()?.startsWith("cycl", true) != false) return null
        val level = if (city == Metro.STRASBOURG) when (value("etat")) {
            "1" -> TrafficLevel.FREE
            "2" -> TrafficLevel.HEAVY
            "3" -> TrafficLevel.CONGESTED
            else -> return null
        } else when (value("trafficstatus") ?: value("etat") ?: value("etat_trafic")) {
            "freeFlow", "FLUIDE", "Fluide" -> TrafficLevel.FREE
            "heavy", "DENSE", "Dense", "Ralenti" -> TrafficLevel.HEAVY
            "congested", "EMBOUTEILLE", "Saturé", "Bloqué", "Embouteillé" -> TrafficLevel.CONGESTED
            else -> return null
        }
        val stamp = OffsetDateTime.parse(value("datetime") ?: value("mdate") ?: value("mf1_hd") ?: value("ts") ?: return null).toInstant().toEpochMilli()
        val shape = row.getValue("geo_shape").jsonObject.getValue("geometry").jsonObject
        if (shape.getValue("type").jsonPrimitive.content != "LineString") return null
        val coords = shape.getValue("coordinates").jsonArray
        fun point(pair: JsonElement) = GeoPoint(pair.jsonArray[1].jsonPrimitive.double, pair.jsonArray[0].jsonPrimitive.double)
        val a = point(coords.first())
        val b = point(coords.last())
        if (a.distanceTo(b) < 70) return null
        val id = value("predefinedlocationreference") ?: value("ident") ?: value("cha_id") ?: return null
        val station = Station(city.name, id, value("denomination") ?: value("commune") ?: value("cha_lib") ?: value("name") ?: city.name, a, b)
        val speed = if (city == Metro.NANTES) {
            // Le flux peut indiquer une vitesse même sans passage de véhicule.
            value("mf1_vit")?.toDoubleOrNull()?.takeIf {
                it in 2.0..160.0 && (value("mf1_debit")?.toDoubleOrNull() ?: 0.0) > 0
            }
        } else value("averagevehiclespeed")?.toDoubleOrNull()?.takeIf {
            it in 2.0..160.0 && (value("traveltimereliability")?.toDoubleOrNull() ?: 0.0) >= 60
        }
        return MetroReading(station, level, stamp, speed)
    }

    fun match(points: List<GeoPoint>, city: Metro, readings: List<MetroReading>): MetroResult {
        fun inside(i: Int) = points[i].lat in city.lat && points[i].lon in city.lon
        val start = points.indices.firstOrNull(::inside) ?: return MetroResult(emptyList(), emptyList())
        val end = points.indices.last(::inside)
        val offset = (1..start).sumOf { points[it - 1].distanceTo(points[it]) }
        val bySite = readings.associateBy { it.site }
        val spans = mutableListOf<TrafficSpan>()
        val speeds = mutableListOf<SpeedSection>()
        for (s in Traficolor.sections(points.subList(start, end + 1), bySite.keys.toList(), 22.0)) {
            val r = bySite.getValue(s.station)
            spans += TrafficSpan(offset + s.start, offset + s.end, s.station.road, r.level, r.time)
            r.kmh?.let { speeds += SpeedSection(offset + s.start, offset + s.end, it, r.time) }
        }
        return MetroResult(spans, speeds)
    }
}

/** Un export par métropole, sans coordonnées dans la requête. */
internal class MetroTraffic(private val api: ApiClient) {
    private val lock = Mutex()
    private val cache = mutableMapOf<Metro, Pair<Long, List<MetroReading>>>()
    private var last: List<GeoPoint>? = null
    private var lastAt = 0L
    private var result = MetroResult(emptyList(), emptyList())

    suspend fun along(points: List<GeoPoint>): MetroResult = lock.withLock {
        val now = System.currentTimeMillis()
        if (points === last && now - lastAt in 0..110_000L) return result
        val parts = Metro.entries.mapNotNull { city ->
            if (points.none { it.lat in city.lat && it.lon in city.lon }) return@mapNotNull null
            try {
                val readings = cache[city]?.takeIf { now - it.first in 0..240_000L }?.second ?: run {
                    val response = api.get((city.base + "/exports/json").toHttpUrl(), retryRateLimited = false)
                    val rows = if (response is Outcome.Success) MetroParser.parse(city, response.value) else emptyList()
                    cache[city] = now to rows
                    rows
                }
                MetroParser.match(points, city, readings.filter { now - it.time in -60_000L..900_000L })
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        }
        last = points
        lastAt = now
        result = MetroResult(parts.flatMap { it.spans }, parts.flatMap { it.speeds })
        result
    }
}
