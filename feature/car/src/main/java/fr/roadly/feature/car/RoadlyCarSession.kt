package fr.roadly.feature.car

import android.content.Intent
import kotlinx.coroutines.flow.catch
import android.content.res.Configuration
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import fr.roadly.core.common.Outcome
import fr.roadly.core.designsystem.component.userMessage
import fr.roadly.core.location.LocationPermissionState
import fr.roadly.core.model.Place
import fr.roadly.core.model.PlaceKind
import fr.roadly.core.navigation.FreeDriveState
import fr.roadly.core.navigation.NavigationState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.util.Locale
import fr.roadly.core.navigation.CarRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Session Android Auto : une carte (surface de l'hôte), l'accueil en racine, et les écrans de guidage / conduite libre poussés
 * dès que la session du téléphone change d'état — d'où qu'elle soit lancée.
 */
internal class RoadlyCarSession(private val deps: CarDependencies) : Session() {
    private lateinit var renderer: CarMapRenderer
    private lateinit var navigationManager: NavigationManager
    private val dark = MutableStateFlow(true)
    private val phoneReceiver: (String) -> Unit = { uri ->
        handleIntent(Intent(CarContext.ACTION_NAVIGATE, android.net.Uri.parse(uri)), fromPhone = true)
    }
    private var pendingVoice: Pair<Long, String>? = null
    private var expiry: Job? = null
    private fun discardVoice() {
        expiry?.cancel()
        if (pendingVoice != null) deps.carScreen.discardedVoice()
        pendingVoice = null
    }

    private var sessionId = -1L
    private fun current() = deps.carScreen.ownsSession(sessionId)
    private var clusterProfile = -1
    private var publisher: CarTripPublisher? = null
    private var recoveryAt: Long? = null
    private var lastNav: NavigationState? = null
    private var lastFree: FreeDriveState? = null

    override fun onCreateScreen(intent: Intent): Screen {
        sessionId = deps.carScreen.startSession(onClusterNavigation = { uri ->
            handleIntent(Intent(CarContext.ACTION_NAVIGATE, android.net.Uri.parse(uri)))
        }, onReplaced = {
            discardVoice()
            requestJob?.cancel()
            if (deps.carScreen.unbindNavigation(phoneReceiver)) {
                deps.carScreen.set(false)
                deps.location.setCarDisplayActive(false)
            }
        }, onReconnect = {
            val guiding = deps.navigation.state.value as? NavigationState.Guiding
            if (current() && guiding != null) {
                endNavigation()
                if (current() && deps.navigation.state.value === guiding) publish(guiding, force = true)
            }
        }, onResend = {
            (deps.navigation.state.value as? NavigationState.Guiding)?.let { publish(it, force = true) }
        })
        deps.carScreen.carHost(carContext.carAppApiLevel)
        renderer = CarMapRenderer(carContext)
        renderer.command = { text ->
            handleIntent(Intent(CarContext.ACTION_NAVIGATE, android.net.Uri.parse(
                "geo:0,0?q=" + android.net.Uri.encode(text))))
        }
        carContext.getCarService(AppManager::class.java).setSurfaceCallback(renderer)
        navigationManager = carContext.getCarService(NavigationManager::class.java)
        navigationManager.setNavigationManagerCallback(object : NavigationManagerCallback {
            // L'hôte demande l'arrêt (autre application de navigation lancée, commande vocale) : guidage et conduite libre s'arrêtent.
            override fun onStopNavigation() {
                if (!current()) return
                discardVoice()
                deps.carScreen.hostStopped()
                requestJob?.cancel()
                if (deps.navigation.state.value is NavigationState.Guiding) deps.guidance.stop()
                if (deps.freeDrive.state.value is FreeDriveState.Active) deps.freeDrive.stop()
            }
        })
        dark.value = carContext.isDarkMode
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            // Téléphone verrouillé ou sur une autre application : sans service de premier plan `location`, Android suspend la
            // position et la carte de la voiture reste figée (constaté sur le HONOR, demande « inactive »).
            override fun onStart(owner: LifecycleOwner) {
                if (!current()) return
                // Après un changement d’écran, renvoyer aussi une manœuvre inchangée.
                if (returning) (deps.navigation.state.value as? NavigationState.Guiding)?.let { publish(it, force = true) }
                returning = false
                deps.carScreen.whileHidden(null)
                deps.carScreen.bindNavigation(phoneReceiver, search = { uri ->
                    handleIntent(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(uri)), fromPhone = true)
                })
                deps.carScreen.set(true)
                deps.location.setCarDisplayActive(true)
                // État relu : une autorisation donnée dans les réglages du téléphone depuis le dernier affichage est prise en compte.
                deps.location.refreshPermission()
                startLocationService()
                pendingVoice?.let { (at, uri) ->
                    pendingVoice = null
                    expiry?.cancel()
                    if (deps.clock.nowMs() - at in 0L until 5000L) phoneReceiver(uri)
                    else deps.carScreen.discardedVoice()
                }
            }
            private var returning = false
            override fun onStop(owner: LifecycleOwner) {
                if (!current()) return
                returning = true
                val hiddenAt = deps.clock.nowMs()
                deps.carScreen.whileHidden { uri ->
                    if (!current() || deps.clock.nowMs() - hiddenAt !in 0L until 5000L ||
                        CarNavigateIntent.parse(uri) == null) false
                    else {
                        discardVoice()
                        pendingVoice = deps.clock.nowMs() to uri
                        deps.carScreen.deferredVoice()
                        expiry = lifecycleScope.launch {
                            kotlinx.coroutines.delay(5000L)
                            pendingVoice = null
                            deps.carScreen.discardedVoice()
                        }
                        true
                    }
                }
                if (deps.carScreen.unbindNavigation(phoneReceiver)) {
                    deps.carScreen.set(false)
                    deps.location.setCarDisplayActive(false)
                }
            }
            override fun onDestroy(owner: LifecycleOwner) {
                discardVoice()
                if (deps.carScreen.unbindNavigation(phoneReceiver)) {
                    deps.carScreen.set(false)
                    deps.location.setCarDisplayActive(false)
                }
                endNavigation()
                deps.carScreen.closeSession(sessionId)
                renderer.release()
            }
        })
        // Après le retour de l'écran racine (Dispatchers.Main, pas immediate) : un guidage en cours est poussé par-dessus l'accueil.
        lifecycleScope.launch(Dispatchers.Main) {
            combine(deps.config.config, dark) { c, d -> d to CarStyles.forCar(if (d) c.mapStyleDarkUrl else c.mapStyleLightUrl) }
                .distinctUntilChanged()
                .collect { (night, url) -> renderer.setNight(night); renderer.setStyle(url) }
        }
        lifecycleScope.launch(Dispatchers.Main) {
            combine(deps.prefs.mapAerial, dark) { a, d -> a to d }.distinctUntilChanged().collect { (a, d) -> renderer.setAerial(a, d) }
        }
        lifecycleScope.launch(Dispatchers.Main) { deps.navigation.state.collect(::onNavigationState) }
        // Un arrêt au feu peut ne produire aucune nouvelle valeur de StateFlow.
        lifecycleScope.launch(Dispatchers.Main) {
            while (true) {
                kotlinx.coroutines.delay(10_000L)
                val g = deps.navigation.state.value as? NavigationState.Guiding ?: continue
                val now = deps.clock.nowMs()
                if (current() && (deps.carScreen.active.value || deps.carScreen.cluster.value > 0) &&
                    deps.carScreen.directions.value == fr.roadly.core.navigation.CarDirections.INTERRUPTED &&
                    recoveryAt?.let { now - it < 60_000L } != true) {
                    recoveryAt = now
                    deps.carScreen.recovery()
                    publish(g, force = true)
                } else publish(g)
            }
        }
        lifecycleScope.launch(Dispatchers.Main) { deps.freeDrive.state.collect(::onFreeDriveState) }
        // Autorisation accordée pendant que l'écran de la voiture est affiché (bouton de l'accueil) : le service démarre alors.
        lifecycleScope.launch(Dispatchers.Main) {
            deps.location.permissionState.drop(1).collect { if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) startLocationService() }
        }
        lifecycleScope.launch(Dispatchers.Main) {
            deps.prefs.terrainEnabled.distinctUntilChanged().collect(renderer::setTerrain)
        }
        lifecycleScope.launch(Dispatchers.Main) {
            deps.prefs.map3dEnabled.collect(renderer::setBuildings)
        }
        lifecycleScope.launch(Dispatchers.Main) {
            deps.prefs.drivePalette(true).distinctUntilChanged().collect(renderer::setPalette)
        }
        lifecycleScope.launch(Dispatchers.Main) {
            deps.prefs.clusterProfile.catch { cause ->
                if (cause is java.io.IOException) emit(0) else throw cause
            }.collect { value ->
                if (clusterProfile != value) {
                    clusterProfile = value
                    (deps.navigation.state.value as? NavigationState.Guiding)?.let { publish(it, force = true) }
                }
            }
        }
        lifecycleScope.launch(Dispatchers.Main) { deps.prefs.garage.collect(renderer::setGarage) }
        lifecycleScope.launch(Dispatchers.Main) { deps.prefs.suvMarker.collect(renderer::setSuv) }
        val home = CarHomeScreen(carContext, deps, renderer)
        handleIntent(intent)
        return home
    }

    override fun onNewIntent(intent: Intent) {
        if (intent.action != fr.roadly.core.navigation.NavigationService.ACTION_OPEN_NAVIGATION) {
            handleIntent(intent)
            return
        }
        if (!current() || intent.data != null) return
        val guiding = deps.navigation.state.value as? NavigationState.Guiding ?: return
        restoreGuidanceStack()
        renderer.recenter()
        publish(guiding, force = true)
    }

    override fun onCarConfigurationChanged(newConfiguration: Configuration) {
        dark.value = carContext.isDarkMode
    }

    /**
     * Service de premier plan `location` : jamais sans l'autorisation de localisation. Sur Android 14 et plus, `startForeground`
     * de ce type est alors refusé, et un service demandé par `startForegroundService` qui s'arrête sans être passé au premier plan
     * fait tomber l'application. Sans autorisation, l'accueil affiche la demande (« sur le téléphone ») et rien n'est démarré.
     */
    private fun startLocationService() {
        if (!current()) return
        if (deps.location.permissionState.value == LocationPermissionState.GRANTED) deps.foregroundService.start()
    }

    private fun onNavigationState(state: NavigationState) {
        if (!current()) return
        val previous = lastNav
        lastNav = state
        val sm = carContext.getCarService(androidx.car.app.ScreenManager::class.java)
        when (state) {
            is NavigationState.Guiding -> {
                publish(state)
                // Nouveau guidage (ou session ouverte pendant un guidage) : écran de guidage au-dessus de l'accueil.
                if (previous !is NavigationState.Guiding && sm.top !is CarGuidanceScreen) {
                    sm.popToRoot()
                    sm.push(CarGuidanceScreen(carContext, deps, renderer))
                }
            }
            is NavigationState.Arrived, is NavigationState.Failed -> endNavigation()
            NavigationState.Idle -> {
                endNavigation()
                if (sm.top is CarGuidanceScreen) sm.pop()
            }
        }
    }

    private fun publish(state: NavigationState.Guiding, force: Boolean = false) {
        // Attendre la première lecture du profil avant le premier paquet de reconnexion.
        if (!current() || clusterProfile < 0) return
        try {
            if (publisher == null) {
                navigationManager.navigationStarted()
                publisher = CarTripPublisher(carContext, deps, navigationManager)
            }
            publisher?.update(state, force, clusterProfile == 1, clusterProfile == 2, clusterProfile == 3, clusterProfile == 4)
        } catch (_: androidx.car.app.HostException) {
            deps.carScreen.report(fr.roadly.core.navigation.CarDirections.INTERRUPTED)
        } catch (_: IllegalStateException) {
            deps.carScreen.report(fr.roadly.core.navigation.CarDirections.INTERRUPTED)
        }
    }

    private fun endNavigation() {
        if (!current()) return
        if (publisher == null) return
        publisher = null
        deps.carScreen.report(fr.roadly.core.navigation.CarDirections.IDLE)
        try {
            navigationManager.navigationEnded()
        } catch (_: androidx.car.app.HostException) {
            deps.carScreen.report(fr.roadly.core.navigation.CarDirections.INTERRUPTED)
        } catch (_: IllegalStateException) {
            deps.carScreen.report(fr.roadly.core.navigation.CarDirections.INTERRUPTED)
        }
    }

    private fun onFreeDriveState(state: FreeDriveState) {
        if (!current()) return
        val previous = lastFree
        lastFree = state
        val sm = carContext.getCarService(androidx.car.app.ScreenManager::class.java)
        when (state) {
            is FreeDriveState.Active -> if (previous !is FreeDriveState.Active && sm.top !is CarFreeDriveScreen) {
                sm.popToRoot()
                sm.push(CarFreeDriveScreen(carContext, deps, renderer))
            }
            is FreeDriveState.Failed -> {
                if (sm.top is CarFreeDriveScreen) sm.pop()
                CarToast.makeText(carContext, state.error.userMessage(), CarToast.LENGTH_LONG).show()
            }
            FreeDriveState.Idle -> if (sm.top is CarFreeDriveScreen) sm.pop()
        }
    }

    private var requestJob: Job? = null
    private val screens get() = carContext.getCarService(androidx.car.app.ScreenManager::class.java)

    private fun message(text: CharSequence) = CarToast.makeText(carContext, text, CarToast.LENGTH_LONG).show()

    private fun fail(text: CharSequence, status: CarRequest = CarRequest.FAILED) {
        deps.carScreen.received(status)
        message(text)
    }

    private fun execute(block: suspend () -> Unit) {
        requestJob?.cancel()
        // Différer le premier intent jusqu’à l’installation de l’écran racine par l’hôte.
        requestJob = lifecycleScope.launch(Dispatchers.Main) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                fail(carContext.getString(R.string.car_command_failed))
            }
        }
    }

    private fun tripControl(action: String?): Boolean {
        if (action == "exit_navigation") {
            deps.carScreen.received(CarRequest.CONTROL)
            requestJob?.cancel()
            if (deps.navigation.state.value is NavigationState.Guiding) deps.guidance.stop()
            if (deps.freeDrive.state.value is FreeDriveState.Active) deps.freeDrive.stop()
            return true
        }
        if (action !in setOf("avoid_tolls", "avoid_highways", "avoid_ferries", "allow_tolls", "allow_highways",
                "allow_ferries", "route_overview")) return false
        val g = deps.navigation.state.value as? NavigationState.Guiding
        deps.carScreen.received(CarRequest.CONTROL)
        if (g == null) message("Aucun guidage actif")
        else if (action == "route_overview") renderer.showTrip(g.route.geometry, lifecycleScope)
        else {
            val value = requireNotNull(action)
            execute {
                val result = deps.guidance.changeAvoidance(value.substringAfter('_'), value.startsWith("avoid"))
                if (result is Outcome.Failure) fail(result.error.userMessage())
                else message("Itinéraire recalculé")
            }
        }
        return true
    }

    private fun answerQuestion(action: String?): Boolean {
        val answer = TripQuestions.answer(action, deps.navigation.state.value as? NavigationState.Guiding,
            deps.guidance.destinationName) ?: return false
        deps.carScreen.received(CarRequest.CONTROL)
        message(answer)
        return true
    }

    private var lastCommand: Pair<String, Map<String, String>>? = null
    private var lastHostAt = 0L

    private fun restoreGuidanceStack() {
        val guiding = deps.navigation.state.value is NavigationState.Guiding
        if (guiding && screens.top is CarGuidanceScreen) return
        screens.popToRoot()
        if (guiding) screens.push(CarGuidanceScreen(carContext, deps, renderer))
    }

    private fun handleIntent(intent: Intent, fromPhone: Boolean = false) {
        if (!current()) return
        val raw = intent.dataString?.takeIf { it.length <= CarNavigateIntent.MAX_URI && it.none(Char::isISOControl) } ?: return
        val legacy = raw.startsWith("google.navigation:")
        val uri = if (legacy) "geo:0,0?" + raw.substringAfter(':').removePrefix("?") else raw
        val view = intent.action == Intent.ACTION_VIEW && !legacy
        if (intent.action != Intent.ACTION_VIEW && intent.action != CarContext.ACTION_NAVIGATE && intent.action != "android.intent.action.NAVIGATE") return
        if (!uri.startsWith("geo:", true) && !uri.startsWith("geo.action:?")) return
        // Les deux sessions peuvent recevoir la même demande. La comparaison reste locale et éphémère.
        if (!view && uri.startsWith("geo:")) {
            if (!fromPhone) discardVoice()
            val now = deps.clock.nowMs()
            val key = uri.substringBefore('?') to CarNavigateIntent.parameters(uri).minus("entry")
            if (lastCommand == key && now - lastHostAt in 0L..800L &&
                deps.carScreen.request.value in setOf(CarRequest.RESOLVING, CarRequest.LOCATING,
                    CarRequest.ROUTING, CarRequest.STARTED, CarRequest.ADDED)) return
            lastHostAt = now
            lastCommand = key
            lifecycleScope.launch {
                kotlinx.coroutines.delay(850)
                if (lastHostAt == now) lastCommand = null
            }
        }
        deps.carScreen.commandFromPhone(fromPhone)
        val params = CarNavigateIntent.parameters(uri)
        if (params.values.any { value -> value.any(Char::isISOControl) }) {
            deps.carScreen.received(CarRequest.FAILED)
            return
        }
        if (view && uri.startsWith("geo.action:?")) {
            val action = params["act"]
            if (answerQuestion(action) || tripControl(action)) return
            deps.carScreen.received(CarRequest.CONTROL)
            when (action) {
                "mute", "unmute" -> deps.navigation.setMuted(action == "mute")
                "show_traffic", "hide_traffic" -> {
                    renderer.showTraffic(action == "show_traffic")
                    message(if (action == "show_traffic") "Trafic affiché selon les données disponibles" else "Couleurs du trafic masquées")
                }
                "follow_mode" -> renderer.recenter()
                else -> fail(carContext.getString(R.string.car_command_unsupported), CarRequest.UNSUPPORTED)
            }
            return
        }
        val target = CarNavigateIntent.parse(uri) ?: run {
            if (!view && uri.startsWith("geo:")) deps.carScreen.received(CarRequest.FAILED)
            return
        }
        if (view && params["intent"] !in setOf("navigation", "add_a_stop", "directions")) {
            val query = params["q"]?.trim()?.takeIf { it.isNotEmpty() }?.take(CarNavigateIntent.MAX_TEXT) ?: return
            execute {
                deps.carScreen.received(CarRequest.SEARCH)
                restoreGuidanceStack()
                screens.push(CarSearchScreen(carContext, deps, renderer, initialQuery = CarDestination.spoken(query)))
            }
            return
        }
        deps.carScreen.requestDetails(params["entry"] == "assistant", params["intent"].orEmpty())
        val preview = params["intent"] == "directions"
        val address = (target as? CarNavigateTarget.Query)?.let { CarDestination.address(it.text) }
        val stopQuery = if (!fromPhone && !preview && address != null)
            CarDestination.stop(address.first) else null
        val add = params["intent"] == "add_a_stop" || stopQuery != null
        val avoid = params["avoid"].orEmpty() + address?.second.orEmpty()
        execute {
            if (params["mode"].orEmpty() !in setOf("", "d") ||
                params["intent"].orEmpty() !in setOf("", "navigation", "add_a_stop", "directions") ||
                avoid.any { it !in "fht" } || deps.guidance.lightVehicleMode()) {
                fail(carContext.getString(R.string.car_command_unsupported), CarRequest.UNSUPPORTED)
                return@execute
            }
            if (add && deps.navigation.state.value !is NavigationState.Guiding) {
                fail(carContext.getString(R.string.car_command_no_trip))
                return@execute
            }
            if (!preview && !add && target is CarNavigateTarget.Query) {
                val spoken = CarDestination.spoken(target.text)
                if (answerQuestion(TripQuestions.action(spoken))) return@execute
                if (!fromPhone && tripControl(CarDestination.control(spoken))) return@execute
                if (!fromPhone && drivingCommand(spoken, false, avoid)) return@execute
            }
            deps.carScreen.received(CarRequest.RESOLVING)
            val place = when (target) {
                is CarNavigateTarget.Coordinates -> Place(
                    id = String.format(Locale.ROOT, "geo:%.6f,%.6f", target.point.lat, target.point.lon),
                    name = target.label ?: carContext.getString(R.string.car_destination),
                    address = null, point = target.point, kind = PlaceKind.COORDINATES, source = "android-auto",
                )
                is CarNavigateTarget.Query -> resolve(stopQuery ?: requireNotNull(address).first, add, avoid, preview) ?: return@execute
            }
            // L'activité exportée ne peut pas certifier l'auteur de la demande.
            // Une application externe ne doit pas remplacer silencieusement un trajet en cours.
            if (preview) showPreview(place, avoid)
            else if (fromPhone && deps.navigation.state.value is NavigationState.Guiding) {
                deps.carScreen.received(CarRequest.CHOOSE)
                screens.push(CarSearchScreen(carContext, deps, renderer, initialQuery = place.name,
                    initialResults = listOf(place), onDestination = { chosen -> execute { navigate(chosen, add, avoid) } }))
            } else navigate(place, add, avoid)
        }
    }

    private suspend fun drivingCommand(text: String, add: Boolean, avoid: String): Boolean {
        val query = CarDestination.normalize(text)
        val g = deps.navigation.state.value as? NavigationState.Guiding
        val command = wheelCommand(query) ?: return false
        deps.carScreen.received(CarRequest.CONTROL)
        when (command) {
            WheelCommand.MUTE, WheelCommand.UNMUTE -> deps.navigation.setMuted(command == WheelCommand.MUTE)
            WheelCommand.DELAY -> message(g?.trafficDelay?.label ?: "Aucun guidage actif")
            WheelCommand.DETOUR -> {
                val offer = g?.detour?.takeIf { it.expiresMs > deps.clock.nowMs() }
                if (offer == null) message("Aucun détour avantageux proposé")
                else message("Détour proposé · gain estimé de ${offer.gainMinutes} min. Confirmez à l’écran.")
            }
            WheelCommand.PARKING, WheelCommand.FUEL -> {
                val parking = command == WheelCommand.PARKING
                val point = if (parking) g?.route?.geometry?.lastOrNull()
                    else g?.progress?.snapped ?: deps.location.lastKnown?.point
                if (point == null) {
                    fail(if (parking) "Destination nécessaire" else "Position indisponible")
                    return true
                }
                deps.carScreen.received(CarRequest.SEARCH)
                val places = withTimeoutOrNull(12_000L) {
                    if (parking) {
                        val answer = deps.nearby?.nearby(fr.roadly.core.geocoding.PoiCategory.PARKING, point)
                        (answer as? Outcome.Success)?.value.orEmpty().sortedBy { it.point.distanceTo(point) }
                    } else {
                        val fuel = deps.vehicles.profile.first()?.fuel
                        if (fuel == null || fuel == fr.roadly.core.model.FuelType.ELECTRIC) {
                            fail("Renseignez le carburant de votre véhicule")
                            return@withTimeoutOrNull emptyList<Place>()
                        }
                        val answer = deps.fuel?.nearby(point)
                        (answer as? Outcome.Success)?.value.orEmpty().mapNotNull { station ->
                            val price = station.price(fuel) ?: return@mapNotNull null
                            if (price.eurPerLitre <= 0 || !price.eurPerLitre.isFinite() ||
                                price.updatedAtEpochMs?.let { deps.clock.nowMs() - it in 0L..604800000L } != true) return@mapNotNull null
                            val label = String.format(Locale.FRANCE, "%.3f €/L · %s", price.eurPerLitre, station.name)
                            price.eurPerLitre to station.toPlace().copy(name = label)
                        }.sortedBy { it.first }.map { it.second }
                    }
                }.orEmpty().take(6)
                if (places.isEmpty()) {
                    if (deps.carScreen.request.value != CarRequest.FAILED) fail("Aucun résultat disponible")
                    return true
                }
                val title = if (parking) "Parkings à destination" else "Prix à proximité"
                deps.carScreen.received(CarRequest.CHOOSE)
                screens.push(CarSearchScreen(carContext, deps, renderer, initialQuery = title,
                    initialResults = places, onDestination = { chosen ->
                        execute {
                            if (g != null && (deps.navigation.state.value as? NavigationState.Guiding)?.route?.id != g.route.id)
                                fail("Le trajet a changé. Relancez la recherche.")
                            else navigate(chosen, add || (!parking && g != null), avoid)
                        }
                    }))
            }
        }
        return true
    }

    private fun showPreview(place: Place, avoid: String) {
        deps.carScreen.received(CarRequest.PREVIEW)
        screens.push(CarRoutePreviewScreen(carContext, deps, renderer, place, avoid))
    }

    private suspend fun resolve(query: String, add: Boolean, avoid: String, preview: Boolean): Place? {
        val favorite = when (CarDestination.normalize(query)) {
            "maison", "domicile", "chez moi", "home", "la maison", "rentre chez moi", "rentrer chez moi", "mon domicile", "rentre a la maison", "ramene moi chez moi", "retour maison" -> deps.favorites.observeHome()
            "travail", "bureau", "work", "mon travail", "mon bureau" -> deps.favorites.observeWork()
            else -> null
        }
        if (favorite != null) {
            val saved = favorite.first()
            if (saved == null) fail(carContext.getString(R.string.car_command_favorite_missing))
            return saved
        }
        val answer = withTimeoutOrNull(15_000L) {
            deps.geocoder.search(query, near = deps.location.lastKnown?.point, limit = 6)
        } ?: run {
            fail(carContext.getString(R.string.car_command_failed))
            return null
        }
        currentCoroutineContext().ensureActive()
        val places = when (answer) {
            is Outcome.Success -> answer.value.take(6)
            is Outcome.Failure -> {
                fail(answer.error.userMessage())
                return null
            }
        }
        CarDestination.resolve(query, places)?.let { return it }
        deps.carScreen.received(if (places.isEmpty()) CarRequest.FAILED else CarRequest.CHOOSE)
        restoreGuidanceStack()
        screens.push(CarSearchScreen(carContext, deps, renderer, initialQuery = query, initialResults = places,
            onDestination = { chosen ->
                execute { if (preview) showPreview(chosen, avoid) else navigate(chosen, add, avoid) }
            }))
        return null
    }

    private suspend fun navigate(place: Place, add: Boolean, avoid: String) {
        if (deps.navigation.state.value !is NavigationState.Guiding && deps.location.lastKnown == null &&
            deps.location.permissionState.value == LocationPermissionState.GRANTED) {
            deps.carScreen.received(CarRequest.LOCATING)
            if (withTimeoutOrNull(15_000L) { deps.location.fixes.first() } == null) {
                fail(carContext.getString(R.string.car_gps_lost))
                return
            }
        }
        deps.carScreen.received(CarRequest.ROUTING)
        val result = if (add) deps.guidance.addNextStop(place, avoid) else deps.guidance.startTo(place, avoid)
        currentCoroutineContext().ensureActive()
        val state = deps.navigation.state.value
        when {
            result is Outcome.Failure -> {
                val e = result.error
                val outage = e == fr.roadly.core.common.AppError.Network || e == fr.roadly.core.common.AppError.Timeout ||
                    e is fr.roadly.core.common.AppError.ProviderUnavailable || (e is fr.roadly.core.common.AppError.Http && e.code >= 500)
                if (outage && !add && avoid.isEmpty() && deps.location.lastKnown != null &&
                    !deps.prefs.routePreferences.first().any && deps.vehicles.profile.first()?.type?.isHeavy != true &&
                    (fr.roadly.core.map.RoadNetwork.inventory(carContext.applicationContext)[fr.roadly.core.map.RoadNetwork.tile(place.point)] ?: 0L) > 0L) {
                    deps.carScreen.received(CarRequest.PREVIEW)
                    screens.push(CarRoutePreviewScreen(carContext, deps, renderer, place, localFirst = true))
                } else fail(e.userMessage())
            }
            state is NavigationState.Failed -> fail(state.error.userMessage())
            state is NavigationState.Guiding -> {
                deps.carScreen.received(if (add) CarRequest.ADDED else CarRequest.STARTED)
                // Un changement de destination reste Guiding → Guiding et ne repousse pas la carte à lui seul.
                // Une destination remplacée peut conserver le même premier virage.
                publish(state)
                if (screens.top !is CarGuidanceScreen) {
                    screens.popToRoot()
                    screens.push(CarGuidanceScreen(carContext, deps, renderer))
                }
            }
            else -> fail(carContext.getString(R.string.car_command_failed))
        }
    }
}
