package fr.roadly.feature.car

import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.AltRoute
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import fr.roadly.core.map.TrafficFeatures
import fr.roadly.core.navigation.routeTraffic
import kotlinx.coroutines.withContext
import fr.roadly.core.designsystem.component.userMessage
import fr.roadly.core.map.DangerZoneSpans
import fr.roadly.core.map.ManeuverArrowBuilder
import fr.roadly.core.model.LocationFix
import fr.roadly.core.navigation.NavigationState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Guidage sur l'écran de la voiture : manœuvre et suivante, distance, arrivée estimée (gabarit de navigation de l'hôte),
 * tracé, flèche de manœuvre et caméra qui suit la position projetée ; vitesse, limitation et zone de danger dessinées sur la carte.
 * La voix reste celle du téléphone (diffusée par la voiture).
 */
internal class CarGuidanceScreen(
    carContext: CarContext,
    private val deps: CarDependencies,
    private val renderer: CarMapRenderer,
) : Screen(carContext) {
    private var state: NavigationState = deps.navigation.state.value
    private var muted = deps.navigation.muted.value
    private var toleranceKmh = 0
    private var shownRouteId: String? = null
    private var shownArrowIndex = -1
    /** Contenu du gabarit au dernier rafraîchissement : l'hôte n'est sollicité que si l'affichage change. */
    private var shownKey: Any? = null
    private val alerts = CarZoneAlerts(carContext, deps, lifecycleScope)
    /** Domicile enregistré ; le bouton n'est proposé que s'il diffère de la destination en cours. */
    private var home: fr.roadly.core.model.Place? = null
    private val homeKnown: Boolean
        get() {
            val h = home ?: return false
            val end = (state as? NavigationState.Guiding)?.route?.geometry?.lastOrNull() ?: return true
            return end.distanceTo(h.point) > HOME_SAME_DESTINATION_M
        }

    private var forecast: fr.roadly.core.navigation.RouteWeatherReport? = null
    private var forecastRoute: String? = null
    private fun ahead(g: NavigationState.Guiding): String? {
        if (forecastRoute != g.route.id) return null
        for (p in forecast?.points.orEmpty()) {
            val m = p.alongM - g.progress.distanceAlongM
            if (m !in 500.0..25000.0 || kotlin.math.abs(p.passingEpochMs - deps.clock.nowMs()) > 3600000L) continue
            val label = when {
                p.hazards.isNotEmpty() -> p.hazards.first().label
                (p.crosswind ?: 0) >= 35 -> "Vent latéral"
                p.lowSun -> "Soleil bas de face"
                else -> continue
            }
            return "Prévision · $label · " + fr.roadly.core.common.Formatters.distance(m)
        }
        return null
    }
    private var sections = emptyList<fr.roadly.core.model.TrafficSpan>()
    private fun trafficHud(g: NavigationState.Guiding, hud: CarHudModel): CarHudModel {
        if (g.gpsLost || g.rerouting || shownRouteId != g.route.id) return hud
        val p = g.progress
        val slow = g.usual?.slowZones?.firstOrNull { it.atM - p.distanceAlongM in 1.0..1500.0 }
        val historical = slow?.let { "Allure lente habituelle · " +
            fr.roadly.core.common.Formatters.distance(it.atM - p.distanceAlongM) }
        return hud.copy(traffic = trafficLabel ?: conditions(g) ?: ahead(g) ?: historical,
            sections = sections, along = p.distanceAlongM, remaining = p.remainingDistanceM)
    }
    private var queueRoute: String? = null
    private var queueUntil = 0L
    private var trafficLabel: String? = null

    init {
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                combine(deps.navigation.state, deps.prefs.carForecast) { nav, enabled ->
                    (nav as? NavigationState.Guiding)?.route?.takeIf { enabled }
                }.distinctUntilChanged().collectLatest { route ->
                    forecast = null
                    forecastRoute = route?.id
                    while (route != null) {
                        val g = deps.navigation.state.value as? NavigationState.Guiding ?: return@collectLatest
                        if (g.route.id != route.id) return@collectLatest
                        val elapsed = (route.durationSeconds - g.progress.remainingDurationS).coerceAtLeast(0.0)
                        forecast = try { deps.forecasts?.along(route, deps.clock.nowMs() - (elapsed * 1000).toLong()) }
                        catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (_: Exception) { null }
                        kotlinx.coroutines.delay(30 * 60_000L)
                    }
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                var painted: Pair<String?, List<fr.roadly.core.model.TrafficSpan>>? = null
                routeTraffic(deps.navigation.state, deps.traffic).collect { data ->
                    val g = deps.navigation.state.value as? NavigationState.Guiding ?: return@collect
                    val valid = g.route.id == data.routeId && !g.gpsLost && !g.rerouting
                    val queue = data.spans.firstOrNull {
                        it.level >= fr.roadly.core.model.TrafficLevel.CONGESTED && it.startM <= data.positionM + 450 &&
                            it.endM > data.positionM && data.now - it.measuredAtMs in 0L..900_000L
                    }
                    queueRoute = if (valid && queue != null) data.routeId else null
                    queueUntil = (queue?.measuredAtMs ?: 0L) + 900_000L
                    val key = data.routeId to if (valid) data.spans else emptyList()
                    sections = key.second
                    if (key != painted) {
                        val json = withContext(Dispatchers.Default) { TrafficFeatures.build(g.route.geometry, key.second) }
                        if (deps.navigation.state.value.let { (it as? NavigationState.Guiding)?.route } != g.route) return@collect
                        renderer.setTraffic(json)
                        painted = key
                    }
                    trafficLabel = when {
                        !valid -> null
                        data.offer != null -> "Détour · gain estimé ${data.offer?.gainMinutes} min"
                        data.delay.seconds >= 60 -> data.delay.label
                        else -> data.notices.firstOrNull()?.takeIf { it.distanceM < 30_000 }?.text
                            ?: data.headline.takeIf { data.notices.isEmpty() && (data.deltaS ?: 0) >= 60 }
                    }
                    val current = deps.navigation.state.value as? NavigationState.Guiding ?: return@collect
                    renderer.setHud(trafficHud(current, CarHudModel.from(current, toleranceKmh)))
                }
            }
        }
        lifecycleScope.launch(Dispatchers.Main) {
            deps.favorites.observeHome().collect { home = it; update(state, muted, toleranceKmh) }
        }
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                shownRouteId = null
                shownArrowIndex = -1
                (state as? NavigationState.Guiding)?.let { drawMap(it, CarHudModel.from(it, toleranceKmh)) } ?: clearStale(state)
            }
            override fun onStop(owner: LifecycleOwner) {
                trafficLabel = null
                sections = emptyList()
                renderer.clearRoutes()
                renderer.setHud(CarHudModel.EMPTY)
            }
        })
        lifecycleScope.launch(Dispatchers.Main) {
            combine(deps.navigation.state, deps.navigation.muted, deps.prefs.speedAlertToleranceKmh) { s, m, t -> Triple(s, m, t) }
                .collect { (s, m, tolerance) -> update(s, m, tolerance) }
        }
    }

    private fun update(s: NavigationState, m: Boolean, toleranceKmh: Int) {
        state = s
        muted = m
        this.toleranceKmh = toleranceKmh
        if (s is NavigationState.Guiding) {
            val hud = CarHudModel.from(s, toleranceKmh)
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                drawMap(s, hud)
                alerts.onZone(s.radarActive?.key ?: s.radarNext?.key, hud.zone)
            }
        } else {
            // Arrivée, échec, arrêt : plus aucune mesure n'arrive. Rien de périmé ne reste affiché, même après une reprise.
            if (lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) clearStale(s)
        }
        val key = displayKey(s, m)
        if (key != shownKey) {
            shownKey = key
            invalidate()
        }
    }

    /**
     * Hors guidage : vitesse, limitation et zone effacées, repère du véhicule et flèche de manœuvre retirés (ils resteraient figés à
     * la dernière position du guidage). Le tracé et le repère d'arrivée restent. LIMITE : la position n'est plus suivie ici.
     */
    private fun clearStale(s: NavigationState) {
        trafficLabel = null
        renderer.setTraffic(TrafficFeatures.EMPTY)
        renderer.setHud(CarHudModel.forState(s, toleranceKmh))
        renderer.setRibbon(null)
        renderer.setUser(null)
        renderer.setManeuverArrow(ManeuverArrowBuilder.EMPTY)
        shownArrowIndex = -1
    }

    private fun conditions(g: NavigationState.Guiding): String? {
        val sky = g.atmosphere ?: return null
        val label = when (sky.code) {
            45, 48 -> "Brouillard"
            in 71..77, 85, 86 -> "Neige"
            95, 96, 99 -> "Orage"
            else -> if (sky.wet == true) "Précipitations" else null
        }
        return listOfNotNull(label, sky.temperature?.let { "$it °C" }).joinToString(" · ").ifBlank { null }
    }

    private fun drawMap(g: NavigationState.Guiding, hud: CarHudModel) {
        val route = g.route
        if (route.id != shownRouteId) {
            if (shownRouteId != null) {
                trafficLabel = null
                sections = emptyList()
                renderer.setTraffic(TrafficFeatures.EMPTY)
            }
            shownRouteId = route.id
            shownArrowIndex = -1
            renderer.setRoutes(listOf(route), route.id)
        }
        val p = g.progress
        renderer.setTraversed(p.segmentIndex, p.snapped)
        renderer.setDangerZones(DangerZoneSpans.from(g.hazards, p.distanceAlongM, g.radarActive?.key))
        val next = if (g.gpsLost || g.rerouting) -1 else p.nextManeuverIndex
        if (next != shownArrowIndex) {
            shownArrowIndex = next
            val m = route.maneuvers.getOrNull(next)
            renderer.setManeuverArrow(
                if (m == null || m.type == fr.roadly.core.model.ManeuverType.ARRIVE) ManeuverArrowBuilder.EMPTY
                else ManeuverArrowBuilder.build(route.geometry, m.beginShapeIndex),
            )
        }
        val ribbon = RoadRibbon.from(g)
        renderer.setRibbon(ribbon)
        val bearing = ribbon?.heading?.toDouble() ?: p.bearingDeg?.toDouble()
        // Position projetée sur le tracé (celle du guidage), pas un fix inventé : même point que la caméra.
        renderer.setUser(LocationFix(point = p.snapped, bearingDeg = p.bearingDeg, speedMps = g.speedKmh?.let { (it / 3.6).toFloat() }, accuracyM = SNAPPED_ACCURACY_M, timestampMs = deps.clock.nowMs()))
        // Caméra : croisière selon la vitesse, puis glissement vers le cadrage de la manœuvre à son approche (rond-point, sortie).
        val type = route.maneuvers.getOrNull(next)?.type ?: fr.roadly.core.model.ManeuverType.CONTINUE
        val camera = CarCameraPolicy.guidance(g.speedKmh, p.distanceToNextManeuverM, type, renderer.currentCamera,
            complex = g.junction?.phase?.visible == true || ribbon?.tunnel == true, curve = ribbon?.curve ?: 0.0, grade = ribbon?.grade ?: 0.0,
            queued = queueRoute == route.id && deps.clock.nowMs() <= queueUntil && (g.speedKmh ?: 100.0) < 35.0)
        renderer.setSpeed(g.speedKmh)
        renderer.follow(p.snapped, bearing, FollowProfile.GUIDANCE, camera)
        renderer.setHud(trafficHud(g, hud))
    }

    /** Ce qui change l'affichage du gabarit (distances arrondies comme à l'écran, minute d'arrivée). */
    private fun displayKey(s: NavigationState, m: Boolean): Any = when (s) {
        is NavigationState.Guiding -> {
            val model = CarGuidanceMapper.map(s)
            listOf(
                "g", m, s.detour, model?.current, model?.next, model?.rerouting, model?.gpsLost, model?.lanes, model?.junction, homeKnown,
                model?.let { CarDistances.maneuver(it.distanceToCurrentM) }, model?.let { CarDistances.remaining(it.remainingDistanceM) },
                model?.let { it.etaEpochMs / 60_000 }, model?.let { (it.remainingDurationS / 60).toLong() },
            )
        }
        else -> listOf(s::class, m)
    }

    override fun onGetTemplate(): Template {
        val builder = NavigationTemplate.Builder()
            .setBackgroundColor(CarColor.createCustom(CARD_DAY, CARD_NIGHT))
        // Bandeau de carte (défilement, zoom, recentrage) : niveau 2 ; au niveau 1 la carte suit le véhicule, sans boutons.
        if (carContext.capabilities().navigationMapStrip) builder.setMapActionStrip(CarActions.mapStrip(renderer)).setPanModeListener { }
        when (val s = state) {
            is NavigationState.Guiding -> {
                val model = CarGuidanceMapper.map(s)
                builder.setActionStrip(guidanceActions())
                if (model == null || model.rerouting || s.gpsLost) {
                    builder.setNavigationInfo(RoutingInfo.Builder().setLoading(true).build())
                } else {
                    builder.setNavigationInfo(routingInfo(model))
                    builder.setDestinationTravelEstimate(destinationEstimate(model))
                }
            }
            is NavigationState.Arrived -> {
                builder.setNavigationInfo(MessageInfo.Builder(carContext.getString(R.string.car_arrived)).apply {
                    deps.guidance.destinationName?.let { setText(it) }
                }.build())
                builder.setActionStrip(ActionStrip.Builder().addAction(CarActions.text(carContext, R.string.car_finish) { deps.guidance.stop() }).build())
            }
            is NavigationState.Failed -> {
                builder.setNavigationInfo(MessageInfo.Builder(carContext.getString(R.string.car_guidance_failed)).setText(s.error.userMessage()).build())
                builder.setActionStrip(
                    ActionStrip.Builder()
                        .addAction(CarActions.text(carContext, R.string.car_retry) { deps.navigation.retry() })
                        .addAction(CarActions.text(carContext, R.string.car_stop) { deps.guidance.stop() })
                        .build(),
                )
            }
            NavigationState.Idle -> {
                // Guidage arrêté (téléphone ou voiture) : la session retire cet écran.
                builder.setActionStrip(ActionStrip.Builder().addAction(CarActions.text(carContext, R.string.car_close) { screenManager.pop() }).build())
            }
        }
        return builder.build()
    }

    /** Voix, retour au domicile en un appui (s'il est défini et n'est pas déjà la destination), arrêt. */
    private fun guidanceActions(): ActionStrip = ActionStrip.Builder()
        .addAction(CarActions.icon(if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp) { deps.navigation.setMuted(!muted) })
        .apply {
            if ((state as? NavigationState.Guiding)?.detour != null) {
                addAction(CarActions.icon(Icons.Default.AltRoute) { deps.navigation.answerDetour(true) })
            }
        }
        .apply {
            if (renderer.command != null) addAction(CarActions.icon(Icons.Default.Search) {
                screenManager.push(CarSearchScreen(carContext, deps, renderer, initialQuery = null,
                    onCommand = renderer.command))
            })
        }
        .apply { if (homeKnown && ((state as? NavigationState.Guiding)?.detour == null || renderer.command == null)) addAction(CarActions.icon(Icons.Default.Home) { goHome() }) }
        .addAction(CarActions.text(carContext, R.string.car_stop) { deps.guidance.stop() })
        .build()

    private fun goHome() {
        val place = home ?: return
        lifecycleScope.launch {
            val r = deps.guidance.startTo(place)
            if (r is fr.roadly.core.common.Outcome.Failure) androidx.car.app.CarToast.makeText(carContext, r.error.userMessage(), androidx.car.app.CarToast.LENGTH_LONG).show()
        }
    }

    private fun routingInfo(model: CarGuidanceModel): RoutingInfo = RoutingInfo.Builder()
        .setCurrentStep(step(model.current, model.lanes), distance(CarDistances.maneuver(model.distanceToCurrentM)))
        .apply {
            model.next?.let { setNextStep(step(it)) }
            // Rond-point avec la sortie à prendre, ou panneau de sortie : montré par l'hôte dans la carte de guidage.
            model.junction?.let { setJunctionImage(CarVisuals.junction(it)) }
        }
        .build()

    private companion object {
        /** Fond des cartes de manœuvre : bleu nuit de l'app (interface sombre de jour comme de nuit). */
        const val CARD_DAY = 0xFF0A1C33.toInt()
        const val CARD_NIGHT = 0xFF0A1C33.toInt()
        const val SNAPPED_ACCURACY_M = 5f
        const val HOME_SAME_DESTINATION_M = 150.0
    }
}
