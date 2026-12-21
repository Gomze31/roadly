package fr.roadly.app

import fr.roadly.core.navigation.FreeDriveSession
import fr.roadly.core.navigation.FreeDriveState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.roadly.core.common.update.AvailableUpdate
import fr.roadly.core.data.repository.FavoritesRepository
import fr.roadly.core.data.update.AppUpdateController
import fr.roadly.core.model.Place
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Résout les demandes externes qui dépendent des données locales (domicile, travail) ; vérifie les mises à jour au lancement. */
@HiltViewModel
class LaunchViewModel @Inject constructor(
    private val favorites: FavoritesRepository,
    private val updates: AppUpdateController,
    private val freeDrive: FreeDriveSession,
    private val navigation: fr.roadly.core.navigation.NavigationSession,
    speech: fr.roadly.core.navigation.SpeechService,
) : ViewModel() {
    /** Faux quand aucune voix française n'est utilisable : l'interface le signale une fois (guidage muet sinon). */
    val voiceAvailable: kotlinx.coroutines.flow.StateFlow<Boolean> = speech.voiceAvailable

    /** 1.0 : la notification du service ouvre la conduite libre quand c'est elle qui tourne. */
    fun freeDriveActive(): Boolean = freeDrive.state.value is FreeDriveState.Active

    /** Un guidage tourne (ou affiche son arrivée / son échec) : la conduite libre demandée de l'extérieur ouvre le guidage. */
    fun guidanceActive(): Boolean = navigation.state.value !is fr.roadly.core.navigation.NavigationState.Idle

    suspend fun home(): Place? = favorites.observeHome().first()
    suspend fun work(): Place? = favorites.observeWork().first()

    private val _prompt = MutableStateFlow<AvailableUpdate?>(null)
    /** Nouvelle version à proposer (vérification automatique au plus toutes les 30 min, version ignorée exclue). */
    val updatePrompt: StateFlow<AvailableUpdate?> = _prompt

    /** Appelé à chaque passage au premier plan (lancement, retour dans l'appli). */
    fun onForeground() {
        viewModelScope.launch {
            if (BuildConfig.APPLICATION_ID != "fr.roadly") return@launch
            updates.checkIfDue()
            updates.promptable()?.let { _prompt.value = it }
        }
    }

    fun installUpdate(update: AvailableUpdate) {
        _prompt.value = null
        viewModelScope.launch { updates.downloadAndInstall(update) }
    }

    fun later(update: AvailableUpdate) {
        _prompt.value = null
        viewModelScope.launch { updates.skip(update) }
    }

    fun dismiss() { _prompt.value = null }
}
