package fr.roadly.feature.trips

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.roadly.core.data.repository.TripRepository
import fr.roadly.core.data.repository.TollInput
import fr.roadly.core.data.repository.monthlyStats
import fr.roadly.core.data.repository.statsSince
import fr.roadly.core.model.MonthStats
import fr.roadly.core.model.Trip
import fr.roadly.core.model.TripStats
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

data class TripsUiState(
    val trips: List<Trip> = emptyList(),
    val month: TripStats = TripStats(0, 0.0, 0, 0.0),
    val all: TripStats = TripStats(0, 0.0, 0, 0.0),
    /** Historique mensuel, du plus récent au plus ancien (12 mois au plus). */
    val months: List<MonthStats> = emptyList(),
)

/** Historique local des trajets, bilan du mois et historique mensuel (stockage sur l'appareil seulement). */
@HiltViewModel
class TripsViewModel @Inject constructor(private val repo: TripRepository) : ViewModel() {
    val uiState: StateFlow<TripsUiState> = repo.trips.map { trips ->
        val zone = ZoneId.systemDefault()
        val monthStart = LocalDate.now(zone).withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        TripsUiState(trips, trips.statsSince(monthStart), trips.statsSince(0), trips.monthlyStats(zone))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TripsUiState())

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
