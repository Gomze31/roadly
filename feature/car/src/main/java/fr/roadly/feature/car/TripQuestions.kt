package fr.roadly.feature.car

import fr.roadly.core.common.Formatters
import fr.roadly.core.navigation.NavigationState

/** Les réponses restent dans l’interface de la voiture. Aucun retour de données vers l’appelant. */
internal object TripQuestions {
    private val phrases = mapOf(
        "quelle est mon heure d arrivee" to "eta", "on arrive a quelle heure" to "eta",
        "a quelle heure on arrive" to "eta", "quand est ce qu on arrive" to "eta",
        "combien de temps reste t il" to "time_to_destination",
        "combien de kilometres reste t il" to "distance_to_destination",
        "quelle est ma destination" to "query_destination",
        "sur quelle route suis je" to "query_current_road",
        "quelle est la prochaine manoeuvre" to "query_next_turn",
        "ou dois je tourner" to "query_next_turn", "quel est le prochain virage" to "query_next_turn",
    )
    fun action(text: String) = phrases[CarDestination.normalize(text.replace("œ", "oe"))]

    fun answer(action: String?, g: NavigationState.Guiding?, destination: String?): String? {
        if (action !in phrases.values && action != "distance_to_next_turn" && action != "time_to_next_turn") return null
        if (g == null) return "Aucun guidage actif"
        if (action == "query_destination") return destination ?: "Destination sans nom"
        if (g.gpsLost) return "Position GPS indisponible"
        if (g.rerouting) return "Recalcul en cours"
        val m = CarGuidanceMapper.map(g) ?: return "Indication indisponible"
        val turn = Formatters.maneuverDistance(m.distanceToCurrentM)
        return when (action) {
            "eta" -> "Arrivée prévue à " + Formatters.clockTime(m.etaEpochMs)
            "distance_to_destination" -> "Destination à " + Formatters.distance(m.remainingDistanceM)
            "time_to_destination" -> "Temps restant · " + Formatters.duration(m.remainingDurationS)
            "query_current_road" -> m.currentRoad ?: "Route sans nom"
            "distance_to_next_turn" -> "Prochaine manœuvre à $turn"
            "time_to_next_turn" -> {
                val speed = g.speedKmh?.takeIf { it.isFinite() && it >= 5 }
                    ?: return "Prochaine manœuvre à $turn"
                val seconds = m.distanceToCurrentM * 3.6 / speed
                if (seconds < 60) "Moins d’une minute à cette allure"
                else "À cette allure · " + Formatters.duration(seconds)
            }
            else -> "$turn · " + m.current.cue
        }
    }
}
