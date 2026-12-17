package fr.roadly.core.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** État de transmission à Android Auto. Le véhicule ne confirme pas le rendu. */
enum class CarDirections { IDLE, WAITING, SENT, INTERRUPTED }

/**
 * L'écran Android Auto de Roadly est affiché. Le téléphone est alors souvent verrouillé ou sur une autre application : sans
 * service de premier plan `location`, Android suspend la position (demande « inactive ») et la carte de la voiture reste figée.
 * [NavigationService] reste donc au premier plan tant que cet état est vrai.
 */
@Singleton
class CarScreenPresence @Inject constructor() {
    private val _directions = MutableStateFlow(CarDirections.IDLE)
    val directions = _directions.asStateFlow()
    fun report(value: CarDirections) { _directions.value = value }

    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    fun set(active: Boolean) { _active.value = active }
}
