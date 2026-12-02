package fr.roadly.core.navigation

import fr.roadly.core.model.HazardKind
import fr.roadly.core.model.RouteHazard

/**
 * Ce qui reste **devant** la voiture sur le tracé, lu dans son profil réel ([RouteAttributes]) et ses zones de danger : la
 * matière des réponses de l'assistant vocal (« y a-t-il un péage ? », « prochaine limitation ? »). [RouteIdentity] résume tout
 * le tracé avant le départ ; ceci se recalcule à la position courante. Rien n'est estimé : sans profil ([profileKnown] faux),
 * péages, limitations et feux sont **inconnus**, pas absents ; les zones de danger, elles, ne dépendent pas du profil.
 */
data class RouteOutlook(
    val profileKnown: Boolean,
    /** Prochaine limitation connue différente de la limitation courante, sur tout le reste du trajet. */
    val nextLimit: SpeedLimitChange?,
    /** Gares de péage à barrières devant, et distance de la première. */
    val tollBooths: Int,
    val nextTollBoothM: Double?,
    /** Portiques de péage en flux libre devant, et distance du premier. */
    val freeFlowGantries: Int,
    val nextGantryM: Double?,
    /** Zones de danger devant (celle où l'on se trouve comprise) ; [nextDangerZoneM] vaut 0 quand on est dedans. */
    val dangerZones: Int,
    val nextDangerZoneM: Double?,
    /** Carrefours à feux devant. */
    val trafficLights: Int,
) {
    val tolls: Int get() = tollBooths + freeFlowGantries

    /** Distance du prochain péage, gare ou portique. */
    val nextTollM: Double? get() = listOfNotNull(nextTollBoothM, nextGantryM).minOrNull()

    companion object {
        fun of(profile: RouteAttributes?, hazards: List<RouteHazard>, alongM: Double): RouteOutlook {
            val booths = profile?.tollBooths.orEmpty().filter { it > alongM }
            val gantries = profile?.tollGantries.orEmpty().map { it.alongM }.filter { it > alongM }
            val zones = hazards.filter { it.kind == HazardKind.VIGILANCE_ZONE && it.endAlongM > alongM }
            return RouteOutlook(
                profileKnown = profile != null,
                nextLimit = profile?.nextChange(alongM, Double.MAX_VALUE),
                tollBooths = booths.size,
                nextTollBoothM = booths.minOrNull()?.let { it - alongM },
                freeFlowGantries = gantries.size,
                nextGantryM = gantries.minOrNull()?.let { it - alongM },
                dangerZones = zones.size,
                nextDangerZoneM = zones.minOfOrNull { (it.startAlongM - alongM).coerceAtLeast(0.0) },
                trafficLights = profile?.trafficSignals.orEmpty().count { it > alongM },
            )
        }
    }
}
