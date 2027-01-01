package fr.roadly.feature.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.roadly.core.common.AppError
import fr.roadly.core.common.Outcome
import fr.roadly.core.data.connectivity.ConnectivityObserver
import fr.roadly.core.data.fuel.FuelStationProvider
import fr.roadly.core.data.repository.FavoritesRepository
import fr.roadly.core.data.repository.RecentSearchRepository
import fr.roadly.core.data.repository.VehicleProfileRepository
import fr.roadly.core.geocoding.GeocodingProvider
import fr.roadly.core.geocoding.NearbyPoiProvider
import fr.roadly.core.geocoding.PoiCategory
import fr.roadly.core.location.LocationRepository
import fr.roadly.core.model.FuelStation
import fr.roadly.core.model.FuelType
import fr.roadly.core.model.Place
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val geocoder: GeocodingProvider,
    private val recents: RecentSearchRepository,
    private val favorites: FavoritesRepository,
    private val location: LocationRepository,
    connectivity: ConnectivityObserver,
    private val nearby: NearbyPoiProvider,
    private val fuelStations: FuelStationProvider,
    vehicle: VehicleProfileRepository,
    savedStateHandle: SavedStateHandle = SavedStateHandle(),
    /** Options du trajet (péages, autoroutes…) et départ planifié ; null dans les tests existants. */
    private val prefs: fr.roadly.core.data.repository.UserPreferencesRepository? = null,
    private val trip: fr.roadly.core.data.repository.TripPreferences? = null,
    private val departure: fr.roadly.core.data.repository.DeparturePlanner? = null,
    /** Horaires, téléphone et site du lieu sélectionné ; null dans les tests existants. */
    private val placeDetails: fr.roadly.core.geocoding.PlaceDetailsProvider? = null,
    /** Guidage en cours (« Sur mon trajet », « Ajouter un arrêt ») ; null dans les tests existants. */
    private val route: ActiveRouteSource? = null,
) : ViewModel() {

    // ── Options du trajet, choisies avant la destination ──
    /** Mémoriser les options choisies ici comme préférences (sinon : pour ce trajet seulement). */
    private val rememberOptions = MutableStateFlow(false)

    val tripOptions: StateFlow<TripOptionsUi> = run {
        val saved = prefs?.routePreferences ?: kotlinx.coroutines.flow.flowOf(fr.roadly.core.model.RoutePreferences())
        val effective = trip?.effective(saved) ?: saved
        val plan = departure?.plan ?: kotlinx.coroutines.flow.flowOf(null)
        combine(effective, rememberOptions, plan, trip?.override ?: kotlinx.coroutines.flow.flowOf(null)) { p, remember, d, o ->
            TripOptionsUi(p, remember, d?.takeIf { it.epochMs > System.currentTimeMillis() }, tripOnly = o != null)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TripOptionsUi())
    }

    /** Active ou désactive une option : pour ce trajet, ou enregistrée si « Mémoriser » est actif. */
    fun onToggleAvoid(a: fr.roadly.core.model.RouteAvoid) {
        val next = tripOptions.value.preferences.let { it.with(a, !it.avoids(a)) }
        if (rememberOptions.value || trip == null) { trip?.clear(); viewModelScope.launch { prefs?.setRoutePreferences(next) } }
        else trip.set(next)
    }

    /** « Mémoriser » : les options du trajet deviennent les préférences enregistrées. */
    fun onRememberOptions(on: Boolean) {
        rememberOptions.value = on
        val pending = trip?.override?.value
        if (on && pending != null) { trip.clear(); viewModelScope.launch { prefs?.setRoutePreferences(pending) } }
    }

    fun onDeparture(plan: fr.roadly.core.data.repository.DeparturePlan?) { departure?.set(plan) }

    /** « Y aller » depuis un résultat : enregistré dans les récents, sans fiche intermédiaire. */
    fun onGo(place: Place) { viewModelScope.launch { runCatching { recents.record(place) } } }


    // Requête initiale passée par la route (intent geo: / google.navigation: sans coordonnée).
    private val query = MutableStateFlow(savedStateHandle.get<String>("query") ?: "")
    // Catégorie initiale passée par la route (puces de l'accueil) ; valeur inconnue ignorée.
    private val category = MutableStateFlow(savedStateHandle.get<String>("category")?.let { name -> PoiCategory.entries.firstOrNull { it.name == name } })
    private val selected = MutableStateFlow<Place?>(null)
    // Dérivés : le statut favori suit la base, la distance suit la dernière position connue.
    private val selectedIsFavorite = combine(selected, favorites.observeAll()) { s, favs -> s != null && favs.any { it.id == s.id } }
    private val selectedDistance = selected.map { s -> s?.let { location.lastKnown?.point?.distanceTo(it.point) } }
    private val online = connectivity.isOnline.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    /** Carburant choisi par l'utilisateur ; null = celui du profil véhicule (ou gazole sans profil, jamais électrique : pas de prix). */
    private val fuelChoice = MutableStateFlow<FuelType?>(null)
    private val fuel = combine(fuelChoice, vehicle.profile) { choice, profile -> choice ?: profile?.fuel?.takeIf { it != FuelType.ELECTRIC } ?: FuelType.DIESEL }
    private val fuelSort = MutableStateFlow(FuelSort.DISTANCE)

    // Compteur de relance : permet de rejouer la même requête (le distinctUntilChanged l'ignorerait sinon).
    private val retryTick = MutableStateFlow(0)

    // ── Fiche du lieu : horaires, téléphone, site ──
    private val selectedDetails = MutableStateFlow<fr.roadly.core.geocoding.PlaceDetails?>(null)
    private var detailsJob: kotlinx.coroutines.Job? = null

    // ── « Sur mon trajet » : seulement pendant un guidage ──
    private val routeActive = (route?.active ?: kotlinx.coroutines.flow.flowOf(false)).distinctUntilChanged()
    private val alongRoute = MutableStateFlow(false)
    private val addingStopId = MutableStateFlow<String?>(null)
    private val addStopFailed = MutableStateFlow(false)

    private data class Extras(val details: fr.roadly.core.geocoding.PlaceDetails?, val routeActive: Boolean, val alongRoute: Boolean, val addingStopId: String?, val addStopFailed: Boolean)
    private val extras = combine(selectedDetails, routeActive, alongRoute, addingStopId, addStopFailed) { d, active, along, adding, failed ->
        Extras(d, active, along && active, adding, failed)
    }

    /** [retry] distingue deux demandes identiques (relance) ; [along] = catégorie cherchée le long du trajet. */
    private data class Request(val query: String, val category: PoiCategory?, val along: Boolean = false, val retry: Int = 0)

    // `combine` attend une première valeur de chaque flux : la requête débounçée démarre vide pour ne pas retarder les catégories.
    private val rawResults = combine(
        query.debounce(300).onStart { emit("") }.distinctUntilChanged(), category, retryTick, combine(alongRoute, routeActive) { a, b -> a && b },
    ) { q, cat, tick, along -> Request(q.trim(), cat, along && cat != null, tick) }
        .distinctUntilChanged()
        .flatMapLatest { r ->
            val onRoute = if (r.along && r.category != null) route?.current() else null
            when {
                onRoute != null && r.category != null -> alongFlow(r.category, onRoute)
                r.category == PoiCategory.FUEL -> fuelFlow()
                r.category != null -> nearbyFlow(r.category)
                else -> searchFlow(r.query)
            }
        }
        .onStart { emit(SearchResults.Idle) }

    /** Les stations sont réordonnées localement selon le tri et le carburant choisis (aucun nouvel appel réseau). */
    private val results = combine(rawResults, fuel, fuelSort) { r, f, sort ->
        if (r is SearchResults.Content && r.category == PoiCategory.FUEL && sort == FuelSort.PRICE) {
            r.copy(places = r.places.sortedWith(compareBy(nullsLast()) { r.stations[it.id]?.price(f)?.eurPerLitre }))
        } else r
    }

    val uiState: StateFlow<SearchUiState> = combine(
        query, results, recents.observe(), favorites.observeAll(), online, selected, selectedIsFavorite, selectedDistance, category, fuel, fuelSort, extras,
    ) { values ->
        val extra = values[11] as Extras
        @Suppress("UNCHECKED_CAST")
        val here = location.lastKnown?.point
        SearchUiState(
            query = values[0] as String,
            results = values[1] as SearchResults,
            recents = values[2] as List<Place>,
            favorites = values[3] as List<Place>,
            isOnline = values[4] as Boolean,
            selected = values[5] as Place?,
            selectedIsFavorite = values[6] as Boolean,
            selectedDistanceMeters = values[7] as Double?,
            category = values[8] as PoiCategory?,
            hereLat = here?.lat,
            hereLon = here?.lon,
            fuel = values[9] as FuelType,
            fuelSort = values[10] as FuelSort,
            selectedDetails = extra.details,
            routeActive = extra.routeActive,
            alongRoute = extra.alongRoute,
            addingStopId = extra.addingStopId,
            addStopFailed = extra.addStopFailed,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SearchUiState())

    private fun searchFlow(q: String) = flow {
        if (q.length < 2) { emit(SearchResults.Idle); return@flow }
        // Hors ligne : aucun appel réseau, on remonte directement l'erreur réseau.
        if (!online.value) {
            val hits = geocoder.offline(q, location.lastKnown?.point)
            emit(if (hits.isEmpty()) SearchResults.Error(AppError.Network) else SearchResults.Content(hits))
            return@flow
        }
        emit(SearchResults.Loading)
        when (val r = geocoder.search(q, location.lastKnown?.point)) {
            is Outcome.Success -> emit(SearchResults.Content(r.value))
            is Outcome.Failure -> emit(SearchResults.Error(r.error))
        }
    }

    /** « À proximité » exige une position : sans fix connu, l'erreur `NoResult` invite à attendre le GPS. */
    private fun nearbyFlow(cat: PoiCategory) = flow {
        val here = location.lastKnown?.point
        if (here == null) { emit(SearchResults.Error(AppError.NoResult)); return@flow }
        if (!online.value) { emit(SearchResults.Error(AppError.Network)); return@flow }
        emit(SearchResults.Loading)
        when (val r = nearby.nearby(cat, here)) {
            is Outcome.Success -> emit(SearchResults.Content(r.value, cat))
            is Outcome.Failure -> emit(SearchResults.Error(r.error))
        }
    }

    /** Stations-service avec prix réels (flux du ministère de l'Économie) ; repli sur les lieux OSM si le flux échoue. */
    private fun fuelFlow() = flow {
        val here = location.lastKnown?.point
        if (here == null) { emit(SearchResults.Error(AppError.NoResult)); return@flow }
        if (!online.value) { emit(SearchResults.Error(AppError.Network)); return@flow }
        emit(SearchResults.Loading)
        when (val r = fuelStations.nearby(here, radiusKm = PoiCategory.FUEL.radiusKm)) {
            is Outcome.Success -> {
                val stations = r.value.associateBy { it.toPlace().id }
                emit(SearchResults.Content(r.value.map { it.toPlace() }, PoiCategory.FUEL, stations))
            }
            is Outcome.Failure -> when (val fallback = nearby.nearby(PoiCategory.FUEL, here)) {
                is Outcome.Success -> emit(SearchResults.Content(fallback.value, PoiCategory.FUEL))
                is Outcome.Failure -> emit(SearchResults.Error(r.error))
            }
        }
    }

    /**
     * Catégorie le long du trajet en cours : lieux à moins de 1,5 km du tracé restant, dans l'ordre où on les rencontre.
     * Stations-service : prix officiels d'abord (même recherche que « stations sur le trajet » du guidage), lieux OSM en repli.
     */
    private fun alongFlow(cat: PoiCategory, onRoute: ActiveRoute) = flow {
        if (!online.value) { emit(SearchResults.Error(AppError.Network)); return@flow }
        emit(SearchResults.Loading)
        if (cat == PoiCategory.FUEL) {
            val priced = fr.roadly.core.navigation.FuelAlongRoute(fuelStations).ahead(onRoute.geometry, onRoute.alongM, fuel.first(), AlongRoute.RANGE_M)
            if (priced is Outcome.Success && priced.value.isNotEmpty()) {
                val byId = priced.value.sortedBy { it.aheadM }.associateBy { it.station.toPlace().id }
                emit(SearchResults.Content(
                    byId.values.map { it.station.toPlace() }, cat, byId.mapValues { it.value.station },
                    ahead = byId.mapValues { (_, s) -> PlaceAhead(s.station.toPlace(), s.aheadM, s.offsetM) }, alongRoute = true,
                ))
                return@flow
            }
        }
        val found = ArrayList<Place>()
        var failure: AppError? = null
        var answered = false
        // Trois cercles à la fois au plus : le serveur public n'est pas sollicité en rafale.
        for (chunk in AlongRoute.samples(onRoute.geometry, onRoute.alongM).chunked(3)) {
            val results = kotlinx.coroutines.coroutineScope {
                chunk.map { p -> async { nearby.nearbyWithin(cat, p, AlongRoute.SAMPLE_RADIUS_KM, AlongRoute.PER_SAMPLE) } }.awaitAll()
            }
            for (r in results) when (r) {
                is Outcome.Success -> { answered = true; found += r.value }
                is Outcome.Failure -> failure = failure ?: r.error
            }
        }
        val error = failure
        if (!answered && error != null) { emit(SearchResults.Error(error)); return@flow }
        val ahead = AlongRoute.ahead(onRoute.geometry, onRoute.alongM, found)
        emit(SearchResults.Content(ahead.map { it.place }, cat, ahead = ahead.associateBy { it.place.id }, alongRoute = true))
    }

    /** Puce « Sur mon trajet » (proposée pendant un guidage). */
    data class Excursion(val end: Place, val stops: List<Place>, val minutes: Int, val cafe: Boolean)
    suspend fun excursion(places: List<Place>, minutes: Int, coffee: Boolean, kind: PoiCategory): Excursion? {
        val here = location.lastKnown?.point ?: return null
        val more = if (minutes > 30) nearby.nearbyWithin(kind, here, 50, 50) else null
        val candidates = places + (more as? Outcome.Success)?.value.orEmpty()
        val pair = scenicStops(here, candidates, minutes)
        if (pair.size != 2) return null
        val cafe = if (!coffee) null else {
            val result = nearby.nearbyWithin(PoiCategory.CAFE, pair.first().point, 3, 10)
            (result as? Outcome.Success)?.value.orEmpty().filter { it.point.distanceTo(pair.first().point) in 60.0..3000.0 }
                .minByOrNull { it.point.distanceTo(pair.first().point) }
        }
        val destination = Place("loop:$minutes", "Retour au départ", null, here, fr.roadly.core.model.PlaceKind.COORDINATES, "local")
        return Excursion(destination, listOfNotNull(pair.first(), cafe, pair.last()), minutes, cafe != null)
    }

    fun acceptExcursion(plan: Excursion): Boolean {
        val repository = trip ?: return false
        repository.setPendingStops(plan.end.point, plan.stops)
        return true
    }

    fun onAlongRoute(on: Boolean) { alongRoute.value = on }

    /** Ajoute [place] aux arrêts du guidage en cours ; [onAdded] est appelé une fois l'itinéraire recalculé. */
    fun onAddStop(place: Place, onAdded: () -> Unit) {
        val r = route ?: return
        if (addingStopId.value != null) return
        addingStopId.value = place.id
        addStopFailed.value = false
        viewModelScope.launch {
            runCatching { recents.record(place) }
            val added = try { r.addStop(place) is Outcome.Success } finally { addingStopId.value = null }
            if (added) onAdded() else addStopFailed.value = true
        }
    }

    /**
     * Texte du champ de recherche, en état Compose lu et écrit sans délai.
     *
     * Constat sur téléphone : avec la dictée du clavier, le texte apparaissait puis s'effaçait. Cause : le champ affichait
     * [SearchUiState.query], qui passe par un `combine` asynchrone ; entre la frappe et l'émission suivante, le champ recevait
     * l'ancien texte et le clavier abandonnait sa composition (la phrase dictée). Le champ lit donc cette valeur, jamais [uiState].
     */
    var queryText: String by mutableStateOf(query.value)
        private set

    fun onQueryChange(value: String) { category.value = null; queryText = value; query.value = value }

    fun onClear() { queryText = ""; query.value = ""; category.value = null }

    /** Une puce de catégorie : sélection exclusive, nouvelle pression = désélection. */
    fun onCategory(cat: PoiCategory) { category.value = if (category.value == cat) null else cat }

    fun onFuel(type: FuelType) { fuelChoice.value = type }
    fun onFuelSort(sort: FuelSort) { fuelSort.value = sort }

    // Force une nouvelle recherche : le distinctUntilChanged ignorerait sinon la même requête.
    fun retry() { retryTick.value++ }

    fun onPlaceSelected(place: Place) {
        selected.value = place
        viewModelScope.launch {
            // Une erreur de stockage ne doit pas faire planter l'app.
            runCatching { recents.record(place) }
        }
        // Horaires, téléphone, site : une requête par lieu (gardée en mémoire) ; sans réponse, la fiche reste telle quelle.
        detailsJob?.cancel()
        selectedDetails.value = null
        val provider = placeDetails ?: return
        detailsJob = viewModelScope.launch {
            val d = provider.details(place)?.takeUnless { it.isEmpty }
            if (selected.value?.id == place.id) selectedDetails.value = d
        }
    }

    /** Station liée au lieu sélectionné (prix, services), si la liste courante en contient. */
    fun stationFor(place: Place): FuelStation? = (uiState.value.results as? SearchResults.Content)?.stations?.get(place.id)

    fun onDismissPlace() { selected.value = null; detailsJob?.cancel(); selectedDetails.value = null }

    fun onToggleFavorite() {
        val p = selected.value ?: return
        viewModelScope.launch { favorites.toggle(p) }
    }

    fun onSetHome() { val p = selected.value ?: return; viewModelScope.launch { favorites.setHome(p) } }
    fun onSetWork() { val p = selected.value ?: return; viewModelScope.launch { favorites.setWork(p) } }
}


// Présélection des étapes à vol d’oiseau. Le moteur routier calcule ensuite la durée affichée.
internal fun scenicStops(start: fr.roadly.core.model.GeoPoint, places: List<Place>, minutes: Int): List<Place> {
    val target = minutes * 45_000.0 / 60 / 1.35
    val candidates = places.distinctBy { it.id }.filter { start.distanceTo(it.point) > 500 }.take(50)
    var best = emptyList<Place>()
    var score = 0.4
    for ((index, a) in candidates.withIndex()) {
        val first = start.distanceTo(a.point)
        for (b in candidates.drop(index + 1)) {
            val middle = a.point.distanceTo(b.point)
            val last = start.distanceTo(b.point)
            val length = first + middle + last
            if (minOf(first, middle, last) < length * 0.12) continue
            val error = kotlin.math.abs(length / target - 1) + (maxOf(first, middle, last) / length - 1.0 / 3)
            if (error < score) {
                best = listOf(a, b)
                score = error
            }
        }
    }
    return best
}
