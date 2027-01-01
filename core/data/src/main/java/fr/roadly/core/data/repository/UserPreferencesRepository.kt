package fr.roadly.core.data.repository

import fr.roadly.core.model.Garage
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import fr.roadly.core.model.CameraMode3D
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.MapDetail
import fr.roadly.core.model.PitchPreset
import fr.roadly.core.model.PowerSaveMode
import fr.roadly.core.model.RoutePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

enum class DrivePalette(val label: String, val day: String, val night: String, val shadow: String, val buildings: String) {
    DEFAULT("Roadly", "#0058CA", "#55F2CE", "#073654", "#203552"),
    CRYSTAL("Crystal Day", "#0046C2", "#99E9FF", "#062345", "#284662"),
    MIDNIGHT("Midnight", "#0744CD", "#41CFFF", "#031840", "#101E38"),
    ARCTIC("Arctic", "#006E96", "#CBF4FF", "#123554", "#334963"),
    SOLAR("Solar", "#A63800", "#FFB352", "#532613", "#473023"),
    TITANIUM("Titanium", "#334DA0", "#BDD8FF", "#142748", "#283647"),
    AURORA("Aurora", "#007354", "#66FFC2", "#073F40", "#173842"),
    CARBON("Carbon", "#B53F00", "#FFAA57", "#382317", "#31333B");
    val vehicleColor: Int get() = when (this) {
        DEFAULT -> 0xff2289ea
        CRYSTAL -> 0xffc7ecff
        MIDNIGHT -> 0xff435dbf
        ARCTIC -> 0xffc7e4f6
        SOLAR -> 0xffe8740a
        TITANIUM -> 0xff7188ae
        AURORA -> 0xff0ca88b
        CARBON -> 0xffe56922
    }.toInt()
}

enum class ThemeMode { SYSTEM, LIGHT, DARK, AUTO_SOLAR, AMOLED }

/** Valeurs par défaut et bornes des réglages de guidage (spec Phase 2 §2 et §6). */
object GuidanceDefaults {
    const val VOICE_ENABLED = true
    const val VOICE_VOLUME = 100
    const val SPEED_TOLERANCE_KMH = 5
    /** L'alerte sonore de dépassement est une option : désactivée par défaut. */
    const val SPEED_ALERT_SOUND = false
    /** Pas de 1 km/h jusqu'à 5 ; 10 reste accepté (ancien choix, toujours proposé). */
    val ALLOWED_TOLERANCES_KMH = listOf(0, 1, 2, 3, 4, 5, 10)
    const val VIGILANCE_ENABLED = true
    const val VIGILANCE_SOUND = true
    const val RAIN_LOWERS_LIMIT = false
    /** E2 « Bâtiments 3D » (clé `map.3d`, ex-« Carte 3D en guidage ») : bâtiments extrudés en vue 3D. */
    const val MAP_3D = true
    /** Vue 3D des carrefours activée par défaut. */
    const val JUNCTION_3D = true
    /** Niveau de détail de la carte en guidage. */
    val MAP_DETAIL = MapDetail.NORMAL
    /** E2 : vue au départ du guidage ; sans choix enregistré, elle suit [MAP_3D] (migration). */
    val DEFAULT_CAMERA_MODE = CameraMode3D.FOLLOW_3D
    /** E2 : décalage de zoom du guidage, et valeurs admises (plus large, normal, plus proche). */
    const val ZOOM_OFFSET = 0
    val ALLOWED_ZOOM_OFFSETS = listOf(-1, 0, 1)
    /** E2 : inclinaison de croisière en 3D. */
    val PITCH_PRESET = PitchPreset.STANDARD
    /** E2 : carte orientée selon le cap ; non = nord en haut au départ. */
    const val AUTO_ROTATE = true
    /** E2 : ligne « puis … » sous le bandeau (D1). */
    const val SHOW_NEXT_MANEUVER = true
    /** E2 : économie d'énergie du guidage. */
    val POWER_SAVE = PowerSaveMode.AUTO
}

/** B6 : course de guidage en cours ou interrompue (mort du processus) — base du « Reprendre le guidage » de l'Étape E3. */
data class LastGuidance(val destination: GeoPoint, val destinationName: String?, val routeId: String, val startedAtEpochMs: Long)

interface UserPreferencesRepository {
    val themeMode: Flow<ThemeMode>
    suspend fun setThemeMode(mode: ThemeMode)
    val locationRationaleSeen: Flow<Boolean>
    suspend fun setLocationRationaleSeen()
    val locationDeniedForever: Flow<Boolean>
    suspend fun setLocationDeniedForever(value: Boolean)

    val routePreferences: Flow<RoutePreferences>
    suspend fun setRoutePreferences(value: RoutePreferences)
    val voiceEnabled: Flow<Boolean>
    suspend fun setVoiceEnabled(value: Boolean)
    /** Volume des annonces 0–100 (appliqué via `TextToSpeech.Engine.KEY_PARAM_VOLUME`). */
    val voiceVolume: Flow<Int>
    /** Borné à 0–100. */
    suspend fun setVoiceVolume(value: Int)
    val speedAlertToleranceKmh: Flow<Int>
    /** Seules 0, 5 et 10 km/h sont acceptées ; toute autre valeur est ignorée. */
    suspend fun setSpeedAlertToleranceKmh(value: Int)
    val speedAlertSound: Flow<Boolean>
    suspend fun setSpeedAlertSound(value: Boolean)

    /** Zones de vigilance (France) : annonces et affichage dans Horizon. */
    val vigilanceEnabled: Flow<Boolean>
    suspend fun setVigilanceEnabled(value: Boolean)
    /** Bip à l'entrée d'une zone de vigilance. */
    val vigilanceSound: Flow<Boolean>
    suspend fun setVigilanceSound(value: Boolean)
    /** Annonce vocale des baisses de limitation (« Limitation 70. »). */
    val limitDropVoice: Flow<Boolean> get() = kotlinx.coroutines.flow.flowOf(true)
    suspend fun setLimitDropVoice(value: Boolean) = Unit
    /** Rappel de pause après deux heures de conduite. */
    val breakReminder: Flow<Boolean> get() = kotlinx.coroutines.flow.flowOf(true)
    suspend fun setBreakReminder(value: Boolean) = Unit
    /** Annonce vocale des ralentisseurs (OSM) et des virages serrés sur le trajet. */
    val roadHazardVoice: Flow<Boolean> get() = kotlinx.coroutines.flow.flowOf(true)
    suspend fun setRoadHazardVoice(value: Boolean) = Unit
    /** Véhicule électrique : capacité utile de la batterie (kWh) et charge au départ (%), saisies par l'utilisateur ; null = inconnues. */
    val evBatteryKwh: Flow<Double?> get() = kotlinx.coroutines.flow.flowOf(null)
    suspend fun setEvBatteryKwh(value: Double?) = Unit
    val evChargePct: Flow<Int?> get() = kotlinx.coroutines.flow.flowOf(null)
    suspend fun setEvChargePct(value: Int?) = Unit
    /** Voix « moins bavarde » : ni annonce anticipée hors voies rapides, ni messages d'information (sécurité inchangée). */
    val voiceBrief: Flow<Boolean> get() = kotlinx.coroutines.flow.flowOf(false)
    suspend fun setVoiceBrief(value: Boolean) = Unit
    /** « Moment des annonces » : distances d'annonce des manœuvres avancées, normales ou retardées. */
    val announcementTiming: Flow<AnnouncementTiming> get() = kotlinx.coroutines.flow.flowOf(AnnouncementTiming.NORMAL)
    suspend fun setAnnouncementTiming(value: AnnouncementTiming) = Unit
    /** Ce que la voix annonce quand elle est activée : tout, les dangers seulement, ou des bips sans voix. */
    val announcementMode: Flow<AnnouncementMode> get() = kotlinx.coroutines.flow.flowOf(AnnouncementMode.ALL)
    suspend fun setAnnouncementMode(value: AnnouncementMode) = Unit
    /** Fond de carte en photos aériennes de l'IGN (sinon le plan). */
    val mapAerial: Flow<Boolean> get() = kotlinx.coroutines.flow.flowOf(false)
    suspend fun setMapAerial(value: Boolean) = Unit
    /** Stations-service et leur prix affichés sur la carte de l'accueil. */
    val mapStations: Flow<Boolean> get() = kotlinx.coroutines.flow.flowOf(false)
    suspend fun setMapStations(value: Boolean) = Unit
    /** Limitation abaissée par temps de pluie (R413-2) quand une limitation est connue. */
    val rainLowersLimit: Flow<Boolean>
    suspend fun setRainLowersLimit(value: Boolean)
    /** Protection anti-pluie : l'écran de guidage ignore les touches quand il pleut et qu'on roule. */
    val rainScreenLock: Flow<Boolean> get() = kotlinx.coroutines.flow.flowOf(false)
    suspend fun setRainScreenLock(value: Boolean) = Unit
    /** « Partir sans choisir l'itinéraire » : le guidage démarre sur l'itinéraire recommandé, sauf avertissement à lire. */
    val immediateDeparture: Flow<Boolean> get() = kotlinx.coroutines.flow.flowOf(false)
    suspend fun setImmediateDeparture(value: Boolean) = Unit
    /** Itinéraire présenté d'abord sur l'écran de choix, et suivi par le départ immédiat : le plus rapide ou le plus court. */
    val preferShortestRoute: Flow<Boolean> get() = kotlinx.coroutines.flow.flowOf(false)
    suspend fun setPreferShortestRoute(value: Boolean) = Unit
    /** Permis probatoire (R413-5) : 110 au lieu de 130, 100 au lieu de 110, 80 au lieu de 90, par tous les temps. */
    val probationaryLicence: Flow<Boolean> get() = kotlinx.coroutines.flow.flowOf(false)
    suspend fun setProbationaryLicence(value: Boolean) = Unit
    /** E2 « Bâtiments 3D » (ex-« Carte 3D en guidage ») : bâtiments extrudés en vue 3D. */
    val clusterProfile: Flow<Int>
    val minimalCluster: Flow<Boolean>
    suspend fun setClusterProfile(profile: Int)
    val fordCompact: Flow<Boolean>
    suspend fun setFordCompact(value: Boolean)
    val garage: Flow<Garage>
    suspend fun setGarage(value: Garage)
    val suvMarker: Flow<Boolean>
    suspend fun setSuvMarker(value: Boolean)
    val junctionFocus: Flow<Boolean>
    suspend fun setJunctionFocus(value: Boolean)
    fun drivePalette(car: Boolean): Flow<DrivePalette>
    suspend fun setDrivePalette(car: Boolean, value: DrivePalette)
    val carForecast: Flow<Boolean>
    suspend fun setCarForecast(value: Boolean)
    val terrainEnabled: Flow<Boolean>
    suspend fun setTerrainEnabled(value: Boolean)
    val map3dEnabled: Flow<Boolean>
    suspend fun setMap3dEnabled(value: Boolean)
    /** Vue 3D des carrefours (sorties, bifurcations, ronds-points) pendant le guidage. */
    val junction3dEnabled: Flow<Boolean> get() = kotlinx.coroutines.flow.flowOf(GuidanceDefaults.JUNCTION_3D)
    suspend fun setJunction3dEnabled(value: Boolean) = Unit
    /** Outil de test : au départ d'un guidage, les positions viennent d'un trajet simulé ou d'une trace rejouée, pas du GPS. */
    val simulateDrive: Flow<Boolean> get() = kotlinx.coroutines.flow.flowOf(false)
    suspend fun setSimulateDrive(value: Boolean) = Unit
    /** Vitesse du rejeu (1 = temps réel). */
    val simulationSpeed: Flow<Int> get() = kotlinx.coroutines.flow.flowOf(1)
    suspend fun setSimulationSpeed(value: Int) = Unit
    /** C2 : niveau de détail de la carte en guidage (REDUCED : sans points d'intérêt ni noms des petites rues). */
    val mapDetail: Flow<MapDetail>
    suspend fun setMapDetail(value: MapDetail)
    /** E2 : vue au départ du guidage (3D / 2D) ; tant qu'elle n'a pas été choisie, elle suit [map3dEnabled] (migration de l'ancien réglage). */
    val defaultCameraMode: Flow<CameraMode3D>
    suspend fun setDefaultCameraMode(value: CameraMode3D)
    /** E2 : décalage de zoom du guidage ; seules −1, 0 et +1 sont acceptées, toute autre valeur est ignorée. */
    val zoomOffset: Flow<Int>
    suspend fun setZoomOffset(value: Int)
    /** E2 : inclinaison de croisière en 3D. */
    val pitchPreset: Flow<PitchPreset>
    suspend fun setPitchPreset(value: PitchPreset)
    /** E2 : rotation automatique (cap en haut) ; non = nord en haut au départ. */
    val autoRotate: Flow<Boolean>
    suspend fun setAutoRotate(value: Boolean)
    /** E2 : ligne « puis … » de la manœuvre d'après sous le bandeau. */
    val showNextManeuverPreview: Flow<Boolean>
    suspend fun setShowNextManeuverPreview(value: Boolean)
    /** E2 : économie d'énergie du guidage (AUTO = économiseur d'Android). */
    val powerSaveMode: Flow<PowerSaveMode>
    suspend fun setPowerSaveMode(value: PowerSaveMode)
    /** Teinte du cockpit (nom de `CockpitTint`) ; null = azur par défaut. */
    val cockpitTint: Flow<String?>
    suspend fun setCockpitTint(name: String?)
    /** B6 : course en cours, mémorisée au démarrage du guidage ; null après un arrêt ou une arrivée. */
    val lastGuidance: Flow<LastGuidance?>
    suspend fun setLastGuidance(value: LastGuidance?)
    /** Accueil du premier lancement (7 étapes) terminé ou ignoré. */
    val onboardingDone: Flow<Boolean> get() = kotlinx.coroutines.flow.flowOf(true)
    suspend fun setOnboardingDone(value: Boolean) = Unit
    /** Zones à faibles émissions : frontière sur la carte et alerte sur l'itinéraire selon la vignette Crit'Air. */
    val zfeEnabled: Flow<Boolean> get() = kotlinx.coroutines.flow.flowOf(true)
    suspend fun setZfeEnabled(value: Boolean) = Unit
}

@Singleton
class DataStoreUserPreferencesRepository @Inject constructor(private val store: DataStore<Preferences>) : UserPreferencesRepository {
    private val kTheme = stringPreferencesKey("theme.mode")
    private val kRationale = booleanPreferencesKey("location.rationale.seen")
    private val kDeniedForever = booleanPreferencesKey("location.denied.forever")
    private val kAvoidTolls = booleanPreferencesKey("route.avoid.tolls")
    private val kAvoidHighways = booleanPreferencesKey("route.avoid.highways")
    private val kAvoidFerries = booleanPreferencesKey("route.avoid.ferries")
    private val kAvoidTunnels = booleanPreferencesKey("route.avoid.tunnels")
    private val kAvoidUnpaved = booleanPreferencesKey("route.avoid.unpaved")
    private val kVoiceEnabled = booleanPreferencesKey("voice.enabled")
    private val kVoiceVolume = intPreferencesKey("voice.volume")
    private val kTolerance = intPreferencesKey("speed.alert.tolerance")
    private val kSpeedSound = booleanPreferencesKey("speed.alert.sound")
    private val kVigilance = booleanPreferencesKey("vigilance.enabled")
    private val kVigilanceSound = booleanPreferencesKey("vigilance.sound")
    private val kLimitDropVoice = booleanPreferencesKey("coach.limit.drop.voice")
    private val kBreakReminder = booleanPreferencesKey("coach.break.reminder")
    private val kRoadHazardVoice = booleanPreferencesKey("coach.road.hazard.voice")
    private val kMapAerial = booleanPreferencesKey("map.aerial")
    private val kMapStations = booleanPreferencesKey("map.stations")
    private val kVoiceBrief = booleanPreferencesKey("voice.brief")
    private val kAnnouncementTiming = stringPreferencesKey("voice.announcement.timing")
    private val kAnnouncementMode = stringPreferencesKey("voice.announcement.mode")
    private val kEvBattery = androidx.datastore.preferences.core.doublePreferencesKey("ev.battery.kwh")
    private val kEvCharge = androidx.datastore.preferences.core.intPreferencesKey("ev.charge.pct")
    private val kRainLimit = booleanPreferencesKey("rain.lowers.limit")
    private val kRainScreenLock = booleanPreferencesKey("rain.screen.lock")
    private val kProbationary = booleanPreferencesKey("licence.probationary")
    private val kImmediateDeparture = booleanPreferencesKey("route.immediate.departure")
    private val kPreferShortest = booleanPreferencesKey("route.prefer.shortest")
    private val kFord = booleanPreferencesKey("car.fordCompact")
    private val kGarage = stringPreferencesKey("garage.style")
    override val garage = store.data.map { Garage.decode(it[kGarage]) }
    override suspend fun setGarage(value: Garage) { store.edit { it[kGarage] = value.encode() } }
    private val kSuv = booleanPreferencesKey("map.suvMarker")
    private val kMinimal = booleanPreferencesKey("car.cluster.minimal")
    private val kSequence = booleanPreferencesKey("car.cluster.sequence")
    private val kArrow = booleanPreferencesKey("car.cluster.arrow")
    override val clusterProfile = store.data.map {
        when {
            it[kSequence] == true -> 4
            it[kArrow] == true -> 3
            it[kMinimal] == true -> 2
            it[kFord] == true -> 1
            else -> 0
        }
    }
    override val minimalCluster = store.data.map { it[kMinimal] == true }
    override suspend fun setClusterProfile(profile: Int) {
        require(profile in 0..4)
        store.edit { it[kFord] = profile == 1; it[kMinimal] = profile == 2; it[kArrow] = profile == 3; it[kSequence] = profile == 4 }
    }
    override val fordCompact = store.data.map { it[kFord] == true }
    override suspend fun setFordCompact(value: Boolean) = setClusterProfile(if (value) 1 else 0)
    override val suvMarker = store.data.map { it[kSuv] == true }
    override suspend fun setSuvMarker(value: Boolean) { store.edit { it[kSuv] = value } }
    private fun paletteKey(car: Boolean) = stringPreferencesKey(if (car) "map.car.palette" else "map.phone.palette")
    override fun drivePalette(car: Boolean) = store.data.map { p ->
        DrivePalette.entries.find { it.name == p[paletteKey(car)] } ?: DrivePalette.DEFAULT
    }
    override suspend fun setDrivePalette(car: Boolean, value: DrivePalette) {
        store.edit { it[paletteKey(car)] = value.name }
    }
    private val kForecast = booleanPreferencesKey("car.forecast.optIn")
    override val carForecast = store.data.map { it[kForecast] == true }
    override suspend fun setCarForecast(value: Boolean) { store.edit { it[kForecast] = value } }
    private val kTerrain = booleanPreferencesKey("map.terrain.optIn")
    override val terrainEnabled = store.data.map { it[kTerrain] == true }
    override suspend fun setTerrainEnabled(value: Boolean) { store.edit { it[kTerrain] = value } }
    private val kMap3d = booleanPreferencesKey("map.3d")
    private val kJunction3d = booleanPreferencesKey("map.junction3d")
    private val kSimulateDrive = booleanPreferencesKey("test.simulateDrive")
    private val kSimulationSpeed = androidx.datastore.preferences.core.intPreferencesKey("test.simulationSpeed")
    private val kMapDetail = stringPreferencesKey("map.detail")
    private val kTint = stringPreferencesKey("cockpit.tint")
    private val kCameraDefault = stringPreferencesKey("map.camera.default")
    private val kZoomOffset = intPreferencesKey("map.zoom.offset")
    private val kPitch = stringPreferencesKey("map.pitch")
    private val kAutoRotate = booleanPreferencesKey("map.auto.rotate")
    private val kFocus = booleanPreferencesKey("guidance.junction.focus")
    override val junctionFocus: Flow<Boolean> = store.data.map { it[kFocus] ?: false }
    override suspend fun setJunctionFocus(value: Boolean) { store.edit { it[kFocus] = value } }
    private val kThenPreview = booleanPreferencesKey("guidance.then.preview")
    private val kPowerSave = stringPreferencesKey("power.save.mode")
    private val kLastLat = doublePreferencesKey("guidance.last.lat")
    private val kLastLon = doublePreferencesKey("guidance.last.lon")
    private val kLastName = stringPreferencesKey("guidance.last.name")
    private val kLastRoute = stringPreferencesKey("guidance.last.route")
    private val kLastAt = longPreferencesKey("guidance.last.at")
    private val kOnboarding = booleanPreferencesKey("onboarding.done")
    private val kZfe = booleanPreferencesKey("zfe.enabled")

    override val themeMode: Flow<ThemeMode> = store.data.map { p -> p[kTheme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.AUTO_SOLAR }
    override suspend fun setThemeMode(mode: ThemeMode) { store.edit { it[kTheme] = mode.name } }
    override val locationRationaleSeen: Flow<Boolean> = store.data.map { it[kRationale] ?: false }
    override suspend fun setLocationRationaleSeen() { store.edit { it[kRationale] = true } }
    override val locationDeniedForever: Flow<Boolean> = store.data.map { it[kDeniedForever] ?: false }
    override suspend fun setLocationDeniedForever(value: Boolean) { store.edit { it[kDeniedForever] = value } }

    override val routePreferences: Flow<RoutePreferences> = store.data.map { p ->
        RoutePreferences(avoidTolls = p[kAvoidTolls] ?: false, avoidHighways = p[kAvoidHighways] ?: false, avoidFerries = p[kAvoidFerries] ?: false, avoidTunnels = p[kAvoidTunnels] ?: false, avoidUnpaved = p[kAvoidUnpaved] ?: false)
    }
    override suspend fun setRoutePreferences(value: RoutePreferences) {
        store.edit { it[kAvoidTolls] = value.avoidTolls; it[kAvoidHighways] = value.avoidHighways; it[kAvoidFerries] = value.avoidFerries; it[kAvoidTunnels] = value.avoidTunnels; it[kAvoidUnpaved] = value.avoidUnpaved }
    }
    override val voiceEnabled: Flow<Boolean> = store.data.map { it[kVoiceEnabled] ?: GuidanceDefaults.VOICE_ENABLED }
    override suspend fun setVoiceEnabled(value: Boolean) { store.edit { it[kVoiceEnabled] = value } }
    override val voiceVolume: Flow<Int> = store.data.map { (it[kVoiceVolume] ?: GuidanceDefaults.VOICE_VOLUME).coerceIn(0, 100) }
    override suspend fun setVoiceVolume(value: Int) { store.edit { it[kVoiceVolume] = value.coerceIn(0, 100) } }
    override val speedAlertToleranceKmh: Flow<Int> = store.data.map { p ->
        p[kTolerance]?.takeIf { it in GuidanceDefaults.ALLOWED_TOLERANCES_KMH } ?: GuidanceDefaults.SPEED_TOLERANCE_KMH
    }
    override suspend fun setSpeedAlertToleranceKmh(value: Int) {
        if (value !in GuidanceDefaults.ALLOWED_TOLERANCES_KMH) return
        store.edit { it[kTolerance] = value }
    }
    override val speedAlertSound: Flow<Boolean> = store.data.map { it[kSpeedSound] ?: GuidanceDefaults.SPEED_ALERT_SOUND }
    override suspend fun setSpeedAlertSound(value: Boolean) { store.edit { it[kSpeedSound] = value } }
    override val vigilanceEnabled: Flow<Boolean> = store.data.map { it[kVigilance] ?: GuidanceDefaults.VIGILANCE_ENABLED }
    override suspend fun setVigilanceEnabled(value: Boolean) { store.edit { it[kVigilance] = value } }
    override val vigilanceSound: Flow<Boolean> = store.data.map { it[kVigilanceSound] ?: GuidanceDefaults.VIGILANCE_SOUND }
    override suspend fun setVigilanceSound(value: Boolean) { store.edit { it[kVigilanceSound] = value } }
    override val limitDropVoice: Flow<Boolean> = store.data.map { it[kLimitDropVoice] ?: true }
    override suspend fun setLimitDropVoice(value: Boolean) { store.edit { it[kLimitDropVoice] = value } }
    override val breakReminder: Flow<Boolean> = store.data.map { it[kBreakReminder] ?: true }
    override suspend fun setBreakReminder(value: Boolean) { store.edit { it[kBreakReminder] = value } }
    override val roadHazardVoice: Flow<Boolean> = store.data.map { it[kRoadHazardVoice] ?: true }
    override suspend fun setRoadHazardVoice(value: Boolean) { store.edit { it[kRoadHazardVoice] = value } }
    override val voiceBrief: Flow<Boolean> = store.data.map { it[kVoiceBrief] ?: false }
    override suspend fun setVoiceBrief(value: Boolean) { store.edit { it[kVoiceBrief] = value } }
    override val announcementTiming: Flow<AnnouncementTiming> = store.data.map { AnnouncementTiming.fromKey(it[kAnnouncementTiming]) }
    override suspend fun setAnnouncementTiming(value: AnnouncementTiming) { store.edit { it[kAnnouncementTiming] = value.key } }
    override val announcementMode: Flow<AnnouncementMode> = store.data.map { AnnouncementMode.fromKey(it[kAnnouncementMode]) }
    override suspend fun setAnnouncementMode(value: AnnouncementMode) { store.edit { it[kAnnouncementMode] = value.key } }
    override val mapAerial: Flow<Boolean> = store.data.map { it[kMapAerial] ?: false }
    override suspend fun setMapAerial(value: Boolean) { store.edit { it[kMapAerial] = value } }
    override val mapStations: Flow<Boolean> = store.data.map { it[kMapStations] ?: false }
    override suspend fun setMapStations(value: Boolean) { store.edit { it[kMapStations] = value } }
    override val evBatteryKwh: Flow<Double?> = store.data.map { it[kEvBattery] }
    override suspend fun setEvBatteryKwh(value: Double?) { store.edit { if (value == null || value <= 0.0) it.remove(kEvBattery) else it[kEvBattery] = value } }
    override val evChargePct: Flow<Int?> = store.data.map { it[kEvCharge] }
    override suspend fun setEvChargePct(value: Int?) { store.edit { if (value == null) it.remove(kEvCharge) else it[kEvCharge] = value.coerceIn(0, 100) } }
    override val rainLowersLimit: Flow<Boolean> = store.data.map { it[kRainLimit] ?: GuidanceDefaults.RAIN_LOWERS_LIMIT }
    override suspend fun setRainLowersLimit(value: Boolean) { store.edit { it[kRainLimit] = value } }
    override val rainScreenLock: Flow<Boolean> = store.data.map { it[kRainScreenLock] ?: false }
    override suspend fun setRainScreenLock(value: Boolean) { store.edit { it[kRainScreenLock] = value } }
    override val probationaryLicence: Flow<Boolean> = store.data.map { it[kProbationary] ?: false }
    override suspend fun setProbationaryLicence(value: Boolean) { store.edit { it[kProbationary] = value } }
    override val immediateDeparture: Flow<Boolean> = store.data.map { it[kImmediateDeparture] ?: false }
    override suspend fun setImmediateDeparture(value: Boolean) { store.edit { it[kImmediateDeparture] = value } }
    override val preferShortestRoute: Flow<Boolean> = store.data.map { it[kPreferShortest] ?: false }
    override suspend fun setPreferShortestRoute(value: Boolean) { store.edit { it[kPreferShortest] = value } }
    override val map3dEnabled: Flow<Boolean> = store.data.map { it[kMap3d] ?: GuidanceDefaults.MAP_3D }
    override suspend fun setMap3dEnabled(value: Boolean) { store.edit { it[kMap3d] = value } }
    override val junction3dEnabled: Flow<Boolean> = store.data.map { it[kJunction3d] ?: GuidanceDefaults.JUNCTION_3D }
    override suspend fun setJunction3dEnabled(value: Boolean) { store.edit { it[kJunction3d] = value } }
    override val simulateDrive: Flow<Boolean> = store.data.map { it[kSimulateDrive] ?: false }
    override suspend fun setSimulateDrive(value: Boolean) { store.edit { it[kSimulateDrive] = value } }
    override val simulationSpeed: Flow<Int> = store.data.map { (it[kSimulationSpeed] ?: 1).coerceIn(1, 4) }
    override suspend fun setSimulationSpeed(value: Int) { store.edit { it[kSimulationSpeed] = value.coerceIn(1, 4) } }
    override val mapDetail: Flow<MapDetail> = store.data.map { p -> p[kMapDetail]?.let { runCatching { MapDetail.valueOf(it) }.getOrNull() } ?: GuidanceDefaults.MAP_DETAIL }
    override suspend fun setMapDetail(value: MapDetail) { store.edit { it[kMapDetail] = value.name } }
    override val defaultCameraMode: Flow<CameraMode3D> = store.data.map { p ->
        p[kCameraDefault]?.let { runCatching { CameraMode3D.valueOf(it) }.getOrNull() } ?: CameraMode3D.default(p[kMap3d] ?: GuidanceDefaults.MAP_3D)
    }
    override suspend fun setDefaultCameraMode(value: CameraMode3D) { store.edit { it[kCameraDefault] = value.name } }
    override val zoomOffset: Flow<Int> = store.data.map { p -> p[kZoomOffset]?.takeIf { it in GuidanceDefaults.ALLOWED_ZOOM_OFFSETS } ?: GuidanceDefaults.ZOOM_OFFSET }
    override suspend fun setZoomOffset(value: Int) {
        if (value !in GuidanceDefaults.ALLOWED_ZOOM_OFFSETS) return
        store.edit { it[kZoomOffset] = value }
    }
    override val pitchPreset: Flow<PitchPreset> = store.data.map { p -> p[kPitch]?.let { runCatching { PitchPreset.valueOf(it) }.getOrNull() } ?: GuidanceDefaults.PITCH_PRESET }
    override suspend fun setPitchPreset(value: PitchPreset) { store.edit { it[kPitch] = value.name } }
    override val autoRotate: Flow<Boolean> = store.data.map { it[kAutoRotate] ?: GuidanceDefaults.AUTO_ROTATE }
    override suspend fun setAutoRotate(value: Boolean) { store.edit { it[kAutoRotate] = value } }
    override val showNextManeuverPreview: Flow<Boolean> = store.data.map { it[kThenPreview] ?: GuidanceDefaults.SHOW_NEXT_MANEUVER }
    override suspend fun setShowNextManeuverPreview(value: Boolean) { store.edit { it[kThenPreview] = value } }
    override val powerSaveMode: Flow<PowerSaveMode> = store.data.map { p -> p[kPowerSave]?.let { runCatching { PowerSaveMode.valueOf(it) }.getOrNull() } ?: GuidanceDefaults.POWER_SAVE }
    override suspend fun setPowerSaveMode(value: PowerSaveMode) { store.edit { it[kPowerSave] = value.name } }
    override val cockpitTint: Flow<String?> = store.data.map { it[kTint] }
    override suspend fun setCockpitTint(name: String?) { store.edit { if (name == null) it.remove(kTint) else it[kTint] = name } }
    override val onboardingDone: Flow<Boolean> = store.data.map { it[kOnboarding] ?: false }
    override suspend fun setOnboardingDone(value: Boolean) { store.edit { it[kOnboarding] = value } }
    override val zfeEnabled: Flow<Boolean> = store.data.map { it[kZfe] ?: true }
    override suspend fun setZfeEnabled(value: Boolean) { store.edit { it[kZfe] = value } }
    override val lastGuidance: Flow<LastGuidance?> = store.data.map { p ->
        val lat = p[kLastLat]; val lon = p[kLastLon]; val routeId = p[kLastRoute]; val at = p[kLastAt]
        if (lat == null || lon == null || routeId == null || at == null) null else LastGuidance(GeoPoint(lat, lon), p[kLastName], routeId, at)
    }
    override suspend fun setLastGuidance(value: LastGuidance?) {
        store.edit {
            if (value == null) {
                it.remove(kLastLat); it.remove(kLastLon); it.remove(kLastName); it.remove(kLastRoute); it.remove(kLastAt)
            } else {
                it[kLastLat] = value.destination.lat; it[kLastLon] = value.destination.lon
                it[kLastRoute] = value.routeId; it[kLastAt] = value.startedAtEpochMs
                if (value.destinationName == null) it.remove(kLastName) else it[kLastName] = value.destinationName
            }
        }
    }
}
