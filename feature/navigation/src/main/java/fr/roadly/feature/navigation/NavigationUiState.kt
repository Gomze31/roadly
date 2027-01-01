package fr.roadly.feature.navigation

import fr.roadly.core.common.AppError
import fr.roadly.core.common.Formatters
import fr.roadly.core.data.repository.GuidanceDefaults
import fr.roadly.core.map.GuidanceCameraPolicy
import fr.roadly.core.model.HazardKind
import fr.roadly.core.model.Lane
import fr.roadly.core.model.Maneuver
import fr.roadly.core.model.ManeuverType
import fr.roadly.core.model.Route
import fr.roadly.core.model.RouteHazard
import fr.roadly.core.model.RouteProgress
import fr.roadly.core.navigation.NavigationState
import fr.roadly.core.navigation.RoundaboutInfo
import fr.roadly.core.scooter.guidance.ScooterNavigationUiState
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/** LOADING = avant la première émission ; IDLE = guidage terminé → l'écran se ferme. */
enum class NavigationPhase { LOADING, GUIDING, ARRIVED, FAILED, IDLE }

data class BannerUi(
    val type: ManeuverType,
    val distanceText: String,
    val instruction: String,
    val street: String?,
    val exitNumber: String?,
    val roundaboutExit: Int?,
    /** Direction du panneau de sortie (« Lyon · Mâcon »), si Valhalla la fournit. */
    val exitToward: String? = null,
    /** La manœuvre a lieu à un feu tricolore (repère « au feu »). */
    val atTrafficLight: Boolean = false,
)

/** Manœuvre à venir ; [distanceM] sert au ruban Horizon (échelle), [distanceText] à l'affichage ; [instruction] et [sign] servent à l'aperçu (D1, D3). */
data class UpcomingUi(
    val type: ManeuverType,
    val distanceText: String,
    val street: String?,
    val distanceM: Double = 0.0,
    val instruction: String? = null,
    val sign: ExitSignUi? = null,
)

/** D1 : manœuvre d'après, montrée sous le bandeau (« puis ↱ Rue X ») quand elle suit de près. */
data class ThenUi(val type: ManeuverType, val label: String)

/** D3 : panneau d'une manœuvre (sortie, bretelle, fourche, fusion), tel que Valhalla le décrit ; [toward] = « A · B » (2 directions au plus). */
data class ExitSignUi(val exitNumber: String?, val toward: String?, val branch: String?)

/** D4 : rendu d'une voie : conseillée, possible mais non conseillée, interdite pour la manœuvre. */
enum class LaneState { ACTIVE, VALID, INVALID }

/** D5 : étape de la feuille « Trajet complet » ; [lengthText] = longueur Valhalla de l'étape (null à l'arrivée), jamais cumulée (B2). */
data class TripStepUi(
    val index: Int,
    val type: ManeuverType,
    val instruction: String,
    val street: String?,
    val lengthText: String?,
    val passed: Boolean,
    val isNext: Boolean,
)

/** Feuille ouverte au-dessus du guidage : aperçu de la manœuvre (D1) ou trajet complet (D5). */
enum class GuidanceSheet { NONE, MANEUVER_PREVIEW, TRIP_DETAILS }

/** Approche d'une intersection (vue serrée, flèche, panneau) ; [maneuverShapeIndex] = point du tracé où dessiner la flèche. */
data class ApproachUi(val type: ManeuverType, val exitNumber: String?, val exitToward: String?, val maneuverShapeIndex: Int)

/** Virage ou zone de vigilance devant soi : [distanceM] jusqu'au début, [limitKmh] si connue, [angleDeg] pour un virage. */
data class HazardUi(val kind: HazardKind, val distanceM: Double, val distanceText: String, val limitKmh: Int?, val angleDeg: Double?)

/** Valeur et unité séparées pour la barre d'information (« 6 » + « min », « 2,1 » + « km »). */
data class SplitValue(val value: String, val unit: String)

data class NavigationUiState(
    val phase: NavigationPhase = NavigationPhase.LOADING,
    val styleUrl: String = "",
    val route: Route? = null,
    val progress: RouteProgress? = null,
    val banner: BannerUi? = null,
    val lanes: List<Lane> = emptyList(),
    val upcoming: List<UpcomingUi> = emptyList(),
    val approach: ApproachUi? = null,
    /** Virages et zones devant soi (≤ 5 km), triés par distance. */
    val hazards: List<HazardUi> = emptyList(),
    val activeZone: RouteHazard? = null,
    /** Radar Intelligence : zones de danger peintes sur le tracé (≤ 30 km devant, celle traversée en rouge). */
    val dangerZones: List<fr.roadly.core.map.DangerZoneSpan> = emptyList(),
    /** Signalements communautaires devant soi (projetés sur le tracé), fournis par le ViewModel. */
    val communityAhead: List<ReportAheadUi> = emptyList(),
    val weatherCode: Int? = null,
    val tunnel: Boolean = false,
    val raining: Boolean? = null,
    val limitLoweredByRain: Boolean = false,
    val limitLoweredByLicence: Boolean = false,
    val etaClock: String = "",
    val remainingDuration: String = "",
    val remainingDistance: String = "",
    val remainingDurationSplit: SplitValue = SplitValue("", ""),
    val remainingDistanceSplit: SplitValue = SplitValue("", ""),
    val speedKmh: Double? = null,
    val speedLimitKmh: Int? = null,
    val toleranceKmh: Int = GuidanceDefaults.SPEED_TOLERANCE_KMH,
    val gpsLost: Boolean = false,
    val rerouting: Boolean = false,
    val muted: Boolean = false,
    val following: Boolean = true,
    val error: AppError? = null,
    /** Mode trottinette : voie courante, transitions, alertes, autonomie ; null en voiture / moto. */
    val scooter: ScooterNavigationUiState? = null,
    /** D2 : rond-point de la prochaine manœuvre (entrée ou sortie d'anneau) ; null sinon. */
    val roundabout: RoundaboutInfo? = null,
    /** D1 : manœuvre d'après quand elle suit la prochaine de moins de [THEN_WITHIN_M]. */
    val then: ThenUi? = null,
    /** D3 : panneau de la prochaine manœuvre, si Valhalla en fournit un (bandeau à l'approche, aperçu toujours). */
    val sign: ExitSignUi? = null,
    /** D4 : voies montrées sous le bandeau (dans les [LANES_FROM_M] derniers mètres ou à l'approche, jamais sans données). */
    val showLanes: Boolean = false,
    /** 1.0 : prochaine limitation différente sur le tracé (« 50 dans 300 m ») ; null = aucune connue à l'horizon. */
    val nextLimit: NextLimitUi? = null,
    /** 1.0 : portiques de péage en flux libre franchis (guidage et arrivée) ; null = aucun. */
    val freeFlowToll: FreeFlowTollUi? = null,
    /** Radar Intelligence : zone de danger en cours, sinon la prochaine (≤ 3 km) ; null = aucune. */
    val radar: RadarUi? = null,
    /** Vue 3D de carrefour publiée par le guidage (étape, géométrie, topologie) ; null = aucune. */
    val junction: fr.roadly.core.model.junction.JunctionGuidance? = null,
    /** Textes de la vue 3D (titre et distance), sur la même base que le bandeau ; null hors vue visible. */
    val junctionUi: JunctionUi? = null,
    /** Mode rond-point : schéma vivant (sorties, position, décompte) publié par le guidage ; null hors rond-point. */
    val roundaboutLive: fr.roadly.core.navigation.RoundaboutLive? = null,
    /** Schéma de bifurcation de la prochaine manœuvre (branches réelles) ; null sans topologie ou hors sortie / fourche / intersection chargée. */
    val branchDiagram: fr.roadly.core.navigation.BranchDiagram? = null,
    /** Situation de conduite : mode, densité d'affichage, urgence, côté où se placer. */
    val situation: fr.roadly.core.navigation.GuidanceSituation = fr.roadly.core.navigation.GuidanceSituation(),
)

/**
 * Le mode rond-point est montré : dans l'anneau et juste après la sortie toujours, à l'approche seulement une fois la fenêtre de
 * préparation ouverte (plus tôt, le bandeau et son schéma compact suffisent). Jamais sans donnée d'angle : un schéma faux serait pire que rien.
 */
internal fun roundaboutModeVisible(state: NavigationUiState): Boolean {
    val live = state.roundaboutLive ?: return false
    if (state.phase != NavigationPhase.GUIDING || live.layout.sweepDeg == null) return false
    return live.phase != fr.roadly.core.navigation.RoundaboutPhase.APPROACH ||
        state.situation.mode == fr.roadly.core.navigation.GuidanceMode.ROUNDABOUT_APPROACH
}

/**
 * Densité adaptative : en situation complexe (sortie, bifurcation, rond-point, enchaînement), le secondaire s'efface — ruban Horizon,
 * prochaine limitation, pluie, rappel de péage. Restent la manœuvre, la vitesse, la limitation courante et les zones de danger.
 */
internal fun secondaryInfoVisible(state: NavigationUiState): Boolean = state.situation.density != fr.roadly.core.navigation.GuidanceDensity.REINFORCED

/** Pastille « GPS imprécis » : position douteuse mais pas encore perdue (« GPS perdu » a sa propre pastille). */
internal fun gpsUncertainVisible(state: NavigationUiState): Boolean =
    state.situation.mode == fr.roadly.core.navigation.GuidanceMode.GPS_UNCERTAIN && !state.gpsLost

/**
 * Avancement de la préparation montré sous le bandeau (0 = rien) : seulement quand une manœuvre se prépare, pas en croisière,
 * pas en recalcul ni GPS incertain (la barre affirmerait une distance qu'on ne connaît plus).
 */
internal fun bannerUrgency(state: NavigationUiState): Float = when (state.situation.mode) {
    fr.roadly.core.navigation.GuidanceMode.CRUISE, fr.roadly.core.navigation.GuidanceMode.REROUTING,
    fr.roadly.core.navigation.GuidanceMode.GPS_UNCERTAIN, fr.roadly.core.navigation.GuidanceMode.ROUNDABOUT_EXITED -> 0f
    else -> state.situation.urgency
}

/** Titre de la vue 3D (« SORTIE 31b », « 2e SORTIE », « BIFURCATION ») et distance au point de manœuvre. */
data class JunctionUi(val title: String?, val distanceText: String, val targetExit: Int?)

/** Titre factuel de la vue 3D : seul ce que disent les données (numéro de sortie signalé, rang de sortie du rond-point). */
internal fun junctionUi(j: fr.roadly.core.model.junction.JunctionGuidance?, m: Maneuver): JunctionUi? {
    if (j == null || !j.phase.visible) return null
    val distance = if (j.distanceM >= 0) Formatters.maneuverDistance(j.distanceM) else ""
    val exit = j.roundabout?.targetExit
    val title = when (j.kind) {
        fr.roadly.core.model.junction.JunctionKind.ROUNDABOUT -> exit?.let { if (it == 1) "1re SORTIE" else "${it}e SORTIE" }
        fr.roadly.core.model.junction.JunctionKind.MOTORWAY_FORK -> m.exitNumber?.let { "SORTIE $it" } ?: "BIFURCATION"
        fr.roadly.core.model.junction.JunctionKind.INTERCHANGE -> m.exitNumber?.let { "SORTIE $it" } ?: "ÉCHANGEUR"
        fr.roadly.core.model.junction.JunctionKind.MOTORWAY_EXIT -> m.exitNumber?.let { "SORTIE $it" } ?: "SORTIE"
        fr.roadly.core.model.junction.JunctionKind.MERGE -> "INSERTION"
        fr.roadly.core.model.junction.JunctionKind.COMPLEX_TURN -> null
    }
    return JunctionUi(title, distance, exit)
}

/** [distance] = reste de la zone si [inside], sinon distance avant son début. */
data class RadarUi(val inside: Boolean, val distance: String, val limitKmh: Int?, val confidence: Int)

internal fun radarUi(active: fr.roadly.core.radar.ZoneStatus?, next: fr.roadly.core.radar.ZoneStatus?): RadarUi? =
    (active ?: next)?.let { RadarUi(it.inside, Formatters.distance(it.distanceM), it.speedLimitKmh, it.confidence) }

data class NextLimitUi(val kmh: Int, val distance: String)

/** [due] = échéance lisible (« ven. 14:32 »), null hors de France. */
data class FreeFlowTollUi(val gantries: Int, val roads: String?, val due: String?)

internal fun freeFlowTollUi(t: fr.roadly.core.navigation.FreeFlowTollTrip?, zone: ZoneId): FreeFlowTollUi? = t?.let {
    FreeFlowTollUi(it.gantries, it.roads.takeIf { r -> r.isNotEmpty() }?.joinToString(" · "), it.dueAtEpochMs?.let { d -> Formatters.dayTime(d, zone) })
}

/** « 6 » / « min » sous l'heure ; « 1 h 12 » / « restant » au-delà d'une heure. */
internal fun splitDuration(seconds: Double): SplitValue {
    val totalMin = (seconds / 60).roundToInt()
    return if (totalMin < 60) SplitValue(totalMin.toString(), "min") else SplitValue(Formatters.duration(seconds), "restant")
}

/** « 850 » / « m » sous 1 km ; « 2,1 » / « km » ensuite ; entier au-delà de 10 km. */
internal fun splitDistance(meters: Double): SplitValue = when {
    meters < 1000 -> SplitValue(((meters / 10).roundToInt() * 10).toString(), "m")
    meters < 10_000 -> SplitValue(String.format(Locale.FRANCE, "%.1f", meters / 1000), "km")
    else -> SplitValue((meters / 1000).roundToInt().toString(), "km")
}

/** Portée de l'Horizon (m) : au-delà, les événements ne sont pas listés. */
internal const val HORIZON_RANGE_M = 5_000.0

/** Événements dont le début est devant la position (ou en cours), à moins de [HORIZON_RANGE_M] ; limite : virages et zones gardent les abscisses de la géométrie brute, écart < 2 % avec les manœuvres (0,06 % sur Paris, `RouteTrackerTest`). */
internal fun hazardsAhead(hazards: List<RouteHazard>, alongM: Double): List<HazardUi> =
    hazards.filter { it.endAlongM >= alongM && it.startAlongM - alongM <= HORIZON_RANGE_M }
        .map { h ->
            val d = (h.startAlongM - alongM).coerceAtLeast(0.0)
            HazardUi(h.kind, d, Formatters.distance(d), h.speedLimitKmh, h.angleDeg)
        }
        .sortedBy { it.distanceM }

/** B1 : une approche reste active jusqu'au changement de manœuvre visée (pas de clignotement au seuil des 150 / 400 m). */
internal fun approachLatched(previous: NavigationUiState?, routeId: String, nextIndex: Int, approachingNow: Boolean): Boolean {
    if (approachingNow) return true
    val prev = previous ?: return false
    return prev.approach != null && prev.route?.id == routeId && prev.progress?.nextManeuverIndex == nextIndex
}

/** Formatage pur (testé via le ViewModel) ; [previous] = dernier état produit (hystérésis de l'approche, B1). */
internal fun buildUiState(s: NavigationState, muted: Boolean, following: Boolean, toleranceKmh: Int, styleUrl: String, zone: ZoneId, previous: NavigationUiState? = null): NavigationUiState {
    val base = NavigationUiState(styleUrl = styleUrl, muted = muted, following = following, toleranceKmh = toleranceKmh)
    return when (s) {
        NavigationState.Idle -> base.copy(phase = NavigationPhase.IDLE)
        is NavigationState.Failed -> base.copy(phase = NavigationPhase.FAILED, error = s.error)
        is NavigationState.Arrived -> base.copy(phase = NavigationPhase.ARRIVED, route = s.route, freeFlowToll = freeFlowTollUi(s.freeFlowToll, zone))
        is NavigationState.Guiding -> {
            val p = s.progress
            val ms = s.route.maneuvers
            val next = p.nextManeuverIndex.coerceIn(0, ms.lastIndex)
            val m = ms[next]
            // B2 : distances aux manœuvres suivantes fournies par le suivi, sur la même abscisse que le bandeau ; sans distance, pas d'élément.
            val upcoming = s.upcoming.mapIndexedNotNull { i, u ->
                val d = p.distancesToManeuversM.getOrNull(i) ?: return@mapIndexedNotNull null
                UpcomingUi(u.type, Formatters.maneuverDistance(d), u.streetName, d, u.instruction, exitSignFor(u))
            }
            val approaching = approachLatched(previous, s.route.id, p.nextManeuverIndex, GuidanceCameraPolicy.isApproaching(p.distanceToNextManeuverM, m.type, s.speedKmh))
            base.copy(
                phase = NavigationPhase.GUIDING,
                route = s.route,
                progress = p,
                banner = BannerUi(m.type, Formatters.maneuverDistance(p.distanceToNextManeuverM), m.instruction, m.streetName, m.exitNumber, m.roundaboutExit, m.exitToward, atTrafficLight = s.nextAtTrafficLight),
                approach = if (approaching) ApproachUi(m.type, m.exitNumber, m.exitToward, m.beginShapeIndex) else null,
                roundabout = s.roundabout?.takeIf { m.type == ManeuverType.ROUNDABOUT_ENTER || m.type == ManeuverType.ROUNDABOUT_EXIT },
                then = thenAfter(m, s.upcoming, p.distancesToManeuversM, p.distanceToNextManeuverM),
                sign = exitSignFor(m),
                showLanes = lanesVisible(s.lanes, p.distanceToNextManeuverM, approaching),
                lanes = s.lanes,
                upcoming = upcoming,
                hazards = hazardsAhead(s.hazards, p.distanceAlongM),
                activeZone = s.activeZone,
                dangerZones = fr.roadly.core.map.DangerZoneSpans.from(s.hazards, p.distanceAlongM, s.radarActive?.key),
                weatherCode = s.atmosphere?.code,
                tunnel = s.profile?.takeIf { it.routeId == s.route.id }?.structures?.any {
                    it.tunnel && s.progress.distanceAlongM >= it.start && s.progress.distanceAlongM < it.end
                } == true,
                raining = s.raining,
                limitLoweredByRain = s.limitLoweredByRain,
                limitLoweredByLicence = s.limitLoweredByLicence,
                etaClock = Formatters.clockTime(s.etaEpochMs, zone),
                remainingDuration = Formatters.duration(p.remainingDurationS),
                remainingDistance = Formatters.distance(p.remainingDistanceM),
                remainingDurationSplit = splitDuration(p.remainingDurationS),
                remainingDistanceSplit = splitDistance(p.remainingDistanceM),
                speedKmh = s.speedKmh,
                speedLimitKmh = s.speedLimitKmh,
                gpsLost = s.gpsLost,
                rerouting = s.rerouting,
                scooter = s.scooter,
                nextLimit = s.nextSpeedLimit?.let { NextLimitUi(it.kmh, Formatters.maneuverDistance(it.distanceM)) },
                freeFlowToll = freeFlowTollUi(s.freeFlowToll, zone),
                radar = radarUi(s.radarActive, s.radarNext),
                roundaboutLive = s.roundaboutLive,
                branchDiagram = s.branchDiagram?.takeIf { it.maneuverIndex == p.nextManeuverIndex },
                situation = s.situation,
                junction = s.junction,
                junctionUi =junctionUi(s.junction, ms[s.junction?.maneuverIndex?.coerceIn(0, ms.lastIndex) ?: next]),
            )
        }
    }
}

/**
 * Manœuvre « puis … » de la prochaine manœuvre [next]. À l'entrée d'un rond-point, la manœuvre suivante est sa propre sortie
 * (déjà dite par le bandeau et le schéma) : ce qui compte est ce qui vient juste après l'anneau, et seulement si c'est assez
 * près de la sortie pour devoir s'y préparer dès maintenant ([THEN_AFTER_ROUNDABOUT_M]).
 */
internal fun thenAfter(next: Maneuver, upcoming: List<Maneuver>, distancesM: List<Double>, distanceToNextM: Double): ThenUi? {
    val exit = upcoming.firstOrNull()
    if (next.type == ManeuverType.ROUNDABOUT_ENTER && exit?.type == ManeuverType.ROUNDABOUT_EXIT) {
        val after = upcoming.getOrNull(1) ?: return null
        val gap = (distancesM.getOrNull(1) ?: return null) - (distancesM.getOrNull(0) ?: return null)
        if (gap >= THEN_AFTER_ROUNDABOUT_M || after.type == ManeuverType.ARRIVE) return null
        return ThenUi(after.type, after.streetName ?: after.instruction)
    }
    return thenFor(exit, distancesM.firstOrNull()?.let { it - distanceToNextM })
}

/** Après un rond-point, la manœuvre suivante n'est annoncée d'avance que si elle suit la sortie de moins de 250 m. */
internal const val THEN_AFTER_ROUNDABOUT_M = 250.0

/** D1 : la manœuvre d'après est montrée sous le bandeau quand elle suit la prochaine de moins de 500 m. */
internal const val THEN_WITHIN_M = 500.0

/** D4 : voies montrées à partir de 400 m de la manœuvre (même seuil que l'approche d'une sortie). */
internal const val LANES_FROM_M = 400.0

/** D3 : manœuvres qui portent un panneau de direction. */
private val SIGN_TYPES = setOf(
    ManeuverType.EXIT_LEFT, ManeuverType.EXIT_RIGHT, ManeuverType.RAMP, ManeuverType.RAMP_LEFT, ManeuverType.RAMP_RIGHT,
    ManeuverType.KEEP_LEFT, ManeuverType.KEEP_RIGHT, ManeuverType.MERGE, ManeuverType.MERGE_LEFT, ManeuverType.MERGE_RIGHT,
)

/** D3 : panneau de [m] (numéro, directions, route) ; null hors sortie / bretelle / fourche / fusion ou sans aucune donnée de panneau. */
internal fun exitSignFor(m: Maneuver): ExitSignUi? {
    if (m.type !in SIGN_TYPES) return null
    if (m.exitNumber == null && m.exitToward == null && m.exitBranch == null) return null
    return ExitSignUi(m.exitNumber, m.exitToward, m.exitBranch)
}

/** D1 : « puis … » pour [next] situé [gapM] mètres après la prochaine manœuvre ; rue, sinon instruction. */
internal fun thenFor(next: Maneuver?, gapM: Double?): ThenUi? {
    if (next == null || gapM == null || gapM >= THEN_WITHIN_M) return null
    return ThenUi(next.type, next.streetName ?: next.instruction)
}

/**
 * D2 : rue montrée par le bandeau. Au rond-point, la rue de sortie (affichée « vers … ») plutôt que le nom de l'anneau
 * (« Rond-point des Champs-Élysées-Marcel-Dassault ») ; sinon la rue de la manœuvre ; null sans bandeau.
 */
internal fun bannerStreet(state: NavigationUiState): String? = bannerStreet(state.banner, state.roundabout)

/** Variante de [bannerStreet] pour le composant du bandeau, qui reçoit le bandeau et le rond-point séparément. */
internal fun bannerStreet(banner: BannerUi?, roundabout: RoundaboutInfo?): String? {
    if (banner == null) return null
    return roundabout?.exitStreet ?: banner.street
}

/** D4 : voies visibles dans les [LANES_FROM_M] derniers mètres ou à l'approche ; jamais sans données (LIMITE : FOSSGIS public n'en renvoie pas). */
internal fun lanesVisible(lanes: List<Lane>, distanceToNextM: Double, approaching: Boolean): Boolean =
    lanes.isNotEmpty() && (approaching || distanceToNextM < LANES_FROM_M)

/** D4 : état de chaque voie ; sans voie « active » (serveur qui ne renvoie que `valid`), les voies valides sont les voies conseillées. */
internal fun laneStates(lanes: List<Lane>): List<LaneState> {
    val anyActive = lanes.any { it.active }
    return lanes.map { l ->
        when {
            l.active -> LaneState.ACTIVE
            l.valid && !anyActive -> LaneState.ACTIVE
            l.valid -> LaneState.VALID
            else -> LaneState.INVALID
        }
    }
}

/** D5 : toutes les étapes de [route] ; celles avant [nextIndex] sont passées. Longueur Valhalla de l'étape, non cumulée (B2). */
internal fun tripSteps(route: Route, nextIndex: Int): List<TripStepUi> = route.maneuvers.mapIndexed { i, m ->
    TripStepUi(
        index = i, type = m.type, instruction = m.instruction, street = m.streetName,
        lengthText = m.lengthMeters.takeIf { it > 0.0 && m.type != ManeuverType.ARRIVE }?.let { Formatters.distance(it) },
        passed = i < nextIndex, isNext = i == nextIndex,
    )
}

/** E2 « Aperçu de la manœuvre suivante » coupé : la ligne « puis … » disparaît ; le reste de l'état (aperçu, trajet complet) est intact. */
internal fun NavigationUiState.withNextManeuverPreview(show: Boolean): NavigationUiState = if (show) this else copy(then = null)
