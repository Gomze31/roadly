package fr.roadly.feature.home

import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.RouteCosting
import fr.roadly.core.model.RoutePreferences
import fr.roadly.core.model.RouteRequest
import fr.roadly.core.model.ScooterRoutePreferences
import fr.roadly.core.model.ScooterRouteRequest
import fr.roadly.core.model.TravelMode
import fr.roadly.core.model.VehicleProfile
import fr.roadly.core.model.motorVehicle
import kotlin.math.abs

/** Raccourci de l'accueil. */
enum class Shortcut { HOME, WORK }

/** Durée (sans trafic) et distance de l'itinéraire le plus rapide vers un raccourci. */
data class TravelTime(val durationSeconds: Double, val distanceMeters: Double)

/** Temps de trajet affichés sous Domicile / Travail ; null = rien à afficher (inconnu, trop proche, échec). */
data class TravelTimes(val home: TravelTime? = null, val work: TravelTime? = null) {
    operator fun get(shortcut: Shortcut): TravelTime? = if (shortcut == Shortcut.HOME) home else work
}

/** Réglages dont dépend l'itinéraire : mode de déplacement, véhicule, préférences. */
internal data class TravelSettings(
    val mode: TravelMode = TravelMode.CAR,
    val vehicle: VehicleProfile? = null,
    val preferences: RoutePreferences = RoutePreferences(),
    val bicyclePreferences: ScooterRoutePreferences = ScooterRouteRequest.BICYCLE_DEFAULT_PREFERENCES,
)

/**
 * Dernière demande pour un raccourci : [key] = question posée (destination et réglages), depuis [origin] à [atMs] ;
 * [result] null = échec, demande en cours ou annulée (elle compte quand même dans le budget).
 */
internal data class TravelAttempt(val key: String, val origin: GeoPoint, val atMs: Long, val result: TravelTime?)

/** Budget des demandes de temps de trajet de l'accueil (serveur public limité en débit) — règles pures, testées sur JVM. */
internal object TravelTimePolicy {
    /** Au plus une demande par lieu toutes les dix minutes… */
    const val MIN_INTERVAL_MS = 10 * 60_000L
    /** … et seulement après s'être déplacé d'autant depuis la précédente. */
    const val MIN_MOVE_M = 500.0
    /** En deçà, on est sur place : ni demande ni affichage. */
    const val MIN_TRIP_M = 500.0
    /** Une valeur calculée depuis un point plus éloigné que cela de la position actuelle n'est plus affichée. */
    const val STALE_MOVE_M = 2_000.0

    /** Question posée : une autre destination ou d'autres réglages sont une autre question, sans lien avec la précédente. */
    fun key(destination: GeoPoint, settings: TravelSettings): String = "${destination.lat},${destination.lon}|${settings.hashCode()}"

    fun shouldRequest(last: TravelAttempt?, key: String, origin: GeoPoint, destination: GeoPoint, nowMs: Long, guiding: Boolean): Boolean {
        if (guiding) return false
        if (origin.distanceTo(destination) <= MIN_TRIP_M) return false
        if (last == null || last.key != key) return true
        return abs(nowMs - last.atMs) >= MIN_INTERVAL_MS && last.origin.distanceTo(origin) >= MIN_MOVE_M
    }

    /** Valeur à afficher : celle de la dernière demande si elle répond à la même question et reste proche de la position. */
    fun shown(last: TravelAttempt?, key: String, origin: GeoPoint, destination: GeoPoint): TravelTime? {
        if (last == null || last.key != key) return null
        if (origin.distanceTo(destination) <= MIN_TRIP_M) return null
        if (last.origin.distanceTo(origin) > STALE_MOVE_M) return null
        return last.result
    }

    /**
     * Demande d'itinéraire du mode courant (le plus rapide, une seule requête). Trottinette : null — sa durée dépend de la fiche
     * et de l'analyse des voies, calculées par l'écran d'itinéraires ; l'accueil n'affiche alors rien plutôt qu'une durée fausse.
     */
    fun request(origin: GeoPoint, destination: GeoPoint, settings: TravelSettings, nowMs: Long): RouteRequest? = when (settings.mode) {
        TravelMode.CAR, TravelMode.MOTORCYCLE -> RouteRequest(
            origin, destination, costing = RouteCosting.FASTEST, vehicle = settings.mode.motorVehicle(settings.vehicle),
            departAtEpochMs = nowMs, preferences = settings.preferences,
        )
        TravelMode.BICYCLE -> RouteRequest(
            origin, destination, costing = RouteCosting.FASTEST, departAtEpochMs = nowMs,
            scooter = ScooterRouteRequest.bicycle(settings.bicyclePreferences.copy(goal = fr.roadly.core.model.ScooterRouteGoal.FASTEST)),
        )
        TravelMode.ELECTRIC_SCOOTER -> null
    }
}
