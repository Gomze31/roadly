package fr.roadly.feature.settings

import fr.roadly.core.model.Garage
import fr.roadly.core.data.repository.DrivePalette
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.roadly.core.common.AppError
import fr.roadly.core.common.Outcome
import fr.roadly.core.data.community.CommunityConfig
import fr.roadly.core.data.community.CommunityConfigRepository
import fr.roadly.core.data.config.ProviderConfig
import fr.roadly.core.data.config.ProviderConfigRepository
import fr.roadly.core.data.config.normalized
import fr.roadly.core.data.repository.FavoritesRepository
import fr.roadly.core.data.repository.GuidanceDefaults
import fr.roadly.core.data.repository.RecentSearchRepository
import fr.roadly.core.data.repository.ThemeMode
import fr.roadly.core.data.repository.UserPreferencesRepository
import fr.roadly.core.data.repository.VehicleProfileRepository
import fr.roadly.core.data.vigilance.VigilanceRepository
import fr.roadly.core.model.CritAir
import fr.roadly.core.model.FuelType
import fr.roadly.core.model.MapDetail
import fr.roadly.core.model.CameraMode3D
import fr.roadly.core.model.PitchPreset
import fr.roadly.core.model.PowerSaveMode
import fr.roadly.core.model.VehicleDimensions
import fr.roadly.core.model.RoutePreferences
import fr.roadly.core.model.VehicleProfile
import fr.roadly.core.model.VehicleType
import fr.roadly.core.navigation.SpeechService
import fr.roadly.core.navigation.SpeechPriority
import fr.roadly.core.navigation.VoiceChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class VoiceSettings(
    val enabled: Boolean = GuidanceDefaults.VOICE_ENABLED,
    val volume: Int = GuidanceDefaults.VOICE_VOLUME,
    val toleranceKmh: Int = GuidanceDefaults.SPEED_TOLERANCE_KMH,
    val overSpeedSound: Boolean = GuidanceDefaults.SPEED_ALERT_SOUND,
)

/** Réglages des alertes : zones de vigilance (base locale : nombre, date), bip, pluie. */
data class AlertSettings(
    val vigilanceEnabled: Boolean = GuidanceDefaults.VIGILANCE_ENABLED,
    val vigilanceSound: Boolean = GuidanceDefaults.VIGILANCE_SOUND,
    val rainLowersLimit: Boolean = GuidanceDefaults.RAIN_LOWERS_LIMIT,
    val zoneCount: Int = 0,
    val zonesUpdatedAtMs: Long? = null,
)

sealed interface RefreshState {
    data object Idle : RefreshState
    data object Loading : RefreshState
    data class Done(val count: Int) : RefreshState
    data class Failed(val error: AppError) : RefreshState
}

data class SettingsUiState(
    val vehicle: VehicleProfile? = null,
    val themeMode: ThemeMode = ThemeMode.AUTO_SOLAR,
    val providers: ProviderConfig = ProviderConfig.DEFAULT,
    val voice: VoiceSettings = VoiceSettings(),
    val routePreferences: RoutePreferences = RoutePreferences(),
    val alerts: AlertSettings = AlertSettings(),
)

/** E2 : groupe « Navigation » — vue au départ, zoom, inclinaison, rotation, détail, bâtiments 3D, ligne « puis », économie d'énergie. */
data class NavigationSettings(
    val defaultCameraMode: CameraMode3D = GuidanceDefaults.DEFAULT_CAMERA_MODE,
    val zoomOffset: Int = GuidanceDefaults.ZOOM_OFFSET,
    val pitchPreset: PitchPreset = GuidanceDefaults.PITCH_PRESET,
    val autoRotate: Boolean = GuidanceDefaults.AUTO_ROTATE,
    val mapDetail: MapDetail = GuidanceDefaults.MAP_DETAIL,
    val buildings3d: Boolean = GuidanceDefaults.MAP_3D,
    val showNextManeuverPreview: Boolean = GuidanceDefaults.SHOW_NEXT_MANEUVER,
    val powerSaveMode: PowerSaveMode = GuidanceDefaults.POWER_SAVE,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val vehicleRepo: VehicleProfileRepository,
    private val prefs: UserPreferencesRepository,
    private val config: ProviderConfigRepository,
    private val recents: RecentSearchRepository,
    private val favorites: FavoritesRepository,
    private val speech: SpeechService,
    private val vigilanceRepo: VigilanceRepository,
    private val communityConfig: CommunityConfigRepository,
    val carScreen: fr.roadly.core.navigation.CarScreenPresence,
    internal val addresses: fr.roadly.core.data.OfflineAddresses? = null,
    internal val familyRepo: fr.roadly.core.data.community.CommunityRepository? = null,
) : ViewModel() {
    /** Réglages → Communauté : URL et clé du projet Supabase de l'exploitant. */
    val community: StateFlow<CommunityConfig> = communityConfig.config.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CommunityConfig())
    fun saveCommunity(url: String, key: String) { viewModelScope.launch { communityConfig.save(CommunityConfig(url, key)) } }
    fun clearCommunity() { viewModelScope.launch { communityConfig.clear() } }

    private val alerts = combine(prefs.vigilanceEnabled, prefs.vigilanceSound, prefs.rainLowersLimit, vigilanceRepo.count, vigilanceRepo.updatedAtMs) { e, s, r, n, u -> AlertSettings(e, s, r, n, u) }
    private val _vigilanceRefresh = MutableStateFlow<RefreshState>(RefreshState.Idle)
    /** État du dernier téléchargement manuel des zones de vigilance. */
    val vigilanceRefresh: StateFlow<RefreshState> = _vigilanceRefresh.asStateFlow()

    /** Niveau de détail de la carte en guidage (Normal / Réduit). */
    val mapDetail: StateFlow<MapDetail> = prefs.mapDetail.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GuidanceDefaults.MAP_DETAIL)
    /** Aides de conduite : annonce des baisses de limitation, rappel de pause (deux heures). */
    val coach: StateFlow<Pair<Boolean, Boolean>> = kotlinx.coroutines.flow.combine(prefs.limitDropVoice, prefs.breakReminder) { a, b -> a to b }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true to true)
    fun setLimitDropVoice(value: Boolean) { viewModelScope.launch { prefs.setLimitDropVoice(value) } }
    fun setBreakReminder(value: Boolean) { viewModelScope.launch { prefs.setBreakReminder(value) } }
    /** Annonce des ralentisseurs et des virages serrés. */
    val roadHazardVoice: StateFlow<Boolean> = prefs.roadHazardVoice.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    fun setRoadHazardVoice(value: Boolean) { viewModelScope.launch { prefs.setRoadHazardVoice(value) } }
    val announcementMode: StateFlow<fr.roadly.core.data.repository.AnnouncementMode> =
        prefs.announcementMode.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), fr.roadly.core.data.repository.AnnouncementMode.ALL)
    fun setAnnouncementMode(value: fr.roadly.core.data.repository.AnnouncementMode) { viewModelScope.launch { prefs.setAnnouncementMode(value) } }
    val immediateDeparture: StateFlow<Boolean> = prefs.immediateDeparture.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    fun setImmediateDeparture(value: Boolean) { viewModelScope.launch { prefs.setImmediateDeparture(value) } }
    /** Itinéraire présenté d'abord : le plus rapide (défaut) ou le plus court. */
    val preferShortestRoute: StateFlow<Boolean> = prefs.preferShortestRoute.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    fun setPreferShortestRoute(value: Boolean) { viewModelScope.launch { prefs.setPreferShortestRoute(value) } }
    val probationaryLicence: StateFlow<Boolean> = prefs.probationaryLicence.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    fun setProbationaryLicence(value: Boolean) { viewModelScope.launch { prefs.setProbationaryLicence(value) } }
    /** Zones à faibles émissions (frontière sur la carte, alerte selon la vignette Crit'Air). */
    val zfeEnabled: StateFlow<Boolean> = prefs.zfeEnabled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
    fun setZfeEnabled(value: Boolean) { viewModelScope.launch { prefs.setZfeEnabled(value) } }
    /** E2 : réglages du groupe « Navigation », appliqués immédiatement au guidage en cours (flux `Eagerly` du guidage). */
    val navigation: StateFlow<NavigationSettings> = combine(
        prefs.defaultCameraMode, prefs.zoomOffset, prefs.pitchPreset, prefs.autoRotate,
        prefs.mapDetail, prefs.map3dEnabled, prefs.showNextManeuverPreview, prefs.powerSaveMode,
    ) { v ->
        NavigationSettings(v[0] as CameraMode3D, v[1] as Int, v[2] as PitchPreset, v[3] as Boolean, v[4] as MapDetail, v[5] as Boolean, v[6] as Boolean, v[7] as PowerSaveMode)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NavigationSettings())

    /** Vue 3D des carrefours (sorties, bifurcations, ronds-points), appliquée au guidage en cours. */
    val junction3d: StateFlow<Boolean> = prefs.junction3dEnabled.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GuidanceDefaults.JUNCTION_3D)
    fun setJunction3d(value: Boolean) { viewModelScope.launch { prefs.setJunction3dEnabled(value) } }
    val simulateDrive: StateFlow<Boolean> = prefs.simulateDrive.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    fun setSimulateDrive(value: Boolean) { viewModelScope.launch { prefs.setSimulateDrive(value) } }
    val simulationSpeed: StateFlow<Int> = prefs.simulationSpeed.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 1)
    fun setSimulationSpeed(value: Int) { viewModelScope.launch { prefs.setSimulationSpeed(value) } }

    fun setDefaultCameraMode(value: CameraMode3D) { viewModelScope.launch { prefs.setDefaultCameraMode(value) } }
    fun setZoomOffset(value: Int) {
        if (value !in GuidanceDefaults.ALLOWED_ZOOM_OFFSETS) return
        viewModelScope.launch { prefs.setZoomOffset(value) }
    }
    fun setPitchPreset(value: PitchPreset) { viewModelScope.launch { prefs.setPitchPreset(value) } }
    fun setAutoRotate(value: Boolean) { viewModelScope.launch { prefs.setAutoRotate(value) } }
    val junctionFocus = prefs.junctionFocus
    fun setJunctionFocus(value: Boolean) { viewModelScope.launch { prefs.setJunctionFocus(value) } }
    fun setShowNextManeuverPreview(value: Boolean) { viewModelScope.launch { prefs.setShowNextManeuverPreview(value) } }
    fun setPowerSaveMode(value: PowerSaveMode) { viewModelScope.launch { prefs.setPowerSaveMode(value) } }

    private val voice = combine(prefs.voiceEnabled, prefs.voiceVolume, prefs.speedAlertToleranceKmh, prefs.speedAlertSound) { e, v, t, s -> VoiceSettings(e, v, t, s) }

    val uiState: StateFlow<SettingsUiState> = combine(vehicleRepo.profile, prefs.themeMode, config.config, voice, prefs.routePreferences, alerts) { values ->
        @Suppress("UNCHECKED_CAST")
        SettingsUiState(values[0] as VehicleProfile?, values[1] as ThemeMode, values[2] as ProviderConfig, values[3] as VoiceSettings, values[4] as RoutePreferences, values[5] as AlertSettings)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    /** [consumption] et [price] sont des saisies libres ("7,5", "1.89", ""). Prix vide = inconnu (aucun défaut inventé). */
    fun saveVehicle(type: VehicleType, fuel: FuelType, consumption: String, price: String, dimensions: VehicleDimensions = VehicleDimensions(), critAir: CritAir? = null) {
        val cons = consumption.toFrDouble() ?: return
        val pr = price.toFrDouble()?.takeIf { it > 0 }
        // Le gabarit n'est gardé que pour les véhicules lourds (il n'influence le routage que là).
        val dims = if (type.isHeavy || type == VehicleType.VAN) dimensions else VehicleDimensions()
        viewModelScope.launch { vehicleRepo.save(VehicleProfile(type, fuel, cons, pr, dims, critAir)) }
    }

    fun clearVehicle() { viewModelScope.launch { vehicleRepo.clear() } }
    fun setTheme(mode: ThemeMode) { viewModelScope.launch { prefs.setThemeMode(mode) } }
    /** Teinte du cockpit (personnalisation) ; VOLT = défaut (clé retirée). */
    val tint: StateFlow<String?> = prefs.cockpitTint.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun setTint(name: String?) { viewModelScope.launch { prefs.setCockpitTint(name) } }
    fun clearHistory() { viewModelScope.launch { recents.clear() } }
    fun clearFavorites() { viewModelScope.launch { favorites.clear() } }

    // ── Voix et sons, alertes de vitesse ──
    fun setVoiceEnabled(enabled: Boolean) { viewModelScope.launch { prefs.setVoiceEnabled(enabled) } }
    fun setVoiceVolume(percent: Int) { viewModelScope.launch { prefs.setVoiceVolume(percent) } }
    fun setOverSpeedSound(enabled: Boolean) { viewModelScope.launch { prefs.setSpeedAlertSound(enabled) } }
    fun setSpeedTolerance(kmh: Int) {
        if (kmh !in GuidanceDefaults.ALLOWED_TOLERANCES_KMH) return
        viewModelScope.launch { prefs.setSpeedAlertToleranceKmh(kmh) }
    }

    /**
     * Prononce [phrase] au volume enregistré, même si la voix du guidage est désactivée (test explicite). E1 : sur le canal de l'assistant,
     * en priorité basse — la sourdine du guidage ne la coupe pas, une annonce du guidage la préempte (essai de l'arbitrage sur appareil).
     */
    fun testVoice(phrase: String) {
        viewModelScope.launch {
            speech.setVolume(prefs.voiceVolume.first())
            speech.speak(phrase, flush = true, priority = SpeechPriority.LOW, channel = VoiceChannel.ASSISTANT)
        }
    }

    // ── Alertes (zones de vigilance, pluie) ──
    fun setVigilanceEnabled(value: Boolean) { viewModelScope.launch { prefs.setVigilanceEnabled(value) } }
    fun setVigilanceSound(value: Boolean) { viewModelScope.launch { prefs.setVigilanceSound(value) } }
    /** E2 « Bâtiments 3D » : la vue au départ, qui suivait l'ancien réglage tant qu'elle n'était pas choisie, est d'abord figée (écart 8). */
    /** Voix « moins bavarde ». */
    val voiceBrief: StateFlow<Boolean> = prefs.voiceBrief.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    fun setVoiceBrief(value: Boolean) { viewModelScope.launch { prefs.setVoiceBrief(value) } }
    /** « Moment des annonces » : lu en direct par le guidage. */
    val announcementTiming: StateFlow<fr.roadly.core.data.repository.AnnouncementTiming> =
        prefs.announcementTiming.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), fr.roadly.core.data.repository.AnnouncementTiming.NORMAL)
    fun setAnnouncementTiming(value: fr.roadly.core.data.repository.AnnouncementTiming) { viewModelScope.launch { prefs.setAnnouncementTiming(value) } }

    /** Fond de carte en photos aériennes IGN. */
    val mapAerial: StateFlow<Boolean> = prefs.mapAerial.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    fun setMapAerial(value: Boolean) { viewModelScope.launch { prefs.setMapAerial(value) } }

    val fordCompact = prefs.fordCompact
    val garage = prefs.garage
    fun saveGarage(value: Garage) { viewModelScope.launch { prefs.setGarage(value) } }
    val suvMarker = prefs.suvMarker
    val carForecast = prefs.carForecast
    fun enableCarForecast(value: Boolean) { viewModelScope.launch { prefs.setCarForecast(value) } }
    val terrain = prefs.terrainEnabled
    fun enableTerrain(value: Boolean) { viewModelScope.launch { prefs.setTerrainEnabled(value) } }
    val clusterProfile = prefs.clusterProfile
    fun profile(index: Int) { viewModelScope.launch { prefs.setClusterProfile(index) } }
    fun suv(value: Boolean) { viewModelScope.launch { prefs.setSuvMarker(value) } }
    val phonePalette = prefs.drivePalette(false)
    val carPalette = prefs.drivePalette(true)
    fun setPalette(car: Boolean, value: DrivePalette) { viewModelScope.launch { prefs.setDrivePalette(car, value) } }
    fun setMap3d(value: Boolean) {
        viewModelScope.launch {
            prefs.setDefaultCameraMode(prefs.defaultCameraMode.first())
            prefs.setMap3dEnabled(value)
        }
    }
    fun setMapDetail(value: MapDetail) { viewModelScope.launch { prefs.setMapDetail(value) } }
    fun setRainLowersLimit(value: Boolean) { viewModelScope.launch { prefs.setRainLowersLimit(value) } }
    /** Protection anti-pluie de l'écran de guidage. */
    val rainScreenLock: StateFlow<Boolean> = prefs.rainScreenLock.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    fun setRainScreenLock(value: Boolean) { viewModelScope.launch { prefs.setRainScreenLock(value) } }
    fun refreshVigilance() {
        if (_vigilanceRefresh.value == RefreshState.Loading) return
        viewModelScope.launch {
            _vigilanceRefresh.value = RefreshState.Loading
            _vigilanceRefresh.value = when (val r = vigilanceRepo.refresh()) {
                is Outcome.Success -> RefreshState.Done(r.value)
                is Outcome.Failure -> RefreshState.Failed(r.error)
            }
        }
    }

    // ── Préférences d'itinéraire ──
    fun setAvoidTolls(value: Boolean) = updateRoutePreferences { it.copy(avoidTolls = value) }
    fun setAvoidHighways(value: Boolean) = updateRoutePreferences { it.copy(avoidHighways = value) }
    fun setAvoidFerries(value: Boolean) = updateRoutePreferences { it.copy(avoidFerries = value) }
    fun setAvoidTunnels(value: Boolean) = updateRoutePreferences { it.copy(avoidTunnels = value) }
    fun setAvoidUnpaved(value: Boolean) = updateRoutePreferences { it.copy(avoidUnpaved = value) }

    private fun updateRoutePreferences(change: (RoutePreferences) -> RoutePreferences) {
        viewModelScope.launch { prefs.setRoutePreferences(change(prefs.routePreferences.first())) }
    }

    private val _providerError = MutableStateFlow<String?>(null)
    /** URL fautive du dernier enregistrement refusé (null si tout va bien) ; l'écran la formate en « URL invalide : … ». */
    val providerError: StateFlow<String?> = _providerError.asStateFlow()

    fun saveProviders(cfg: ProviderConfig) {
        viewModelScope.launch {
            val clean = runCatching { cfg.normalized() }.onFailure { _providerError.value = it.message ?: "?" }.getOrNull() ?: return@launch
            config.override(clean)
            _providerError.value = null
        }
    }
    fun resetProviders() { viewModelScope.launch { config.reset(); _providerError.value = null } }

    private fun String.toFrDouble(): Double? = trim().replace(',', '.').toDoubleOrNull()
}
