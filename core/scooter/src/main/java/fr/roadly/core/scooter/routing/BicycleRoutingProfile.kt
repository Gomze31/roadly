package fr.roadly.core.scooter.routing

import fr.roadly.core.model.ScooterRouteGoal
import fr.roadly.core.model.ScooterRouteRequest

/**
 * Profil de routage vélo : costing Valhalla `bicycle` pour un vélo polyvalent. Rien n'est repris de la trottinette
 * (ni fiche, ni vitesse bridée à 25 km/h, ni sensibilité des petites roues) : seuls l'objectif et les préférences
 * vélo règlent les poids. Options et bornes : https://valhalla.github.io/valhalla/api/turn-by-turn/api-reference/
 */
object BicycleRoutingProfile {
    /** Valeur attendue par Valhalla, majuscule comprise (« Road », « Hybrid », « Cross », « Mountain »). */
    const val BICYCLE_TYPE = "Hybrid"

    /** Vitesse de croisière par défaut de Valhalla pour ce type de vélo (km/h) ; sert aux durées annoncées. */
    const val CYCLING_SPEED_KMH = 18.0

    /**
     * `costing_options.bicycle` pour [req]. `use_roads` reste bas (pistes et rues calmes d'abord) et
     * `avoid_bad_surfaces` modéré : il n'atteint jamais 1, valeur à laquelle Valhalla interdit ces voies.
     */
    fun costingOptions(req: ScooterRouteRequest): Map<String, Any> {
        val prefs = req.preferences
        var useRoads = when (req.goal) {
            ScooterRouteGoal.FASTEST -> 0.4
            ScooterRouteGoal.SAFEST -> 0.05
            ScooterRouteGoal.COMFORT -> 0.2
            ScooterRouteGoal.SHORTEST -> 0.3
        }
        if (prefs.preferCycleways) useRoads = minOf(useRoads, 0.2)
        if (prefs.avoidBusyRoads) useRoads = minOf(useRoads, 0.1)
        var useHills = when (req.goal) {
            ScooterRouteGoal.FASTEST, ScooterRouteGoal.SHORTEST -> 0.5
            ScooterRouteGoal.SAFEST -> 0.3
            ScooterRouteGoal.COMFORT -> 0.15
        }
        if (prefs.avoidSteepHills) useHills = minOf(useHills, 0.1)
        var badSurfaces = if (req.goal == ScooterRouteGoal.COMFORT) 0.55 else 0.4
        if (prefs.avoidUnpaved) badSurfaces = maxOf(badSurfaces, 0.6)
        if (prefs.avoidRoughSurfaces) badSurfaces = maxOf(badSurfaces, 0.7)
        return buildMap {
            put("bicycle_type", BICYCLE_TYPE)
            put("cycling_speed", CYCLING_SPEED_KMH)
            put("use_roads", useRoads)
            put("use_hills", useHills)
            put("avoid_bad_surfaces", badSurfaces.coerceIn(0.0, 0.9))
            if (req.goal == ScooterRouteGoal.SHORTEST) put("shortest", true)
        }
    }
}
