package fr.roadly.feature.trips

import fr.roadly.core.data.repository.stats
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.roadly.core.data.repository.TripRepository
import fr.roadly.core.data.repository.TollInput
import fr.roadly.core.data.repository.monthlyStats
import fr.roadly.core.model.MonthStats
import fr.roadly.core.model.Trip
import fr.roadly.core.model.TripStats
import fr.roadly.core.data.repository.TripPreferences
import fr.roadly.core.location.LocationRepository
import fr.roadly.core.model.Place
import fr.roadly.core.model.PlaceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

data class TripsUiState(
    val trips: List<Trip> = emptyList(),
    val all: TripStats = TripStats(0, 0.0, 0, 0.0),
    /** Historique mensuel, du plus récent au plus ancien (12 mois au plus). */
    val months: List<MonthStats> = emptyList(),
    val hasHistory: Boolean = false,
)

/** Libellés (ressources de l'écran) des lieux créés à partir d'une trace : nom par défaut, début de trace, passage n. */
class GpxImportLabels(val defaultName: String, val trackStart: String, val via: (Int) -> String)

enum class GpxImportError { TOO_LARGE, TOO_MANY_POINTS, INVALID, EMPTY, UNREADABLE }

sealed interface GpxImportState {
    data object Idle : GpxImportState
    data object Working : GpxImportState
    data class Failed(val error: GpxImportError) : GpxImportState
    /** Passages préparés : il reste à ouvrir l'écran d'itinéraires vers [destination]. */
    data class Ready(val destination: Place) : GpxImportState
}

private const val GPX_SOURCE = "gpx"

/** Historique local des trajets, bilan du mois et historique mensuel (stockage sur l'appareil seulement). */
@HiltViewModel
class TripsViewModel @Inject constructor(
    private val repo: TripRepository,
    private val tripPreferences: TripPreferences,
    private val location: LocationRepository,
) : ViewModel() {
    private val _gpxImport = MutableStateFlow<GpxImportState>(GpxImportState.Idle)
    /** Import d'une trace GPX : en cours, refusé (pourquoi), ou prêt à ouvrir l'écran d'itinéraires. */
    val gpxImport: StateFlow<GpxImportState> = _gpxImport.asStateFlow()

    /**
     * Lit le GPX ouvert par [open] (sélecteur de documents du système), en tire un itinéraire à suivre et prépare ses passages
     * pour l'écran d'itinéraires. Rien n'est enregistré : un fichier refusé ne laisse aucune trace.
     */
    fun importGpx(labels: GpxImportLabels, open: () -> InputStream?) {
        if (_gpxImport.value == GpxImportState.Working) return
        _gpxImport.value = GpxImportState.Working
        viewModelScope.launch {
            _gpxImport.value = withContext(Dispatchers.IO) {
                val parsed = runCatching { open()?.use { GpxParser.parse(it) } }.getOrNull()
                when (parsed) {
                    null -> GpxImportState.Failed(GpxImportError.UNREADABLE)
                    is GpxParseResult.Failure -> GpxImportState.Failed(GpxImportError.valueOf(parsed.reason.name))
                    is GpxParseResult.Track -> prepare(parsed.document, labels)
                }
            }
        }
    }

    private fun prepare(document: GpxDocument, labels: GpxImportLabels): GpxImportState {
        val plan = GpxRoutePlanner.plan(document.points.map { it.point }, location.lastKnown?.point) ?: return GpxImportState.Failed(GpxImportError.EMPTY)
        val stops = plan.vias.mapIndexed { i, p ->
            val name = if (i == 0 && plan.startsAtTrackStart) labels.trackStart else labels.via(if (plan.startsAtTrackStart) i else i + 1)
            Place("gpx-via-$i", name, null, p, PlaceKind.COORDINATES, GPX_SOURCE)
        }
        tripPreferences.setPendingStops(plan.destination, stops)
        return GpxImportState.Ready(Place("gpx-destination", document.name ?: labels.defaultName, null, plan.destination, PlaceKind.COORDINATES, GPX_SOURCE))
    }

    /** L'écran a traité l'état (navigation faite ou message fermé). */
    fun gpxImportHandled() { _gpxImport.value = GpxImportState.Idle }

    internal val filter = MutableStateFlow(HistoryFilter())

    val uiState: StateFlow<TripsUiState> = repo.trips.map { trips ->
        trips to HistoryIndex(trips)
    }.combine(filter) { (trips, index), selection ->
        val zone = ZoneId.systemDefault()
        val monthStart = LocalDate.now(zone).withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val rows = index.select(selection, monthStart)
        TripsUiState(rows, rows.stats(), if (selection.month) emptyList() else rows.monthlyStats(zone), trips.isNotEmpty())
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TripsUiState())

    fun delete(id: Long) { viewModelScope.launch { repo.delete(id) } }

    /** Péage saisi pour ce trajet ; faux si le texte n'est pas un montant (rien n'est enregistré). Un champ vide l'efface. */
    fun setToll(id: Long, text: String): Boolean {
        val eur = when (val input = TollInput.parse(text)) {
            TollInput.Invalid -> return false
            TollInput.Clear -> null
            is TollInput.Value -> input.eur
        }
        viewModelScope.launch { repo.setToll(id, eur) }
        return true
    }
}
