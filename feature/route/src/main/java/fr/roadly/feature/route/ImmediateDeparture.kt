package fr.roadly.feature.route

import fr.roadly.core.data.traffic.TrafficHit
import fr.roadly.core.data.zfe.ZfeCrossing
import fr.roadly.core.data.zfe.ZfeVerdict
import fr.roadly.core.routing.EvArrival

/**
 * Réglage « Partir sans choisir l'itinéraire » : le guidage démarre sur l'itinéraire recommandé dès qu'il est calculé, sans
 * passer par l'écran de choix. Dès qu'il y a quelque chose à lire ou à décider, l'écran s'affiche comme d'habitude.
 */
internal object ImmediateDeparture {
    /**
     * [zfe] et [traffic] : ce que l'itinéraire recommandé traverse, une fois ces vérifications terminées. [ev] : charge estimée à
     * l'arrivée, null hors véhicule électrique ou batterie non saisie. [planned] : une heure de départ ou d'arrivée a été choisie.
     * [customTrip] : le départ n'est pas la position actuelle, ou l'arrivée l'est (trajet préparé, pas un départ).
     */
    fun allowed(content: RouteUiState.Content, zfe: List<ZfeCrossing>, traffic: List<TrafficHit>, ev: EvArrival?, planned: Boolean, customTrip: Boolean): Boolean {
        // Trottinette et vélo : le choix porte sur la sécurité du parcours, il se lit.
        if (content.scooter != null) return false
        if (planned || customTrip || content.arriveAtEpochMs != null) return false
        // Une tournée se relit avant de partir.
        if (content.stops.isNotEmpty()) return false
        if (zfe.any { it.verdict == ZfeVerdict.FORBIDDEN || it.verdict == ZfeVerdict.CRITAIR_UNKNOWN }) return false
        if (traffic.isNotEmpty()) return false
        if (ev != null && ev.level != EvArrival.Level.OK) return false
        return true
    }
}
