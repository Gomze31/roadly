package fr.roadly.core.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Dernière commande reçue par la session, quelle que soit l’application émettrice. */
enum class CarRequest {
    NONE, RESOLVING, CHOOSE, SEARCH, LOCATING, ROUTING, STARTED, ADDED, CONTROL, UNSUPPORTED, FAILED
}

/** État de transmission à Android Auto. Le véhicule ne confirme pas le rendu. */
enum class CarDirections { IDLE, WAITING, SENT, INTERRUPTED }

/**
 * L'écran Android Auto de Roadly est affiché. Le téléphone est alors souvent verrouillé ou sur une autre application : sans
 * service de premier plan `location`, Android suspend la position (demande « inactive ») et la carte de la voiture reste figée.
 * [NavigationService] reste donc au premier plan tant que cet état est vrai.
 */
@Singleton
class CarScreenPresence @Inject constructor() {
    // Diagnostic en mémoire, sans texte dicté, coordonnées ni identifiant personnel.
    private val _request = MutableStateFlow(CarRequest.NONE)
    val request = _request.asStateFlow()
    fun received(value: CarRequest) { _request.value = value }

    private val _directions = MutableStateFlow(CarDirections.IDLE)
    val directions = _directions.asStateFlow()
    private val _sent = MutableStateFlow(0)
    val sent = _sent.asStateFlow()
    private val _interruptions = MutableStateFlow(0)
    val interruptions = _interruptions.asStateFlow()

    fun startSession() {
        received(CarRequest.NONE)
        _sent.value = 0
        _interruptions.value = 0
        _directions.value = CarDirections.IDLE
    }

    fun report(value: CarDirections) {
        if (value == CarDirections.SENT) _sent.value++
        if (value == CarDirections.INTERRUPTED) _interruptions.value++
        _directions.value = value
    }

    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    fun set(active: Boolean) { _active.value = active }
}
