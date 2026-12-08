package fr.roadly.feature.route

import fr.roadly.core.common.AppError
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Place
import fr.roadly.core.model.RoutePreferences
import fr.roadly.core.navigation.RouteIdentity
import fr.roadly.core.routing.RouteOption
import fr.roadly.core.model.ScooterRoutePreferences
import fr.roadly.core.model.TravelMode

sealed interface RouteUiState {
    data object Loading : RouteUiState
    data class NoOrigin(val destinationName: String) : RouteUiState
    data class Error(val error: AppError) : RouteUiState
    /**
     * [arriveAtEpochMs] non nul = mode « Arriver à » : [departAtEpochMs] est déduit de la durée du plus rapide,
     * et les heures d'arrivée des options sont recalées sur ce départ.
     */
    data class Content(
        val origin: GeoPoint,
        val destinationName: String,
        val options: List<RouteOption>,
        val activeId: String,
        val hasVehicleProfile: Boolean,
        val departAtEpochMs: Long,
        val arriveAtEpochMs: Long? = null,
        val preferences: RoutePreferences = RoutePreferences(),
        /** Arrêts intermédiaires dans l'ordre de passage (≤ 10). */
        val stops: List<Place> = emptyList(),
        /** Optimisation de l'ordre (mode tournée) en cours. */
        val optimizing: Boolean = false,
        /** Mode trottinette : profil, préférences et batterie utilisés pour ce calcul ; null en voiture / moto. */
        val scooter: ScooterRouteUi? = null,
        /** Radar Intelligence : nombre de zones de danger par itinéraire (identifiant de tracé) ; absent = pas encore calculé. */
        val dangerZones: Map<String, Int> = emptyMap(),
        /** S5 : carte d'identité par itinéraire (profil réel) ; absent = pas encore obtenue ou indisponible (hors ligne, échec). */
        val identities: Map<String, RouteIdentity> = emptyMap(),
        /** ZFE traversées par itinéraire (verdict selon la vignette Crit'Air du véhicule) ; absent = pas de ZFE ou pas encore calculé. */
        val zfe: Map<String, List<fr.roadly.core.data.zfe.ZfeCrossing>> = emptyMap(),
        /** Incidents officiels (Bison Futé) par itinéraire, dans l'ordre du trajet. */
        val traffic: Map<String, List<fr.roadly.core.data.traffic.TrafficHit>> = emptyMap(),
        /** Véhicule électrique : batterie saisie et charge estimée à l'arrivée par itinéraire ; null = véhicule thermique ou sans profil. */
        val ev: EvRouteUi? = null,
        /** CO₂ estimé (kg, du puits à la roue) par itinéraire ; absent = litres inconnus ou carburant sans facteur retenu. */
        val co2Kg: Map<String, Double> = emptyMap(),
        /** Météo prévue le long de l'itinéraire choisi, par identifiant de tracé ; absent = en cours, échec ou hors horizon. */
        val weather: Map<String, fr.roadly.core.navigation.RouteWeatherReport> = emptyMap(),
        /** Plan de recharge de l'itinéraire choisi (électrique, arrivée sous la réserve) ; absent = inutile, en cours ou source en échec. */
        val chargePlan: Map<String, ChargePlanUi> = emptyMap(),
        /** Pause conseillée sur l'itinéraire choisi (plus de deux heures) ; absent = trajet court, aucune aire connue, en cours ou échec. */
        val restBreak: Map<String, BreakSuggestion> = emptyMap(),
    ) : RouteUiState
}

/** Contexte trottinette affiché sur l'écran d'itinéraires. */
data class ScooterRouteUi(
    val profileName: String,
    val preferences: ScooterRoutePreferences,
    /** Batterie saisie (%) et âge de la saisie (min) ; null = jamais saisie. */
    val batteryPct: Int?,
    val batteryAgeMin: Long?,
    val temperatureC: Double?,
    val osmEnrichment: Boolean,
    /** Mode vélo : même panneau (objectif, préférences, types de voie), sans fiche, batterie, température ni autonomie. */
    val bicycle: Boolean = false,
)

/** État exposé à l'écran : la carte est affichée dès que [styleUrl] est connu, quelle que soit la [phase]. */
data class RouteScreenState(
    val styleUrl: String = "",
    val phase: RouteUiState = RouteUiState.Loading,
    /** Mode de déplacement actif (sélecteur) ; [scooterAvailable] = services trottinette présents. */
    val travelMode: TravelMode = TravelMode.CAR,
    val scooterAvailable: Boolean = false,
    /** Dernière réponse de l'assistant vocal (affichée quelques secondes). */
    val assistantReply: String? = null,
)

/** Autonomie d'un véhicule électrique : [batteryKwh] et [chargePct] saisis (null = à renseigner), [arrivals] par identifiant de tracé. */
data class EvRouteUi(
    val batteryKwh: Double?,
    val chargePct: Int?,
    val arrivals: Map<String, fr.roadly.core.routing.EvArrival> = emptyMap(),
)

/** Feuille « Bornes rapides sur le trajet » de l'écran d'itinéraires. */
sealed interface ChargersUi {
    data object Hidden : ChargersUi
    data object Loading : ChargersUi
    data class Content(val chargers: List<fr.roadly.core.navigation.ChargerAhead>) : ChargersUi
    data class Error(val error: fr.roadly.core.common.AppError) : ChargersUi
}
