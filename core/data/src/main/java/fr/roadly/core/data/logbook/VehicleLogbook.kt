package fr.roadly.core.data.logbook

import fr.roadly.core.model.TravelMode
import fr.roadly.core.model.Trip
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.roundToInt

/** Échéances d'entretien prévues d'office ; [CUSTOM] = entrée libre nommée par l'utilisateur. */
enum class MaintenanceKind { TECHNICAL_INSPECTION, SERVICE, INSURANCE, TYRES, TIMING_BELT, CUSTOM }

/**
 * Une échéance du carnet. Les dates sont des jours depuis 1970 ([LocalDate.toEpochDay]). Tout champ null = non renseigné :
 * l'échéance suivante n'est calculée que si la dernière réalisation **et** l'intervalle correspondant sont connus.
 * Une échéance d'office a pour [id] le nom de son [kind] (une seule par type).
 */
@Serializable
data class MaintenanceItem(
    val id: String,
    val kind: String,
    /** Nom saisi (entrées libres seulement). */
    val label: String? = null,
    val lastDoneEpochDay: Long? = null,
    val lastDoneKm: Int? = null,
    val intervalMonths: Int? = null,
    val intervalKm: Int? = null,
)

/** Un plein (ou une recharge) : [quantity] en litres, ou en kWh pour un véhicule électrique ; [full] = réservoir rempli. */
@Serializable
data class FuelFill(
    val id: String,
    val epochDay: Long,
    val odometerKm: Int,
    val quantity: Double,
    val totalEur: Double,
    val full: Boolean = true,
)

/** Kilométrage relevé par l'utilisateur à l'instant [atEpochMs]. */
@Serializable
data class OdometerReading(val km: Int, val atEpochMs: Long)

/** Carnet du véhicule : il ne vit que sur ce téléphone (et dans la sauvegarde exportée par l'utilisateur). */
@Serializable
data class VehicleLogbook(
    val odometer: OdometerReading? = null,
    val maintenance: List<MaintenanceItem> = emptyList(),
    val fills: List<FuelFill> = emptyList(),
)

enum class DueStatus { UNKNOWN, OK, SOON, LATE }

/** Prochaine échéance d'une entrée ; [daysLeft] / [kmLeft] négatifs = dépassée. Null = inconnu (jamais inventé). */
data class Due(val dueEpochDay: Long?, val dueKm: Int?, val daysLeft: Long?, val kmLeft: Int?, val status: DueStatus)

/** Kilométrage courant ; [estimated] = relevé prolongé par la distance des trajets enregistrés depuis (à afficher avec « ≈ »). */
data class Odometer(val km: Int, val estimated: Boolean)

/** Consommation mesurée entre deux pleins complets (le second : [fillId], daté de [epochDay]) ; les pleins partiels intermédiaires sont comptés. */
data class ConsumptionSegment(val epochDay: Long, val distanceKm: Int, val quantity: Double, val costEur: Double, val fillId: String = "") {
    val per100Km: Double get() = quantity / distanceKm * 100.0
}

/** Bilan des pleins. [averagePer100Km] et [costPerKmEur] sont null tant que deux pleins complets ne se suivent pas. */
data class FuelStats(
    val segments: List<ConsumptionSegment>,
    val averagePer100Km: Double?,
    val costPerKmEur: Double?,
    /** Dépense par mois, du plus récent au plus ancien. */
    val monthlySpend: List<Pair<YearMonth, Double>>,
)

/** Carnet prêt à afficher : kilométrage courant, échéances calculées, nombre d'échéances à signaler. */
data class LogbookSnapshot(
    val logbook: VehicleLogbook = VehicleLogbook(),
    val odometer: Odometer? = null,
    /** Les cinq échéances d'office (renseignées ou non), puis les entrées libres. */
    val maintenance: List<Pair<MaintenanceItem, Due>> = emptyList(),
    val late: Int = 0,
    val soon: Int = 0,
)

/** Règles du carnet : bornes, échéances, kilométrage, consommation, (dé)codage JSON tolérant. Fonctions pures. */
object Logbook {
    const val MAX_MAINTENANCE = 50
    /** Vingt ans de pleins hebdomadaires. */
    const val MAX_FILLS = 1_000
    const val MAX_LABEL_CHARS = 60
    const val MAX_ID_CHARS = 64
    const val MAX_KM = 2_000_000
    const val MAX_INTERVAL_KM = 500_000
    const val MAX_INTERVAL_MONTHS = 240
    /** Litres ou kWh par plein. */
    const val MAX_QUANTITY = 500.0
    const val MAX_FILL_EUR = 2_000.0
    /** 1970-01-01 à 2199-12-31. */
    const val MAX_EPOCH_DAY = 84_005L
    const val SOON_DAYS = 30L
    const val SOON_KM = 1_000
    /** Bornes d'une consommation mesurée proposée au profil (L ou kWh aux 100 km). */
    const val MIN_PER_100 = 0.5
    const val MAX_PER_100 = 99.0

    private val standardKinds = MaintenanceKind.entries.filter { it != MaintenanceKind.CUSTOM }
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    fun kindOf(item: MaintenanceItem): MaintenanceKind? = MaintenanceKind.entries.firstOrNull { it.name == item.kind }

    // ── Validation ──────────────────────────────────────────────────────────

    /** [item] nettoyé (nom borné), ou null s'il est inutilisable : type inconnu, valeur hors bornes, entrée libre sans nom. */
    fun sanitize(item: MaintenanceItem): MaintenanceItem? {
        val kind = kindOf(item) ?: return null
        if (item.id.isBlank() || item.id.length > MAX_ID_CHARS) return null
        if (kind != MaintenanceKind.CUSTOM && item.id != kind.name) return null
        if (kind == MaintenanceKind.CUSTOM && standardKinds.any { it.name == item.id }) return null
        val label = item.label?.trim()?.replace(Regex("\\s+"), " ")?.take(MAX_LABEL_CHARS)?.ifEmpty { null }
        if (kind == MaintenanceKind.CUSTOM && label == null) return null
        if (item.lastDoneEpochDay != null && item.lastDoneEpochDay !in 0..MAX_EPOCH_DAY) return null
        if (item.lastDoneKm != null && item.lastDoneKm !in 0..MAX_KM) return null
        if (item.intervalMonths != null && item.intervalMonths !in 1..MAX_INTERVAL_MONTHS) return null
        if (item.intervalKm != null && item.intervalKm !in 1..MAX_INTERVAL_KM) return null
        return item.copy(label = if (kind == MaintenanceKind.CUSTOM) label else null)
    }

    fun isValid(fill: FuelFill): Boolean =
        fill.id.isNotBlank() && fill.id.length <= MAX_ID_CHARS && fill.epochDay in 0..MAX_EPOCH_DAY && fill.odometerKm in 0..MAX_KM &&
            fill.quantity.isFinite() && fill.quantity > 0.0 && fill.quantity <= MAX_QUANTITY &&
            fill.totalEur.isFinite() && fill.totalEur >= 0.0 && fill.totalEur <= MAX_FILL_EUR

    fun isValid(reading: OdometerReading): Boolean = reading.km in 0..MAX_KM && reading.atEpochMs >= 0

    /** Carnet réduit à ses lignes valides, sans doublon d'identifiant, sous les plafonds (les pleins les plus récents sont gardés). */
    fun sanitize(book: VehicleLogbook): VehicleLogbook = VehicleLogbook(
        odometer = book.odometer?.takeIf(::isValid),
        maintenance = book.maintenance.mapNotNull(::sanitize).distinctBy { it.id }.take(MAX_MAINTENANCE),
        fills = sortedFills(book.fills.filter(::isValid).distinctBy { it.id }).takeLast(MAX_FILLS),
    )

    /** Nombre de lignes (échéances, pleins, relevé) que [sanitize] écarterait de [book] parce qu'invalides ou en double. */
    fun rejectedRows(book: VehicleLogbook): Int {
        val clean = sanitize(book)
        return (book.maintenance.size - clean.maintenance.size) + (book.fills.size - clean.fills.size) +
            (if (book.odometer != null && clean.odometer == null) 1 else 0)
    }

    /** Du plus ancien au plus récent (date, puis kilométrage). */
    fun sortedFills(fills: List<FuelFill>): List<FuelFill> = fills.sortedWith(compareBy<FuelFill> { it.epochDay }.thenBy { it.odometerKm })

    // ── Modifications ───────────────────────────────────────────────────────

    /** Ajoute ou remplace l'échéance de même identifiant ; inchangé si [item] est invalide ou si le plafond est atteint. */
    fun upsert(book: VehicleLogbook, item: MaintenanceItem): VehicleLogbook {
        val clean = sanitize(item) ?: return book
        val exists = book.maintenance.any { it.id == clean.id }
        if (!exists && book.maintenance.size >= MAX_MAINTENANCE) return book
        return book.copy(maintenance = if (exists) book.maintenance.map { if (it.id == clean.id) clean else it } else book.maintenance + clean)
    }

    /**
     * Ajoute (ou remplace) un plein. Un plein daté d'aujourd'hui, avec un kilométrage au moins égal au dernier relevé, devient
     * le relevé du compteur : c'est la valeur la plus fraîche que l'utilisateur a lue sur son tableau de bord.
     */
    fun addFill(book: VehicleLogbook, fill: FuelFill, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): VehicleLogbook {
        if (!isValid(fill)) return book
        val fills = sortedFills(book.fills.filterNot { it.id == fill.id } + fill).takeLast(MAX_FILLS)
        val today = epochDay(nowMs, zone)
        val reading = book.odometer
        val fresher = fill.epochDay == today && (reading == null || fill.odometerKm >= reading.km)
        return book.copy(fills = fills, odometer = if (fresher) OdometerReading(fill.odometerKm, nowMs) else reading)
    }

    /**
     * Réunit [incoming] (une sauvegarde) à [current] sans rien supprimer : une ligne de même identifiant est mise à jour, le relevé
     * du compteur le plus récent l'emporte.
     */
    fun merge(current: VehicleLogbook, incoming: VehicleLogbook): VehicleLogbook {
        val other = sanitize(incoming)
        val ids = other.maintenance.map { it.id }.toSet()
        val fillIds = other.fills.map { it.id }.toSet()
        val reading = listOfNotNull(current.odometer, other.odometer).maxByOrNull { it.atEpochMs }
        return sanitize(VehicleLogbook(
            odometer = reading,
            maintenance = current.maintenance.filterNot { it.id in ids } + other.maintenance,
            fills = current.fills.filterNot { it.id in fillIds } + other.fills,
        ))
    }

    // ── Calculs ─────────────────────────────────────────────────────────────

    fun epochDay(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate().toEpochDay()

    /**
     * Prochaine échéance de [item] : date = dernière réalisation + intervalle en mois, kilométrage = dernier relevé + intervalle.
     * « En retard » dès qu'une des deux est dépassée, « Bientôt » à 30 jours ou 1 000 km ; inconnue si rien n'est calculable
     * (pas d'intervalle, pas de date, ou échéance kilométrique sans kilométrage courant).
     */
    fun due(item: MaintenanceItem, todayEpochDay: Long, odometerKm: Int?): Due {
        val dueDay = if (item.lastDoneEpochDay != null && item.intervalMonths != null) {
            try { LocalDate.ofEpochDay(item.lastDoneEpochDay).plusMonths(item.intervalMonths.toLong()).toEpochDay() } catch (e: DateTimeException) { null }
        } else null
        val dueKm = if (item.lastDoneKm != null && item.intervalKm != null) item.lastDoneKm + item.intervalKm else null
        val daysLeft = dueDay?.let { it - todayEpochDay }
        val kmLeft = if (dueKm != null && odometerKm != null) dueKm - odometerKm else null
        val status = when {
            daysLeft == null && kmLeft == null -> DueStatus.UNKNOWN
            (daysLeft != null && daysLeft < 0) || (kmLeft != null && kmLeft < 0) -> DueStatus.LATE
            (daysLeft != null && daysLeft <= SOON_DAYS) || (kmLeft != null && kmLeft <= SOON_KM) -> DueStatus.SOON
            else -> DueStatus.OK
        }
        return Due(dueDay, dueKm, daysLeft, kmLeft, status)
    }

    /**
     * Kilométrage courant : le relevé, plus la distance des trajets en voiture ou à moto commencés après lui. Null sans relevé.
     * [Odometer.estimated] dès qu'au moins un kilomètre vient des trajets.
     */
    fun odometer(reading: OdometerReading?, trips: List<Trip>): Odometer? {
        if (reading == null) return null
        val addedM = trips.filter { (it.travelMode == TravelMode.CAR || it.travelMode == TravelMode.MOTORCYCLE) && it.startedAtEpochMs >= reading.atEpochMs }
            .sumOf { t -> t.distanceM.takeIf { it.isFinite() && it > 0 } ?: 0.0 }
        val addedKm = (addedM / 1000.0).roundToInt()
        return Odometer((reading.km.toLong() + addedKm).coerceAtMost(MAX_KM.toLong()).toInt(), estimated = addedKm > 0)
    }

    /** Les cinq échéances d'office (vierges si jamais renseignées), puis les entrées libres, chacune avec son échéance. */
    fun maintenance(book: VehicleLogbook, todayEpochDay: Long, odometerKm: Int?): List<Pair<MaintenanceItem, Due>> {
        val standard = standardKinds.map { k -> book.maintenance.firstOrNull { it.id == k.name } ?: MaintenanceItem(k.name, k.name) }
        val custom = book.maintenance.filter { kindOf(it) == MaintenanceKind.CUSTOM }
        return (standard + custom).map { it to due(it, todayEpochDay, odometerKm) }
    }

    fun snapshot(book: VehicleLogbook, trips: List<Trip>, nowMs: Long, zone: ZoneId = ZoneId.systemDefault()): LogbookSnapshot {
        val odometer = odometer(book.odometer, trips)
        val rows = maintenance(book, epochDay(nowMs, zone), odometer?.km)
        return LogbookSnapshot(book, odometer, rows, late = rows.count { it.second.status == DueStatus.LATE }, soon = rows.count { it.second.status == DueStatus.SOON })
    }

    /**
     * Consommation réelle : entre deux pleins complets consécutifs, tout ce qui a été versé après le premier (pleins partiels
     * compris, second plein compris) a servi à parcourir la distance qui les sépare. Un intervalle sans distance (kilométrages
     * incohérents) n'est pas compté. Le coût au kilomètre porte sur les mêmes intervalles.
     */
    fun fuelStats(fills: List<FuelFill>): FuelStats {
        val sorted = sortedFills(fills.filter(::isValid))
        val segments = mutableListOf<ConsumptionSegment>()
        var lastFull: FuelFill? = null
        var quantity = 0.0
        var cost = 0.0
        for (f in sorted) {
            val from = lastFull
            if (from != null) { quantity += f.quantity; cost += f.totalEur }
            if (f.full) {
                if (from != null && f.odometerKm > from.odometerKm) segments += ConsumptionSegment(f.epochDay, f.odometerKm - from.odometerKm, quantity, cost, f.id)
                lastFull = f; quantity = 0.0; cost = 0.0
            }
        }
        val km = segments.sumOf { it.distanceKm }
        val monthly = sorted.groupBy { YearMonth.from(LocalDate.ofEpochDay(it.epochDay)) }
            .map { (month, list) -> month to list.sumOf { it.totalEur } }.sortedByDescending { it.first }
        return FuelStats(
            segments = segments,
            averagePer100Km = if (km > 0) segments.sumOf { it.quantity } / km * 100.0 else null,
            costPerKmEur = if (km > 0) segments.sumOf { it.costEur } / km else null,
            monthlySpend = monthly,
        )
    }

    /** Consommation mesurée arrondie au dixième, si elle est plausible pour le profil du véhicule ; sinon null (rien n'est proposé). */
    fun profileConsumption(stats: FuelStats): Double? =
        stats.averagePer100Km?.let { (it * 10).roundToInt() / 10.0 }?.takeIf { it in MIN_PER_100..MAX_PER_100 }

    // ── Stockage ────────────────────────────────────────────────────────────

    fun encode(book: VehicleLogbook): String = json.encodeToString(VehicleLogbook.serializer(), book)

    /** Valeur absente ou illisible : carnet vide, jamais d'exception. */
    fun decode(raw: String?): VehicleLogbook {
        if (raw.isNullOrBlank()) return VehicleLogbook()
        return sanitize(runCatching { json.decodeFromString(VehicleLogbook.serializer(), raw) }.getOrDefault(VehicleLogbook()))
    }
}
