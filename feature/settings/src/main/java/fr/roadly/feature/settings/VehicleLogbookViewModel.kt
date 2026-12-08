package fr.roadly.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.roadly.core.data.logbook.FuelFill
import fr.roadly.core.data.logbook.FuelStats
import fr.roadly.core.data.logbook.Logbook
import fr.roadly.core.data.logbook.LogbookSnapshot
import fr.roadly.core.data.logbook.MaintenanceItem
import fr.roadly.core.data.logbook.MaintenanceKind
import fr.roadly.core.data.logbook.VehicleLogbookRepository
import fr.roadly.core.data.logbook.VehicleLogbookStatus
import fr.roadly.core.data.repository.VehicleProfileRepository
import fr.roadly.core.model.FuelType
import fr.roadly.core.model.VehicleProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DateTimeException
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import kotlin.math.abs

/** Dernière suppression, encore annulable. */
sealed interface LogbookUndo {
    data class Fill(val fill: FuelFill) : LogbookUndo
    data class Maintenance(val item: MaintenanceItem) : LogbookUndo
}

data class LogbookUi(
    val snapshot: LogbookSnapshot = LogbookSnapshot(),
    val stats: FuelStats = FuelStats(emptyList(), null, null, emptyList()),
    /** Du plus récent au plus ancien. */
    val fills: List<FuelFill> = emptyList(),
    /** Véhicule électrique : quantités en kWh. Null = profil non renseigné (unité inconnue). */
    val electric: Boolean? = null,
    /** Consommation mesurée à proposer au profil ; null = rien à proposer (pas de mesure, pas de profil, ou déjà la même valeur). */
    val suggestedConsumption: Double? = null,
)

/** Saisies libres du carnet : « 82 000 », « 6,4 », « 09/12/2026 ». Null = saisie inutilisable ; vide = non renseigné, géré par l'appelant. */
object LogbookInput {
    fun km(text: String, max: Int = Logbook.MAX_KM): Int? {
        val digits = text.filterNot { it.isWhitespace() || it == ' ' || it == ' ' }
        if (digits.isEmpty() || digits.length > 9 || !digits.all { it in '0'..'9' }) return null
        return digits.toInt().takeIf { it in 0..max }
    }

    fun positiveInt(text: String, max: Int): Int? = km(text, max)?.takeIf { it >= 1 }

    fun decimal(text: String, max: Double): Double? =
        text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 && it <= max }

    /**
     * « JJ/MM/AAAA » (ou avec des tirets, des points, ou huit chiffres d'affilée : un pavé numérique n'a pas toujours la barre
     * oblique) → jour depuis 1970 ; null si la date n'existe pas ou sort des bornes du carnet.
     */
    fun date(text: String): Long? {
        val raw = text.trim()
        val parts = if (raw.length == 8 && raw.all { it in '0'..'9' }) listOf(raw.substring(0, 2), raw.substring(2, 4), raw.substring(4)) else raw.split('/', '-', '.', ' ').map { it.trim() }
        if (parts.size != 3 || parts[2].length != 4) return null
        val (d, m, y) = parts.map { it.toIntOrNull() ?: return null }
        return try { LocalDate.of(y, m, d).toEpochDay().takeIf { it in 0..Logbook.MAX_EPOCH_DAY } } catch (e: DateTimeException) { null }
    }

    fun date(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).let { String.format(java.util.Locale.ROOT, "%02d/%02d/%04d", it.dayOfMonth, it.monthValue, it.year) }
}

/** Carnet du véhicule : échéances d'entretien et pleins, enregistrés sur ce téléphone seulement. */
@HiltViewModel
class VehicleLogbookViewModel @Inject constructor(
    private val logbook: VehicleLogbookRepository,
    status: VehicleLogbookStatus,
    private val vehicle: VehicleProfileRepository,
) : ViewModel() {
    val ui: StateFlow<LogbookUi> = combine(status.snapshot, vehicle.profile) { snapshot, profile ->
        val stats = Logbook.fuelStats(snapshot.logbook.fills)
        LogbookUi(
            snapshot = snapshot,
            stats = stats,
            fills = Logbook.sortedFills(snapshot.logbook.fills).asReversed(),
            electric = profile?.let { it.fuel == FuelType.ELECTRIC },
            suggestedConsumption = suggestion(stats, profile),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LogbookUi())

    private val _undo = MutableStateFlow<LogbookUndo?>(null)
    val undo: StateFlow<LogbookUndo?> = _undo.asStateFlow()

    /** Rien n'est proposé sans profil (Roadly n'invente ni le type ni l'énergie du véhicule) ni si le profil porte déjà cette valeur. */
    private fun suggestion(stats: FuelStats, profile: VehicleProfile?): Double? =
        Logbook.profileConsumption(stats)?.takeIf { profile != null && abs(profile.consumptionPer100 - it) >= 0.05 }

    /** [text] vide efface le relevé. Faux = saisie refusée (rien n'est enregistré). */
    fun setOdometer(text: String): Boolean {
        val km = if (text.isBlank()) null else LogbookInput.km(text) ?: return false
        viewModelScope.launch { logbook.setOdometer(km) }
        return true
    }

    /** Faux = l'échéance est invalide (entrée libre sans nom, valeur hors bornes) : rien n'est enregistré. */
    fun saveMaintenance(item: MaintenanceItem): Boolean {
        val clean = Logbook.sanitize(item) ?: return false
        viewModelScope.launch { logbook.upsertMaintenance(clean) }
        return true
    }

    fun newCustomItem(label: String) = MaintenanceItem(UUID.randomUUID().toString(), MaintenanceKind.CUSTOM.name, label)

    /** « Fait aujourd'hui » : date du jour et kilométrage courant (s'il est connu) deviennent la dernière réalisation. */
    fun markDoneToday(item: MaintenanceItem) {
        val state = ui.value.snapshot
        saveMaintenance(item.copy(lastDoneEpochDay = LocalDate.now().toEpochDay(), lastDoneKm = state.odometer?.km ?: item.lastDoneKm))
    }

    /** Supprime une entrée libre, ou vide une échéance d'office (elle reste dans la liste, « à renseigner »). */
    fun removeMaintenance(item: MaintenanceItem) {
        viewModelScope.launch {
            val stored = logbook.logbook.first().maintenance.firstOrNull { it.id == item.id } ?: return@launch
            logbook.removeMaintenance(stored.id)
            _undo.value = LogbookUndo.Maintenance(stored)
        }
    }

    /** Faux = saisie refusée. [quantity] en litres ou en kWh. */
    fun addFill(epochDay: Long?, odometerKm: Int?, quantity: Double?, totalEur: Double?, full: Boolean): Boolean {
        val fill = FuelFill(UUID.randomUUID().toString(), epochDay ?: return false, odometerKm ?: return false, quantity ?: return false, totalEur ?: return false, full)
        if (!Logbook.isValid(fill)) return false
        viewModelScope.launch { logbook.addFill(fill) }
        return true
    }

    fun removeFill(fill: FuelFill) {
        viewModelScope.launch { logbook.removeFill(fill.id); _undo.value = LogbookUndo.Fill(fill) }
    }

    fun undoRemove() {
        val last = _undo.value ?: return
        _undo.value = null
        viewModelScope.launch {
            when (last) {
                is LogbookUndo.Fill -> logbook.addFill(last.fill)
                is LogbookUndo.Maintenance -> logbook.upsertMaintenance(last.item)
            }
        }
    }

    fun dismissUndo() { _undo.value = null }

    /** Action explicite : la consommation mesurée remplace celle du profil du véhicule (le reste du profil est inchangé). */
    fun useMeasuredConsumption() {
        val value = ui.value.suggestedConsumption ?: return
        viewModelScope.launch { vehicle.profile.first()?.let { vehicle.save(it.copy(consumptionPer100 = value)) } }
    }
}
