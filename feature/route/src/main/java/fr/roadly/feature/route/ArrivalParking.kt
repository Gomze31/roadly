package fr.roadly.feature.route

import fr.roadly.core.common.AppError
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Place

/** Parking proche de la destination : [distanceM] à vol d'oiseau jusqu'à l'arrivée. */
data class ParkingNearArrival(val place: Place, val distanceM: Double) {
    val name: String get() = ArrivalParking.displayName(place)
}

/** Feuille « Parkings à l'arrivée » de l'écran d'itinéraires. */
sealed interface ParkingUi {
    data object Hidden : ParkingUi
    data object Loading : ParkingUi
    /** [chosenId] : parking déjà retenu comme destination du trajet ; [forName] : destination d'origine. */
    data class Content(val parkings: List<ParkingNearArrival>, val chosenId: String? = null, val forName: String = "") : ParkingUi
    data class Error(val error: AppError) : ParkingUi
}

/** Tri et libellés des parkings proposés autour de la destination (logique pure). */
object ArrivalParking {
    const val MAX_RESULTS = 20
    /** Au-delà, le lieu rendu n'est pas « à l'arrivée » : il est écarté (le rayon demandé est de 2 km). */
    const val MAX_DISTANCE_M = 3_000.0
    private const val MAX_NAME_CHARS = 60

    /** Du plus proche de la destination au plus éloigné ; lieux sans nom, hors rayon, aux coordonnées invalides ou en double écartés. */
    fun sorted(places: List<Place>, destination: GeoPoint): List<ParkingNearArrival> = places.asSequence()
        .filter { it.name.isNotBlank() && it.point.lat.isFinite() && it.point.lon.isFinite() && it.point.lat in -90.0..90.0 && it.point.lon in -180.0..180.0 }
        .distinctBy { it.id }
        .map { ParkingNearArrival(it, it.point.distanceTo(destination)) }
        .filter { it.distanceM <= MAX_DISTANCE_M }
        .sortedBy { it.distanceM }
        .take(MAX_RESULTS)
        .toList()

    /** « Parking Indigo Capitole » ; un nom qui commence déjà par « Parking » est gardé tel quel. */
    fun displayName(place: Place): String {
        val name = place.name.replace(Regex("\\s+"), " ").trim().take(MAX_NAME_CHARS).trim()
        return if (name.startsWith("parking", ignoreCase = true)) name.replaceFirstChar { it.uppercase() } else "Parking $name"
    }

    /** Nom du trajet une fois le parking choisi : « Parking X, pour Mairie » (la destination d'origine reste dite). */
    fun tripName(parking: Place, originalDestinationName: String): String {
        val name = displayName(parking)
        val original = originalDestinationName.trim()
        return if (original.isEmpty() || original.equals(name, ignoreCase = true)) name else "$name, pour $original"
    }
}
