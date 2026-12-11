package fr.roadly.feature.route

import fr.roadly.core.model.RouteCosting
import fr.roadly.core.routing.RouteOption

/** Variante présentée d'abord sur l'écran de choix (et suivie par le départ immédiat), selon le réglage « le plus rapide / le plus court ». */
object DefaultRouteChoice {
    /**
     * [preferShortest] : la variante la plus courte, si le serveur en a rendu une ; sinon, et par défaut, la première de la liste
     * (la plus rapide). Liste vide : null.
     */
    fun pick(options: List<RouteOption>, preferShortest: Boolean): RouteOption? =
        (if (preferShortest) options.firstOrNull { it.route.costing == RouteCosting.SHORTEST } else null) ?: options.firstOrNull()
}