package fr.roadly.feature.route

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.roadly.core.common.Outcome
import fr.roadly.core.data.config.ProviderConfigRepository
import fr.roadly.core.data.repository.DeparturePlanner
import kotlinx.coroutines.flow.map
import fr.roadly.core.data.repository.FavoritesRepository
import fr.roadly.core.data.repository.UserPreferencesRepository
import fr.roadly.core.data.repository.VehicleProfileRepository
import fr.roadly.core.location.LocationMode
import fr.roadly.core.location.LocationRepository
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Place
import fr.roadly.core.model.RouteCosting
import fr.roadly.core.model.RoutePreferences
import fr.roadly.core.model.VehicleProfile
import fr.roadly.core.navigation.NavigationSession
import fr.roadly.core.common.AppError
import fr.roadly.core.data.repository.BatteryReading
import fr.roadly.core.model.ElectricScooterProfile
import fr.roadly.core.model.ScooterRoutePreferences
import fr.roadly.core.model.ScooterRouteRequest
import fr.roadly.core.model.TravelMode
import fr.roadly.core.model.motorVehicle
import fr.roadly.core.navigation.ScooterGuidanceConfig
import fr.roadly.core.navigation.ScooterServices
import fr.roadly.core.navigation.VigilanceZoneProvider
import fr.roadly.core.navigation.RouteAttributesProvider
import fr.roadly.core.navigation.RouteIdentity
import kotlinx.coroutines.flow.collectLatest
import kotlin.coroutines.cancellation.CancellationException
import fr.roadly.core.routing.ScooterRouteOptionsUseCase
import fr.roadly.core.scooter.assistant.ScooterAssistantContext
import fr.roadly.core.scooter.guidance.CategoryAhead
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import fr.roadly.core.navigation.GuidanceActions
import fr.roadly.core.routing.RouteAlternativesUseCase
import fr.roadly.core.routing.RouteOption
import fr.roadly.core.routing.RoutingProvider
import fr.roadly.core.routing.StopOrdering
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Clé du `savedStateHandle` de l'entrée de pile par laquelle la recherche (mode « choisir un arrêt ») renvoie un lieu (JSON). */
const val PICKED_STOP_KEY = "pickedStop"

@HiltViewModel
class RouteViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val alternatives: RouteAlternativesUseCase,
    private val vehicleRepo: VehicleProfileRepository,
    private val location: LocationRepository,
    private val config: ProviderConfigRepository,
    private val prefs: UserPreferencesRepository,
    private val guidance: GuidanceActions,
    private val routing: RoutingProvider,
    /** Services du mode trottinette ; null (tests existants) = seuls les modes voiture / moto existent. */
    private val scooter: ScooterServices? = null,
    /** Zones de danger le long de chaque variante ; null (tests existants) = pas de décompte. */
    private val dangerZoneProvider: VigilanceZoneProvider? = null,
    /** S5 : profil réel (limitations, portiques) de chaque variante ; null (tests existants) = pas de carte d'identité. */
    private val routeAttributes: RouteAttributesProvider? = null,
    /** Heure choisie sur la carte « Départ » de l'accueil ; null (tests existants) = départ immédiat. */
    private val departurePlanner: DeparturePlanner? = null,
    /** Étoile de l'en-tête ; null (tests existants) = pas d'étoile. */
    private val favorites: FavoritesRepository? = null,
    /** Base nationale des ZFE ; null (tests existants) = pas d'alerte ZFE. */
    private val zfe: fr.roadly.core.data.zfe.ZfeSource? = null,
    /** Incidents officiels Bison Futé ; null (tests existants) = aucun. */
    private val traffic: fr.roadly.core.data.traffic.TrafficSource? = null,
    /** Options « pour ce trajet seulement » choisies dans la recherche ; null (tests existants) = préférences enregistrées. */
    private val tripPreferences: fr.roadly.core.data.repository.TripPreferences? = null,
    /** Bornes rapides IRVE le long du tracé ; null (tests existants) = fonction absente. */
    private val chargersAlong: fr.roadly.core.navigation.ChargersAlongRoute? = null,
    /** Météo prévue le long de la variante choisie ; null (tests existants) = pas de pastille météo. */
    private val routeWeather: fr.roadly.core.navigation.RouteWeatherProvider? = null,
    /** Lieux à proximité (parkings autour de la destination) ; null (tests existants) = action absente. */
    private val nearbyPoi: fr.roadly.core.geocoding.NearbyPoiProvider? = null,
    private val history: fr.roadly.core.data.repository.TripRepository? = null,
    private val prepared: fr.roadly.core.navigation.PreparedRoute? = null,
    private val fuelSource: fr.roadly.core.data.fuel.FuelStationProvider? = null,
    internal val addressIndex: fr.roadly.core.data.OfflineAddresses? = null,
) : ViewModel() {
    fun usableRange(now: Long): Int? = fr.roadly.core.navigation.FuelReserve.reading.value?.usefulRange(computedVehicle, now)

    suspend fun planFuel(route: fr.roadly.core.model.Route): List<Place> {
        val range = usableRange(android.os.SystemClock.elapsedRealtime()) ?: return emptyList()
        val point = fr.roadly.core.navigation.FuelReserve.searchCenter(route.geometry, range) ?: return emptyList()
        val fuel = computedVehicle?.fuel ?: return emptyList()
        val answer = fuelSource?.nearby(point, radiusKm = 8) ?: return emptyList()
        val now = System.currentTimeMillis()
        return (answer as? Outcome.Success)?.value.orEmpty().mapNotNull { station ->
            val price = station.price(fuel) ?: return@mapNotNull null
            if (price.updatedAtEpochMs?.let { now - it in 0L..604800000L } != true ||
                price.eurPerLitre <= 0.0 || !price.eurPerLitre.isFinite()) return@mapNotNull null
            val label = String.format(java.util.Locale.FRANCE, "%.3f €/L · %s", price.eurPerLitre, station.name)
            price.eurPerLitre to station.toPlace().copy(name = label)
        }.sortedBy { it.first }.take(3).map { it.second }
    }

    suspend fun prepareOffline(id: String): Boolean {
        val content = computed.value as? RouteUiState.Content ?: return false
        if (content.stops.isNotEmpty() || id.startsWith("offline-") || computedScooter != null) return false
        val route = content.options.firstOrNull { it.route.id == id }?.route ?: return false
        return prepared?.store(route, computedWith, computedVehicle, destination) == true
    }
    suspend fun compare(option: RouteOption, departure: Long) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
        val route = option.route
        val now = System.currentTimeMillis()
        val live = departure - now <= 900_000L
        val samples = if (!live || traffic == null) emptyList() else try {
            kotlinx.coroutines.withTimeoutOrNull(9000) { traffic.speeds(route.geometry) }.orEmpty()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
        val measured = fr.roadly.core.navigation.estimateTraffic(fr.roadly.core.navigation.RouteTracker(route), samples, 0.0, now)
        val windows = if (history == null) emptyList() else listOf(0, 15, 30, 60, 120).map { offset ->
            val start = maxOf(now, departure) + offset * 60000L
            val usual = try { fr.roadly.core.navigation.usualJourney(history, route, start) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            start to usual
        }
        TripComparison(measured, windows)
    }
    val previewBuildings = prefs.map3dEnabled

    // Arguments lus par nom de champ de RouteRoute : c'est ce que fait toRoute(), mais sans
    // passer par Bundle (indisponible en test unitaire JVM sans Robolectric).
    /** Destination demandée à l'ouverture : elle reste connue quand un parking proche devient l'arrivée du trajet. */
    private val originalDestName: String = savedStateHandle.get<String>("destName").orEmpty()
    private val originalDestination = GeoPoint(
        requireNotNull(savedStateHandle.get<Double>("destLat")) { "destLat manquant" },
        requireNotNull(savedStateHandle.get<Double>("destLon")) { "destLon manquant" },
    )
    /** Parking choisi dans « Parkings à l'arrivée » : arrivée du trajet à la place de la destination demandée ; null = aucun. */
    private val parking = MutableStateFlow<Place?>(null)
    private val destName: String get() = parking.value?.let { ArrivalParking.tripName(it, originalDestName) } ?: originalDestName
    private val destination: GeoPoint get() = parking.value?.point ?: originalDestination
    /** Départ choisi par l'inversion ; null = position actuelle. */
    private val fixedOrigin: GeoPoint? = savedStateHandle.get<Double>("fromLat")?.let { lat -> savedStateHandle.get<Double>("fromLon")?.let { lon -> GeoPoint(lat, lon) } }
    /** Nom du départ affiché (« Partir de … ») ; null = « Ma position ». */
    val originName: String? = if (fixedOrigin != null) savedStateHandle.get<String>("fromName") ?: "" else null
    private val destIsMyPosition: Boolean = savedStateHandle.get<Boolean>("destIsMyPosition") ?: false
    private val origin = MutableStateFlow(fixedOrigin ?: location.lastKnown?.point)
    private val plannedAtOpen = departurePlanner?.active(System.currentTimeMillis())
    private val departAt = MutableStateFlow(plannedAtOpen?.takeIf { !it.arrive }?.epochMs ?: System.currentTimeMillis())
    /** Heure d'arrivée souhaitée ; null = mode « Partir à ». */
    private val arriveAt = MutableStateFlow<Long?>(plannedAtOpen?.takeIf { it.arrive }?.epochMs)
    /** Arrêts : vides, sauf ceux préparés pour cette destination par l'import d'une trace GPX (« Mes trajets »). */
    private val stops = MutableStateFlow<List<Place>>(tripPreferences?.takePendingStops(destination).orEmpty().take(StopOrdering.MAX_STOPS))
    private val optimizing = MutableStateFlow(false)
    private val activeId = MutableStateFlow<String?>(null)
    private val isDark = MutableStateFlow(true)
    private val computed = MutableStateFlow<RouteUiState>(RouteUiState.Loading)
    private val reload = MutableStateFlow(0)
    /** Préférences du dernier calcul affiché : transmises à la session (et donc au recalcul). */
    private var computedWith = RoutePreferences()
    private var computedVehicle: VehicleProfile? = null
    /** Course trottinette du dernier calcul affiché (transmise au guidage). */
    private var computedScooter: ScooterGuidanceConfig? = null
    private val assistantReply = MutableStateFlow<String?>(null)

    /** Mode actif : choix mémorisé, sinon déduit du profil véhicule (aucun changement pour les profils existants). */
    private val travelMode: StateFlow<TravelMode> = combine(scooter?.mobility?.travelMode ?: flowOf(null), vehicleRepo.profile) { saved, profile ->
        saved?.takeIf { it.available && (scooter != null || (it != TravelMode.ELECTRIC_SCOOTER && it != TravelMode.BICYCLE)) } ?: TravelMode.derivedFrom(profile)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, TravelMode.CAR)

    private data class ScooterInputs(
        val profile: ElectricScooterProfile?, val preferences: ScooterRoutePreferences, val battery: BatteryReading?, val osm: Boolean,
        /** Préférences du mode vélo, stockées à part de celles de la trottinette. */
        val bicyclePreferences: ScooterRoutePreferences = ScooterRouteRequest.BICYCLE_DEFAULT_PREFERENCES,
    )
    private val scooterInputs = scooter?.let { sc ->
        combine(sc.activeProfile, sc.mobility.scooterRoutePreferences, sc.mobility.scooterBattery, sc.mobility.scooterOsmEnrichment, sc.mobility.bicycleRoutePreferences) { p, prefs, b, osm, bike ->
            ScooterInputs(p, prefs, b, osm, bike)
        }
    } ?: flowOf(null)

    private data class Params(val origin: GeoPoint?, val departAt: Long, val arriveAt: Long?, val vehicle: VehicleProfile?, val preferences: RoutePreferences, val stops: List<Place>)

    init {
        // Ouverture à froid (lien geo:, raccourci, Android Auto) : aucune position encore connue. Constaté sur le HONOR : l'écran restait
        // sur « Position inconnue ». On demande la position et on prend la première, sauf si un départ a été choisi entre-temps.
        if (origin.value == null && fixedOrigin == null) viewModelScope.launch {
            location.setMode(LocationMode.MAP)
            val first = location.fixes.first()
            if (origin.value == null) origin.value = first.point
        }
        scooter?.let { sc -> viewModelScope.launch { sc.ensureProfile() } }
        viewModelScope.launch {
            val routePrefs = tripPreferences?.effective(prefs.routePreferences) ?: prefs.routePreferences
            // `parking` : un parking choisi (ou retiré) change l'arrivée, les variantes sont recalculées.
            val base = combine(origin, departAt, arriveAt, vehicleRepo.profile, routePrefs, stops, reload, parking) { values ->
                @Suppress("UNCHECKED_CAST")
                Params(values[0] as GeoPoint?, values[1] as Long, values[2] as Long?, values[3] as VehicleProfile?, values[4] as RoutePreferences, values[5] as List<Place>)
            }
            combine(base, travelMode, scooterInputs) { params, mode, sIn -> Triple(params, mode, sIn) }.collect { (params, mode, sIn) ->
                val (o, d, a, saved, p, s) = params
                if (o == null) { computed.value = RouteUiState.NoOrigin(destName); return@collect }
                computed.value = RouteUiState.Loading
                if (mode == TravelMode.ELECTRIC_SCOOTER && scooter != null) {
                    computeScooter(o, d, a, s, sIn)
                    return@collect
                }
                if (mode == TravelMode.BICYCLE && scooter != null) {
                    computeBicycle(o, d, a, s, sIn)
                    return@collect
                }
                computedScooter = null
                val v = mode.motorVehicle(saved)
                when (val r = alternatives(o, destination, v, d, p, s.map { it.point })) {
                    is Outcome.Success -> {
                        val (options, effectiveDepart) = if (a != null) shiftToArrival(r.value, a) else r.value to d
                        // L'option active doit toujours exister dans la liste affichée.
                        if (activeId.value == null || options.none { it.route.id == activeId.value }) {
                            activeId.value = (DefaultRouteChoice.pick(options, prefs.preferShortestRoute.first()) ?: options.first()).route.id
                        }
                        computedWith = p
                        computedVehicle = v
                        // CO₂ : seulement quand les litres sont connus (consommation saisie) et qu'un facteur existe pour le carburant.
                        val co2 = options.mapNotNull { opt -> fr.roadly.core.routing.TripCo2.kg(opt.route, v)?.let { opt.route.id to it } }.toMap()
                        computed.value = RouteUiState.Content(o, destName, options, activeId.value!!, saved != null, effectiveDepart, a, p, s, co2Kg = co2)
                    }
                    is Outcome.Failure -> {
                        val down = r.error == AppError.Network || r.error == AppError.Timeout || r.error is AppError.ProviderUnavailable
                        val savedRoute = if (down && s.isEmpty() && a == null && plannedAtOpen == null)
                            prepared?.find(o, destination, p, v) else null
                        if (savedRoute == null) computed.value = RouteUiState.Error(r.error)
                        else {
                            cancelImmediateStart()
                            computedWith = p
                            computedVehicle = v
                            activeId.value = savedRoute.route.id
                            computed.value = RouteUiState.Content(o, destName, listOf(savedRoute), savedRoute.route.id,
                                saved != null, System.currentTimeMillis(), preferences = p)
                        }
                    }
                }
            }
        }
    }

    /** Variantes trottinette : profil actif, préférences trottinette, batterie saisie, température Open-Meteo. */
    private suspend fun computeScooter(o: GeoPoint, departAtMs: Long, arriveAtMs: Long?, stopsNow: List<Place>, inputs: ScooterInputs?) {
        val sc = scooter ?: return
        val inp = inputs ?: run { computed.value = RouteUiState.Error(AppError.NoResult); return }
        val profile = inp.profile ?: run { computed.value = RouteUiState.Error(AppError.NoResult); return }
        val prefsNow = inp.preferences
        val temperature = sc.temperatureAt(o)
        val calibration = sc.calibration(profile)
        val battery = inp.battery
        val params = ScooterRouteOptionsUseCase.Params(
            o, destination, profile, prefsNow, departAtMs, stopsNow.map { it.point },
            batteryPct = battery?.pct?.toDouble(), temperatureC = temperature, calibration = calibration, withOsmTags = inp.osm,
        )
        when (val r = sc.options(params)) {
            is Outcome.Success -> {
                val (options, effectiveDepart) = if (arriveAtMs != null) shiftToArrival(r.value, arriveAtMs) else r.value to departAtMs
                if (activeId.value == null || options.none { it.route.id == activeId.value }) activeId.value = options.first().route.id
                computedWith = RoutePreferences()
                computedVehicle = null
                computedScooter = ScooterGuidanceConfig(ScooterRouteRequest(profile, prefsNow), battery?.pct?.toDouble(), temperature, calibration, inp.osm)
                val ageMin = battery?.let { (System.currentTimeMillis() - it.atEpochMs).coerceAtLeast(0) / 60_000 }
                computed.value = RouteUiState.Content(
                    o, destName, options, activeId.value!!, hasVehicleProfile = true, departAtEpochMs = effectiveDepart, arriveAtEpochMs = arriveAtMs,
                    stops = stopsNow, scooter = ScooterRouteUi(profile.name, prefsNow, battery?.pct, ageMin, temperature, inp.osm),
                )
            }
            is Outcome.Failure -> computed.value = RouteUiState.Error(r.error)
        }
    }

    /**
     * Variantes vélo : costing `bicycle` et préférences vélo. Rien de la trottinette n'est lu (fiche, batterie, température,
     * calibration) : aucune autonomie n'est calculée ni affichée.
     */
    private suspend fun computeBicycle(o: GeoPoint, departAtMs: Long, arriveAtMs: Long?, stopsNow: List<Place>, inputs: ScooterInputs?) {
        val sc = scooter ?: return
        val inp = inputs ?: run { computed.value = RouteUiState.Error(AppError.NoResult); return }
        val prefsNow = inp.bicyclePreferences
        val request = ScooterRouteRequest.bicycle(prefsNow)
        val params = ScooterRouteOptionsUseCase.Params(
            o, destination, request.profile, prefsNow, departAtMs, stopsNow.map { it.point }, withOsmTags = inp.osm, vehicle = request.vehicle,
        )
        when (val r = sc.options(params)) {
            is Outcome.Success -> {
                val (options, effectiveDepart) = if (arriveAtMs != null) shiftToArrival(r.value, arriveAtMs) else r.value to departAtMs
                if (activeId.value == null || options.none { it.route.id == activeId.value }) activeId.value = options.first().route.id
                computedWith = RoutePreferences()
                computedVehicle = null
                computedScooter = ScooterGuidanceConfig.bicycle(prefsNow, inp.osm)
                computed.value = RouteUiState.Content(
                    o, destName, options, activeId.value!!, hasVehicleProfile = true, departAtEpochMs = effectiveDepart, arriveAtEpochMs = arriveAtMs,
                    stops = stopsNow, scooter = ScooterRouteUi("", prefsNow, batteryPct = null, batteryAgeMin = null, temperatureC = null, osmEnrichment = inp.osm, bicycle = true),
                )
            }
            is Outcome.Failure -> computed.value = RouteUiState.Error(r.error)
        }
    }

    /** Radar Intelligence : zones de danger de chaque variante (même calcul que le guidage : sens, route, réglages, zones masquées). */
    private val dangerZoneCounts = MutableStateFlow<Map<String, Int>>(emptyMap())

    init {
        val provider = dangerZoneProvider
        if (provider != null) viewModelScope.launch {
            computed.collectLatest { s ->
                dangerZoneCounts.value = emptyMap()
                if (s !is RouteUiState.Content || s.scooter != null) return@collectLatest
                val counts = HashMap<String, Int>()
                for (o in s.options) {
                    try {
                        counts[o.route.id] = provider.zonesAlong(o.route).size
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Base locale illisible : pas de décompte pour cette variante, rien d'inventé.
                    }
                    dangerZoneCounts.value = counts.toMap()
                }
            }
        }
    }

    /** Calcul pour lequel la vérification ZFE (resp. trafic) est terminée, avec ou sans résultat : le départ immédiat l'attend. */
    private val zfeCheckedFor = MutableStateFlow<RouteUiState?>(null)
    private val trafficCheckedFor = MutableStateFlow<RouteUiState?>(null)

    /** ZFE traversées par chaque variante, avec le verdict pour le véhicule (Crit'Air) à l'heure de départ ; vide si désactivé. */
    private val zfeCrossings = MutableStateFlow<Map<String, List<fr.roadly.core.data.zfe.ZfeCrossing>>>(emptyMap())

    init {
        val source = zfe
        if (source != null) viewModelScope.launch {
            combine(computed, prefs.zfeEnabled, vehicleRepo.profile) { s, on, v -> Triple(s, on, v) }.collectLatest { (s, on, v) ->
                zfeCrossings.value = emptyMap()
                if (!on || s !is RouteUiState.Content || s.scooter != null) { zfeCheckedFor.value = s; return@collectLatest }
                val rules = try { source.rules() } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
                if (rules.isEmpty()) { zfeCheckedFor.value = s; return@collectLatest }
                val at = java.time.Instant.ofEpochMilli(s.departAtEpochMs).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
                val cls = fr.roadly.core.data.zfe.ZfeVehicleClass.of(v?.type)
                zfeCrossings.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    s.options.associate { o -> o.route.id to fr.roadly.core.data.zfe.ZfeRules.crossings(o.route.geometry, rules, cls, v?.critAir, at) }
                }
                zfeCheckedFor.value = s
            }
        }
    }

    /** Incidents officiels sur chaque variante (sens de circulation compris). */
    private val trafficHits = MutableStateFlow<Map<String, List<fr.roadly.core.data.traffic.TrafficHit>>>(emptyMap())

    init {
        val source = traffic
        if (source != null) viewModelScope.launch {
            computed.collectLatest { s ->
                trafficHits.value = emptyMap()
                if (s !is RouteUiState.Content || s.scooter != null) { trafficCheckedFor.value = s; return@collectLatest }
                val events = try { source.events() } catch (e: CancellationException) { throw e } catch (e: Exception) { emptyList() }
                if (events.isEmpty()) { trafficCheckedFor.value = s; return@collectLatest }
                trafficHits.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    s.options.associate { o -> o.route.id to fr.roadly.core.data.traffic.TrafficOnRoute.along(o.route.geometry, events) }
                }
                trafficCheckedFor.value = s
            }
        }
    }

    /**
     * S5 : carte d'identité d'une variante (part à limitation connue, temps au-dessus de 90, portiques en flux libre). L'écran ne
     * montre que celle de la variante active : son profil (`trace_attributes`) est donc le seul demandé, et celui d'une autre
     * variante ne l'est que lorsqu'elle est choisie (VAL-2 : une requête par recherche au lieu d'une par variante, puis une par
     * variante consultée). Le fournisseur garde les profils en mémoire ; le guidage réutilise celui de la variante choisie.
     */
    private val identities = MutableStateFlow<Map<String, RouteIdentity>>(emptyMap())

    init {
        val provider = routeAttributes
        if (provider != null) viewModelScope.launch {
            combine(computed, activeId) { s, id -> s to id }.collectLatest { (s, id) ->
                val options = (s as? RouteUiState.Content)?.takeIf { it.scooter == null }?.options.orEmpty()
                // Nouvelle recherche : les cartes des tracés qui n'existent plus sont retirées (chaque tracé a son identifiant).
                identities.value = identities.value.filterKeys { key -> options.any { it.route.id == key } }
                val active = options.firstOrNull { it.route.id == (id ?: (s as RouteUiState.Content).activeId) } ?: return@collectLatest
                if (active.route.id in identities.value) return@collectLatest
                val r = try { provider.attributes(active.route) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                // Échec (réseau, tracé non reconnu) : pas de carte pour cette variante, rien d'inventé.
                if (r is Outcome.Success) identities.value = identities.value + (active.route.id to RouteIdentity.from(r.value))
            }
        }
    }

    /** Véhicule électrique : charge estimée à l'arrivée de chaque variante, à partir de la batterie saisie. */
    private val evInfo = combine(computed, vehicleRepo.profile, prefs.evBatteryKwh, prefs.evChargePct) { s, profile, kwh, pct ->
        if (profile?.fuel != fr.roadly.core.model.FuelType.ELECTRIC) return@combine null
        val options = (s as? RouteUiState.Content)?.options.orEmpty()
        val arrivals = if (kwh == null || pct == null) emptyMap() else options.mapNotNull { o ->
            fr.roadly.core.routing.EvRange.arrival(o.route, profile.consumptionPer100, kwh, pct)?.let { o.route.id to it }
        }.toMap()
        EvRouteUi(kwh, pct, arrivals)
    }

    /** Capacité utile (kWh) et charge actuelle (%) saisies dans la fenêtre « Batterie ». */
    fun setEvBattery(capacityKwh: Double?, chargePct: Int) {
        viewModelScope.launch { prefs.setEvBatteryKwh(capacityKwh); prefs.setEvChargePct(chargePct) }
    }

    private val _chargers = MutableStateFlow<ChargersUi>(ChargersUi.Hidden)
    val chargersUi: StateFlow<ChargersUi> = _chargers
    private var chargersJob: kotlinx.coroutines.Job? = null
    val chargersAvailable: Boolean get() = chargersAlong != null

    /** Bornes rapides le long de la variante active, du départ à l'arrivée (150 km au plus). */
    fun loadChargers() {
        val finder = chargersAlong ?: return
        val s = computed.value as? RouteUiState.Content ?: return
        val route = s.options.firstOrNull { it.route.id == (activeId.value ?: s.activeId) }?.route ?: return
        chargersJob?.cancel()
        _chargers.value = ChargersUi.Loading
        chargersJob = viewModelScope.launch {
            _chargers.value = when (val r = finder.ahead(route.geometry, 0.0)) {
                is Outcome.Success -> ChargersUi.Content(r.value)
                is Outcome.Failure -> ChargersUi.Error(r.error)
            }
        }
    }

    fun dismissChargers() { chargersJob?.cancel(); _chargers.value = ChargersUi.Hidden }

    /** La borne choisie devient un arrêt : les variantes sont recalculées en passant par elle. */
    fun addCharger(c: fr.roadly.core.navigation.ChargerAhead) {
        dismissChargers()
        addStop(c.station.toPlace())
    }

    /**
     * Plan de recharge de la variante choisie, quand la charge estimée à l'arrivée passe sous la réserve : bornes rapides de tout
     * le tracé, puis [fr.roadly.core.routing.ChargePlanner]. Vide pendant la recherche, si la source ne répond pas entièrement
     * (un plan ne se calcule pas sur une liste partielle) ou si le plan est inutile : rien d'affiché.
     */
    private val chargePlans = MutableStateFlow<Map<String, ChargePlanUi>>(emptyMap())
    private data class PlanInput(val route: fr.roadly.core.model.Route, val consumptionKwhPer100: Double, val batteryKwh: Double, val chargePct: Int, val stopIds: Set<String>)

    init {
        val finder = chargersAlong
        if (finder != null) viewModelScope.launch {
            combine(computed, activeId, vehicleRepo.profile, prefs.evBatteryKwh, prefs.evChargePct) { s, id, profile, kwh, pct ->
                val content = (s as? RouteUiState.Content)?.takeIf { it.scooter == null }
                val route = content?.options?.firstOrNull { it.route.id == (id ?: content.activeId) }?.route
                if (route == null || profile?.fuel != fr.roadly.core.model.FuelType.ELECTRIC || kwh == null || pct == null) null
                else PlanInput(route, profile.consumptionPer100, kwh, pct, content.stops.mapTo(HashSet()) { it.id })
            }.distinctUntilChanged().collectLatest { input ->
                chargePlans.value = emptyMap()
                if (input == null) return@collectLatest
                val plan = try { chargePlan(finder, input) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                if (plan != null) chargePlans.value = mapOf(input.route.id to plan)
            }
        }
    }

    private suspend fun chargePlan(finder: fr.roadly.core.navigation.ChargersAlongRoute, input: PlanInput): ChargePlanUi? {
        val route = input.route
        val arrival = fr.roadly.core.routing.EvRange.arrival(route, input.consumptionKwhPer100, input.batteryKwh, input.chargePct) ?: return null
        if (arrival.arrivalPct >= fr.roadly.core.routing.ChargePlanner.RESERVE_PCT) return null
        val profile = fr.roadly.core.routing.EvRange.profile(route, input.consumptionKwhPer100) ?: return null
        val lengthM = fr.roadly.core.navigation.RouteGeometry(route.geometry).totalM
        if (lengthM <= 0.0 || lengthM > PLAN_MAX_ROUTE_M) return null
        val found = (finder.ahead(route.geometry, 0.0, rangeM = lengthM, maxResults = PLAN_MAX_CHARGERS, perBucket = PLAN_PER_BUCKET, requireAll = true) as? Outcome.Success)?.value
            ?: return null
        // Abscisses des bornes (mesurées sur la géométrie) ramenées à la longueur annoncée du tracé, celle du profil d'énergie.
        val scale = profile.totalM / lengthM
        val candidates = found.mapIndexed { i, c ->
            fr.roadly.core.routing.ChargeCandidate(i.toString(), c.station.name, c.aheadM * scale, c.station.maxKw, c.detourM, outOfService = c.status?.allDown == true)
        }
        fun plan(among: List<fr.roadly.core.routing.ChargeCandidate>) =
            fr.roadly.core.routing.ChargePlanner.plan(profile, input.consumptionKwhPer100, input.batteryKwh, input.chargePct, among)
        // Bornes déjà parmi les arrêts du trajet (plan ajouté, ou borne choisie à la main) : si elles suffisent, le plan s'y tient.
        val chosen = candidates.filter { found[it.id.toInt()].station.toPlace().id in input.stopIds }
        val result = chosen.takeIf { it.isNotEmpty() }?.let { plan(it) as? fr.roadly.core.routing.ChargePlan.Stops } ?: plan(candidates)
        return when (result) {
            is fr.roadly.core.routing.ChargePlan.Stops -> ChargePlanUi.Plan(result.stops.map { PlannedChargeStop(found[it.candidate.id.toInt()], it) }, result.arrivalPct, result.totalMinutes)
            fr.roadly.core.routing.ChargePlan.Infeasible -> ChargePlanUi.Infeasible
            else -> null
        }
    }

    /** « Ajouter ces arrêts » : toutes les bornes du plan de la variante choisie deviennent des arrêts, dans l'ordre du trajet. */
    fun addChargePlan() {
        val s = computed.value as? RouteUiState.Content ?: return
        val plan = chargePlans.value[activeId.value ?: s.activeId] as? ChargePlanUi.Plan ?: return
        addStopsAlongRoute(plan.stops.map { it.place })
    }

    /**
     * Pause conseillée sur la variante choisie quand elle dure plus de deux heures : aires de repos et de services proches du
     * tracé ([RestStops]). Vide pendant la recherche, sans aire connue vers les deux heures de conduite, ou en cas d'échec.
     */
    private val restBreaks = MutableStateFlow<Map<String, BreakSuggestion>>(emptyMap())

    init {
        val provider = nearbyPoi
        if (provider != null) viewModelScope.launch {
            combine(computed, activeId) { s, id ->
                val content = (s as? RouteUiState.Content)?.takeIf { it.scooter == null }
                content?.options?.firstOrNull { it.route.id == (id ?: content.activeId) }?.let { it.route to content.departAtEpochMs }
            }.distinctUntilChanged().collectLatest { target ->
                restBreaks.value = emptyMap()
                val (route, departAtMs) = target ?: return@collectLatest
                if (!RestStops.needsBreak(route)) return@collectLatest
                val suggestion = try { RestStops.find(provider, route, departAtMs) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                if (suggestion != null) restBreaks.value = mapOf(route.id to suggestion)
            }
        }
    }

    /** L'aire choisie devient un arrêt, à sa place dans l'ordre du trajet. */
    fun addRestArea(a: RestAreaAhead) = addStopsAlongRoute(listOf(a.place))

    /**
     * Ajoute [places] aux arrêts, chacun avant le premier arrêt existant situé plus loin sur la variante choisie (l'ordre des
     * arrêts déjà posés ne change pas). Tout ou rien : si la limite d'arrêts ne permet pas de tout ajouter, rien n'est ajouté.
     */
    private fun addStopsAlongRoute(places: List<Place>) {
        val current = stops.value
        val fresh = places.distinctBy { it.id }.filter { p -> current.none { it.id == p.id } }
        if (fresh.isEmpty() || current.size + fresh.size > StopOrdering.MAX_STOPS) return
        val s = computed.value as? RouteUiState.Content
        val geo = s?.options?.firstOrNull { it.route.id == (activeId.value ?: s.activeId) }?.route?.geometry?.takeIf { it.size >= 2 }?.let { fr.roadly.core.navigation.RouteGeometry(it) }
        fun along(p: Place) = geo?.project(p.point)?.alongM ?: Double.MAX_VALUE
        val merged = current.toMutableList()
        for (p in fresh.sortedBy { along(it) }) {
            val at = merged.indexOfFirst { along(it) > along(p) }
            if (at < 0) merged += p else merged.add(at, p)
        }
        stops.value = merged
    }

    /**
     * Météo le long de la variante choisie, à l'heure de passage à chaque point. Redemandée quand la variante ou l'heure de départ
     * change (le fournisseur garde les valeurs 15 minutes) ; null pendant la requête, en cas d'échec ou hors horizon : rien d'affiché.
     */
    private val weatherReports = MutableStateFlow<Map<String, fr.roadly.core.navigation.RouteWeatherReport>>(emptyMap())

    init {
        val provider = routeWeather
        if (provider != null) viewModelScope.launch {
            combine(computed, activeId) { s, id ->
                val content = (s as? RouteUiState.Content)?.takeIf { it.scooter == null }
                content?.options?.firstOrNull { it.route.id == (id ?: content.activeId) }?.let { it.route to content.departAtEpochMs }
            }.distinctUntilChanged().collectLatest { target ->
                weatherReports.value = emptyMap()
                val (route, departAtMs) = target ?: return@collectLatest
                val report = try { provider.along(route, departAtMs) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
                if (report != null) weatherReports.value = mapOf(route.id to report)
            }
        }
    }

    private val _parkings = MutableStateFlow<ParkingUi>(ParkingUi.Hidden)
    val parkingUi: StateFlow<ParkingUi> = _parkings
    private var parkingJob: kotlinx.coroutines.Job? = null
    val parkingsAvailable: Boolean get() = nearbyPoi != null
    /** Destination demandée, tant qu'un parking la remplace comme arrivée (repère sur la carte) ; null sinon. */
    val parkedFor: Place? get() = parking.value?.let { Place("dest-origin", originalDestName, null, originalDestination, fr.roadly.core.model.PlaceKind.ADDRESS, "local") }

    /** Parkings autour de la destination demandée (et non autour du parking déjà choisi), du plus proche au plus éloigné. */
    fun loadParkings() {
        val provider = nearbyPoi ?: return
        parkingJob?.cancel()
        _parkings.value = ParkingUi.Loading
        parkingJob = viewModelScope.launch {
            _parkings.value = when (val r = provider.nearby(fr.roadly.core.geocoding.PoiCategory.PARKING, originalDestination)) {
                is Outcome.Success -> ParkingUi.Content(ArrivalParking.sorted(r.value, originalDestination), parking.value?.id, originalDestName)
                is Outcome.Failure -> ParkingUi.Error(r.error)
            }
        }
    }

    fun dismissParkings() { parkingJob?.cancel(); _parkings.value = ParkingUi.Hidden }

    /** Le parking devient l'arrivée du trajet (« Parking X, pour <destination> ») : les variantes sont recalculées jusqu'à lui. */
    fun chooseParking(p: ParkingNearArrival) {
        dismissParkings()
        parking.value = p.place
    }

    /** Retour à la destination demandée. */
    fun clearParking() {
        dismissParkings()
        parking.value = null
    }

    val uiState: StateFlow<RouteScreenState> = combine(combine(computed, activeId, isDark, config.config, optimizing) { s, id, dark, cfg, opt ->
        val phase = if (s is RouteUiState.Content) s.copy(activeId = id ?: s.activeId, optimizing = opt) else s
        RouteScreenState(styleUrl = if (dark) cfg.mapStyleDarkUrl else cfg.mapStyleLightUrl, phase = phase)
    }, travelMode, assistantReply, combine(dangerZoneCounts, zfeCrossings, trafficHits) { d, z, t -> Triple(d, z, t) }, combine(identities, evInfo, weatherReports, chargePlans, restBreaks) { i, e, w, plans, breaks -> Triple(i, e, w) to (plans to breaks) }) { st, mode, reply, zones, extras ->
        val (ids, ev, weather) = extras.first
        val (plans, breaks) = extras.second
        val phase = (st.phase as? RouteUiState.Content)?.copy(
            dangerZones = zones.first, zfe = zones.second, traffic = zones.third, identities = ids, ev = ev, weather = weather, chargePlan = plans, restBreak = breaks,
        ) ?: st.phase
        st.copy(phase = phase, travelMode = mode, scooterAvailable = scooter != null, assistantReply = reply)
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RouteScreenState())

    // ── Mode trottinette ──
    fun setTravelMode(mode: TravelMode) {
        val sc = scooter ?: return
        if (!mode.available) return
        viewModelScope.launch { sc.mobility.setTravelMode(mode) }
    }
    /** Objectif et préférences du panneau : ceux du vélo en mode vélo, ceux de la trottinette sinon (jamais mélangés). */
    fun setScooterPreferences(value: ScooterRoutePreferences) {
        val sc = scooter ?: return
        val bicycle = travelMode.value == TravelMode.BICYCLE
        viewModelScope.launch { if (bicycle) sc.mobility.setBicycleRoutePreferences(value) else sc.mobility.setScooterRoutePreferences(value) }
    }
    /** Saisie manuelle du niveau de batterie (Roadly n'est pas connecté à la trottinette). */
    fun setBattery(pct: Int?) {
        val sc = scooter ?: return
        viewModelScope.launch { sc.mobility.setScooterBattery(pct?.let { BatteryReading(it.coerceIn(0, 100), System.currentTimeMillis()) }) }
    }

    /** l'assistant vocal (texte reconnu par la reconnaissance vocale du système) : réponse affichée et prononcée. */
    fun onAssistantText(text: String) {
        val sc = scooter ?: return
        val content = computed.value as? RouteUiState.Content
        val active = content?.options?.firstOrNull { it.route.id == activeId.value }
        viewModelScope.launch {
            val ctx = ScooterAssistantContext(
                preferences = sc.mobility.scooterRoutePreferences.first(),
                rangeToDestination = active?.scooter?.range,
                nextCycleInfrastructure = active?.scooter?.analysis?.let { a -> a.segments.firstOrNull { it.category.isCycleInfrastructure }?.let { CategoryAhead(it.category, it.startAlongM, it.lengthM) } },
                analysisAvailable = active?.scooter?.analysis != null,
            )
            val reply = sc.assistant(text, ctx, origin.value, null)
            sc.speech.speak(reply.speech, flush = true)
            assistantReply.value = reply.speech
            delay(8_000)
            if (assistantReply.value == reply.speech) assistantReply.value = null
        }
    }

    fun setDarkTheme(dark: Boolean) { isDark.value = dark }
    fun selectRoute(id: String) { activeId.value = id }
    /** Mode « Partir à » : l'heure d'arrivée souhaitée est oubliée. */
    fun setDepartAt(epochMs: Long) { arriveAt.value = null; departAt.value = epochMs }
    /** Mode « Arriver à » : le départ est déduit de la durée du plus rapide (sans trafic prédictif). */
    fun setArriveAt(epochMs: Long) { arriveAt.value = epochMs }
    /** Options d'un trajet en cours de choix (recherche) : modifiées pour ce trajet ; sinon, préférences enregistrées. */
    fun setPreferences(value: RoutePreferences) {
        val trip = tripPreferences
        if (trip?.override?.value != null) trip.set(value) else viewModelScope.launch { prefs.setRoutePreferences(value) }
    }
    fun retry() { reload.value++ }

    suspend fun calculateLocal(context: android.content.Context): String? {
        val before = computed.value
        if (before !is RouteUiState.Error && before !is RouteUiState.Content) return "Trajet en cours de modification"
        val start = origin.value ?: return "Position indisponible"
        val end = destination
        val v = vehicleRepo.profile.first()
        val p = (tripPreferences?.effective(prefs.routePreferences) ?: prefs.routePreferences).first()
        val waypoints = stops.value
        if (travelMode.value != TravelMode.CAR || v?.type?.isHeavy == true || p.avoidTunnels || p.avoidFerries ||
            arriveAt.value != null || plannedAtOpen != null || departAt.value > System.currentTimeMillis() + 60_000L)
            return "Choisissez une voiture sans horaire imposé ni exclusion des tunnels ou ferries."
        cancelImmediateStart()
        val local = if (waypoints.isEmpty() && !p.any) localRoute(context, start, end)
            else fr.roadly.core.map.RoadNetwork.route(context, start, end, waypoints.map { it.point }, p)
        val r = local ?: return "Vérifiez les régions traversées dans Réglages → Données ou le profil voiture de BRouter."
        if (computed.value !== before || origin.value != start || destination != end || travelMode.value != TravelMode.CAR || stops.value != waypoints)
            return "Le trajet a changé. Réessayez."
        val now = System.currentTimeMillis()
        val option = RouteOption(r, "BRouter · hors connexion", now + (r.durationSeconds * 1000).toLong(), null, false)
        computedVehicle = v
        computedWith = p
        computedScooter = null
        activeId.value = r.id
        computed.value = RouteUiState.Content(start, destName, listOf(option), r.id, v != null, now, preferences = p, stops = waypoints)
        return null
    }
    /** Origine choisie par appui long sur la carte quand la position est inconnue. */
    fun setOrigin(point: GeoPoint) { cancelImmediateStart(); origin.value = point }
    val destinationPoint: GeoPoint get() = destination

    /**
     * Inversion départ / arrivée : depuis « Ma position », on part de la destination pour revenir à la position actuelle ;
     * une nouvelle inversion repart de la position réelle. Null tant que le départ est inconnu.
     */
    fun swapped(myPositionLabel: String): RouteRoute? {
        val o = origin.value ?: return null
        val fromLabel = originName
        return if (destIsMyPosition) RouteRoute(o.lat, o.lon, fromLabel ?: destName)
        else RouteRoute(
            destLat = o.lat, destLon = o.lon, destName = fromLabel?.ifBlank { null } ?: myPositionLabel,
            fromLat = destination.lat, fromLon = destination.lon, fromName = destName, destIsMyPosition = fromLabel == null,
        )
    }

    /**
     * Favori correspondant à la destination (même point à [FAVORITE_MATCH_M] près, l'écran ne reçoit pas l'identifiant du lieu).
     * L'étoile reste celle de la destination demandée, même quand un parking proche devient l'arrivée du trajet.
     */
    private val matchingFavorite: StateFlow<Place?> = (favorites?.observeAll() ?: flowOf(emptyList()))
        .map { list -> list.firstOrNull { it.point.distanceTo(originalDestination) <= FAVORITE_MATCH_M } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** null = favoris indisponibles (pas d'étoile). */
    val isFavorite: StateFlow<Boolean?> = matchingFavorite.map { fav -> if (favorites == null) null else fav != null }
        .stateIn(viewModelScope, SharingStarted.Eagerly, if (favorites == null) null else false)

    fun toggleFavorite() {
        val repo = favorites ?: return
        viewModelScope.launch {
            repo.toggle(matchingFavorite.value ?: Place(
                "fav:%.5f,%.5f".format(java.util.Locale.ROOT, originalDestination.lat, originalDestination.lon),
                originalDestName.ifBlank { "%.5f, %.5f".format(java.util.Locale.ROOT, originalDestination.lat, originalDestination.lon) },
                null, originalDestination, fr.roadly.core.model.PlaceKind.COORDINATES, "local",
            ))
        }
    }

    // ── Arrêts (≤ 10) ──
    fun addStop(place: Place) {
        val current = stops.value
        if (current.size >= StopOrdering.MAX_STOPS || current.any { it.id == place.id }) return
        stops.value = current + place
    }
    fun removeStop(index: Int) { stops.value = stops.value.filterIndexed { i, _ -> i != index } }
    fun moveStop(from: Int, to: Int) { stops.value = StopOrdering.move(stops.value, from, to) }

    /** Mode tournée : ordre optimal calculé par le fournisseur (repli local plus proche voisin). */
    fun optimizeStops() {
        val o = origin.value ?: return
        val current = stops.value
        if (current.size < 2 || optimizing.value) return
        viewModelScope.launch {
            optimizing.value = true
            val order = when (val r = routing.optimizeOrder(o, current.map { it.point }, destination, computedWith)) {
                is Outcome.Success -> r.value
                is Outcome.Failure -> StopOrdering.nearestNeighbour(o, current.map { it.point })
            }
            if (stops.value == current) stops.value = order.map { current[it] }
            optimizing.value = false
        }
    }

    /** Vrai une fois : l'écran doit démarrer le guidage sans attendre de choix (réglage « Partir sans choisir l'itinéraire »). */
    private val _immediateStart = MutableStateFlow(false)
    val immediateStart: StateFlow<Boolean> = _immediateStart
    fun consumeImmediateStart() { _immediateStart.value = false }
    private var immediateJob: kotlinx.coroutines.Job? = null

    /**
     * L'utilisateur a touché l'écran (ou parlé à l'assistant, ou choisi un départ) : il choisit lui-même, le départ immédiat est
     * abandonné pour cette ouverture. Appelé par l'écran au premier contact, ce qui couvre toutes les modifications possibles.
     */
    fun cancelImmediateStart() { immediateJob?.cancel(); immediateJob = null; _immediateStart.value = false }

    init {
        immediateJob = viewModelScope.launch {
            if (!prefs.immediateDeparture.first()) return@launch
            // Le calcul peut être relancé juste après l'ouverture (mode de déplacement, profil du véhicule lus en différé) : constaté
            // sur le HONOR, où le premier résultat était aussitôt remplacé. On suit donc le dernier résultat, et on ne décide que
            // lorsque ZFE et trafic ont répondu pour lui et qu'il a tenu un instant.
            var decided = false
            combine(computed, zfeCheckedFor, trafficCheckedFor) { s, z, t ->
                (s as? RouteUiState.Content)?.takeIf { (zfe == null || z === s) && (traffic == null || t === s) }
            }.collectLatest { content ->
                if (decided || content == null) return@collectLatest
                delay(IMMEDIATE_SETTLE_MS)
                decided = true
                val profile = vehicleRepo.profile.first()
                val active = content.options.firstOrNull { it.route.id == content.activeId } ?: return@collectLatest
                // Un autre itinéraire a été choisi entre-temps (assistant vocal) : ce n'est plus le recommandé.
                if (activeId.value != content.activeId) return@collectLatest
                val ev = if (profile?.fuel == fr.roadly.core.model.FuelType.ELECTRIC) {
                    val kwh = prefs.evBatteryKwh.first(); val pct = prefs.evChargePct.first()
                    if (kwh != null && pct != null) fr.roadly.core.routing.EvRange.arrival(active.route, profile.consumptionPer100, kwh, pct) else null
                } else null
                _immediateStart.value = ImmediateDeparture.allowed(
                    content, zfeCrossings.value[content.activeId].orEmpty(), trafficHits.value[content.activeId].orEmpty(), ev,
                    planned = plannedAtOpen != null, customTrip = fixedOrigin != null || destIsMyPosition,
                )
            }
        }
    }

    /** Démarre le guidage sur l'itinéraire sélectionné ; false si aucun itinéraire n'est affiché. */
    fun startGuidance(): Boolean {
        val content = computed.value as? RouteUiState.Content ?: return false
        val id = activeId.value ?: content.activeId
        val option = content.options.firstOrNull { it.route.id == id } ?: return false
        guidance.start(option, computedWith, computedVehicle, stops.value, destName.ifBlank { null }, scooter = computedScooter)
        departurePlanner?.clear()
        tripPreferences?.clear()
        return true
    }

    companion object {
        /** Distance sous laquelle un favori est considéré comme la destination affichée. */
        const val FAVORITE_MATCH_M = 30.0
        /** Plan de recharge : au-delà de cette longueur, la recherche de bornes n'est pas lancée (trop de zones à interroger). */
        const val PLAN_MAX_ROUTE_M = 1_200_000.0
        const val PLAN_MAX_CHARGERS = 320
        /** Bornes gardées par tranche de 15 km : assez pour qu'une borne hors service ait une remplaçante. */
        const val PLAN_PER_BUCKET = 4
        /** Départ immédiat : durée pendant laquelle le résultat doit rester inchangé avant de démarrer seul. */
        const val IMMEDIATE_SETTLE_MS = 700L

        /** Départ = arrivée souhaitée − durée du plus rapide ; chaque option reçoit l'arrivée correspondante. */
        internal fun shiftToArrival(options: List<RouteOption>, arriveAtMs: Long): Pair<List<RouteOption>, Long> {
            val reference = options.firstOrNull { it.route.costing == RouteCosting.FASTEST } ?: options.first()
            val depart = arriveAtMs - (reference.route.durationSeconds * 1000).toLong()
            return options.map { it.copy(arrivalEpochMs = depart + (it.route.durationSeconds * 1000).toLong()) } to depart
        }
    }
}
