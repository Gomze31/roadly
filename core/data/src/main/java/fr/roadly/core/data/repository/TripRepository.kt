package fr.roadly.core.data.repository

import fr.roadly.core.data.db.TripDao
import fr.roadly.core.data.db.TripEntity
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.MonthStats
import fr.roadly.core.model.TravelMode
import fr.roadly.core.model.Trip
import fr.roadly.core.model.TripPoint
import fr.roadly.core.model.TripStats
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

interface TripRepository {
    /** Trajets du plus récent au plus ancien, **sans leur tracé** (`points` vide) ; le tracé d'un trajet se lit avec [byId]. */
    val trips: Flow<List<Trip>>
    suspend fun byId(id: Long): Trip?
    suspend fun save(trip: Trip): Long
    suspend fun delete(id: Long)
    suspend fun clear()
    /** Niveau de batterie saisi à l'arrivée (trottinette) : sert à calibrer l'estimation d'autonomie. */
    suspend fun setBatteryEnd(id: Long, pct: Int?) {}
    /** Péage payé sur ce trajet, saisi par l'utilisateur ; null l'efface. */
    suspend fun setToll(id: Long, eur: Double?) {}
}

@Singleton
class RoomTripRepository @Inject constructor(private val dao: TripDao) : TripRepository {
    // Résumés seulement (`points` vide) : le tracé d'un trajet se charge avec [byId] (écran de relecture).
    override val trips: Flow<List<Trip>> = dao.observeSummaries().map { list -> list.map { it.toModel() } }
    override suspend fun byId(id: Long): Trip? = dao.byId(id)?.toModel()
    override suspend fun save(trip: Trip): Long = dao.insert(trip.toEntity())
    override suspend fun delete(id: Long) = dao.delete(id)
    override suspend fun clear() = dao.clear()
    override suspend fun setBatteryEnd(id: Long, pct: Int?) = dao.setBatteryEnd(id, pct?.coerceIn(0, 100))
    override suspend fun setToll(id: Long, eur: Double?) = dao.setToll(id, eur?.takeIf { it.isFinite() && it > 0.0 }?.coerceAtMost(TollInput.MAX_EUR))
}

/** Points sérialisés en `t,lat,lon,v;…` : compact, lisible, sans dépendance JSON dans la base. */
object TripPointsCodec {
    fun encode(points: List<TripPoint>): String = points.joinToString(";") { p ->
        String.format(Locale.ROOT, "%d,%.5f,%.5f,%s", p.tMs, p.point.lat, p.point.lon, p.speedKmh?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "")
    }

    fun decode(csv: String): List<TripPoint> = csv.split(';').mapNotNull { row ->
        val c = row.split(',')
        if (c.size < 3) return@mapNotNull null
        val t = c[0].toLongOrNull() ?: return@mapNotNull null
        val lat = c[1].toDoubleOrNull() ?: return@mapNotNull null
        val lon = c[2].toDoubleOrNull() ?: return@mapNotNull null
        TripPoint(t, GeoPoint(lat, lon), c.getOrNull(3)?.toDoubleOrNull())
    }
}

/** Totaux d'une liste de trajets : carburant estimé et péages saisis séparés, trajets motorisés sans coût carburant comptés. */
fun List<Trip>.stats(): TripStats = TripStats(
    size, sumOf { it.distanceM }, sumOf { it.durationS }, sumOf { it.costEur ?: 0.0 },
    tollEur = sumOf { it.tollEur ?: 0.0 }, uncosted = count { it.expectsFuelCost && it.costEur == null },
)

/** Totaux des trajets commencés après [sinceEpochMs]. */
fun List<Trip>.statsSince(sinceEpochMs: Long): TripStats = filter { it.startedAtEpochMs >= sinceEpochMs }.stats()

/** Historique mensuel : un bilan par mois calendaire du fuseau [zone] (celui du téléphone), du plus récent au plus ancien. */
fun List<Trip>.monthlyStats(zone: ZoneId, limit: Int = 12): List<MonthStats> =
    groupBy { YearMonth.from(Instant.ofEpochMilli(it.startedAtEpochMs).atZone(zone)) }
        .toSortedMap(compareByDescending { it })
        .entries.take(limit)
        .map { (month, trips) -> MonthStats(month.year, month.monthValue, trips.stats()) }

/** Péage saisi à la main : euros, virgule ou point ; champ vide ou zéro = pas de péage. */
sealed interface TollInput {
    data object Clear : TollInput
    data object Invalid : TollInput
    data class Value(val eur: Double) : TollInput

    companion object {
        /** Au-delà, une faute de frappe est plus probable qu'un péage (le plus cher de France reste sous 100 €). */
        const val MAX_EUR = 500.0

        fun parse(text: String): TollInput {
            val cleaned = text.replace("€", "").trim().replace(',', '.')
            if (cleaned.isEmpty()) return Clear
            val eur = cleaned.toDoubleOrNull() ?: return Invalid
            return when {
                !eur.isFinite() || eur < 0.0 || eur > MAX_EUR -> Invalid
                eur == 0.0 -> Clear
                else -> Value(eur)
            }
        }
    }
}

internal fun TripEntity.toModel() = Trip(
    id, startedAt, endedAt, destinationName, distanceM, durationS, maxSpeedKmh, costEur, arrived, TripPointsCodec.decode(pointsCsv),
    travelMode = travelMode?.let { m -> runCatching { TravelMode.valueOf(m) }.getOrNull() } ?: TravelMode.CAR,
    ascentM = ascentM, descentM = descentM, energyModelWh = energyModelWh,
    batteryStartPct = batteryStartPct, batteryEndPct = batteryEndPct, scooterProfileId = scooterProfileId, tollEur = tollEur,
)
internal fun Trip.toEntity() = TripEntity(
    id, startedAtEpochMs, endedAtEpochMs, destinationName, distanceM, durationS, maxSpeedKmh, costEur, arrived, TripPointsCodec.encode(points),
    travelMode = travelMode.name, ascentM = ascentM, descentM = descentM, energyModelWh = energyModelWh,
    batteryStartPct = batteryStartPct, batteryEndPct = batteryEndPct, scooterProfileId = scooterProfileId, tollEur = tollEur,
)
