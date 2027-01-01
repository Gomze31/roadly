package fr.roadly.feature.settings

import fr.roadly.core.data.repository.DrivePalette
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.Subway
import androidx.compose.material.icons.filled.Terrain
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.ElectricScooter
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Euro
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.roadly.core.data.community.CommunityConfig
import fr.roadly.core.data.config.ProviderConfig
import fr.roadly.core.data.repository.AnnouncementMode
import fr.roadly.core.data.repository.AnnouncementTiming
import fr.roadly.core.data.repository.GuidanceDefaults
import fr.roadly.core.data.repository.ThemeMode
import fr.roadly.core.data.update.UpdateState
import fr.roadly.core.designsystem.component.GlassButton
import fr.roadly.core.designsystem.component.GlassButtonStyle
import fr.roadly.core.designsystem.component.GlassChip
import fr.roadly.core.designsystem.component.IconTile
import fr.roadly.core.designsystem.component.IconTileStyle
import fr.roadly.core.designsystem.component.ListRow
import fr.roadly.core.designsystem.component.RoadlyScreen
import fr.roadly.core.designsystem.component.RoadlyTopBar
import fr.roadly.core.designsystem.component.RowDivider
import fr.roadly.core.designsystem.component.SegmentedControl
import fr.roadly.core.designsystem.component.SettingsGroup
import fr.roadly.core.designsystem.component.StatRow
import fr.roadly.core.designsystem.component.StatusDot
import fr.roadly.core.designsystem.component.ToggleRow
import fr.roadly.core.designsystem.theme.CockpitTint
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.designsystem.theme.RoadlyShapes
import fr.roadly.core.designsystem.theme.RoadlySpacing
import fr.roadly.core.model.CritAir
import fr.roadly.core.model.FuelType
import fr.roadly.core.model.VehicleDimensions
import fr.roadly.core.model.RoutePreferences
import fr.roadly.core.model.VehicleProfile
import fr.roadly.core.model.VehicleType
import java.util.Locale
import kotlin.math.roundToInt

/** Retrait du contenu placé sous une ligne avec tuile d'icône (aligné sur le texte de la ligne). */
private val RowContentInset = 64.dp

/** Page de réglages (feuille de l'arborescence) : ses commandes. [name] sert de clé de lien direct (`SettingsRoute(section = "UPDATES")`). */
enum class SettingsPage(val title: Int, val subtitle: Int, val icon: ImageVector) {
    VEHICLE(R.string.settings_page_vehicle, R.string.settings_page_vehicle_sub, Icons.Default.DirectionsCar),
    SCOOTER(R.string.settings_page_scooter, R.string.settings_page_scooter_sub, Icons.Default.ElectricScooter),
    GUIDANCE(R.string.settings_page_guidance, R.string.settings_page_guidance_sub, Icons.Default.Navigation),
    ROUTES(R.string.settings_page_routes, R.string.settings_page_routes_sub, Icons.Default.Route),
    SPEED(R.string.settings_page_speed, R.string.settings_page_speed_sub, Icons.Default.Speed),
    VOICE(R.string.settings_page_voice, R.string.settings_page_voice_sub, Icons.Default.RecordVoiceOver),
    /** Commandes vocales intégrées (aide : phrases comprises). */
    AI(R.string.settings_page_ai, R.string.settings_page_ai_sub, Icons.Default.Mic),
    DISPLAY(R.string.settings_section_display, R.string.settings_section_display_sub, Icons.Default.Palette),
    ANDROID_AUTO(R.string.settings_section_android_auto, R.string.settings_section_android_auto_sub, Icons.Default.Dashboard),
    UPDATES(R.string.settings_section_updates, R.string.settings_section_updates_sub, Icons.Default.SystemUpdate),
    DATA(R.string.settings_section_data, R.string.settings_section_data_sub, Icons.Default.Shield),
    COMMUNITY(R.string.settings_page_community, R.string.settings_page_community_sub, Icons.Default.Groups),
    PROVIDERS(R.string.settings_page_providers, R.string.settings_page_providers_sub, Icons.Default.Dns),
    ABOUT(R.string.settings_section_about, R.string.settings_section_about_sub, Icons.Default.Info),
}

/** Écran dédié ouvert depuis les réglages (hors de cet écran). */
enum class SettingsLink { PROFILE, TRIPS, PREMIUM, ASSISTANCE, RADARS, LOGBOOK }

/** Entrée d'une liste de réglages : une page, un sous-menu ou un écran dédié. */
sealed interface SettingsEntry {
    data class Page(val page: SettingsPage) : SettingsEntry
    data class Menu(val menu: SettingsMenu) : SettingsEntry
    data class Link(val link: SettingsLink, val title: Int, val subtitle: Int, val icon: ImageVector) : SettingsEntry
}

/** Sous-menu : une liste d'entrées. [name] sert aussi de clé de lien direct. */
enum class SettingsMenu(val title: Int, val subtitle: Int, val icon: ImageVector) {
    VEHICLE(R.string.settings_section_vehicle, R.string.settings_section_vehicle_sub, Icons.Default.DirectionsCar),
    NAVIGATION(R.string.settings_section_navigation, R.string.settings_section_navigation_sub, Icons.Default.Route),
    ALERTS(R.string.settings_section_alerts, R.string.settings_section_alerts_sub, Icons.Default.Shield),
    VOICE(R.string.settings_section_voice, R.string.settings_section_voice_sub, Icons.Default.RecordVoiceOver),
    COMMUNITY(R.string.settings_section_community, R.string.settings_section_community_sub, Icons.Default.Groups),
    SYSTEM(R.string.settings_section_system, R.string.settings_section_system_sub, Icons.Default.Tune);

    /** Contenu du sous-menu, dans l'ordre d'affichage. */
    val entries: List<SettingsEntry>
        get() = when (this) {
            COMMUNITY -> listOf(
                SettingsEntry.Link(SettingsLink.PROFILE, R.string.settings_profile, R.string.settings_profile_subtitle, Icons.Default.Person),
                SettingsEntry.Page(SettingsPage.COMMUNITY),
            )
            VEHICLE -> listOf(
                SettingsEntry.Page(SettingsPage.VEHICLE), SettingsEntry.Page(SettingsPage.SCOOTER),
                SettingsEntry.Link(SettingsLink.LOGBOOK, R.string.logbook_title, R.string.logbook_entry_subtitle, Icons.Default.Build),
            )
            NAVIGATION -> listOf(SettingsEntry.Page(SettingsPage.ROUTES), SettingsEntry.Page(SettingsPage.GUIDANCE))
            ALERTS -> listOf(
                SettingsEntry.Link(SettingsLink.RADARS, R.string.settings_vigilance, R.string.settings_vigilance_off, Icons.Default.Shield),
                SettingsEntry.Page(SettingsPage.SPEED),
            )
            VOICE -> listOf(SettingsEntry.Page(SettingsPage.VOICE), SettingsEntry.Page(SettingsPage.AI))
            SYSTEM -> listOf(
                SettingsEntry.Page(SettingsPage.ANDROID_AUTO), SettingsEntry.Page(SettingsPage.UPDATES), SettingsEntry.Page(SettingsPage.DATA),
                SettingsEntry.Page(SettingsPage.PROVIDERS), SettingsEntry.Page(SettingsPage.ABOUT),
            )
        }
}

/**
 * Accueil des réglages : thèmes et leurs entrées. L'ordre suit celui auquel les conducteurs sont habitués ailleurs : l'offre,
 * puis la conduite (communauté, véhicule, itinéraire, alertes, voix, apparence, système), les données, l'assistance.
 */
internal val SettingsHomeGroups: List<Pair<Int, List<SettingsEntry>>> = listOf(
    R.string.settings_home_plus to listOf(
        SettingsEntry.Link(SettingsLink.PREMIUM, R.string.settings_premium, R.string.settings_premium_subtitle, Icons.Default.Star),
    ),
    R.string.settings_home_driving to listOf(
        SettingsEntry.Menu(SettingsMenu.COMMUNITY), SettingsEntry.Menu(SettingsMenu.VEHICLE), SettingsEntry.Menu(SettingsMenu.NAVIGATION),
        SettingsEntry.Menu(SettingsMenu.ALERTS), SettingsEntry.Menu(SettingsMenu.VOICE), SettingsEntry.Page(SettingsPage.DISPLAY),
        SettingsEntry.Menu(SettingsMenu.SYSTEM),
    ),
    R.string.settings_home_data to listOf(
        SettingsEntry.Link(SettingsLink.TRIPS, R.string.settings_trips, R.string.settings_trips_subtitle, Icons.Default.History),
    ),
    R.string.settings_home_support to listOf(
        SettingsEntry.Link(SettingsLink.ASSISTANCE, R.string.settings_assistance, R.string.settings_assistance_subtitle, Icons.Default.SupportAgent),
    ),
)

/**
 * Pile de navigation interne des réglages, sérialisée pour `rememberSaveable` (« menu:ALERTS|page:SPEED »). Vide = accueil.
 * Un lien direct ([SettingsRoute.section]) peut nommer une page ou un sous-menu (anciennes clés comprises).
 */
internal object SettingsStack {
    fun encode(stack: List<String>) = stack.joinToString("|")
    fun decode(s: String): List<String> = s.split('|').filter { it.isNotEmpty() }
    fun menuKey(m: SettingsMenu) = "menu:${m.name}"
    fun pageKey(p: SettingsPage) = "page:${p.name}"

    /** Pile initiale d'un lien direct : la page, précédée de son sous-menu s'il en a un (Retour y mène). */
    fun initial(section: String?): List<String> {
        val key = when (section) {
            null -> return emptyList()
            "NAVIGATION" -> return listOf(menuKey(SettingsMenu.NAVIGATION))
            else -> section
        }
        // Une page et un sous-menu peuvent porter le même nom (VEHICLE, VOICE) : la page l'emporte.
        val page = SettingsPage.entries.firstOrNull { it.name == key }
            ?: return SettingsMenu.entries.firstOrNull { it.name == key }?.let { listOf(menuKey(it)) } ?: emptyList()
        val parent = SettingsMenu.entries.firstOrNull { m -> m.entries.any { it is SettingsEntry.Page && it.page == page } }
        return listOfNotNull(parent?.let(::menuKey), pageKey(page))
    }

    fun menuOf(key: String?): SettingsMenu? = key?.removePrefix("menu:")?.takeIf { key.startsWith("menu:") }?.let { k -> SettingsMenu.entries.firstOrNull { it.name == k } }
    fun pageOf(key: String?): SettingsPage? = key?.removePrefix("page:")?.takeIf { key.startsWith("page:") }?.let { k -> SettingsPage.entries.firstOrNull { it.name == k } }
}

@Composable
fun SettingsScreen(onBack: () -> Unit, initialSection: String? = null, onOpenTrips: () -> Unit = {}, onOpenProfile: () -> Unit = {}, onOpenPremium: () -> Unit = {}, onOpenAssistance: () -> Unit = {}, onOpenRadar: () -> Unit = {}, onOpenLogbook: () -> Unit = {}, vm: SettingsViewModel = hiltViewModel(), scooterVm: ScooterSettingsViewModel = hiltViewModel(), updatesVm: UpdatesViewModel = hiltViewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf("") }
    var stackText by rememberSaveable { mutableStateOf(SettingsStack.encode(SettingsStack.initial(initialSection))) }
    val stack = SettingsStack.decode(stackText)
    val top = stack.lastOrNull()
    val page = SettingsStack.pageOf(top)
    val menu = SettingsStack.menuOf(top)
    fun push(key: String) { stackText = SettingsStack.encode(stack + key) }
    fun pop() { stackText = SettingsStack.encode(stack.dropLast(1)) }
    BackHandler(enabled = stack.isNotEmpty()) { pop() }
    val openLink: (SettingsLink) -> Unit = { link ->
        when (link) {
            SettingsLink.PROFILE -> onOpenProfile()
            SettingsLink.TRIPS -> onOpenTrips()
            SettingsLink.PREMIUM -> onOpenPremium()
            SettingsLink.ASSISTANCE -> onOpenAssistance()
            SettingsLink.RADARS -> onOpenRadar()
            SettingsLink.LOGBOOK -> onOpenLogbook()
        }
    }
    val open: (SettingsEntry) -> Unit = { e ->
        when (e) {
            is SettingsEntry.Page -> push(SettingsStack.pageKey(e.page))
            is SettingsEntry.Menu -> push(SettingsStack.menuKey(e.menu))
            is SettingsEntry.Link -> openLink(e.link)
        }
    }

    RoadlyScreen {
        RoadlyTopBar(
            title = stringResource(page?.title ?: menu?.title ?: R.string.settings_title),
            onBack = { if (stack.isNotEmpty()) pop() else onBack() },
            backDescription = stringResource(R.string.settings_back),
        )
        // Une position de défilement par page : revenir en arrière ne garde pas celle de la page quittée.
        key(top) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = RoadlySpacing.m, vertical = RoadlySpacing.s)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                when {
                    page != null -> SettingsPageContent(page, state, vm, scooterVm, updatesVm)
                    menu != null -> SettingsGroup(title = null) {
                        SettingsEntries(menu.entries, state, vm, updatesVm, open)
                    }
                    else -> {
                        fr.roadly.core.designsystem.component.GlassSearchBar(
                            filter, { filter = it }, "Rechercher un réglage",
                        )
                        val context = androidx.compose.ui.platform.LocalContext.current
                        if (filter.isBlank()) {
                            SettingsHomeGroups.sortedBy { it.first == R.string.settings_home_plus }.forEach { (title, entries) ->
                                if (title == R.string.settings_home_driving) {
                                    SettingsGroup(stringResource(title)) {
                                        SettingsEntries(listOf(SettingsEntry.Page(SettingsPage.DISPLAY)) +
                                            SettingsMenu.NAVIGATION.entries + SettingsMenu.ALERTS.entries + SettingsMenu.VOICE.entries,
                                            state, vm, updatesVm, open)
                                    }
                                    for (group in listOf(SettingsMenu.VEHICLE, SettingsMenu.SYSTEM, SettingsMenu.COMMUNITY)) {
                                        SettingsGroup(stringResource(group.title)) {
                                            SettingsEntries(group.entries, state, vm, updatesVm, open)
                                        }
                                    }
                                } else SettingsGroup(stringResource(title)) { SettingsEntries(entries, state, vm, updatesVm, open) }
                            }
                        } else {
                            val matches = remember(filter, context) { findSettings(context, filter) }
                            if (matches.isEmpty()) Text("Aucun réglage trouvé. Essaie « voix » ou « carte ».")
                            else SettingsGroup("Résultats · ${matches.size}") {
                                SettingsEntries(matches, state, vm, updatesVm, open)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(RoadlySpacing.s))
            }
        }
    }
}

/** Lignes d'une liste de réglages, avec un résumé de l'état quand il est utile (véhicule, mises à jour, radars). */
@Composable
private fun SettingsEntries(entries: List<SettingsEntry>, state: SettingsUiState, vm: SettingsViewModel, updatesVm: UpdatesViewModel, onOpen: (SettingsEntry) -> Unit) {
    entries.forEachIndexed { i, e ->
        val (title, icon) = when (e) {
            is SettingsEntry.Page -> e.page.title to e.page.icon
            is SettingsEntry.Menu -> e.menu.title to e.menu.icon
            is SettingsEntry.Link -> e.title to e.icon
        }
        // Carnet du véhicule : une échéance due ou en retard se signale sur l'entrée (sous-titre et pastille), sans notification.
        val logbook = if (e is SettingsEntry.Link && e.link == SettingsLink.LOGBOOK) hiltViewModel<VehicleLogbookViewModel>().ui.collectAsStateWithLifecycle().value.snapshot else null
        val logbookStatus = logbook?.let { logbookEntryStatus(it.late, it.soon) }
        val subtitle = when {
            logbook != null -> logbookEntrySubtitle(logbook.late, logbook.soon)
            e is SettingsEntry.Page && e.page == SettingsPage.VEHICLE -> state.vehicle?.summary() ?: stringResource(e.page.subtitle)
            e is SettingsEntry.Menu && e.menu == SettingsMenu.VEHICLE -> state.vehicle?.summary() ?: stringResource(e.menu.subtitle)
            e is SettingsEntry.Page && e.page == SettingsPage.UPDATES -> updatesSummary(updatesVm.ui.collectAsStateWithLifecycle().value)
            e is SettingsEntry.Link && e.link == SettingsLink.RADARS -> {
                val refresh by vm.vigilanceRefresh.collectAsStateWithLifecycle()
                if (state.alerts.vigilanceEnabled) vigilanceSummary(state.alerts, refresh) else stringResource(R.string.settings_vigilance_off)
            }
            e is SettingsEntry.Page -> stringResource(e.page.subtitle)
            e is SettingsEntry.Menu -> stringResource(e.menu.subtitle)
            e is SettingsEntry.Link -> stringResource(e.subtitle)
            else -> null
        }
        ListRow(stringResource(title), subtitle = subtitle, icon = icon, onClick = { onOpen(e) }, divider = i < entries.lastIndex, trailing = logbookStatus?.let { s -> { DueStatusTag(s) } })
    }
}

@Composable
private fun SettingsPageContent(page: SettingsPage, state: SettingsUiState, vm: SettingsViewModel, scooterVm: ScooterSettingsViewModel, updatesVm: UpdatesViewModel) {
    when (page) {
        // Page dédiée : l'éditeur du véhicule est déplié d'emblée.
        SettingsPage.VEHICLE -> {
            DrivingGroup(state, vm, startExpanded = true)
            // Ce qui tient au conducteur et au temps qu'il fait change la limitation affichée : rangé avec le véhicule.
            val probationary by vm.probationaryLicence.collectAsStateWithLifecycle()
            SettingsGroup(stringResource(R.string.settings_group_young_driver)) {
                ToggleRow(stringResource(R.string.settings_probationary), checked = probationary, onCheckedChange = vm::setProbationaryLicence, icon = Icons.Default.Speed, subtitle = stringResource(R.string.settings_probationary_subtitle), divider = false)
            }
            SettingsGroup(stringResource(R.string.settings_group_rain)) {
                ToggleRow(stringResource(R.string.settings_rain_limit), checked = state.alerts.rainLowersLimit, onCheckedChange = vm::setRainLowersLimit, icon = Icons.Default.WaterDrop, subtitle = stringResource(R.string.settings_rain_limit_subtitle))
                val rainScreenLock by vm.rainScreenLock.collectAsStateWithLifecycle()
                ToggleRow(stringResource(R.string.settings_rain_lock), checked = rainScreenLock, onCheckedChange = vm::setRainScreenLock, icon = Icons.Default.Lock, subtitle = stringResource(R.string.settings_rain_lock_subtitle), divider = false)
            }
        }
        SettingsPage.SCOOTER -> ScooterSettingsGroup(scooterVm)
        SettingsPage.GUIDANCE -> {
            val navigation by vm.navigation.collectAsStateWithLifecycle()
            NavigationGroup(navigation, vm)
        }
        SettingsPage.ROUTES -> {
            val immediate by vm.immediateDeparture.collectAsStateWithLifecycle()
            SettingsGroup(stringResource(R.string.settings_group_immediate), footer = stringResource(R.string.settings_immediate_footer)) {
                ToggleRow(stringResource(R.string.settings_immediate), checked = immediate, onCheckedChange = vm::setImmediateDeparture, icon = Icons.Default.Navigation, subtitle = stringResource(R.string.settings_immediate_sub), divider = false)
            }
            val preferShortest by vm.preferShortestRoute.collectAsStateWithLifecycle()
            SettingsGroup(stringResource(R.string.settings_group_route_default), footer = stringResource(R.string.settings_route_default_footer)) {
                val labels = mapOf(false to stringResource(R.string.settings_route_fastest), true to stringResource(R.string.settings_route_shortest))
                SegmentedControl(
                    options = listOf(false, true), selected = preferShortest, onSelect = vm::setPreferShortestRoute, label = { labels.getValue(it) },
                    modifier = Modifier.padding(horizontal = RoadlySpacing.m, vertical = RoadlySpacing.s),
                )
            }
            RoutePreferencesGroup(state.routePreferences, onTolls = vm::setAvoidTolls, onHighways = vm::setAvoidHighways, onFerries = vm::setAvoidFerries, onTunnels = vm::setAvoidTunnels, onUnpaved = vm::setAvoidUnpaved)
            val zfe by vm.zfeEnabled.collectAsStateWithLifecycle()
            SettingsGroup(stringResource(R.string.settings_group_local_rules), footer = stringResource(R.string.settings_zfe_footer)) {
                ToggleRow(stringResource(R.string.settings_zfe), checked = zfe, onCheckedChange = vm::setZfeEnabled, icon = Icons.Default.Eco, subtitle = stringResource(R.string.settings_zfe_sub), divider = false)
            }
        }
        SettingsPage.SPEED -> {
            val coach by vm.coach.collectAsStateWithLifecycle()
            val roadHazards by vm.roadHazardVoice.collectAsStateWithLifecycle()
            SpeedAlertGroup(state.voice.toleranceKmh, onSelect = vm::setSpeedTolerance, overSpeedSound = state.voice.overSpeedSound, onOverSpeedSound = vm::setOverSpeedSound)
            DriverAidGroup(
                limitDropVoice = coach.first, onLimitDropVoice = vm::setLimitDropVoice, breakReminder = coach.second, onBreakReminder = vm::setBreakReminder,
                roadHazardVoice = roadHazards, onRoadHazardVoice = vm::setRoadHazardVoice,
            )
        }
        SettingsPage.VOICE -> {
            val brief by vm.voiceBrief.collectAsStateWithLifecycle()
            VoiceGroup(state.voice, onEnabled = vm::setVoiceEnabled, onVolume = vm::setVoiceVolume, onTest = vm::testVoice,
                brief = brief, onBrief = vm::setVoiceBrief,
                timing = vm.announcementTiming.collectAsStateWithLifecycle().value, onTiming = vm::setAnnouncementTiming,
                mode = vm.announcementMode.collectAsStateWithLifecycle().value, onMode = vm::setAnnouncementMode)
        }
        SettingsPage.AI -> VoiceCommandsGroup()
        SettingsPage.DISPLAY -> {
            val tint by vm.tint.collectAsStateWithLifecycle()
            AppearanceGroup(state.themeMode, onSelect = vm::setTheme)
            TintGroup(tint, onSelect = vm::setTint)
            SettingsGroup("Repère de navigation") {
                ToggleRow("Relief à l’horizon", checked = vm.terrain.collectAsStateWithLifecycle(false).value,
                    onCheckedChange = vm::enableTerrain, icon = androidx.compose.material.icons.Icons.Default.Landscape,
                    subtitle = "Vue 3D en métropole et en Corse. Télécharge les reliefs auprès d’AWS qui reçoit votre IP et la zone approximative. Données Mapzen, EU-DEM Copernicus financé par l’Union européenne et USGS.")
                ToggleRow("SUV en perspective", checked = vm.suvMarker.collectAsStateWithLifecycle(false).value,
                    onCheckedChange = vm::suv, icon = Icons.Default.ColorLens, divider = false,
                    subtitle = "Le feu orange représente le côté de la prochaine manœuvre. Les feux stop sont simulés à partir du GPS.")
                if (vm.suvMarker.collectAsStateWithLifecycle(false).value) GarageEditor(vm)
            }
            PalettePicker(vm, false)
        }
        SettingsPage.ANDROID_AUTO -> {
            AndroidAutoGroup(vm.carScreen)
            SettingsGroup("Conditions sur le parcours") {
                ToggleRow("Prévisions sur Android Auto", checked = vm.carForecast.collectAsStateWithLifecycle(false).value,
                    onCheckedChange = vm::enableCarForecast, icon = Icons.Default.Landscape,
                    subtitle = "Envoie quelques positions du trajet arrondies à environ 1 km à Open-Meteo pour estimer pluie, vent, gel et soleil bas.")
            }
            SettingsGroup("Ford EcoSport · SYNC") {
                val selected by vm.clusterProfile.collectAsStateWithLifecycle(0)
                val profiles = listOf("Standard" to "Deux manœuvres, images et voies disponibles.",
                    "Ford SYNC 3" to "Une manœuvre, la rue et la distance en mètres.",
                    "Minimal" to "Une seule indication sans image, voie ou destination.",
                    "Flèche et mètres" to "Une manœuvre avec pictogramme, rue et distance entière, sans voies.",
                    "SYNC · enchaînement" to "Deux manœuvres en mètres avec flèches, sans voies. Angle de sortie si connu.")
                ListRow("Calibrer à l’arrêt", subtitle = "Démarrez un guidage. Essayez les profils dans cet ordre. Gardez celui qui affiche la flèche et la distance au combiné. Le choix reste enregistré.", subtitleLines = 6, chevron = false)
                profiles.forEachIndexed { index, item ->
                    ListRow(item.first, subtitle = (if (selected == index) "Sélectionné. " else "") + item.second, subtitleLines = 4, chevron = false,
                        onClick = { vm.profile(index) }, trailing = {
                            androidx.compose.material3.RadioButton(selected == index, onClick = null)
                        })
                }
                FordCalibration(selected, profiles.map { it.first }, vm.carScreen, vm::profile)
            }
            PalettePicker(vm, true)
            ObdPanel(state.vehicle)
        }
        SettingsPage.UPDATES -> UpdatesGroup(updatesVm)
        SettingsPage.DATA -> {
            BackupGroup()
            vm.addresses?.let { AddressDownloads(it) }
            OfflineMapsGroup()
            DataGroup(onClearHistory = vm::clearHistory, onClearFavorites = vm::clearFavorites)
            PrivacyGroup()
        }
        SettingsPage.COMMUNITY -> {
            val community by vm.community.collectAsStateWithLifecycle()
            if (community.isConfigured) vm.familyRepo?.let { FamilyViewer(it, community.supabaseUrl) }
            CommunityGroup(community, onSave = vm::saveCommunity, onClear = vm::clearCommunity)
        }
        SettingsPage.PROVIDERS -> {
            val providerError by vm.providerError.collectAsStateWithLifecycle()
            ProvidersGroup(state.providers, providerError, onSave = vm::saveProviders, onReset = vm::resetProviders)
        }
        SettingsPage.ABOUT -> AboutGroup()
    }
}

/** « 0.1.178 · à jour », « 0.1.179 disponible »… : l'état des mises à jour visible dès l'accueil des réglages. */
@Composable
private fun updatesSummary(ui: UpdatesUi): String {
    val v = ui.current.name
    return when (val st = ui.state) {
        is UpdateState.Available -> stringResource(R.string.settings_updates_available, st.update.manifest.versionName)
        is UpdateState.Downloading -> stringResource(R.string.settings_updates_downloading, st.update.manifest.versionName)
        is UpdateState.ReadyToInstall -> stringResource(R.string.settings_updates_ready, st.update.manifest.versionName)
        is UpdateState.NeedsPermission -> stringResource(R.string.settings_updates_ready, st.update.manifest.versionName)
        is UpdateState.Installing -> stringResource(R.string.settings_updates_ready, st.update.manifest.versionName)
        is UpdateState.UpToDate -> stringResource(R.string.settings_updates_uptodate, v)
        is UpdateState.Failed -> stringResource(R.string.settings_updates_failed, v)
        else -> stringResource(R.string.settings_updates_version, v)
    }
}

// ── Briques communes ────────────────────────────────────────────────────────

@Composable
internal fun settingsFieldColors() = LocalRoadlyColors.current.let { c ->
    OutlinedTextFieldDefaults.colors(
        focusedTextColor = c.textPrimary, unfocusedTextColor = c.textPrimary,
        focusedBorderColor = c.brand, unfocusedBorderColor = c.glassBorder,
        focusedLabelColor = c.brand, unfocusedLabelColor = c.textSecondary,
        cursorColor = c.brand,
        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
    )
}

@Composable
internal fun SettingsField(label: String, value: String, onValueChange: (String) -> Unit, keyboardType: KeyboardType, masked: Boolean = false) {
    OutlinedTextField(
        value = value, onValueChange = onValueChange, label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None,
        singleLine = true, colors = settingsFieldColors(), shape = RoadlyShapes.Tile, modifier = Modifier.fillMaxWidth(),
    )
}

/** Flèche de repli/dépli placée à droite d'une ligne qui ouvre un éditeur en ligne. */
@Composable
internal fun ExpandArrow(expanded: Boolean) {
    Icon(
        if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
        contentDescription = null, tint = LocalRoadlyColors.current.textTertiary, modifier = Modifier.size(22.dp),
    )
}

/** Zone dépliable sous une ligne : même carte, retrait horizontal standard. */
@Composable
internal fun ExpandableContent(expanded: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(visible = expanded, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column(
            Modifier.fillMaxWidth().padding(start = RoadlySpacing.m, end = RoadlySpacing.m, top = RoadlySpacing.xs, bottom = RoadlySpacing.m),
            verticalArrangement = Arrangement.spacedBy(RoadlySpacing.sm),
        ) { content() }
    }
}

@Composable
internal fun FieldCaption(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = LocalRoadlyColors.current.textSecondary)
}

// ── Conduite : véhicule ─────────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DrivingGroup(state: SettingsUiState, vm: SettingsViewModel, startExpanded: Boolean = false) {
    // L'état local est réinitialisé dès que le profil enregistré change ; aucun prix par défaut n'est inventé.
    var type by remember(state.vehicle) { mutableStateOf(state.vehicle?.type ?: VehicleType.SEDAN) }
    var fuel by remember(state.vehicle) { mutableStateOf(state.vehicle?.fuel ?: FuelType.SP95) }
    var consumption by remember(state.vehicle) { mutableStateOf(state.vehicle?.consumptionPer100?.toString().orEmpty()) }
    var price by remember(state.vehicle) { mutableStateOf(state.vehicle?.fuelPriceEur?.toString().orEmpty()) }
    val dims = state.vehicle?.dimensions
    var height by remember(state.vehicle) { mutableStateOf(dims?.heightM?.toString().orEmpty()) }
    var width by remember(state.vehicle) { mutableStateOf(dims?.widthM?.toString().orEmpty()) }
    var length by remember(state.vehicle) { mutableStateOf(dims?.lengthM?.toString().orEmpty()) }
    var weight by remember(state.vehicle) { mutableStateOf(dims?.weightT?.toString().orEmpty()) }
    var axles by remember(state.vehicle) { mutableStateOf(dims?.axles?.toString().orEmpty()) }
    var critAir by remember(state.vehicle) { mutableStateOf(state.vehicle?.critAir) }
    val consumptionValid = consumption.trim().replace(',', '.').toDoubleOrNull()?.let { it > 0 } == true
    // Éditeur replié par défaut ; la ligne résume le profil enregistré.
    var editing by remember { mutableStateOf(startExpanded) }

    // Sur sa page dédiée, le titre de la page suffit.
    SettingsGroup(if (startExpanded) null else stringResource(R.string.settings_group_driving)) {
        ListRow(
            stringResource(R.string.settings_vehicle),
            subtitle = state.vehicle?.summary() ?: stringResource(R.string.settings_vehicle_none),
            icon = Icons.Default.DirectionsCar,
            onClick = { editing = !editing },
            chevron = false,
            divider = false,
            trailing = { ExpandArrow(editing) },
        )
        ExpandableContent(editing) {
            FieldCaption(stringResource(R.string.settings_vehicle_type))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(RoadlySpacing.s), verticalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
                VehicleType.entries.forEach { GlassChip(it.label(), onClick = { type = it }, selected = type == it, compact = true) }
            }
            FieldCaption(stringResource(R.string.settings_fuel))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(RoadlySpacing.s), verticalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
                FuelType.entries.forEach { GlassChip(it.label(), onClick = { fuel = it }, selected = fuel == it, compact = true) }
            }
            SettingsField(stringResource(R.string.settings_consumption), consumption, { consumption = it }, KeyboardType.Decimal)
            SettingsField(stringResource(R.string.settings_price), price, { price = it }, KeyboardType.Decimal)
            // Gabarit : poids lourd et utilitaire seulement ; influence réelle sur le routage en costing poids lourd (Valhalla `truck`).
            if (type.isHeavy || type == VehicleType.VAN) {
                FieldCaption(stringResource(R.string.settings_dimensions))
                SettingsField(stringResource(R.string.settings_height), height, { height = it }, KeyboardType.Decimal)
                SettingsField(stringResource(R.string.settings_width), width, { width = it }, KeyboardType.Decimal)
                SettingsField(stringResource(R.string.settings_length), length, { length = it }, KeyboardType.Decimal)
                SettingsField(stringResource(R.string.settings_weight), weight, { weight = it }, KeyboardType.Decimal)
                if (type.isHeavy) SettingsField(stringResource(R.string.settings_axles), axles, { axles = it }, KeyboardType.Number)
                Text(stringResource(if (type.isHeavy) R.string.settings_dimensions_note_truck else R.string.settings_dimensions_note_van), style = MaterialTheme.typography.bodySmall, color = LocalRoadlyColors.current.textTertiary)
            }
            FieldCaption(stringResource(R.string.settings_critair))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(RoadlySpacing.s), verticalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
                CritAir.entries.forEach { GlassChip(it.label(), onClick = { critAir = if (critAir == it) null else it }, selected = critAir == it, compact = true) }
            }
            Text(stringResource(R.string.settings_critair_note), style = MaterialTheme.typography.bodySmall, color = LocalRoadlyColors.current.textTertiary)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(RoadlySpacing.s), verticalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
                GlassButton(
                    stringResource(R.string.settings_save),
                    onClick = {
                        val d = VehicleDimensions(height.toFrDoubleOrNull(), width.toFrDoubleOrNull(), length.toFrDoubleOrNull(), weight.toFrDoubleOrNull(), axles.trim().toIntOrNull())
                        vm.saveVehicle(type, fuel, consumption, price, d, critAir)
                    },
                    enabled = consumptionValid,
                )
                if (state.vehicle != null) GlassButton(stringResource(R.string.settings_clear_vehicle), onClick = vm::clearVehicle, style = GlassButtonStyle.Danger)
            }
        }
    }
}

/** « Berline · SP95 · 6,5 L/100 » (kWh/100 pour l'électrique). */
@Composable
private fun VehicleProfile.summary(): String {
    val cons = String.format(Locale.FRANCE, "%.1f", consumptionPer100)
    val res = if (fuel == FuelType.ELECTRIC) R.string.settings_vehicle_summary_electric else R.string.settings_vehicle_summary_fuel
    return stringResource(res, type.label(), fuel.label(), cons)
}

// ── Apparence : thème ───────────────────────────────────────────────────────

@Composable
private fun AppearanceGroup(current: ThemeMode, onSelect: (ThemeMode) -> Unit) {
    SettingsGroup(stringResource(R.string.settings_group_appearance)) {
        ListRow(
            stringResource(R.string.settings_theme),
            subtitle = if (current == ThemeMode.AUTO_SOLAR) stringResource(R.string.settings_theme_auto) else current.shortLabel(),
            icon = Icons.Default.Palette,
            divider = false,
        )
        // Les libellés sont résolus ici : le sélecteur reçoit une fonction non composable.
        val labels = ThemeMode.entries.associateWith { it.shortLabel() }
        SegmentedControl(
            options = ThemeMode.entries.filterNot { it == ThemeMode.AMOLED }, selected = if (current == ThemeMode.AMOLED) ThemeMode.DARK else current, onSelect = onSelect, label = { labels.getValue(it) },
            modifier = Modifier.padding(start = RoadlySpacing.m, end = RoadlySpacing.m, bottom = RoadlySpacing.m),
        )
        ToggleRow("Noir AMOLED", checked = current == ThemeMode.AMOLED,
            onCheckedChange = { onSelect(if (it) ThemeMode.AMOLED else ThemeMode.DARK) })
    }
}

// ── Voix et sons ────────────────────────────────────────────────────────────

@Composable
private fun VoiceGroup(
    voice: VoiceSettings, onEnabled: (Boolean) -> Unit, onVolume: (Int) -> Unit, onTest: (String) -> Unit,
    brief: Boolean = false, onBrief: (Boolean) -> Unit = {},
    timing: AnnouncementTiming = AnnouncementTiming.NORMAL, onTiming: (AnnouncementTiming) -> Unit = {},
    mode: AnnouncementMode = AnnouncementMode.ALL, onMode: (AnnouncementMode) -> Unit = {},
) {
    val c = LocalRoadlyColors.current
    val modeLabels = mapOf(
        AnnouncementMode.ALL to stringResource(R.string.settings_voice_mode_all),
        AnnouncementMode.DANGERS_ONLY to stringResource(R.string.settings_voice_mode_dangers),
        AnnouncementMode.BEEPS_ONLY to stringResource(R.string.settings_voice_mode_beeps),
    )
    // Les libellés sont résolus ici : le sélecteur reçoit une fonction non composable.
    val timingLabels = mapOf(
        AnnouncementTiming.EARLIER to stringResource(R.string.settings_voice_timing_earlier),
        AnnouncementTiming.NORMAL to stringResource(R.string.settings_voice_timing_normal),
        AnnouncementTiming.LATER to stringResource(R.string.settings_voice_timing_later),
    )
    // Valeur locale pendant le glissement ; enregistrée au relâchement.
    var volume by remember(voice.volume) { mutableFloatStateOf(voice.volume.toFloat()) }
    val phrase = stringResource(R.string.settings_voice_test_phrase)
    SettingsGroup(stringResource(R.string.settings_voice)) {
        ToggleRow(stringResource(R.string.settings_voice_enabled), checked = voice.enabled, onCheckedChange = onEnabled, icon = Icons.Default.RecordVoiceOver)
        // Sans objet quand la voix est coupée : ni consigne ni bip ne sortent alors.
        if (voice.enabled) {
            ListRow(
                stringResource(R.string.settings_voice_mode),
                subtitle = stringResource(R.string.settings_voice_mode_subtitle),
                icon = Icons.Default.Warning,
                divider = false,
            )
            SegmentedControl(
                options = AnnouncementMode.entries, selected = mode, onSelect = onMode, label = { modeLabels.getValue(it) },
                modifier = Modifier.padding(start = RowContentInset, end = RoadlySpacing.m, bottom = RoadlySpacing.s),
            )
            RowDivider(inset = RowContentInset)
        }
        ToggleRow(
            stringResource(R.string.settings_voice_brief), checked = brief, onCheckedChange = onBrief, icon = Icons.AutoMirrored.Filled.VolumeDown,
            subtitle = stringResource(R.string.settings_voice_brief_subtitle),
        )
        ListRow(
            stringResource(R.string.settings_voice_timing),
            subtitle = stringResource(R.string.settings_voice_timing_subtitle),
            icon = Icons.Default.Schedule,
            divider = false,
        )
        SegmentedControl(
            options = AnnouncementTiming.entries, selected = timing, onSelect = onTiming, label = { timingLabels.getValue(it) },
            modifier = Modifier.padding(start = RowContentInset, end = RoadlySpacing.m, bottom = RoadlySpacing.s),
        )
        RowDivider(inset = RowContentInset)
        ListRow(
            stringResource(R.string.settings_voice_volume),
            icon = Icons.Default.GraphicEq,
            value = stringResource(R.string.settings_voice_volume_value, volume.roundToInt()),
            divider = false,
        )
        Slider(
            value = volume, onValueChange = { volume = it }, onValueChangeFinished = { onVolume(volume.roundToInt()) },
            valueRange = 0f..100f,
            colors = SliderDefaults.colors(thumbColor = c.brand, activeTrackColor = c.brand, inactiveTrackColor = c.glassBorder),
            modifier = Modifier.padding(start = RowContentInset, end = RoadlySpacing.m, bottom = RoadlySpacing.xs),
        )
        RowDivider(inset = RowContentInset)
        ListRow(
            stringResource(R.string.settings_voice_test),
            icon = Icons.AutoMirrored.Filled.VolumeUp,
            onClick = { onTest(phrase) },
            chevron = false,
            divider = false,
            trailing = { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = c.brandBright, modifier = Modifier.size(22.dp)) },
        )
    }
}

// ── Alertes de vitesse ──────────────────────────────────────────────────────

@Composable
private fun SpeedAlertGroup(toleranceKmh: Int, onSelect: (Int) -> Unit, overSpeedSound: Boolean = false, onOverSpeedSound: (Boolean) -> Unit = {}) {
    SettingsGroup(stringResource(R.string.settings_speed_alerts), footer = stringResource(R.string.settings_speed_limit_note)) {
        ListRow(stringResource(R.string.settings_speed_tolerance), subtitle = stringResource(R.string.settings_speed_tolerance_sub), icon = Icons.Default.Speed, iconStyle = IconTileStyle.Warning, divider = false)
        val options = GuidanceDefaults.ALLOWED_TOLERANCES_KMH
        // Sept choix sur une ligne : « +3 », l'unité est dans le titre de la ligne.
        val labels = options.associateWith { stringResource(R.string.settings_speed_tolerance_short, it) }
        SegmentedControl(
            options = options, selected = toleranceKmh, onSelect = onSelect, label = { labels.getValue(it) },
            modifier = Modifier.padding(start = RoadlySpacing.m, end = RoadlySpacing.m, bottom = RoadlySpacing.s),
        )
        RowDivider(inset = RowContentInset)
        ToggleRow(stringResource(R.string.settings_speed_sound), checked = overSpeedSound, onCheckedChange = onOverSpeedSound, icon = Icons.AutoMirrored.Filled.VolumeUp, subtitle = stringResource(R.string.settings_speed_sound_subtitle), divider = false)
    }
}

// ── Alertes : zones de vigilance, pluie ─────────────────────────────────────

/** État des zones de danger (base locale) : chargement, échec, vide ou « N zones, mise à jour le … ». */
@Composable
private fun vigilanceSummary(alerts: AlertSettings, refresh: RefreshState): String {
    val updated = alerts.zonesUpdatedAtMs?.let { java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, java.util.Locale.FRANCE).format(java.util.Date(it)) }
    return when {
        refresh == RefreshState.Loading -> stringResource(R.string.settings_vigilance_loading)
        refresh is RefreshState.Failed -> stringResource(R.string.settings_vigilance_failed)
        alerts.zoneCount == 0 -> stringResource(R.string.settings_vigilance_empty)
        else -> stringResource(R.string.settings_vigilance_count, alerts.zoneCount, updated ?: "—")
    }
}

/** Aides à la conduite : annonce des baisses de limitation, dangers de la route, rappel de pause (Radar Intelligence a son propre écran). */
@Composable
private fun DriverAidGroup(
    limitDropVoice: Boolean = true, onLimitDropVoice: (Boolean) -> Unit = {}, breakReminder: Boolean = true, onBreakReminder: (Boolean) -> Unit = {},
    roadHazardVoice: Boolean = true, onRoadHazardVoice: (Boolean) -> Unit = {},
) {
    SettingsGroup(stringResource(R.string.settings_group_driver_aids)) {
        ToggleRow(stringResource(R.string.settings_limit_drop), checked = limitDropVoice, onCheckedChange = onLimitDropVoice, icon = Icons.Default.Speed, subtitle = stringResource(R.string.settings_limit_drop_subtitle))
        ToggleRow(stringResource(R.string.settings_road_hazard_voice), checked = roadHazardVoice, onCheckedChange = onRoadHazardVoice, icon = Icons.Default.Warning, subtitle = stringResource(R.string.settings_road_hazard_voice_subtitle))
        ToggleRow(stringResource(R.string.settings_break_reminder), checked = breakReminder, onCheckedChange = onBreakReminder, icon = Icons.Default.LocalCafe, subtitle = stringResource(R.string.settings_break_reminder_subtitle), divider = false)
    }
}

// ── Itinéraires ─────────────────────────────────────────────────────────────

@Composable
private fun RoutePreferencesGroup(prefs: RoutePreferences, onTolls: (Boolean) -> Unit, onHighways: (Boolean) -> Unit, onFerries: (Boolean) -> Unit, onTunnels: (Boolean) -> Unit, onUnpaved: (Boolean) -> Unit = {}) {
    SettingsGroup(stringResource(R.string.settings_group_routes)) {
        ToggleRow(stringResource(R.string.settings_avoid_tolls), checked = prefs.avoidTolls, onCheckedChange = onTolls, icon = Icons.Default.Euro)
        ToggleRow(stringResource(R.string.settings_avoid_highways), checked = prefs.avoidHighways, onCheckedChange = onHighways, icon = Icons.Default.Route)
        ToggleRow(stringResource(R.string.settings_avoid_tunnels), checked = prefs.avoidTunnels, onCheckedChange = onTunnels, icon = Icons.Default.Subway)
        ToggleRow(stringResource(R.string.settings_avoid_ferries), checked = prefs.avoidFerries, onCheckedChange = onFerries, icon = Icons.Default.DirectionsBoat)
        ToggleRow(stringResource(R.string.settings_avoid_unpaved), checked = prefs.avoidUnpaved, onCheckedChange = onUnpaved, icon = Icons.Default.Terrain, divider = false)
    }
}

// ── Données locales ─────────────────────────────────────────────────────────

private enum class PendingClear { HISTORY, FAVORITES }

@Composable
private fun DataGroup(onClearHistory: () -> Unit, onClearFavorites: () -> Unit) {
    val c = LocalRoadlyColors.current
    var pending by remember { mutableStateOf<PendingClear?>(null) }

    SettingsGroup(stringResource(R.string.settings_data)) {
        ListRow(stringResource(R.string.settings_clear_history), icon = Icons.Default.History, iconStyle = IconTileStyle.Danger, onClick = { pending = PendingClear.HISTORY })
        ListRow(stringResource(R.string.settings_clear_favorites), icon = Icons.Default.Star, iconStyle = IconTileStyle.Danger, onClick = { pending = PendingClear.FAVORITES }, divider = false)
    }

    pending?.let { which ->
        val history = which == PendingClear.HISTORY
        AlertDialog(
            onDismissRequest = { pending = null },
            containerColor = c.surfaceElevated,
            titleContentColor = c.textPrimary,
            textContentColor = c.textSecondary,
            title = { Text(stringResource(if (history) R.string.settings_confirm_history_title else R.string.settings_confirm_favorites_title)) },
            text = { Text(stringResource(if (history) R.string.settings_confirm_history_body else R.string.settings_confirm_favorites_body)) },
            confirmButton = {
                TextButton(onClick = {
                    if (history) onClearHistory() else onClearFavorites()
                    pending = null
                }) { Text(stringResource(R.string.settings_confirm_action), color = c.danger) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.settings_cancel), color = c.textSecondary) } },
        )
    }
}

// ── Confidentialité ─────────────────────────────────────────────────────────

@Composable
private fun PrivacyGroup() {
    SettingsGroup(stringResource(R.string.settings_privacy)) {
        Row(Modifier.fillMaxWidth().padding(RoadlySpacing.m), verticalAlignment = Alignment.Top) {
            IconTile(Icons.Default.Shield, size = 36.dp)
            Spacer(Modifier.width(RoadlySpacing.sm))
            Text(stringResource(R.string.settings_privacy_body), style = MaterialTheme.typography.bodyMedium, color = LocalRoadlyColors.current.textSecondary)
        }
    }
}

// ── Personnalisation : teinte du cockpit ────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PalettePicker(vm: SettingsViewModel, car: Boolean) {
    val current by (if (car) vm.carPalette else vm.phonePalette).collectAsStateWithLifecycle(DrivePalette.DEFAULT)
    val dark = LocalRoadlyColors.current.isDark
    SettingsGroup(if (car) "Tracé Android Auto" else "Tracé du téléphone") {
        FlowRow(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DrivePalette.entries.forEach { p ->
                val selected = current == p
                Row(Modifier.clip(RoadlyShapes.Pill).selectable(selected, role = Role.RadioButton) {
                    vm.setPalette(car, p)
                }.padding(horizontal = 10.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                    val swatch = androidx.compose.ui.graphics.Color(android.graphics.Color.parseColor(if (dark) p.night else p.day))
                    Box(Modifier.size(24.dp).background(swatch, RoadlyShapes.Pill), contentAlignment = Alignment.Center) {
                        if (selected) Icon(Icons.Default.Check, null, tint = if (swatch.luminance() > 0.18f)
                            androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(18.dp))
                    }
                    Text(p.label, Modifier.padding(start = 8.dp), color = LocalRoadlyColors.current.textPrimary)
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun TintGroup(current: String?, onSelect: (String?) -> Unit) {
    val c = LocalRoadlyColors.current
    SettingsGroup(stringResource(R.string.settings_group_personalization), footer = stringResource(R.string.settings_tint_footer)) {
        ListRow(stringResource(R.string.settings_tint), subtitle = stringResource(R.string.settings_tint_subtitle), icon = Icons.Default.ColorLens, chevron = false, divider = false)
        FlowRow(Modifier.padding(start = RoadlySpacing.m, end = RoadlySpacing.m, bottom = RoadlySpacing.m),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CockpitTint.entries.forEach { t ->
                val color = if (c.isDark) t.night.second else t.day.first
                val selected = (current ?: CockpitTint.VOLT.name) == t.name
                val label = when (t) {
                    CockpitTint.VOLT -> "Roadly"
                    CockpitTint.AZUR -> "Azur"
                    CockpitTint.VIOLET -> "Violet"
                    CockpitTint.MAGENTA -> "Magenta"
                    CockpitTint.MINT -> "Menthe"
                    CockpitTint.CORAL -> "Corail"
                    CockpitTint.AMBER -> "Ambre"
                }
                Box(
                    Modifier.size(48.dp).clip(RoadlyShapes.Pill).background(color).semantics { contentDescription = label }
                        .border(if (selected) 3.dp else 0.dp, if (selected) c.textPrimary else androidx.compose.ui.graphics.Color.Transparent, RoadlyShapes.Pill)
                        .selectable(selected, role = Role.RadioButton) { onSelect(if (t == CockpitTint.VOLT) null else t.name) },
                    contentAlignment = Alignment.Center,
                ) { if (selected) Icon(Icons.Default.Check, contentDescription = null, tint = if (color.luminance() > 0.18f) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(20.dp)) }
            }
        }
    }
}

// ── Communauté (signalements) ───────────────────────────────────────────────

@Composable
private fun CommunityGroup(cfg: CommunityConfig, onSave: (String, String) -> Unit, onClear: () -> Unit) {
    val c = LocalRoadlyColors.current
    var url by remember(cfg) { mutableStateOf(cfg.supabaseUrl) }
    var key by remember(cfg) { mutableStateOf(cfg.anonKey) }
    var editing by remember { mutableStateOf(false) }
    SettingsGroup(stringResource(R.string.settings_group_community), footer = stringResource(R.string.settings_community_footer)) {
        ListRow(
            stringResource(R.string.settings_community_service),
            subtitle = stringResource(if (cfg.isConfigured) R.string.settings_community_connected else R.string.settings_community_unconfigured),
            icon = Icons.Default.Groups, iconStyle = if (cfg.isConfigured) IconTileStyle.Brand else IconTileStyle.Neutral,
            onClick = { editing = !editing }, chevron = false, divider = false,
            trailing = { StatusDot(if (cfg.isConfigured) c.success else c.textTertiary); Spacer(Modifier.width(RoadlySpacing.s)); ExpandArrow(editing) },
        )
        ExpandableContent(editing) {
            SettingsField(stringResource(R.string.settings_community_url), url, { url = it }, KeyboardType.Uri)
            SettingsField(stringResource(R.string.settings_community_key), key, { key = it }, KeyboardType.Password)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(RoadlySpacing.s), verticalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
                GlassButton(stringResource(R.string.settings_save), onClick = { onSave(url, key) }, enabled = CommunityConfig(url, key).isConfigured)
                if (cfg.isConfigured) GlassButton(stringResource(R.string.settings_community_disconnect), onClick = onClear, style = GlassButtonStyle.Danger)
            }
        }
    }
}

// ── Fournisseurs (avancé) ───────────────────────────────────────────────────

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProvidersGroup(providers: ProviderConfig, error: String?, onSave: (ProviderConfig) -> Unit, onReset: () -> Unit) {
    // Champs réinitialisés quand la configuration enregistrée change (enregistrement ou réinitialisation).
    var ban by remember(providers) { mutableStateOf(providers.banBaseUrl) }
    var photon by remember(providers) { mutableStateOf(providers.photonBaseUrl) }
    var valhalla by remember(providers) { mutableStateOf(providers.valhallaBaseUrl) }
    var styleLight by remember(providers) { mutableStateOf(providers.mapStyleLightUrl) }
    var styleDark by remember(providers) { mutableStateOf(providers.mapStyleDarkUrl) }
    var overpass by remember(providers) { mutableStateOf(providers.overpassBaseUrl) }
    // Réglage avancé : replié par défaut pour ne pas encombrer l'écran.
    var expanded by remember { mutableStateOf(false) }

    SettingsGroup(stringResource(R.string.settings_providers)) {
        ListRow(
            stringResource(R.string.settings_providers_servers),
            subtitle = stringResource(R.string.settings_providers_servers_subtitle),
            icon = Icons.Default.Dns,
            iconStyle = IconTileStyle.Neutral,
            onClick = { expanded = !expanded },
            chevron = false,
            divider = false,
            trailing = { ExpandArrow(expanded) },
        )
        ExpandableContent(expanded) {
            SettingsField(stringResource(R.string.settings_provider_ban), ban, { ban = it }, KeyboardType.Uri)
            SettingsField(stringResource(R.string.settings_provider_photon), photon, { photon = it }, KeyboardType.Uri)
            SettingsField(stringResource(R.string.settings_provider_valhalla), valhalla, { valhalla = it }, KeyboardType.Uri)
            SettingsField(stringResource(R.string.settings_provider_style_light), styleLight, { styleLight = it }, KeyboardType.Uri)
            SettingsField(stringResource(R.string.settings_provider_style_dark), styleDark, { styleDark = it }, KeyboardType.Uri)
            SettingsField(stringResource(R.string.settings_provider_overpass), overpass, { overpass = it }, KeyboardType.Uri)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(RoadlySpacing.s), verticalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
                GlassButton(
                    stringResource(R.string.settings_save),
                    onClick = {
                        onSave(ProviderConfig(ban.trim(), photon.trim(), valhalla.trim(), styleLight.trim(), styleDark.trim(), overpass.trim()))
                    },
                    // Une URL vide casserait la recherche ou la carte : on ne l'enregistre pas.
                    enabled = listOf(ban, photon, valhalla, styleLight, styleDark, overpass).all { it.isNotBlank() },
                )
                GlassButton(stringResource(R.string.settings_reset), onClick = onReset, style = GlassButtonStyle.Secondary)
            }
            if (error != null) Text(stringResource(R.string.settings_provider_invalid, error), style = MaterialTheme.typography.bodySmall, color = LocalRoadlyColors.current.danger)
        }
    }
}

// ── À propos ────────────────────────────────────────────────────────────────

@Composable
private fun AboutGroup() {
    val context = LocalContext.current
    val version = remember(context) { context.versionName() }
    SettingsGroup(stringResource(R.string.settings_about)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = RoadlySpacing.m, vertical = RoadlySpacing.s)) {
            if (version != null) {
                StatRow(stringResource(R.string.settings_version), version)
                RowDivider(inset = 0.dp)
                Spacer(Modifier.height(RoadlySpacing.s))
            }
            Text(stringResource(R.string.settings_licenses), style = MaterialTheme.typography.bodySmall, color = LocalRoadlyColors.current.textTertiary)
        }
    }
}

/** `BuildConfig` du module app est inaccessible ici : on lit la version via le PackageManager. */
internal fun Context.versionName(): String? = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0)).versionName
    } else {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0).versionName
    }
} catch (_: PackageManager.NameNotFoundException) {
    null
}

// ── Libellés ────────────────────────────────────────────────────────────────

@Composable
internal fun VehicleType.label(): String = stringResource(
    when (this) {
        VehicleType.CITY -> R.string.settings_vehicle_city
        VehicleType.SEDAN -> R.string.settings_vehicle_sedan
        VehicleType.SUV -> R.string.settings_vehicle_suv
        VehicleType.VAN -> R.string.settings_vehicle_van
        VehicleType.MOTORCYCLE -> R.string.settings_vehicle_motorcycle
        VehicleType.TAXI -> R.string.settings_vehicle_taxi
        VehicleType.TRUCK -> R.string.settings_vehicle_truck
    },
)

@Composable
internal fun FuelType.label(): String = stringResource(
    when (this) {
        FuelType.SP95 -> R.string.settings_fuel_sp95
        FuelType.SP98 -> R.string.settings_fuel_sp98
        FuelType.E10 -> R.string.settings_fuel_e10
        FuelType.E85 -> R.string.settings_fuel_e85
        FuelType.DIESEL -> R.string.settings_fuel_diesel
        FuelType.LPG -> R.string.settings_fuel_lpg
        FuelType.ELECTRIC -> R.string.settings_fuel_electric
    },
)

/** Libellé court pour le sélecteur segmenté ; le détail du mode solaire est donné en sous-titre. */
@Composable
private fun ThemeMode.shortLabel(): String = stringResource(
    when (this) {
        ThemeMode.SYSTEM -> R.string.settings_theme_system
        ThemeMode.LIGHT -> R.string.settings_theme_light
        ThemeMode.DARK -> R.string.settings_theme_dark
        ThemeMode.AMOLED -> R.string.theme_amoled
        ThemeMode.AUTO_SOLAR -> R.string.settings_theme_auto_short
    },
)

@Composable
internal fun CritAir.label(): String = when (this) {
    CritAir.ZERO -> "Crit'Air 0"; CritAir.C1 -> "1"; CritAir.C2 -> "2"; CritAir.C3 -> "3"; CritAir.C4 -> "4"; CritAir.C5 -> "5"
    CritAir.NONE -> stringResource(R.string.settings_critair_none)
}

internal fun String.toFrDoubleOrNull(): Double? = trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }

// ── Commandes vocales ───────────────────────────────────────────────────────

/** Phrases comprises par le bouton micro (interprétées sur le téléphone, sans service d'IA ni clé). */
@Composable
private fun VoiceCommandsGroup() {
    val examples = listOf(
        R.string.settings_voice_ex_home, R.string.settings_voice_ex_go, R.string.settings_voice_ex_avoid, R.string.settings_voice_ex_report,
        R.string.settings_voice_ex_arrival, R.string.settings_voice_ex_remaining, R.string.settings_voice_ex_limit, R.string.settings_voice_ex_fuel,
        R.string.settings_voice_ex_mute, R.string.settings_voice_ex_stop,
        R.string.settings_voice_target, R.string.settings_voice_reminder, R.string.settings_voice_return,
    )
    SettingsGroup(stringResource(R.string.settings_voice_commands_group), footer = stringResource(R.string.settings_voice_commands_footer)) {
        examples.forEachIndexed { i, res -> ListRow(stringResource(res), icon = Icons.Default.Mic, divider = i < examples.lastIndex) }
    }
}
