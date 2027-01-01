package fr.roadly.core.navigation

import fr.roadly.core.common.AppError
import fr.roadly.core.common.DispatcherProvider
import fr.roadly.core.common.Outcome
import fr.roadly.core.data.di.ApplicationScope
import fr.roadly.core.data.repository.DriveMemoryRepository
import fr.roadly.core.data.repository.GuidanceDefaults
import fr.roadly.core.data.repository.NoDriveMemoryRepository
import fr.roadly.core.data.repository.ParkedVehicle
import fr.roadly.core.data.repository.DefaultRadarSettingsRepository
import fr.roadly.core.data.repository.RadarSettingsRepository
import fr.roadly.core.radar.RadarAlertConfig
import fr.roadly.core.radar.RadarAlertEngine
import fr.roadly.core.radar.RadarAlertEvent
import fr.roadly.core.radar.RadarQuality
import fr.roadly.core.radar.ZoneObservation
import fr.roadly.core.radar.ZoneStatus
import fr.roadly.core.data.repository.TollReminder
import fr.roadly.core.data.repository.LastGuidance
import fr.roadly.core.data.repository.UserPreferencesRepository
import fr.roadly.core.location.LocationPermissionState
import fr.roadly.core.location.LocationRepository
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.LocationFix
import fr.roadly.core.model.Route
import fr.roadly.core.model.RouteHazard
import fr.roadly.core.model.HazardKind
import fr.roadly.core.model.RoutePreferences
import fr.roadly.core.model.RouteProgress
import fr.roadly.core.model.RouteRequest
import fr.roadly.core.model.VehicleProfile
import fr.roadly.core.routing.RouteOption
import fr.roadly.core.routing.RoutingProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import fr.roadly.core.model.TravelMode
import fr.roadly.core.routing.NoScooterRouteAnalyzer
import fr.roadly.core.routing.ScooterRouteAnalyzer
import fr.roadly.core.scooter.analysis.ScooterRouteAnalysis
import fr.roadly.core.scooter.guidance.AnnouncementStage
import fr.roadly.core.scooter.guidance.ScooterNavigationCoordinator
import fr.roadly.core.scooter.guidance.ScooterNavigationUiState
import fr.roadly.core.scooter.range.ScooterRangeEstimator
import fr.roadly.core.model.ManeuverType
import fr.roadly.core.model.junction.JunctionGuidance
import fr.roadly.core.model.junction.JunctionPhase
import fr.roadly.core.model.junction.JunctionTopology
import fr.roadly.core.navigation.junction.JunctionAnticipation
import fr.roadly.core.navigation.junction.JunctionInput
import fr.roadly.core.navigation.junction.JunctionTopologyProvider
import fr.roadly.core.navigation.junction.JunctionWindow
import fr.roadly.core.navigation.junction.NoJunctionTopologyProvider
import fr.roadly.core.navigation.junction.RoundaboutExitCounter

/**
 * Session de guidage unique de l'application (spec §2, §4). Logique pure Kotlin testée sur JVM ;
 * la voix, le service Android, la limitation et l'horloge sont injectés derrière des interfaces.
 * Toute une course s'exécute sur un dispatcher à parallélisme 1 : aucun verrou n'est nécessaire.
 */
@Singleton
class NavigationSession @Inject constructor(
    private val location: LocationRepository,
    private val routing: RoutingProvider,
    private val speedLimits: SpeedLimitProvider,
    private val speech: SpeechService,
    private val userPrefs: UserPreferencesRepository,
    private val serviceController: NavigationServiceController,
    private val clock: NavigationClock,
    private val vigilance: VigilanceZoneProvider,
    private val rain: RainProvider,
    private val tripRecorder: TripRecorder,
    dispatchers: DispatcherProvider,
    @param:ApplicationScope private val scope: CoroutineScope,
    /** Analyse des voies après un recalcul en mode trottinette ; sans elle, le guidage reste générique. */
    private val scooterAnalyzer: ScooterRouteAnalyzer = NoScooterRouteAnalyzer,
    /** 1.0 : profil du tracé (limitations, portiques de péage en flux libre), une requête par tracé. */
    private val routeAttributes: RouteAttributesProvider = NoRouteAttributesProvider,
    /** 1.0 : rappels de péage en flux libre et position du véhicule à l'arrivée. */
    private val driveMemory: DriveMemoryRepository = NoDriveMemoryRepository,
    /** Radar Intelligence : voix, préavis, sortie de zone. */
    private val radarSettings: RadarSettingsRepository = DefaultRadarSettingsRepository,
    /** Vue 3D de carrefour : topologie réelle (`trace_attributes`) de chaque carrefour retenu, demandée pendant sa préparation. */
    private val junctionTopology: JunctionTopologyProvider = NoJunctionTopologyProvider,
    /** Outil de test : positions simulées ou rejouées à la place du GPS pendant la course. */
    private val simulation: DriveSimulation = NoDriveSimulation,
    /** Ralentisseurs OSM du tracé (une requête Overpass par tracé, après son profil). */
    private val speedBumps: SpeedBumpProvider = NoSpeedBumpProvider,
    private val traffic: fr.roadly.core.data.traffic.TrafficSource? = null,
    private val offline: OfflineGuidance? = null,
    private val trips: fr.roadly.core.data.repository.TripRepository? = null,
    @dagger.hilt.android.qualifiers.ApplicationContext private val roadContext: android.content.Context? = null,
) {
    /** NAV-6 : réglages lus pendant la course ; une lecture en échec rend la dernière valeur connue au lieu d'arrêter le guidage. */
    private val prefs = GuidancePreferences(userPrefs)

    private val _state = MutableStateFlow<NavigationState>(NavigationState.Idle)
    val state: StateFlow<NavigationState> = _state.asStateFlow()

    private val _muted = MutableStateFlow(false)

    /** Sourdine demandée par l'utilisateur pour la course (indépendante du réglage « voix »). */
    val muted: StateFlow<Boolean> = _muted.asStateFlow()

    /**
     * E3 : la reprise n'a de sens que pour une course héritée d'un processus précédent. Ouverte au démarrage du processus, fermée
     * (définitivement, de façon synchrone) au premier départ, arrêt ou « Ignorer » : l'effacement DataStore étant asynchrone, la course
     * qu'on vient d'arrêter n'est ainsi jamais proposée, même quelques images.
     */
    /**
     * Arrêts encore à desservir, demandés à chaque recalcul automatique (la session ne connaît que le tracé ; les arrêts sont
     * tenus par [GuidanceActions]). Sans cela, un virage manqué recalculait droit vers la destination et les arrêts prévus
     * disparaissaient sans un mot.
     */
    @Volatile var rerouteWaypoints: () -> List<GeoPoint> = { emptyList() }

    private val resumeOfferOpen = MutableStateFlow(true)

    /**
     * E3 : course mémorisée à proposer à la reprise (« Reprendre le guidage vers … »), seulement au repos et seulement si elle vient d'un
     * processus précédent (mort du processus, redémarrage) — un arrêt ou une arrivée l'ont effacée. Null pendant un guidage.
     * Les valeurs courantes de [resumeOfferOpen] et de l'état sont relues à chaque émission (pas celles, peut-être en retard, du `combine`).
     * LIMITE : aucune limite d'âge.
     */
    val resumableGuidance: Flow<LastGuidance?> = combine(userPrefs.lastGuidance.orLastKnown(null), resumeOfferOpen, state) { last, _, _ ->
        last.takeIf { resumeOfferOpen.value && _state.value is NavigationState.Idle }
    }.distinctUntilChanged()

    /** E3 « Ignorer » : oublie la course mémorisée ; sans effet pendant un guidage, dont la course est celle qui est mémorisée. */
    fun forgetLastGuidance() {
        if (_state.value !is NavigationState.Idle) return
        resumeOfferOpen.value = false
        persistLastGuidance(null)
    }

    private val confined = dispatchers.default.limitedParallelism(1)
    private var job: Job? = null
    /** Rend atomiques « incrémenter la génération » et « écrire l'état » : plus aucune publication périmée après un arrêt. */
    private val stateLock = Any()
    @Volatile private var generation = 0
    private var lastOption: RouteOption? = null
    private var lastPreferences = RoutePreferences()
    internal val activePreferences: RoutePreferences get() = lastPreferences
    private var lastVehicle: VehicleProfile? = null
    /** Nom de destination de la dernière course demandée : repris par [retry] pour ne pas l'effacer de `lastGuidance`. */
    private var lastDestinationName: String? = null
    private var lastScooter: ScooterGuidanceConfig? = null
    /** Course en cours (lue et modifiée uniquement sur [confined]). */
    private var current: Run? = null
    /**
     * 1.0 : portiques de péage en flux libre franchis depuis le départ. Conservé quand un départ remplace une course en cours
     * (alternative, étape ajoutée) ; enregistré comme rappel à l'arrivée ou à l'arrêt.
     */
    @Volatile private var tollTrip: FreeFlowTollTrip? = null

    /** Enregistre le rappel de péage de la course (s'il y en a un) et l'oublie ; une erreur de stockage n'a aucun effet sur le guidage. */
    private fun persistTollReminder() {
        val t = tollTrip ?: return
        tollTrip = null
        scope.launch {
            try {
                driveMemory.addTollReminder(TollReminder(t.firstPassedAtEpochMs, t.firstPassedAtEpochMs, t.roads, t.countryCode, t.gantries))
            } catch (e: CancellationException) { throw e } catch (e: Exception) { /* rappel perdu, guidage intact */ }
        }
    }

    /**
     * Démarre (ou remplace) la course sur [option] ; les [preferences] sont réutilisées lors des recalculs.
     * [vehicle] : profil transmis au recalcul (costing poids lourd / moto / taxi) ; null = auto.
     * [scooter] non nul = guidage trottinette (costing vélo au recalcul, annonces et autonomie trottinette). [destinationName] : nom mémorisé (B6) ;
     * absent (alternative, étape ajoutée), le nom précédent est gardé si la destination est la même (à moins de 25 m).
     * Un démarrage en échec efface la course mémorisée.
     */
    fun start(
        option: RouteOption,
        preferences: RoutePreferences,
        vehicle: VehicleProfile? = null,
        scooter: ScooterGuidanceConfig? = null,
        destinationName: String? = null,
    ) {
        // Un départ qui ne prolonge pas une course en cours repart sans portique franchi (le précédent rappel a déjà été enregistré).
        // Changement d'itinéraire en cours de guidage (variante, arrêt ajouté, recalcul manuel) : c'est le même trajet qui continue.
        val alreadyGuiding = _state.value is NavigationState.Guiding
        if (!alreadyGuiding) persistTollReminder()
        cancelRun(null)
        val previousDestination = lastOption?.route?.geometry?.lastOrNull()
        val sameDestination = previousDestination != null &&
            option.route.geometry.lastOrNull()?.let { it.distanceTo(previousDestination) <= GuidanceConstants.ARRIVAL_RADIUS_M } == true
        val name = destinationName ?: lastDestinationName.takeIf { sameDestination }
        lastOption = option
        lastPreferences = preferences
        lastVehicle = vehicle
        lastScooter = scooter
        lastDestinationName = name
        resumeOfferOpen.value = false // E3 : avant tout changement d'état ; la course mémorisée sera remplacée ou effacée.
        if (location.permissionState.value != LocationPermissionState.GRANTED) {
            publishFailure(NavigationState.Failed(AppError.PermissionDenied))
            persistLastGuidance(null)
            return
        }
        val tracker = try {
            RouteTracker(option.route)
        } catch (e: IllegalArgumentException) {
            publishFailure(NavigationState.Failed(AppError.NoResult))
            persistLastGuidance(null)
            return
        }
        val run = synchronized(stateLock) {
            Run(++generation, option.route, tracker, preferences, vehicle, scooter, option.scooter?.analysis).also {
                _state.value = it.guiding(tracker.initialProgress(), it.startedAtMs, gpsLost = false)
            }
        }
        // Trajet enregistré sous le nom de la destination (pas « Le plus rapide »), et une seule fois : le recommencer à chaque
        // changement d'itinéraire effaçait le parcours déjà fait.
        if (!(alreadyGuiding && sameDestination)) tripRecorder.begin(name ?: option.label, clock.nowMs())
        if (scooter != null) {
            // Vélo : ni fiche ni batterie à rattacher au trajet.
            tripRecorder.setContext(
                if (scooter.bicycle) TripContext(TravelMode.BICYCLE)
                else TripContext(TravelMode.ELECTRIC_SCOOTER, scooter.request.profile.id.takeIf { it != 0L }, scooter.batteryPct?.roundToInt()),
            )
        }
        location.setGuidanceActive(true)
        serviceController.start()
        job = scope.launch(confined) { current = run; run.execute() }
        scope.launch { try { simulation.start(option.route) } catch (e: CancellationException) { throw e } catch (e: Exception) { /* pas de simulation : GPS réel */ } }
        // B6 : course mémorisée pour être proposée à la reprise après la mort du processus (bouton : Étape E3).
        persistLastGuidance(LastGuidance(option.route.geometry.last(), name, option.route.id, clock.nowMs()),
            option.route.takeIf { scooter == null })
    }

    /** Réglages trottinette de la course en cours (alternatives, ajout d'arrêt) ; null en voiture / moto. */
    val scooterConfig: ScooterGuidanceConfig? get() = lastScooter

    /** Niveau de batterie saisi en cours de route (trottinette) : devient la référence de l'estimation. */
    fun setScooterBattery(pct: Double) {
        lastScooter = lastScooter?.copy(batteryPct = pct)
        scope.launch(confined) { current?.setBattery(pct) }
    }

    /** Arrête la course : `Idle`, GPS relâché, parole coupée et moteur de synthèse libéré. */
    fun stop() {
        val wasGuiding = _state.value is NavigationState.Guiding
        resumeOfferOpen.value = false // E3 : avant `Idle`, sinon la course arrêtée serait proposée le temps de l'effacement.
        cancelRun(NavigationState.Idle)
        speech.release()
        persistLastGuidance(null)
        persistTollReminder()
        if (wasGuiding) scope.launch { tripRecorder.end(arrived = false, nowMs = clock.nowMs()) }
    }

    /** Relance la dernière course demandée (après un `Failed`, par exemple). */
    fun retry() {
        lastOption?.let { start(it, lastPreferences, lastVehicle, lastScooter, lastDestinationName) }
    }

    fun answerDetour(accept: Boolean) {
        val expected = generation
        scope.launch(confined) { if (expected == generation) current?.answerDetour(accept) }
    }

    fun setAutomaticDetours(enabled: Boolean) {
        val expected = generation
        scope.launch(confined) {
            if (expected == generation) {
                current?.automatic = enabled
                val g = _state.value as? NavigationState.Guiding ?: return@launch
                synchronized(stateLock) { if (expected == generation) _state.value = g.copy(automaticDetours = enabled) }
            }
        }
    }

    fun setArrivalReminder(enabled: Boolean) {
        synchronized(stateLock) { current?.reminder = enabled }
    }

    fun setMuted(muted: Boolean) {
        _muted.value = muted
        // E1 : seul le guidage se tait ; un message de l'assistant en cours ou en file n'est ni coupé ni effacé.
        if (muted) speech.stop(VoiceChannel.GUIDANCE)
    }

    private fun publishFailure(failed: NavigationState.Failed) {
        synchronized(stateLock) { _state.value = failed }
    }

    /** Un refus explicite du routeur ne doit pas être contourné avec un ancien trajet. */
    suspend fun recoverOffline(last: LastGuidance, origin: GeoPoint, prefs: RoutePreferences, vehicle: VehicleProfile?, error: AppError) =
        if (error is AppError.Network || error is AppError.Timeout || error is AppError.ProviderUnavailable || error is AppError.RateLimited)
            offline?.recover(last, origin, prefs, vehicle, clock.nowMs()) else null

    private fun persistLastGuidance(value: LastGuidance?, route: Route? = null) {
        val drive = if (value != null && route != null) SavedDrive(route, lastPreferences, lastVehicle, value.startedAtEpochMs) else null
        scope.launch(confined) {
            try {
                userPrefs.setLastGuidance(value)
                offline?.save(drive)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Mémoire non disponible : la reprise ne sera simplement pas proposée.
            }
        }
    }

    /** Invalide la course en cours ([generation]) et, si [state] n'est pas nul, l'écrit dans le même verrou. */
    private fun cancelRun(state: NavigationState?) {
        synchronized(stateLock) {
            generation++
            if (state != null) _state.value = state
        }
        job?.cancel()
        job = null
        simulation.stop()
        location.setGuidanceActive(false)
        speech.stop(VoiceChannel.GUIDANCE)
        // La sourdine appartient à la course : le canal du guidage est rendu tel quel, celui de l'assistant n'est pas touché (E1).
        speech.setMuted(false, VoiceChannel.GUIDANCE)
    }

    /** Une course : son état n'est lu et écrit que sur [confined]. */
    private inner class Run(
        val gen: Int,
        var route: Route,
        var tracker: RouteTracker,
        val routePreferences: RoutePreferences,
        val vehicle: VehicleProfile?,
        val scooter: ScooterGuidanceConfig?,
        initialAnalysis: ScooterRouteAnalysis?,
    ) {
        /** Modèle d'autonomie : trottinette seulement (un vélo n'a pas de batterie à suivre). */
        private val estimator = scooter?.takeIf { !it.bicycle }?.let { ScooterRangeEstimator(it.request.profile, it.calibration) }
        /** Coordinateur trottinette du tracé courant (remplacé après un recalcul). */
        private var coordinator: ScooterNavigationCoordinator? = scooter?.let { newCoordinator(route, initialAnalysis, it.batteryPct, null) }
        private var scooterUi: ScooterNavigationUiState? = null
        // État trottinette affiché dès le départ, avant le premier fix (sans annonce : position non mesurée).
        init { scooterUi = coordinator?.update(0.0, null, extrapolated = true)?.ui }
        private val destination: GeoPoint = route.geometry.last()
        private val costing = route.costing
        private val announced = mutableSetOf<Pair<Int, Tier>>()
        private val smoother = SpeedSmoother()
        private val recent = ArrayDeque<LocationFix>()
        /** Vitesse lissée : référence des paliers d'annonce et de l'alerte de dépassement. */
        private var speedKmh: Double? = null
        /** Vitesse GPS brute du dernier fix : c'est elle qu'affiche le badge (le lissage ne sert qu'à la politique d'annonce). */
        private var rawSpeedKmh: Double? = null
        /** Limitation du fournisseur fix par fix (Valhalla auto-hébergé uniquement) : repli quand le profil du tracé ne la connaît pas. */
        private var providerLimitKmh: Int? = null
        /** 1.0 : limitation lue dans le profil du tracé à la position courante ; null hors itinéraire ou inconnue. */
        private var routeLimitKmh: Int? = null
        private val speedLimitKmh: Int? get() = routeLimitKmh ?: providerLimitKmh
        /** 1.0 : profil du tracé courant (null tant qu'il n'est pas chargé, ou indisponible). */
        private var attributes: RouteAttributes? = null
        private var nextLimit: SpeedLimitChange? = null
        /** Abscisse au-delà de laquelle les portiques du tracé courant n'ont pas encore été comptés. */
        private var gantryCursorM = 0.0
        /** Gares de péage et feux du profil (Horizon) ; gares déjà annoncées (abscisses). */
        private var profileHazards: List<RouteHazard> = emptyList()
        private val announcedBooths = HashSet<Double>()
        /** Manœuvres du tracé courant situées à un feu ([TrafficLightCues]) ; virages déjà annoncés (abscisse de début). */
        private var lightManeuvers: Set<Int> = emptySet()
        private val announcedCurves = HashSet<Double>()
        private var bumpsAlong: List<Double> = emptyList()
        private val announcedBumps = HashSet<Double>()
        /** Passages à niveau du tracé courant (abscisses) ; ceux déjà annoncés. */
        private var crossingsAlong: List<Double> = emptyList()
        private val announcedCrossings = HashSet<Double>()
        /** Heure de départ (heure du téléphone) : ne sert qu'à l'heure d'arrivée du premier état publié. */
        val startedAtMs = clock.nowMs()
        /**
         * NAV-2 : toutes les durées de la course (âge d'un fix, silence du GPS, intervalle entre recalculs, délais de la voix) sont
         * mesurées sur l'horloge monotone ; l'heure du téléphone ne sert qu'aux heures affichées ou enregistrées.
         */
        private val startedAtElapsedMs = clock.elapsedMs()
        private var lastFixAtMs = startedAtElapsedMs
        private var lastAdvanceAtMs = lastFixAtMs
        private var hadFix = false
        private var lastRerouteAtMs: Long? = null
        private var rerouting = false
        /** « Recalcul de l'itinéraire. » n'est dit qu'une fois par épisode hors itinéraire. */
        @Volatile var reminder = false
        private var rerouteAnnounced = false
        /** Recalculs échoués d'affilée : espace les essais (10, 20, 40, 60 s) et garde l'écran en « recalcul » entre deux essais. */
        private var rerouteFailures = 0
        /** « Signal GPS perdu » déjà dit pour la coupure en cours. */
        private var gpsLostSaid = false
        private var overSpeedAlerted = false
        private var limitJob: Job? = null
        /** Virages + zones de vigilance du tracé courant (recalculés après un recalcul d'itinéraire). */
        private var hazards: List<RouteHazard> = emptyList()
        private var activeZone: RouteHazard? = null
        /** Radar Intelligence : une machine à états par course (une zone n'est annoncée qu'une fois par passage). */
        private val radarEngine = RadarAlertEngine(RadarAlertConfig(confirmTicks = 1))
        private var radarActive: ZoneStatus? = null
        private var radarNext: ZoneStatus? = null
        /** B4 : ronds-points du tracé courant, calculés une fois par tracé. */
        private var roundabouts: Map<Int, RoundaboutInfo> = RoundaboutResolver.resolveAll(route)
        /** B5 : dernier indice de manœuvre vu et instant de son changement (passage d'une manœuvre). */
        /** Vue 3D de carrefour : anticipation, topologies chargées (par indice de manœuvre) et essais de chargement. */
        private val junctions = JunctionAnticipation()
        private val topologies = HashMap<Int, JunctionTopology>()
        private val topologyAttempts = HashMap<Int, Pair<Int, Long>>()
        private var junction: JunctionGuidance? = null
        private var branchDiagram: BranchDiagram? = null
        private var junctionEnabled = true
        /** Mode rond-point : schéma du rond-point visé (reconstruit quand sa topologie arrive), suivi dans l'anneau, sortie récente. */
        private val roundaboutTracker = RoundaboutProgressTracker()
        private var roundaboutLayout: CachedLayout? = null
        private var roundaboutLive: RoundaboutLive? = null
        private var exitedRoundabout: ExitedRoundabout? = null
        /** Situation de conduite publiée avec l'état (mode, densité, urgence). */
        private val situations = SituationEngine()
        private var situation = GuidanceSituation()
        /** Voix progressive : manœuvres dont la consigne de placement a été dite, confirmation en attente, dernière parole. */
        private val positioned = mutableSetOf<Int>()
        private var pendingConfirmation: PendingConfirmation? = null
        private var lastSpeechAtMs: Long? = null
        /** Manœuvre manquée : écart au tracé qui grandit après un point de décision (recalcul sans attendre la règle générale). */
        private val missedManeuver = MissedManeuverDetector()
        /**
         * Le véhicule a quitté le tracé (manœuvre manquée détectée) et ne l'a pas encore rejoint : tant que c'est vrai, plus aucune
         * manœuvre du tracé abandonné n'est annoncée et « Recalcul » n'est pas redit, même si le routeur ne répond pas.
         */
        private var strayed = false
        /** Dernière phrase dite : la même phrase n'est jamais redite dans les [REPEAT_GUARD_MS] qui suivent. */
        private var lastSpokenText: String? = null
        private var lastNextIndex: Int? = null
        private var indexChangedAtMs: Long? = null
        private var vigilanceOn = GuidanceDefaults.VIGILANCE_ENABLED
        private var atmosphere: DrivingWeather? = null
        private val raining get() = atmosphere?.wet
        private var rainLowersLimit = GuidanceDefaults.RAIN_LOWERS_LIMIT
        private var probationary = false
        private lateinit var runScope: CoroutineScope

        /**
         * Garde de dernier recours : une exception inattendue publie `Failed` et relâche le GPS (le service s'arrête alors).
         * La course est alors close comme par un arrêt : simulation et parole coupées, parcours déjà fait enregistré.
         */
        suspend fun execute() {
            try {
                body()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val mine = synchronized(stateLock) {
                    (gen == generation).also {
                        if (it) {
                            _state.value = NavigationState.Failed(AppError.Unknown(e.message))
                            location.setGuidanceActive(false)
                        }
                    }
                }
                if (mine) {
                    simulation.stop()
                    speech.stop(VoiceChannel.GUIDANCE)
                    scope.launch { tripRecorder.end(arrived = false, nowMs = clock.nowMs()) }
                }
            }
        }

        private suspend fun body() = coroutineScope {
            runScope = this
            watchTraffic()
            speech.setVolume(prefs.voiceVolume.first())
            launch { prefs.voiceVolume.collect { speech.setVolume(it) } }
            launch {
                combine(prefs.voiceEnabled, _muted) { enabled, muted -> muted || !enabled }
                    .distinctUntilChanged()
                    .collect { speech.setMuted(it, VoiceChannel.GUIDANCE) }
            }
            launch { prefs.rainLowersLimit.collect { rainLowersLimit = it } }
            launch { prefs.probationaryLicence.collect { probationary = it } }
            launch { prefs.junction3dEnabled.collect { junctionEnabled = it } }
            launch { prefs.vigilanceEnabled.collect { vigilanceOn = it; loadHazards() } }
            launch { rainWatch() }
            launch { loadAttributes(route) }
            val depart = route.maneuvers.first()
            announced += 0 to Tier.NOW
            say(depart.verbalPre ?: depart.instruction)
            launch { watchdog() }
            // Le flux de localisation rejoue son dernier fix : un fix antérieur au démarrage de la course est périmé.
            location.fixes.collect { if (!it.isStale(startedAtElapsedMs, startedAtMs)) onFix(it) }
        }

        private suspend fun onFix(fix: LocationFix) {
            // NAV-3 : un fix grossier (position « réseau » dans un tunnel) vaut une absence de fix : il ne déplace pas la position, ne
            // met pas fin à la perte du GPS et n'interrompt pas l'extrapolation ; il n'entre pas non plus dans le trajet enregistré.
            if (fix.accuracyM > GuidanceConstants.UNUSABLE_FIX_ACCURACY_M) return
            val now = clock.elapsedMs()
            // Premier fix après une longue coupure (tunnel) : le suivi peut le voir hors itinéraire à tort, on attend le suivant.
            val afterLongGap = hadFix && now - lastFixAtMs > GuidanceConstants.REROUTE_MIN_INTERVAL_MS
            hadFix = true
            tripRecorder.onFix(fix, clock.nowMs())
            lastFixAtMs = now; gpsLostSaid = false
            lastAdvanceAtMs = now
            recent.addLast(fix)
            while (recent.size > GuidanceConstants.RECENT_FIXES) recent.removeFirst()
            rawSpeedKmh = fix.speedMps?.let { it * 3.6 }
            speedKmh = smoother.update(rawSpeedKmh)
            val progress = tracker.update(fix)
            checkTraffic(progress)
            if (tracker.hasArrived) { arrive(); return }
            // Nouvel épisode seulement une fois le tracé vraiment rejoint (pas au premier fix un peu moins écarté).
            if (!tracker.isOffRoute && progress.offRouteM <= REJOINED_M) { rerouteAnnounced = false; strayed = false; rerouteFailures = 0 }
            // Sortie ou branche manquée : l'écart grandit régulièrement après la manœuvre, bien avant les seuils de la règle générale.
            val missed = !tracker.isOffRoute && !afterLongGap && !rerouting && missedManeuver.update(missedSample(progress))
            if (missed) strayed = true
            if ((tracker.isOffRoute && !afterLongGap) || missed || strayed) maybeReroute(fix, now)
            updateRoundabout(progress)
            announce(progress)
            if (reminder && !rerouteShown && !progress.extrapolated && !tracker.isOffRoute &&
                progress.remainingDurationS + estimateTraffic(tracker, samples, progress.distanceAlongM, clock.nowMs()).seconds <= 600) {
                reminder = false
                say("Vous êtes à moins de dix minutes de votre destination.", route.id)
            }
            updateRouteProfile(progress)
            if (routeLimitKmh == null) refreshSpeedLimit()
            checkOverSpeed()
            coachTick(now)
            updateZone(progress)
            updateJunction(progress, now, gpsLost = false)
            updateSituation(progress, gpsLost = false)
            // Un recalcul a pu aboutir pendant une suspension : ne jamais associer l'ancienne progression au nouveau tracé.
            if (progress.routeId == route.id) publish(guiding(progress, clock.nowMs(), gpsLost = false))
        }

        /** Virages (géométrie) et zones de vigilance (base locale) du tracé courant ; vide si l'option est désactivée. */
        private suspend fun loadHazards() {
            val r = route
            val curves = CurveDetector.detect(r)
            val zones = if (vigilanceOn) {
                try { vigilance.zonesAlong(r) } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
            } else emptyList()
            if (r.id == route.id) hazards = ZoneLimits.reconcile((curves + zones).sortedBy { it.startAlongM }, attributes?.takeIf { it.routeId == r.id })
        }

        /**
         * Radar Intelligence : zones de danger du tracé passées à la machine à états (préavis, entrée, sortie, une seule annonce
         * par passage, voix seulement au-delà du seuil de confiance). Hors itinéraire, aucune zone n'est observée.
         */
        private suspend fun updateZone(progress: RouteProgress) {
            if (progress.routeId != route.id) return
            val settings = radarSettings.settings.first()
            radarEngine.config = radarEngine.config.copy(prewarnM = settings.prewarnM.toDouble())
            // Zone signalée comme fausse alerte pendant le trajet : retirée du tracé tout de suite (pastille, carte, voix).
            if (settings.hiddenZones.isNotEmpty() && hazards.any { it.kind == HazardKind.VIGILANCE_ZONE && it.key in settings.hiddenZones }) {
                hazards = hazards.filterNot { it.kind == HazardKind.VIGILANCE_ZONE && it.key in settings.hiddenZones }
            }
            val along = progress.distanceAlongM
            val onRoute = !tracker.isOffRoute
            val observations = if (!onRoute) emptyList() else hazards.asSequence()
                .filter { it.kind == HazardKind.VIGILANCE_ZONE && it.endAlongM - along > -RADAR_BEHIND_M && it.startAlongM - along < RADAR_AHEAD_M }
                .map { ZoneObservation(zoneKey(it), it.startAlongM - along, it.endAlongM - along, it.speedLimitKmh, it.confidence ?: RadarQuality.MIN_VOICE) }
                .toList()
            val out = radarEngine.update(clock.elapsedMs(), observations, speedKmh, prefs.speedAlertToleranceKmh.first())
            activeZone = out.active?.let { a -> hazards.firstOrNull { it.kind == HazardKind.VIGILANCE_ZONE && zoneKey(it) == a.key } }
            radarActive = out.active
            radarNext = out.next
            for (e in out.events) {
                val voice = e.voice && settings.voice
                when (e) {
                    is RadarAlertEvent.PreWarning -> if (voice) say(SpokenPhrases.dangerZoneAhead(e.distanceM), routeId = progress.routeId, priority = SpeechPriority.LOW, kind = SpeechKind.DANGER)
                    is RadarAlertEvent.Entered -> {
                        // Le bip d'entrée de zone (ligne suivante) tient déjà lieu de bip en mode « bips sans voix ».
                        if (voice) say(SpokenPhrases.vigilanceZone(e.speedLimitKmh), routeId = progress.routeId, priority = SpeechPriority.LOW, kind = SpeechKind.DANGER, beepFallback = !prefs.vigilanceSound.first())
                        if (prefs.vigilanceSound.first() && !_muted.value && prefs.voiceEnabled.first()) speech.beep()
                    }
                    is RadarAlertEvent.Exited -> if (voice && settings.announceExit) say(SpokenPhrases.DANGER_ZONE_END, routeId = progress.routeId, priority = SpeechPriority.LOW, essential = false, kind = SpeechKind.DANGER, beepFallback = false)
                    // Le dépassement est déjà signalé par le bip général (checkOverSpeed) : pas de second son.
                    is RadarAlertEvent.OverSpeed -> Unit
                }
            }
        }

        private fun zoneKey(h: RouteHazard) = h.key ?: "zone@${h.startAlongM.toLong()}"

        /**
         * Vue 3D de carrefour : étape d'anticipation de la prochaine manœuvre retenue et chargement de sa topologie pendant la
         * préparation (au plus [TOPOLOGY_MAX_ATTEMPTS] essais espacés de [TOPOLOGY_RETRY_MS]). Hors itinéraire, en recalcul ou
         * GPS perdu, aucune vue n'est publiée.
         */
        private fun updateJunction(progress: RouteProgress, now: Long, gpsLost: Boolean) {
            // La topologie sert aussi au mode rond-point : elle est chargée même quand la vue 3D est désactivée (seule sa publication dépend du réglage).
            if (route.scooterGoal != null || progress.routeId != route.id) { junction = null; branchDiagram = null; return }
            val r = route
            val g = junctions.update(
                JunctionInput(
                    route = r, progress = progress, speedKmh = speedKmh, nowMs = now, gpsLost = gpsLost,
                    rerouting = rerouting, offRoute = tracker.isOffRoute, topology = { topologies[it] },
                ),
            )
            junction = g.takeIf { junctionEnabled }
            // Schéma de bifurcation : branches réelles du nœud de la manœuvre, dès que la vue du carrefour est due et la topologie chargée.
            branchDiagram = g?.takeIf { it.phase.visible && it.phase != JunctionPhase.RECOVER && it.kind != fr.roadly.core.model.junction.JunctionKind.ROUNDABOUT }
                ?.let { BranchDiagrams.build(r, it.maneuverIndex, it.topology) }
            if (g == null || g.topology != null || g.phase == JunctionPhase.RECOVER) return
            val idx = g.maneuverIndex
            val (attempts, lastAt) = topologyAttempts[idx] ?: (0 to 0L)
            if (attempts >= TOPOLOGY_MAX_ATTEMPTS || (attempts > 0 && now - lastAt < TOPOLOGY_RETRY_MS)) return
            topologyAttempts[idx] = (attempts + 1) to now
            val start = junctions.alongOf(r, idx)
            val end = if (r.maneuvers.getOrNull(idx + 1)?.type == ManeuverType.ROUNDABOUT_EXIT) junctions.alongOf(r, idx + 1) else start
            val window = JunctionWindow.around(junctions.geometryFor(r), start, end)
            runScope.launch {
                val result = try { junctionTopology.topology(r, idx, window) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                val t = (result as? Outcome.Success)?.value ?: return@launch
                if (r.id == route.id && t.routeId == r.id) topologies[idx] = t
            }
        }

        /**
         * Mode rond-point : schéma vivant du rond-point visé, de l'approche à quelques dizaines de mètres après la sortie.
         * Hors itinéraire ou en recalcul, rien n'est montré (la position projetée ne dit plus où est le véhicule).
         */
        private fun updateRoundabout(progress: RouteProgress) {
            if (progress.routeId != route.id || tracker.isOffRoute || rerouting) { roundaboutLive = null; return }
            val ms = route.maneuvers
            val next = progress.nextManeuverIndex.coerceIn(0, ms.lastIndex)
            val enter = when {
                ms[next].type == ManeuverType.ROUNDABOUT_ENTER -> next
                ms[next].type == ManeuverType.ROUNDABOUT_EXIT && ms.getOrNull(next - 1)?.type == ManeuverType.ROUNDABOUT_ENTER -> next - 1
                else -> -1
            }
            val info = roundabouts[enter]
            if (info != null) {
                val topology = topologies[enter]
                val cached = roundaboutLayout?.takeIf { it.enterIndex == enter && it.withTopology == (topology != null) }
                val layout = cached?.layout ?: RoundaboutLayouts.build(info, RoundaboutExitCounter.count(route, enter, topology))
                    .also { roundaboutLayout = CachedLayout(enter, topology != null, it) }
                val inside = next != enter
                roundaboutLive = roundaboutTracker.update(route.id, enter, layout, inside, progress.distanceToNextManeuverM, roundaboutFix(progress))
                exitedRoundabout = if (inside) ExitedRoundabout(enter, layout, progress.distanceAlongM + progress.distanceToNextManeuverM) else null
                return
            }
            val e = exitedRoundabout
            val travelled = e?.let { progress.distanceAlongM - it.exitAlongM }
            if (e != null && travelled != null && next == e.enterIndex + 2 && travelled < ROUNDABOUT_EXITED_M) {
                // « Sortie prise » demande des preuves : position mesurée, sur le tracé, nettement après le nœud de sortie. Sinon le
                // schéma reste sur « Prochaine sortie » (anneau parcouru) : l'indice de manœuvre a basculé, la sortie n'est pas acquise.
                val proven = !progress.extrapolated && progress.offRouteM <= ROUNDABOUT_EXIT_MAX_OFFSET_M &&
                    travelled >= maxOf(ROUNDABOUT_EXIT_CONFIRM_M, progress.accuracyM * 0.5)
                roundaboutLive = if (proven || e.confirmed) {
                    e.confirmed = true
                    roundaboutTracker.exited(e.layout, travelled)
                } else {
                    roundaboutTracker.update(route.id, e.enterIndex, e.layout, inside = true, distanceToNextM = 0.0, fix = roundaboutFix(progress))
                }
            } else {
                exitedRoundabout = null
                roundaboutLive = null
            }
        }

        private fun missedSample(progress: RouteProgress): MissedManeuverDetector.Sample {
            val passed = progress.nextManeuverIndex - 1
            val since = tracker.maneuverStartM.getOrNull(passed)?.takeIf { passed > 0 }?.let { progress.distanceAlongM - it }
            return MissedManeuverDetector.Sample(
                routeId = progress.routeId, offRouteM = progress.offRouteM, accuracyM = progress.accuracyM, extrapolated = progress.extrapolated,
                sinceManeuverM = since, toNextManeuverM = progress.distanceToNextManeuverM,
            )
        }

        private fun roundaboutFix(progress: RouteProgress) =
            RoundaboutFix(accuracyM = progress.accuracyM, extrapolated = progress.extrapolated, speedKmh = speedKmh, nowMs = clock.elapsedMs())

        private fun updateSituation(progress: RouteProgress, gpsLost: Boolean) {
            if (progress.routeId != route.id) return
            val ms = route.maneuvers
            val next = progress.nextManeuverIndex.coerceIn(0, ms.lastIndex)
            situation = situations.update(
                SituationInput(
                    routeId = route.id, nextIndex = next, next = ms[next], following = ms.getOrNull(next + 1),
                    distanceToNextM = progress.distanceToNextManeuverM,
                    gapToFollowingM = progress.distancesToManeuversM.firstOrNull()?.let { it - progress.distanceToNextManeuverM },
                    speedKmh = speedKmh, rerouting = rerouting, gpsLost = gpsLost, extrapolated = progress.extrapolated,
                    accuracyM = progress.accuracyM, roundabout = roundaboutLive,
                ),
            )
        }

        /** 1.0 : profil du tracé [r] (une requête) ; ignoré s'il arrive après un recalcul vers un autre tracé. */
        private suspend fun loadAttributes(r: Route) {
            val result = try {
                routeAttributes.attributes(r)
            } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            val a = (result as? Outcome.Success)?.value ?: return
            if (r.id != route.id || a.routeId != r.id) return
            attributes = a
            // Zones déjà chargées : leur limitation s'aligne sur celle de la route (une seule valeur à l'écran et à la voix).
            hazards = ZoneLimits.reconcile(hazards, a)
            // Un tracé recalculé commence à la position du recalcul : aucun de ses portiques n'est derrière nous.
            gantryCursorM = 0.0
            announcedBooths.clear()
            lightManeuvers = TrafficLightCues.indexes(r, a.trafficSignals)
            announcedBumps.clear()
            bumpsAlong = emptyList()
            announcedCrossings.clear()
            crossingsAlong = emptyList()
            rebuildProfileHazards(a)
            if (scooter == null) runScope.launch {
                // Une seule requête pour les ralentisseurs et les passages à niveau ; en cas d'échec, rien n'est affiché ni annoncé.
                val points = try { (speedBumps.points(r, a) as? Outcome.Success)?.value } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                if (points != null && r.id == route.id && attributes === a) {
                    bumpsAlong = points.bumps; crossingsAlong = points.levelCrossings; rebuildProfileHazards(a)
                }
            }

        }

        /** Horizon d'affichage de la prochaine limitation : 20 s de trajet, entre 250 m et 1,5 km. */
        private fun limitHorizonM(): Double = ((speedKmh ?: 0.0) / 3.6 * LIMIT_HORIZON_S).coerceIn(LIMIT_HORIZON_MIN_M, LIMIT_HORIZON_MAX_M)

        /**
         * 1.0 : limitation courante et prochaine limitation lues dans le profil du tracé, et portiques franchis. Hors itinéraire,
         * la position projetée ne dit rien de la route réellement suivie : rien n'est lu dans le profil.
         */
        private suspend fun updateRouteProfile(progress: RouteProgress) {
            val a = attributes
            val onRoute = !tracker.isOffRoute && progress.offRouteM <= GuidanceConstants.OFF_ROUTE_SOFT_M
            if (a == null || a.routeId != route.id || progress.routeId != route.id || !onRoute) {
                routeLimitKmh = null
                nextLimit = null
                return
            }
            routeLimitKmh = a.limitAt(progress.distanceAlongM)
            nextLimit = a.nextChange(progress.distanceAlongM, limitHorizonM())
            val passed = a.tollGantries.filter { it.alongM > gantryCursorM && it.alongM <= progress.distanceAlongM }
            gantryCursorM = maxOf(gantryCursorM, progress.distanceAlongM)
            for (g in passed) passGantry(g, progress.routeId)
            announceTollBooth(a, progress)
        }

        private fun rebuildProfileHazards(a: RouteAttributes) {
            profileHazards = a.tollBooths.map { RouteHazard(HazardKind.TOLL_BOOTH, it, it) } +
                a.trafficSignals.map { RouteHazard(HazardKind.TRAFFIC_LIGHT, it, it) } +
                bumpsAlong.map { RouteHazard(HazardKind.SPEED_BUMP, it, it) } +
                crossingsAlong.map { RouteHazard(HazardKind.LEVEL_CROSSING, it, it) }
        }

        /**
         * Passage à niveau annoncé une fois avec sa distance, ~[CROSSING_LEAD_S] s avant (entre [CROSSING_LEAD_MIN_M] et
         * [CROSSING_LEAD_MAX_M]), au-dessus de [CROSSING_MIN_SPEED_KMH]. Message de sécurité : gardé en voix « moins bavarde ».
         */
        private suspend fun announceLevelCrossing(progress: RouteProgress) {
            val speed = speedKmh ?: return
            if (speed <= CROSSING_MIN_SPEED_KMH || crossingsAlong.isEmpty() || tracker.isOffRoute) return
            val lead = (speed / 3.6 * CROSSING_LEAD_S).coerceIn(CROSSING_LEAD_MIN_M, CROSSING_LEAD_MAX_M)
            val crossing = crossingsAlong.firstOrNull { it - progress.distanceAlongM in CROSSING_MIN_AHEAD_M..lead } ?: return
            if (!announcedCrossings.add(crossing)) return
            if (!prefs.roadHazardVoice.first()) return
            say(SpokenPhrases.levelCrossing(crossing - progress.distanceAlongM), routeId = progress.routeId, priority = SpeechPriority.LOW, kind = SpeechKind.DANGER)
        }

        /**
         * Ralentisseur annoncé une fois, ~5 s avant (60–150 m), au-dessus de [BUMP_MIN_SPEED_KMH] ; une série (ralentisseurs à
         * moins de [BUMP_SERIES_M] les uns des autres) n'est annoncée qu'au premier.
         */
        private suspend fun announceBump(progress: RouteProgress) {
            val speed = speedKmh ?: return
            if (speed < BUMP_MIN_SPEED_KMH || bumpsAlong.isEmpty() || tracker.isOffRoute) return
            val lead = (speed / 3.6 * BUMP_LEAD_S).coerceIn(BUMP_LEAD_MIN_M, BUMP_LEAD_MAX_M)
            val bump = bumpsAlong.firstOrNull { it - progress.distanceAlongM in BUMP_MIN_AHEAD_M..lead } ?: return
            if (!announcedBumps.add(bump)) return
            // Toute la série devant est considérée comme annoncée.
            var last = bump
            for (b in bumpsAlong) if (b > last && b - last <= BUMP_SERIES_M) { announcedBumps += b; last = b }
            val series = last > bump
            if (!prefs.roadHazardVoice.first()) return
            say(SpokenPhrases.speedBump(series), routeId = progress.routeId, priority = SpeechPriority.LOW, kind = SpeechKind.DANGER)
        }

        /** Gare de péage à barrières : une annonce entre 1,2 km et 300 m avant (temps de préparer le paiement). */
        private suspend fun announceTollBooth(a: RouteAttributes, progress: RouteProgress) {
            val booth = a.tollBooths.firstOrNull { it - progress.distanceAlongM in TOLL_BOOTH_MIN_M..TOLL_BOOTH_ANNOUNCE_M } ?: return
            if (!announcedBooths.add(booth)) return
            say(SpokenPhrases.tollBooth(booth - progress.distanceAlongM), routeId = progress.routeId, priority = SpeechPriority.LOW, essential = false)
        }

        private suspend fun passGantry(g: TollGantry, routeId: String) {
            val previous = tollTrip
            val base = previous ?: FreeFlowTollTrip(0, emptyList(), g.countryCode, clock.nowMs())
            tollTrip = base.copy(gantries = base.gantries + 1, roads = (base.roads + listOfNotNull(g.roadName)).distinct())
            if (previous == null) say(SpokenPhrases.freeFlowToll(g.countryCode), routeId = routeId, priority = SpeechPriority.LOW, essential = false)
        }

        /** Pluie : au plus une requête toutes les 10 min, sur la dernière position connue ; échec = inconnue. */
        private suspend fun rainWatch() {
            while (true) {
                val at = recent.lastOrNull()?.point
                if (at != null) {
                    atmosphere = try {
                        rain.conditions(at)
                    } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                }
                delay(GuidanceConstants.RAIN_CHECK_INTERVAL_MS)
            }
        }

        /** La limitation de la route est abaissée par le permis probatoire (option). */
        private fun loweredByLicence(): Boolean = probationary && speedLimitKmh?.let { SpeedLimitRules.probationaryReduced(it) != it } == true

        /**
         * Limitation affichée et utilisée pour l'alerte : abaissée par le permis probatoire, puis par temps de pluie, si ces
         * options sont actives. Le second élément ne signale que la pluie ; le permis probatoire a [loweredByLicence].
         */
        private fun effectiveLimit(): Pair<Int?, Boolean> {
            val road = speedLimitKmh ?: return null to false
            val base = if (probationary) SpeedLimitRules.probationaryReduced(road) else road
            if (raining == true && rainLowersLimit) {
                // Les deux abaissements partent de la limitation de la route et ne se cumulent pas : 130 reste 110, jamais 100.
                val reduced = SpeedLimitRules.rainReduced(road)
                if (reduced < base) return reduced to true
            }
            return base to false
        }

        private suspend fun announce(progress: RouteProgress) {
            if (rerouting || progress.routeId != route.id) return
            // Hors du tracé : la position projetée n'est plus celle du véhicule, les manœuvres du tracé abandonné ne le concernent plus.
            if (strayed || tracker.isOffRoute) return
            val now = clock.elapsedMs()
            if (progress.nextManeuverIndex != lastNextIndex) {
                val previous = lastNextIndex
                if (previous != null) indexChangedAtMs = now
                // Manœuvre passée dans l'ordre : sa confirmation est candidate (dite plus bas, après un délai, si le tronçon est long).
                pendingConfirmation = if (previous != null && progress.nextManeuverIndex == previous + 1) PendingConfirmation(previous, now) else null
                lastNextIndex = progress.nextManeuverIndex
            }
            val c = coordinator
            val lights = lightManeuvers
            val override: ((Int, Tier, Double) -> String?)? = c?.let { co -> { i, tier, d -> co.maneuverText(i, tier.toStage(), d) } }
                ?: if (lights.isEmpty() || attributes?.routeId != route.id) null else { i, tier, d ->
                    // « Au feu, tournez à droite » : repère réel (feu OSM au point de manœuvre), sinon le texte Valhalla.
                    if (i !in lights) null else route.maneuvers.getOrNull(i)?.let { m ->
                        when (tier) {
                            Tier.NOW -> TrafficLightCues.phrase(m.verbalPre ?: m.instruction)
                            Tier.NEAR, Tier.FAR -> SpokenPhrases.inDistance(d, TrafficLightCues.phrase(m.verbalAlert ?: m.verbalPre ?: m.instruction))
                        }
                    }
                }
            val a = AnnouncementPolicy.next(
                progress, route.maneuvers, speedKmh, announced,
                scooter = scooter != null, textOverride = override, sincePreviousManeuverMs = indexChangedAtMs?.let { now - it },
                roundaboutExitGate = route.maneuvers.getOrNull(progress.nextManeuverIndex)?.let { RoundaboutVoice.exitGate(it.type, roundaboutLive) },
                timing = prefs.announcementTiming.first(),
            )
            if (a != null) {
                announced += a.maneuverIndex to a.tier
                pendingConfirmation = null
                // Voix « moins bavarde » : l'annonce anticipée ne reste que sur voie rapide (sorties) ; « dans … » et « maintenant » restent.
                val skipFar = a.tier == Tier.FAR && SpeedClass.of(speedKmh, scooter != null) != SpeedClass.HIGHWAY && prefs.voiceBrief.first()
                if (!skipFar) say(a.text, routeId = progress.routeId, priority = a.tier.speechPriority())
            } else if (scooter == null && !tracker.isOffRoute) {
                progressiveVoice(progress, now)
            }
            if (c != null) scooterTick(c, progress) else { announceCurve(progress); announceBump(progress); announceLevelCrossing(progress) }
        }

        /**
         * Virage serré (≥ [CURVE_MIN_ANGLE_DEG], hors carrefour) annoncé une fois, ~8 s avant, au-dessus de [CURVE_MIN_SPEED_KMH] :
         * en ville, les virages se prennent lentement et l'annonce serait du bruit.
         */
        private suspend fun announceCurve(progress: RouteProgress) {
            val speed = speedKmh ?: return
            if (speed < CURVE_MIN_SPEED_KMH || tracker.isOffRoute) return
            val lead = (speed / 3.6 * CURVE_LEAD_S).coerceIn(CURVE_LEAD_MIN_M, CURVE_LEAD_MAX_M)
            val curve = hazards.firstOrNull { h ->
                h.kind == HazardKind.CURVE && (h.angleDeg ?: 0.0) >= CURVE_MIN_ANGLE_DEG && h.rightHand != null &&
                    h.startAlongM - progress.distanceAlongM in CURVE_MIN_AHEAD_M..lead
            } ?: return
            if (!announcedCurves.add(curve.startAlongM)) return
            if (!prefs.roadHazardVoice.first()) return
            say(SpokenPhrases.sharpCurve(curve.rightHand!!), routeId = progress.routeId, priority = SpeechPriority.LOW, kind = SpeechKind.DANGER)
        }

        /** Voix progressive hors paliers : consigne de placement avant la manœuvre (temps 2), confirmation après (temps 4). */
        private suspend fun progressiveVoice(progress: RouteProgress, now: Long) {
            val k = progress.nextManeuverIndex
            val m = route.maneuvers.getOrNull(k) ?: return
            val pending = pendingConfirmation
            if (pending != null && pending.passedIndex == k - 1 && now - pending.atMs >= ConfirmationPolicy.DELAY_MS) {
                pendingConfirmation = null
                ConfirmationPolicy.text(route.maneuvers[pending.passedIndex], progress.distanceToNextManeuverM, speedKmh, scooter = false)
                    ?.let { say(it, routeId = progress.routeId, priority = SpeechPriority.LOW); return }
            }
            if (k in positioned || progress.extrapolated) return
            val text = PositioningPolicy.next(m, progress.distanceToNextManeuverM, speedKmh, scooter = false, sinceLastSpeechMs = lastSpeechAtMs?.let { now - it }) ?: return
            positioned += k
            say(text, routeId = progress.routeId)
        }

        /** Transitions de voie, avertissements anticipés et autonomie (trottinette). */
        private suspend fun scooterTick(c: ScooterNavigationCoordinator, progress: RouteProgress) {
            val u = c.update(progress.distanceAlongM, speedKmh, extrapolated = progress.extrapolated, nextManeuverIndex = progress.nextManeuverIndex)
            scooterUi = u.ui
            tripRecorder.setExtras(TripExtras(c.ascentDone.takeIf { c.hasGradeData }, c.descentDone.takeIf { c.hasGradeData }, c.modelEnergyUsedWh.takeIf { estimator != null && it > 0 }))
            u.speech.forEach { say(it, routeId = progress.routeId) }
        }

        fun setBattery(pct: Double) { coordinator?.setBattery(pct) }

        private fun newCoordinator(r: Route, analysis: ScooterRouteAnalysis?, batteryPct: Double?, previous: ScooterNavigationCoordinator?): ScooterNavigationCoordinator {
            val cfg = scooter!!
            return ScooterNavigationCoordinator(
                r, analysis, estimator, batteryPct, cfg.temperatureC, cfg.request.profile.effectiveCruiseKmh,
                carriedEnergyWh = previous?.energyUsedWh ?: 0.0,
                carriedModelEnergyWh = previous?.modelEnergyUsedWh ?: 0.0,
                carriedAscentM = previous?.ascentDone ?: 0.0,
                vehicle = cfg.request.vehicle,
            )
        }

        /** Après un recalcul : coordinateur sans analyse tout de suite, puis analyse des voies du nouveau tracé. */
        private fun refreshScooterAfterReroute(fresh: Route) {
            val cfg = scooter ?: return
            val previous = coordinator
            coordinator = newCoordinator(fresh, null, previous?.currentBatteryPct() ?: cfg.batteryPct, previous)
            runScope.launch {
                val analysis = try {
                    (scooterAnalyzer.analyze(fresh, cfg.request, cfg.withOsmTags) as? Outcome.Success)?.value
                } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                if (analysis != null && route.id == fresh.id) {
                    val interim = coordinator
                    coordinator = newCoordinator(fresh, analysis, interim?.currentBatteryPct() ?: cfg.batteryPct, interim)
                }
            }
        }

        private suspend fun arrive() {
            val last = route.maneuvers.lastIndex
            if ((last to Tier.NOW) !in announced) {
                announced += last to Tier.NOW
                val m = route.maneuvers[last]
                say(m.verbalPre ?: m.instruction, priority = SpeechPriority.URGENT)
            }
            val tolls = tollTrip
            publish(NavigationState.Arrived(route, tolls))
            simulation.stop()
            tripRecorder.end(arrived = true, nowMs = clock.nowMs())
            if (gen == generation) {
                persistTollReminder()
                // Véhicule motorisé : sa position à l'arrivée est mémorisée (« Mon véhicule » sur l'accueil).
                if (scooter == null) rememberParking(recent.lastOrNull()?.point ?: destination)
            }
            val current = synchronized(stateLock) {
                // Course encore courante seulement : un nouveau départ survenu entre-temps a mémorisé sa propre course.
                (gen == generation).also { if (it) { location.setGuidanceActive(false); persistLastGuidance(null) } }
            }
            if (current) {
                // Le moteur vocal n'est libéré qu'après un délai : la phrase d'arrivée doit pouvoir se terminer.
                scope.launch {
                    delay(GuidanceConstants.SPEECH_RELEASE_DELAY_MS)
                    if (gen == generation) speech.release()
                }
            }
            runScope.cancel()
        }

        private suspend fun installRoute(fresh: Route, freshTracker: RouteTracker, fix: LocationFix) {
            priorSpeeds = emptyMap()
            samples = emptyList()
            offer = null
            routeStartedAt = clock.elapsedMs()
            speedJob?.cancel()
            route = fresh
            if (gen == generation && scooter == null) {
                persistLastGuidance(LastGuidance(destination, lastDestinationName, fresh.id, clock.nowMs()), fresh)
            }
            tracker = freshTracker
            roundabouts = RoundaboutResolver.resolveAll(fresh)
            junctions.reset(); topologies.clear(); topologyAttempts.clear(); junction = null; branchDiagram = null
            announced.clear()
            announced += 0 to Tier.NOW
            lastNextIndex = null; indexChangedAtMs = null
            positioned.clear(); pendingConfirmation = null
            roundaboutTracker.reset(); roundaboutLayout = null; roundaboutLive = null; exitedRoundabout = null
            situations.reset()
            missedManeuver.reset(); strayed = false
            freshTracker.update(fix)
            rerouteAnnounced = false
            rerouteFailures = 0
            // Nouveau tracé : nouvelles abscisses, virages et zones à recalculer.
            // Nouvelles abscisses : les zones déjà annoncées gardent leur clé (équipement), donc pas de seconde annonce.
            hazards = emptyList(); activeZone = null; radarActive = null; radarNext = null
            attributes = null; routeLimitKmh = null; nextLimit = null; profileHazards = emptyList(); lightManeuvers = emptySet(); announcedCurves.clear(); bumpsAlong = emptyList(); crossingsAlong = emptyList()
            refreshScooterAfterReroute(fresh)
            runScope.launch { loadAttributes(fresh) }
            runScope.launch { loadHazards() }
            watchTraffic()
        }

        private var usual: UsualJourney? = null
        private var priorSpeeds = emptyMap<Pair<Double, Double>, fr.roadly.core.data.traffic.SpeedSection>()
        private var samples = emptyList<fr.roadly.core.data.traffic.SpeedSection>()
        private var speedJob: Job? = null
        private var routeStartedAt = startedAtElapsedMs
        private var offer: DetourOffer? = null
        private var avoidPoint: GeoPoint? = null
        private var nextSearchMs = 0L
        private var searching = false
        var automatic = false

        private fun watchTraffic() {
            val source = traffic ?: return
            if (scooter != null) return
            val original = route
            usual = null
            if (trips != null) runScope.launch {
                try {
                    val learned = usualJourney(trips, original, clock.nowMs())
                    if (route === original) usual = learned
                } catch (e: CancellationException) { throw e } catch (_: Exception) { /* Historique facultatif. */ }
            }
            speedJob = runScope.launch {
                while (route === original) {
                    try {
                        val fresh = source.speeds(original.geometry)
                        if (route !== original) return@launch
                        val last = samples.associateBy { it.fromM to it.toM }
                        priorSpeeds = fresh.mapNotNull { s ->
                            val key = s.fromM to s.toM
                            (last[key]?.takeIf { it.atMs < s.atMs } ?: priorSpeeds[key])?.let { key to it }
                        }.toMap()
                        samples = fresh
                        val g = _state.value as? NavigationState.Guiding
                        if (g != null && g.route === original) {
                            publish(guiding(tracker.lastProgress ?: tracker.initialProgress(), clock.nowMs(), g.gpsLost))
                        }
                    } catch (e: CancellationException) { throw e } catch (_: Exception) { samples = emptyList() }
                    delay(120_000L)
                }
            }
        }

        fun answerDetour(accept: Boolean) {
            val proposal = offer ?: return
            val point = avoidPoint ?: return
            offer = null
            val g = _state.value as? NavigationState.Guiding ?: return
            if (g.route !== route || g.rerouting || g.gpsLost || gen != generation) return
            publish(g.copy(detour = null))
            if (accept && g.detour == proposal && proposal.expiresMs > clock.nowMs() && !searching) searchDetour(point, true, accepted = true)
        }

        private fun checkTraffic(p: RouteProgress) {
            if (samples.isEmpty() || rerouteShown || searching || tracker.isOffRoute || p.offRouteM > 35) return
            val now = clock.nowMs()
            if (offer?.expiresMs?.let { it <= now } == true) offer = null
            if (offer != null || clock.elapsedMs() < nextSearchMs || p.distanceToNextManeuverM < 250) return
            val delay = estimateTraffic(tracker, samples, p.distanceAlongM, now)
            if (delay.seconds < 180) return
            val point = tracker.pointAt(delay.avoidAtM ?: return)
            searchDetour(point, automatic)
        }

        private fun searchDetour(point: GeoPoint, apply: Boolean, accepted: Boolean = false) {
            val source = traffic ?: return
            val original = route
            val start = tracker.lastProgress ?: return
            if (start.distanceToNextManeuverM < 200 || start.extrapolated || start.offRouteM > 35) return
            val stops = rerouteWaypoints()
            val heading = start.bearingDeg?.takeIf { (rawSpeedKmh ?: 0.0) > 10 }
            nextSearchMs = clock.elapsedMs() + 300_000
            searching = true
            runScope.launch {
                try {
                    val request = RouteRequest(
                        origin = start.snapped, destination = destination, costing = costing,
                        preferences = routePreferences, originHeadingDeg = heading, vehicle = vehicle,
                        waypoints = stops, reroute = true,
                        excludePolygons = listOf(fr.roadly.core.routing.ClosureAwareRoutingProvider.box(point)),
                    )
                    val result = kotlinx.coroutines.withTimeoutOrNull(15_000L) { routing.route(request) }
                    val candidate = (result as? Outcome.Success)?.value?.firstOrNull() ?: return@launch
                    if (candidate.id == original.id) return@launch
                    val path = RouteGeometry(candidate.geometry)
                    if ((path.project(point)?.offsetM ?: 0.0) < 35.0) return@launch
                    var previousStop = -1.0
                    for (stop in stops) {
                        val projection = path.project(stop) ?: return@launch
                        if (projection.offsetM > 80 || projection.alongM < previousStop) return@launch
                        previousStop = projection.alongM
                    }
                    val nextTracker = RouteTracker(candidate)
                    val otherSpeeds = kotlinx.coroutines.withTimeoutOrNull(12_000L) { source.speeds(candidate.geometry) } ?: return@launch
                    val now = clock.nowMs()
                    val current = tracker.lastProgress ?: return@launch
                    val fix = recent.lastOrNull() ?: return@launch
                    if (gen != generation || original !== route || rerouteShown || tracker.isOffRoute ||
                        current.extrapolated || current.offRouteM > 35 || current.distanceToNextManeuverM < 200 ||
                        clock.elapsedMs() - lastFixAtMs > 3000L || rerouteWaypoints() != stops) return@launch
                    val projected = nextTracker.update(fix)
                    if (projected.offRouteM > 35 || projected.distanceToNextManeuverM < 150 ||
                        nextTracker.hasArrived || candidate.geometry.last().distanceTo(destination) > 100) return@launch
                    val baseline = estimateTraffic(tracker, samples, current.distanceAlongM, now)
                    val other = estimateTraffic(nextTracker, otherSpeeds, projected.distanceAlongM, now)
                    if (baseline.seconds < 180 || other.measuredM < baseline.measuredM * .5) return@launch
                    val avoid = baseline.avoidAtM ?: return@launch
                    if (tracker.pointAt(avoid).distanceTo(point) > 80) return@launch
                    val extra = projected.remainingDistanceM - current.remainingDistanceM
                    val euros = vehicle?.let { extra / 100000 * it.consumptionPer100 * (it.fuelPriceEur ?: 0.0) } ?: 0.0
                    fun difficult(r: Route, start: Int) = r.maneuvers.drop(start.coerceAtLeast(0)).count {
                        it.type.name.startsWith("SHARP_") || it.type.name.startsWith("UTURN_")
                    }
                    val turns = difficult(candidate, projected.nextManeuverIndex) - difficult(route, current.nextManeuverIndex)
                    val gain = detourGain(current.remainingDurationS + baseline.seconds,
                        projected.remainingDurationS + other.seconds, candidate.hasToll && !route.hasToll,
                        extra, turns, euros) ?: return@launch
                    if (apply && (automatic || accepted)) {
                        installRoute(candidate, RouteTracker(candidate), fix)
                        nextSearchMs = clock.elapsedMs() + 600_000L
                        samples = otherSpeeds
                        publish(guiding(tracker.lastProgress ?: tracker.initialProgress(), clock.nowMs(), false))
                        say("Détour choisi. Gain estimé de $gain minutes.", routeId = candidate.id)
                    } else {
                        avoidPoint = point
                        offer = DetourOffer(gain, now + 60_000L, route.id)
                        publish(guiding(current, now, false))
                        say("Un détour pourrait gagner $gain minutes. Dites accepter le détour avec le micro.", routeId = route.id, essential = false)
                    }
                } catch (e: CancellationException) { throw e } catch (_: Exception) {
                    // Le trajet actuel continue si la comparaison échoue.
                } finally { searching = false }
            }
        }

        private suspend fun maybeReroute(fix: LocationFix, now: Long) {
            if (rerouting) return
            val last = lastRerouteAtMs
            // Après deux échecs, l'intervalle double (10, 10, 20, 40, 60 s) : un serveur lent ou absent n'est pas relancé toutes les 10 s sans fin.
            val interval = (GuidanceConstants.REROUTE_MIN_INTERVAL_MS shl (rerouteFailures - 2).coerceIn(0, 3)).coerceAtMost(REROUTE_MAX_INTERVAL_MS)
            if (last != null && now - last < interval) return
            lastRerouteAtMs = now
            rerouting = true
            if (!rerouteAnnounced) {
                rerouteAnnounced = true
                say(SpokenPhrases.REROUTING)
            }
            // Cap transmis seulement en mouvement : à l'arrêt le cap GPS est bruité et imposerait un sens à tort.
            val speed = fix.speedMps
            val heading = if (speed != null && speed >= GuidanceConstants.HEADING_FILTER_MIN_SPEED_MPS) fix.bearingDeg else null
            runScope.launch {
                val result = try {
                    withTimeout(GuidanceConstants.REROUTE_TIMEOUT_MS) {
                        if (route.providerId == "brouter" && roadContext != null &&
                            scooter == null && vehicle?.type?.isHeavy != true) {
                            val local = fr.roadly.core.map.RoadNetwork.route(roadContext, fix.point, destination, rerouteWaypoints(), routePreferences)
                            if (local == null) Outcome.Failure(AppError.NoResult) else Outcome.Success(listOf(local))
                        } else routing.route(
                            RouteRequest(
                                origin = fix.point, destination = destination, costing = costing,
                                preferences = routePreferences, originHeadingDeg = heading, vehicle = vehicle,
                                scooter = scooter?.request, reroute = true, waypoints = rerouteWaypoints(),
                            ),
                        )
                    }
                } catch (e: TimeoutCancellationException) {
                    // Sans réponse : traité comme un échec (ancien tracé conservé, nouvel essai après l'intervalle).
                    Outcome.Failure(AppError.Timeout)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Outcome.Failure(AppError.Unknown(e.message))
                }
                val fresh = (result as? Outcome.Success)?.value?.firstOrNull()?.copy(costing = costing)
                val freshTracker = fresh?.let { r -> try { RouteTracker(r) } catch (e: IllegalArgumentException) { null } }
                if (fresh != null && freshTracker != null) {
                    installRoute(fresh, freshTracker, fix)
                }
                // Échec : on continue sur l'ancien tracé ; l'intervalle avant le nouvel essai court depuis la fin de celui-ci.
                if (fresh == null || freshTracker == null) {
                    rerouteFailures++
                    lastRerouteAtMs = clock.elapsedMs()
                    if (rerouteFailures == 1) say(SpokenPhrases.REROUTE_FAILED)
                }
                rerouting = false
                publish(guiding(tracker.lastProgress ?: tracker.initialProgress(), clock.nowMs(), gpsLost = false))
            }
        }

        /** Tic d'1 s : sans fix depuis > 3 s, avance la position le long du tracé (plafonnée par le suivi) ; badge après 10 s. */
        private suspend fun watchdog() {
            while (true) {
                delay(GuidanceConstants.WATCHDOG_TICK_MS)
                val now = clock.elapsedMs()
                val silentMs = now - lastFixAtMs
                if (silentMs <= GuidanceConstants.GPS_EXTRAPOLATE_AFTER_MS) continue
                if (silentMs > GuidanceConstants.GPS_LOST_BADGE_AFTER_MS && !gpsLostSaid) {
                    gpsLostSaid = true
                    say(SpokenPhrases.GPS_LOST, routeId = route.id, kind = SpeechKind.DANGER)
                }
                val mps = (speedKmh ?: 0.0) / 3.6
                val progress = tracker.extrapolate(mps * (now - lastAdvanceAtMs) / 1000.0, silentMs)
                lastAdvanceAtMs = now
                updateRoundabout(progress)
                announce(progress)

                updateRouteProfile(progress)
                updateZone(progress)
                updateJunction(progress, now, gpsLost = silentMs > GuidanceConstants.GPS_LOST_BADGE_AFTER_MS)
                updateSituation(progress, gpsLost = silentMs > GuidanceConstants.GPS_LOST_BADGE_AFTER_MS)
                // Un recalcul a pu aboutir pendant la suspension de l'annonce : on abandonne la progression périmée.
                if (progress.routeId == route.id) publish(guiding(progress, clock.nowMs(), gpsLost = silentMs > GuidanceConstants.GPS_LOST_BADGE_AFTER_MS))
            }
        }

        private fun refreshSpeedLimit() {
            if (limitJob?.isActive == true) return
            val snapshot = recent.toList()
            limitJob = runScope.launch {
                val result = try {
                    speedLimits.speedLimitKmh(snapshot)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Outcome.Failure(AppError.Unknown(e.message))
                }
                providerLimitKmh = when (result) {
                    is Outcome.Success -> result.value
                    is Outcome.Failure -> null
                }
            }
        }

        /** Baisse de limitation et rappel de pause (TomTom, Coyote, Sécurité routière), selon les réglages. */
        private val coach = DrivingCoach()

        private suspend fun coachTick(now: Long) {
            val limit = effectiveLimit().first
            // Baisse à venir lue dans le profil du tracé : dite en amont, même réglage que l'annonce d'entrée (qu'elle remplace).
            if (prefs.limitDropVoice.first()) {
                coach.limitAhead(now, limit, nextLimit, tracker.lastProgress?.distanceAlongM ?: 0.0, speedKmh)
                    ?.let { say(SpokenPhrases.limitDropAhead(it.distanceM, it.kmh), routeId = route.id, kind = SpeechKind.DANGER, beepFallback = false) }
            }
            for (advice in coach.update(now, limit, speedKmh)) {
                when (advice) {
                    is DrivingCoach.Advice.LimitDropped -> if (prefs.limitDropVoice.first()) say(SpokenPhrases.limitDrop(advice.kmh), routeId = route.id, kind = SpeechKind.DANGER, beepFallback = false)
                    DrivingCoach.Advice.TakeABreak -> if (prefs.breakReminder.first()) say(SpokenPhrases.TAKE_A_BREAK, routeId = route.id, priority = SpeechPriority.LOW, essential = false)
                }
            }
        }

        private suspend fun checkOverSpeed() {
            val (limit, _) = effectiveLimit()
            val v = speedKmh
            val over = limit != null && v != null && v > limit + prefs.speedAlertToleranceKmh.first()
            if (over && !overSpeedAlerted) {
                overSpeedAlerted = true
                if (prefs.speedAlertSound.first() && !_muted.value && prefs.voiceEnabled.first()) speech.beep()
            } else if (!over) {
                overSpeedAlerted = false
            }
        }

        /** [priority] : NOW et arrivée URGENT, NEAR / départ / recalcul NORMAL, FAR / vigilance LOW (B5). */
        /** [essential] = false : message d'information, passé sous silence en voix « moins bavarde ». */
        /**
         * [kind] : nature de l'annonce pour le réglage « Ce que Roadly annonce ». En mode « bips sans voix », un danger devient un bip,
         * sauf si [beepFallback] est faux (l'appelant émet déjà son propre son, ou un bip n'apprendrait rien : fin de zone, limitation).
         */
        private suspend fun say(
            text: String, routeId: String? = null, priority: SpeechPriority = SpeechPriority.NORMAL, essential: Boolean = true,
            kind: SpeechKind = SpeechKind.GUIDANCE, beepFallback: Boolean = true,
        ) {
            if (!essential && prefs.voiceBrief.first()) return
            if (text.isBlank() || _muted.value || !prefs.voiceEnabled.first()) return
            val decision = prefs.announcementMode.first().decide(kind)
            if (decision == SpeechDecision.SILENT) return
            // Revérifié après la suspension : un arrêt ou un nouveau départ a pu survenir entre-temps.
            if (gen != generation) return
            // Idem pour un recalcul abouti entre-temps : une annonce issue de l'ancien tracé serait fausse.
            if (routeId != null && routeId != route.id) return
            if (decision == SpeechDecision.BEEP) { if (beepFallback) speech.beep(); return }
            // Jamais la même phrase deux fois de suite à quelques secondes d'écart (deux paliers franchis d'un coup au départ).
            val at = clock.elapsedMs()
            if (text == lastSpokenText && lastSpeechAtMs?.let { at - it < REPEAT_GUARD_MS } == true) return
            lastSpokenText = text
            lastSpeechAtMs = at
            speech.speak(text, priority = priority, channel = VoiceChannel.GUIDANCE)
        }

        private fun publish(s: NavigationState) {
            synchronized(stateLock) { if (gen == generation) _state.value = s }
        }

        /**
         * Recalcul en cours **ou** en attente d'un nouvel essai après un échec : entre deux essais, le téléphone et la voiture
         * montraient de nouveau l'ancienne manœuvre et sa distance, comme si le véhicule suivait encore le tracé abandonné.
         */
        private val rerouteShown: Boolean get() = rerouting || rerouteFailures > 0

        /** [now] : heure du téléphone (epoch ms), base de l'heure d'arrivée affichée. */
        fun guiding(progress: RouteProgress, now: Long, gpsLost: Boolean): NavigationState.Guiding {
            val ms = route.maneuvers
            val next = progress.nextManeuverIndex.coerceIn(0, ms.lastIndex)
            val (limit, lowered) = effectiveLimit()
            val delay = if (rerouteShown || gpsLost) TrafficDelay() else estimateTraffic(tracker, samples, progress.distanceAlongM, now, priorSpeeds)
            val duration = progress.remainingDurationS + delay.seconds
            return NavigationState.Guiding(
                route = route,
                progress = progress.copy(remainingDurationS = duration),
                trafficDelay = delay,
                scheduleDeltaS = if (hadFix && !gpsLost && !rerouteShown)
                    ((clock.elapsedMs() - routeStartedAt) / 1000.0 + progress.remainingDurationS - route.durationSeconds).roundToInt() else null,
                detour = offer?.takeIf { !gpsLost && !rerouteShown && it.expiresMs > now && delay.seconds >= 180 },
                automaticDetours = automatic,
                usual = usual,
                usualDeltaS = usual?.takeIf { hadFix && !gpsLost && !rerouteShown }?.let {
                    (clock.elapsedMs() - routeStartedAt) / 1000 + duration.roundToInt() - it.medianS
                },
                speedKmh = rawSpeedKmh,
                speedLimitKmh = limit,
                hazards = if (profileHazards.isEmpty()) hazards else (hazards + profileHazards).sortedBy { it.startAlongM },
                activeZone = activeZone,
                radarActive = radarActive,
                radarNext = radarNext,
                raining = raining,
                atmosphere = atmosphere,
                limitLoweredByRain = lowered,
                limitLoweredByLicence = loweredByLicence(),
                upcoming = ms.subList(min(next + 1, ms.size), min(next + 1 + GuidanceConstants.UPCOMING_COUNT, ms.size)),
                lanes = ms[next].lanes,
                etaEpochMs = now + (duration * 1000).roundToLong(),
                gpsLost = gpsLost,
                rerouting = rerouteShown,
                scooter = scooterUi,
                roundabout = RoundaboutResolver.current(roundabouts, next),
                nextSpeedLimit = nextLimit,
                freeFlowToll = tollTrip,
                nextAtTrafficLight = progress.nextManeuverIndex in lightManeuvers && attributes?.routeId == route.id,
                // Jamais le profil de l'ancien tracé après un recalcul.
                profile = attributes?.takeIf { it.routeId == route.id },
                junction = junction,
                roundaboutLive = roundaboutLive,
                branchDiagram = branchDiagram.takeUnless { rerouteShown },
                // En recalcul, l'état est publié hors du tic de position : le mode suit sans attendre le fix suivant.
                situation = if (rerouteShown) GuidanceSituation(GuidanceMode.REROUTING, GuidanceDensity.STANDARD) else situation,
            )
        }
    }

    private class CachedLayout(val enterIndex: Int, val withTopology: Boolean, val layout: RoundaboutLayout)
    private class ExitedRoundabout(val enterIndex: Int, val layout: RoundaboutLayout, val exitAlongM: Double, var confirmed: Boolean = false)
    private class PendingConfirmation(val passedIndex: Int, val atMs: Long)

    /** Mémorise la position du véhicule à l'arrivée ; une erreur de stockage est sans effet sur le guidage. */
    private fun rememberParking(point: GeoPoint) {
        val label = lastDestinationName
        val at = clock.nowMs()
        scope.launch {
            try {
                driveMemory.setParkedVehicle(ParkedVehicle(point, at, label))
            } catch (e: CancellationException) { throw e } catch (e: Exception) { /* position non mémorisée */ }
        }
    }

    private companion object {
        const val LIMIT_HORIZON_S = 20.0
        /** Gare de péage annoncée entre ces distances (m). */
        const val TOLL_BOOTH_ANNOUNCE_M = 1_200.0
        const val TOLL_BOOTH_MIN_M = 300.0
        const val CURVE_MIN_ANGLE_DEG = 60.0
        const val CURVE_MIN_SPEED_KMH = 50.0
        const val CURVE_LEAD_S = 8.0
        const val CURVE_LEAD_MIN_M = 120.0
        const val CURVE_LEAD_MAX_M = 350.0
        const val CURVE_MIN_AHEAD_M = 40.0
        const val BUMP_MIN_SPEED_KMH = 30.0
        const val BUMP_LEAD_S = 5.0
        const val BUMP_LEAD_MIN_M = 60.0
        const val BUMP_LEAD_MAX_M = 150.0
        const val BUMP_MIN_AHEAD_M = 20.0
        const val BUMP_SERIES_M = 250.0
        const val CROSSING_MIN_SPEED_KMH = 20.0
        const val CROSSING_LEAD_S = 8.0
        const val CROSSING_LEAD_MIN_M = 150.0
        const val CROSSING_LEAD_MAX_M = 400.0
        /** Plus près, l'annonce arriverait après le passage. */
        const val CROSSING_MIN_AHEAD_M = 30.0
        const val TOPOLOGY_MAX_ATTEMPTS = 3
        const val TOPOLOGY_RETRY_MS = 5_000L
        const val LIMIT_HORIZON_MIN_M = 250.0
        const val LIMIT_HORIZON_MAX_M = 1_500.0
        /** Zones observées : de 500 m derrière (sortie) à 6 km devant (préavis et affichage). */
        const val RADAR_BEHIND_M = 500.0
        const val RADAR_AHEAD_M = 6_000.0
        /** Mode rond-point : la confirmation de sortie reste affichée sur cette distance après la sortie. */
        const val ROUNDABOUT_EXITED_M = 60.0
        /** Le tracé est rejoint quand l'écart repasse sous ceci (m). */
        const val REJOINED_M = 15.0
        const val REPEAT_GUARD_MS = 10_000L
        const val REROUTE_MAX_INTERVAL_MS = 60_000L
        /** « Sortie prise » : au moins cette distance après le nœud de sortie, et pas plus loin que ceci du tracé. */
        const val ROUNDABOUT_EXIT_CONFIRM_M = 8.0
        const val ROUNDABOUT_EXIT_MAX_OFFSET_M = 20.0
    }
}

/** Réglages d'une course trottinette transmis par l'écran d'itinéraires. */
data class ScooterGuidanceConfig(
    val request: fr.roadly.core.model.ScooterRouteRequest,
    /** Batterie saisie par l'utilisateur (%), null = inconnue : aucune autonomie n'est alors affichée. */
    val batteryPct: Double?,
    val temperatureC: Double?,
    val calibration: fr.roadly.core.scooter.range.RangeCalibration,
    val withOsmTags: Boolean,
) {
    /** Course à vélo : même guidage par type de voie, sans batterie, autonomie ni fiche. */
    val bicycle: Boolean get() = request.vehicle == fr.roadly.core.model.LightVehicle.BICYCLE

    companion object {
        /** Course à vélo : rien de la trottinette (batterie, température, calibration) n'est repris. */
        fun bicycle(preferences: fr.roadly.core.model.ScooterRoutePreferences, withOsmTags: Boolean) = ScooterGuidanceConfig(
            fr.roadly.core.model.ScooterRouteRequest.bicycle(preferences), batteryPct = null, temperatureC = null,
            calibration = fr.roadly.core.scooter.range.RangeCalibration(), withOsmTags = withOsmTags,
        )
    }
}

internal fun Tier.toStage(): AnnouncementStage = when (this) {
    Tier.FAR -> AnnouncementStage.FAR
    Tier.NEAR -> AnnouncementStage.NEAR
    Tier.NOW -> AnnouncementStage.NOW
}
