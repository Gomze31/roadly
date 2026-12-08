package fr.roadly.core.data.repository

import fr.roadly.core.model.RoutePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Options d'itinéraire « pour ce trajet seulement » choisies dans la recherche : elles priment sur les préférences enregistrées
 * jusqu'au démarrage du guidage (puis le guidage garde celles de son calcul). En mémoire seulement.
 */
@Singleton
class TripPreferences @Inject constructor() {
    private val state = MutableStateFlow<RoutePreferences?>(null)
    val override: StateFlow<RoutePreferences?> = state.asStateFlow()

    fun set(value: RoutePreferences?) { state.value = value }
    fun clear() { state.value = null }

    /** Options en vigueur : celles du trajet si choisies, sinon les préférences enregistrées. */
    fun effective(saved: Flow<RoutePreferences>): Flow<RoutePreferences> = combine(saved, state) { s, o -> o ?: s }

    private val pendingStops = java.util.concurrent.atomic.AtomicReference<Pair<fr.roadly.core.model.GeoPoint, List<fr.roadly.core.model.Place>>?>(null)

    /** Arrêts préparés (trace GPX importée) pour le prochain écran d'itinéraire vers [destination] ; remplace les précédents. */
    fun setPendingStops(destination: fr.roadly.core.model.GeoPoint, stops: List<fr.roadly.core.model.Place>) { pendingStops.set(destination to stops) }

    /** Rend les arrêts préparés pour [destination] et les oublie dans tous les cas : ils ne servent qu'à l'écran ouvert juste après. */
    fun takePendingStops(destination: fr.roadly.core.model.GeoPoint): List<fr.roadly.core.model.Place> =
        pendingStops.getAndSet(null)?.takeIf { it.first.distanceTo(destination) < 1.0 }?.second.orEmpty()
}
