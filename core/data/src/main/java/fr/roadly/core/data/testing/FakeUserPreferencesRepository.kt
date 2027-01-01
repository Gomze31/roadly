package fr.roadly.core.data.testing

import fr.roadly.core.model.Garage
import fr.roadly.core.data.repository.DrivePalette
import fr.roadly.core.data.repository.GuidanceDefaults
import fr.roadly.core.data.repository.LastGuidance
import fr.roadly.core.data.repository.ThemeMode
import fr.roadly.core.data.repository.UserPreferencesRepository
import fr.roadly.core.model.CameraMode3D
import fr.roadly.core.model.MapDetail
import fr.roadly.core.model.PitchPreset
import fr.roadly.core.model.PowerSaveMode
import fr.roadly.core.model.RoutePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine

/** Double de test en mémoire, mêmes règles de bornage que l'implémentation DataStore. */
class FakeUserPreferencesRepository : UserPreferencesRepository {
    val theme = MutableStateFlow(ThemeMode.AUTO_SOLAR)
    val rationaleSeen = MutableStateFlow(false)
    val deniedForever = MutableStateFlow(false)
    val route = MutableStateFlow(RoutePreferences())
    val voice = MutableStateFlow(GuidanceDefaults.VOICE_ENABLED)
    val volume = MutableStateFlow(GuidanceDefaults.VOICE_VOLUME)
    val tolerance = MutableStateFlow(GuidanceDefaults.SPEED_TOLERANCE_KMH)
    val sound = MutableStateFlow(GuidanceDefaults.SPEED_ALERT_SOUND)

    override val themeMode: Flow<ThemeMode> = theme
    override suspend fun setThemeMode(mode: ThemeMode) { theme.value = mode }
    override val locationRationaleSeen: Flow<Boolean> = rationaleSeen
    override suspend fun setLocationRationaleSeen() { rationaleSeen.value = true }
    override val locationDeniedForever: Flow<Boolean> = deniedForever
    override suspend fun setLocationDeniedForever(value: Boolean) { deniedForever.value = value }
    override val routePreferences: Flow<RoutePreferences> = route
    override suspend fun setRoutePreferences(value: RoutePreferences) { route.value = value }
    override val voiceEnabled: Flow<Boolean> = voice
    override suspend fun setVoiceEnabled(value: Boolean) { voice.value = value }
    override val voiceVolume: Flow<Int> = volume
    override suspend fun setVoiceVolume(value: Int) { volume.value = value.coerceIn(0, 100) }
    override val speedAlertToleranceKmh: Flow<Int> = tolerance
    override suspend fun setSpeedAlertToleranceKmh(value: Int) { if (value in GuidanceDefaults.ALLOWED_TOLERANCES_KMH) tolerance.value = value }
    override val speedAlertSound: Flow<Boolean> = sound
    override suspend fun setSpeedAlertSound(value: Boolean) { sound.value = value }
    val vigilance = MutableStateFlow(GuidanceDefaults.VIGILANCE_ENABLED)
    val vigilanceBeep = MutableStateFlow(GuidanceDefaults.VIGILANCE_SOUND)
    val rainLimit = MutableStateFlow(GuidanceDefaults.RAIN_LOWERS_LIMIT)
    override val vigilanceEnabled: Flow<Boolean> = vigilance
    override suspend fun setVigilanceEnabled(value: Boolean) { vigilance.value = value }
    override val vigilanceSound: Flow<Boolean> = vigilanceBeep
    override suspend fun setVigilanceSound(value: Boolean) { vigilanceBeep.value = value }
    override val rainLowersLimit: Flow<Boolean> = rainLimit
    override suspend fun setRainLowersLimit(value: Boolean) { rainLimit.value = value }
    val probationary = MutableStateFlow(false)
    override val probationaryLicence: Flow<Boolean> = probationary
    override suspend fun setProbationaryLicence(value: Boolean) { probationary.value = value }
    val immediate = MutableStateFlow(false)
    override val immediateDeparture: Flow<Boolean> = immediate
    override suspend fun setImmediateDeparture(value: Boolean) { immediate.value = value }
    val shortest = MutableStateFlow(false)
    override val preferShortestRoute: Flow<Boolean> = shortest
    override suspend fun setPreferShortestRoute(value: Boolean) { shortest.value = value }
    val roadHazards = MutableStateFlow(true)
    override val roadHazardVoice: kotlinx.coroutines.flow.Flow<Boolean> = roadHazards
    override suspend fun setRoadHazardVoice(value: Boolean) { roadHazards.value = value }
    val evBattery = MutableStateFlow<Double?>(null)
    override val evBatteryKwh: kotlinx.coroutines.flow.Flow<Double?> = evBattery
    override suspend fun setEvBatteryKwh(value: Double?) { evBattery.value = value }
    val evCharge = MutableStateFlow<Int?>(null)
    override val evChargePct: kotlinx.coroutines.flow.Flow<Int?> = evCharge
    override suspend fun setEvChargePct(value: Int?) { evCharge.value = value }
    val brief = MutableStateFlow(false)
    override val voiceBrief: kotlinx.coroutines.flow.Flow<Boolean> = brief
    override suspend fun setVoiceBrief(value: Boolean) { brief.value = value }
    val timing = MutableStateFlow(fr.roadly.core.data.repository.AnnouncementTiming.NORMAL)
    override val announcementTiming: kotlinx.coroutines.flow.Flow<fr.roadly.core.data.repository.AnnouncementTiming> = timing
    override suspend fun setAnnouncementTiming(value: fr.roadly.core.data.repository.AnnouncementTiming) { timing.value = value }
    val mode = MutableStateFlow(fr.roadly.core.data.repository.AnnouncementMode.ALL)
    override val announcementMode: Flow<fr.roadly.core.data.repository.AnnouncementMode> = mode
    override suspend fun setAnnouncementMode(value: fr.roadly.core.data.repository.AnnouncementMode) { mode.value = value }
    val aerial = MutableStateFlow(false)
    override val mapAerial: kotlinx.coroutines.flow.Flow<Boolean> = aerial
    override suspend fun setMapAerial(value: Boolean) { aerial.value = value }
    val stationsOnMap = kotlinx.coroutines.flow.MutableStateFlow(false)
    override val mapStations: kotlinx.coroutines.flow.Flow<Boolean> = stationsOnMap
    override suspend fun setMapStations(value: Boolean) { stationsOnMap.value = value }
    private val sequenceMode = MutableStateFlow(false)
    private val arrow = MutableStateFlow(false)
    override val minimalCluster = MutableStateFlow(false)
    override suspend fun setClusterProfile(profile: Int) {
        sequenceMode.value = profile == 4
        arrow.value = profile == 3
        minimalCluster.value = profile == 2
        fordCompact.value = profile == 1
    }
    override val fordCompact = MutableStateFlow(false)
    override val clusterProfile = kotlinx.coroutines.flow.combine(fordCompact, minimalCluster, arrow, sequenceMode) { ford, legacy, icon, sequence ->
        if (sequence) 4 else if (icon) 3 else if (legacy) 2 else if (ford) 1 else 0
    }
    override suspend fun setFordCompact(value: Boolean) { fordCompact.value = value }
    override val garage = MutableStateFlow(Garage())
    override suspend fun setGarage(value: Garage) { garage.value = value }
    override val suvMarker = MutableStateFlow(false)
    override suspend fun setSuvMarker(value: Boolean) { suvMarker.value = value }
    override val junctionFocus = MutableStateFlow(false)
    override suspend fun setJunctionFocus(value: Boolean) { junctionFocus.value = value }
    private val palettes = List(2) { MutableStateFlow(DrivePalette.DEFAULT) }
    override fun drivePalette(car: Boolean) = palettes[if (car) 1 else 0]
    override suspend fun setDrivePalette(car: Boolean, value: DrivePalette) { drivePalette(car).value = value }
    override val carForecast = MutableStateFlow(false)
    override suspend fun setCarForecast(value: Boolean) { carForecast.value = value }
    override val terrainEnabled = MutableStateFlow(false)
    override suspend fun setTerrainEnabled(value: Boolean) { terrainEnabled.value = value }
    val map3d = MutableStateFlow(GuidanceDefaults.MAP_3D)
    override val map3dEnabled: Flow<Boolean> = map3d
    override suspend fun setMap3dEnabled(value: Boolean) { map3d.value = value }
    val junction3d = MutableStateFlow(GuidanceDefaults.JUNCTION_3D)
    override val junction3dEnabled: Flow<Boolean> = junction3d
    override suspend fun setJunction3dEnabled(value: Boolean) { junction3d.value = value }
    val simulate = MutableStateFlow(false)
    override val simulateDrive: Flow<Boolean> = simulate
    override suspend fun setSimulateDrive(value: Boolean) { simulate.value = value }
    val detail = MutableStateFlow(GuidanceDefaults.MAP_DETAIL)
    override val mapDetail: Flow<MapDetail> = detail
    override suspend fun setMapDetail(value: MapDetail) { detail.value = value }
    /** E2 : vue au départ choisie ; null = jamais choisie (elle suit alors [map3d], comme l'implémentation DataStore). */
    val cameraDefault = MutableStateFlow<CameraMode3D?>(null)
    override val defaultCameraMode: Flow<CameraMode3D> = combine(cameraDefault, map3d) { chosen, on -> chosen ?: CameraMode3D.default(on) }
    override suspend fun setDefaultCameraMode(value: CameraMode3D) { cameraDefault.value = value }
    val zoom = MutableStateFlow(GuidanceDefaults.ZOOM_OFFSET)
    override val zoomOffset: Flow<Int> = zoom
    override suspend fun setZoomOffset(value: Int) { if (value in GuidanceDefaults.ALLOWED_ZOOM_OFFSETS) zoom.value = value }
    val pitch = MutableStateFlow(GuidanceDefaults.PITCH_PRESET)
    override val pitchPreset: Flow<PitchPreset> = pitch
    override suspend fun setPitchPreset(value: PitchPreset) { pitch.value = value }
    val rotate = MutableStateFlow(GuidanceDefaults.AUTO_ROTATE)
    override val autoRotate: Flow<Boolean> = rotate
    override suspend fun setAutoRotate(value: Boolean) { rotate.value = value }
    val thenPreview = MutableStateFlow(GuidanceDefaults.SHOW_NEXT_MANEUVER)
    override val showNextManeuverPreview: Flow<Boolean> = thenPreview
    override suspend fun setShowNextManeuverPreview(value: Boolean) { thenPreview.value = value }
    val powerSave = MutableStateFlow(GuidanceDefaults.POWER_SAVE)
    override val powerSaveMode: Flow<PowerSaveMode> = powerSave
    override suspend fun setPowerSaveMode(value: PowerSaveMode) { powerSave.value = value }
    val tint = MutableStateFlow<String?>(null)
    override val cockpitTint: Flow<String?> = tint
    override suspend fun setCockpitTint(name: String?) { tint.value = name }
    val last = MutableStateFlow<LastGuidance?>(null)
    override val lastGuidance: Flow<LastGuidance?> = last
    override suspend fun setLastGuidance(value: LastGuidance?) { last.value = value }
    val onboarding = MutableStateFlow(false)
    override val onboardingDone: Flow<Boolean> = onboarding
    override suspend fun setOnboardingDone(value: Boolean) { onboarding.value = value }
    val zfe = MutableStateFlow(true)
    override val zfeEnabled: Flow<Boolean> = zfe
    override suspend fun setZfeEnabled(value: Boolean) { zfe.value = value }
    val limitDrop = MutableStateFlow(true)
    override val limitDropVoice: Flow<Boolean> = limitDrop
    override suspend fun setLimitDropVoice(value: Boolean) { limitDrop.value = value }
}
