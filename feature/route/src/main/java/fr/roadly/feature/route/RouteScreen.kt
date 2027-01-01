package fr.roadly.feature.route

import kotlinx.coroutines.launch
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import fr.roadly.core.map.RouteLabelPlacement
import fr.roadly.core.data.traffic.asReport
import kotlin.math.roundToInt
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AltRoute
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Subway
import androidx.compose.material.icons.filled.Toll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.roadly.core.common.Formatters
import fr.roadly.core.designsystem.component.ErrorState
import fr.roadly.core.designsystem.component.GlassButton
import fr.roadly.core.designsystem.component.GlassButtonStyle
import fr.roadly.core.designsystem.component.GlassChip
import fr.roadly.core.designsystem.component.GlassIconButton
import fr.roadly.core.designsystem.component.GlassPanel
import fr.roadly.core.designsystem.component.IconTile
import fr.roadly.core.designsystem.component.IconTileStyle
import fr.roadly.core.designsystem.component.LoadingRow
import fr.roadly.core.designsystem.component.OverlineText
import fr.roadly.core.designsystem.component.RouteHeadline
import fr.roadly.core.designsystem.component.RouteOptionRow
import fr.roadly.core.designsystem.component.RowDivider
import fr.roadly.core.designsystem.component.SegmentedControl
import fr.roadly.core.designsystem.component.userMessage
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.designsystem.theme.RoadlySpacing
import fr.roadly.core.map.RoadlyMap
import fr.roadly.core.map.OfflineMapDownloader
import fr.roadly.core.scooter.map.ScooterRouteFeatures
import fr.roadly.core.designsystem.component.TravelModeSelector
import fr.roadly.core.designsystem.component.rememberVoiceInput
import androidx.compose.ui.platform.LocalContext
import fr.roadly.core.map.rememberMapController
import fr.roadly.core.model.Place
import fr.roadly.core.model.PlaceKind
import fr.roadly.core.model.RoutePreferences
import fr.roadly.core.routing.RouteOption
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteScreen(
    isDark: Boolean,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onStartNavigation: (begin: () -> Boolean) -> Unit,
    onAddStop: () -> Unit,
    onSwap: (RouteRoute) -> Unit = {},
    onSearchFuel: () -> Unit = {},
    vm: RouteViewModel = hiltViewModel(),
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val favorite by vm.isFavorite.collectAsStateWithLifecycle()
    val c = LocalRoadlyColors.current
    val map = rememberMapController(routePreview = true)
    val density = LocalDensity.current
    var showTimePicker by remember { mutableStateOf(false) }
    var compare by remember { mutableStateOf(false) }
    var detailsOpen by rememberSaveable { mutableStateOf(false) }
    var zfeShown by remember { mutableStateOf<fr.roadly.core.data.zfe.ZfeCrossing?>(null) }
    var trafficShown by remember { mutableStateOf<List<fr.roadly.core.data.traffic.TrafficHit>?>(null) }
    var batteryDialog by remember { mutableStateOf(false) }
    var weatherShown by remember { mutableStateOf(false) }
    var chargePlanShown by remember { mutableStateOf(false) }
    var breakShown by remember { mutableStateOf(false) }
    var panelCollapsed by rememberSaveable { mutableStateOf(false) }
    // Zones couvertes par l'en-tête et le panneau (coordonnées de l'écran), pour ne rien dessiner dessous.
    var headerBounds by remember { mutableStateOf(Rect.Zero) }
    var panelBounds by remember { mutableStateOf(Rect.Zero) }
    val myPosition = stringResource(R.string.route_from_my_position)
    val context = LocalContext.current
    val offlineDownloader = remember { OfflineMapDownloader(context.applicationContext) }
    val offline by offlineDownloader.state.collectAsStateWithLifecycle()
    // Fin du téléchargement dite par un message bref (deux lignes au plus sur Android 12+) : le panneau n'a pas la place.
    val offlineDone = (offline as? fr.roadly.core.map.OfflineDownloadState.Done)?.let { stringResource(R.string.route_offline_done_message, (it.bytes / 1_000_000).toInt()) }
    val offlineFailed = (offline as? fr.roadly.core.map.OfflineDownloadState.Failed)?.let { stringResource(R.string.route_offline_failed, it.reason) }
    LaunchedEffect(offlineDone, offlineFailed) {
        (offlineDone ?: offlineFailed)?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show() }
    }
    // l'assistant vocal : reconnaissance vocale du système, réponse calculée sur les données du moteur.
    val listen = rememberVoiceInput("Votre question", onText = vm::onAssistantText)

    // Réglage « Partir sans choisir l'itinéraire » : même chemin que le bouton de départ (autorisations comprises).
    val immediateStart by vm.immediateStart.collectAsStateWithLifecycle()
    LaunchedEffect(immediateStart) { if (immediateStart) { vm.consumeImmediateStart(); onStartNavigation(vm::startGuidance) } }
    fr.roadly.core.designsystem.component.SystemBarIcons(darkIcons = !isDark)
    LaunchedEffect(isDark) { vm.setDarkTheme(isDark) }
    LaunchedEffect(c.routeActive, c.routeInactive, c.routeCasing) { map.setRouteColors(c.routeActive.toHex(), c.routeInactive.toHex(), c.routeCasing.toHex()) }
    var prepareId by remember { mutableStateOf<String?>(null) }
    val saveScope = androidx.compose.runtime.rememberCoroutineScope()
    prepareId?.let { id ->
        AlertDialog(onDismissRequest = { prepareId = null },
            title = { Text("Enregistrer aussi le guidage ?") },
            text = { Text("Le dernier tracé préparé sera remplacé. Pendant 48 h, choisissez à nouveau cette destination depuis le tracé pour retrouver les indications si le réseau manque. Sans mise à jour des fermetures.") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = {
                prepareId = null
                saveScope.launch {
                    val ok = vm.prepareOffline(id)
                    android.widget.Toast.makeText(context, if (ok) "Guidage enregistré" else "Enregistrement impossible", android.widget.Toast.LENGTH_LONG).show()
                }
            }) { Text("Enregistrer") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { prepareId = null }) { Text("Carte seule") } })
    }
    val phase = state.phase
    LaunchedEffect((phase as? RouteUiState.Content)?.activeId) {
        if ((phase as? RouteUiState.Content)?.activeId?.startsWith("offline-") == true)
            android.widget.Toast.makeText(context, "Tracé enregistré · fermetures et recalcul indisponibles hors ligne", android.widget.Toast.LENGTH_LONG).show()
    }

    // Premier contact avec l'écran : l'utilisateur choisit lui-même, le départ immédiat est abandonné (le geste n'est pas consommé).
    val cancelImmediate = Modifier.pointerInput(Unit) {
        awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); vm.cancelImmediateStart() }
    }
    BoxWithConstraints(Modifier.fillMaxSize().then(cancelImmediate)) {
        val landscape = maxWidth > maxHeight
        val panelLimit = maxHeight * 0.56f
        // Incidents officiels de l'itinéraire choisi sur la carte (icônes des signalements).
        LaunchedEffect((phase as? RouteUiState.Content)?.traffic, (phase as? RouteUiState.Content)?.activeId) {
            val content = phase as? RouteUiState.Content
            val now = System.currentTimeMillis()
            map.setReports(content?.traffic?.get(content.activeId).orEmpty().map { it.asReport(now) })
        }
        // Périmètres des ZFE traversées (une seule fois par agglomération, couleur selon le verdict le plus strict).
        LaunchedEffect((phase as? RouteUiState.Content)?.zfe) {
            map.setZfeZones(fr.roadly.core.map.ZfeFeatures.build(zfeShapes((phase as? RouteUiState.Content)?.zfe.orEmpty())))
        }
        // Garder le cadrage manuel quand seul le trajet sélectionné ou son trafic change.
        val content = phase as? RouteUiState.Content
        val selected = content?.options?.firstOrNull { it.route.id == content.activeId }?.route
        var flight by remember(selected?.id) { mutableStateOf(false) }
        val paths = content?.options?.map { it.route.geometry }
        LaunchedEffect(paths, landscape, panelCollapsed, maxWidth, panelLimit, flight) {
            if (!flight && paths != null) {
                // Marges : en-tête en haut, panneau « Votre choix » en bas (portrait) ou à gauche (paysage).
                with(density) {
                    if (landscape) map.fitBounds(paths.flatten(), (maxWidth * 0.5f).roundToPx(), 48.dp.roundToPx(), 48.dp.roundToPx(), 48.dp.roundToPx())
                    else {
                        val bottom = if (panelCollapsed) 140.dp else panelLimit
                        val top = minOf(320.dp, (maxHeight - bottom) * 0.8f)
                        map.fitBounds(paths.flatten(), 60.dp.roundToPx(), top.roundToPx(), 60.dp.roundToPx(), bottom.roundToPx())
                    }
                }
            }
        }
        LaunchedEffect(phase) {
            when (phase) {
                is RouteUiState.Content -> {
                    map.setRoutes(phase.options.map { it.route }, phase.activeId)
                    // Trottinette : tracé actif coloré par type de voie (piste, bande, voie verte, route partagée, vigilance).
                    val active = phase.options.firstOrNull { it.route.id == phase.activeId }
                    map.setScooterRoute(if (active?.scooter != null) ScooterRouteFeatures.build(active.route.geometry, active.scooter?.analysis) else ScooterRouteFeatures.EMPTY)
                    // Parking choisi comme arrivée : la destination demandée reste repérée sur la carte.
                    map.setMarkers(listOfNotNull(Place("dest", phase.destinationName, null, vm.destinationPoint, PlaceKind.ADDRESS, "local"), vm.parkedFor))
                }
                // Position inconnue : on montre la destination pour que l'utilisateur sache où appuyer longuement.
                is RouteUiState.NoOrigin -> {
                    map.setMarkers(listOf(Place("dest", phase.destinationName, null, vm.destinationPoint, PlaceKind.ADDRESS, "local")))
                    map.moveTo(vm.destinationPoint, 12.0)
                }
                else -> Unit
            }
        }

        // La carte reste affichée dans tous les états (appui long = choix de l'origine).
        if (state.styleUrl.isNotEmpty()) {
            RoadlyMap(styleUrl = state.styleUrl, controller = map, modifier = Modifier.fillMaxSize(), onRouteClick = if (flight) null else vm::selectRoute, onMapLongClick = if (flight) null else ({ vm.setOrigin(it) }))
        }

        if (!flight && content != null && selected != null) {
            content.weather[selected.id]?.let { PrecipitationMarkers(map, it) }
        }
        if (flight && selected != null) {
            val buildings by vm.previewBuildings.collectAsStateWithLifecycle(initialValue = false)
            // La caméra pilote la carte pendant le survol. Seuls les contrôles au-dessus répondent.
            Box(Modifier.fillMaxSize().pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                }
            })
            RouteFlight(map, selected, content.destinationName, buildings, c.buildings3d.toHex()) {
                if (!landscape && content.scooter == null) panelCollapsed = true
                flight = false
            }
            return@BoxWithConstraints
        }
        val canFly = selected != null && selected.geometry.size > 1 && selected.distanceMeters > 0
        if (landscape && canFly) GlassChip("Survol 3D", { flight = true },
            modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp), selected = true)
        // Durées sur les tracés alternatifs, au point de séparation.
        if (content != null && content.options.size > 1) {
            val labels = remember(content.options, content.activeId) {
                content.options.filter { it.route.id != content.activeId }.mapNotNull { o ->
                    RouteLabelPlacement.labelPoint(o.route.geometry, content.options.filter { it !== o }.map { it.route.geometry })?.let { o.route.id to it }
                }
            }
            val tick by map.cameraTick.collectAsStateWithLifecycle()
            // Une étiquette dont le point passe sous l'en-tête ou le panneau n'est pas affichée : elle transparaissait
            // derrière le verre et se mêlait aux pastilles de mode (constaté sur le HONOR).
            val labelMargin = with(density) { 28.dp.toPx() }
            // Projeter en une fois. La visibilité des étiquettes change pendant la recomposition.
            val projected = remember(map, tick, labels) {
                labels.mapNotNull { (id, point) ->
                    map.toScreen(point)?.let { id to Offset(it.x, it.y) }
                }
            }
            for ((id, at) in projected) {
                androidx.compose.runtime.key(id) {
                    if (!headerBounds.inflate(labelMargin).contains(at) && !panelBounds.inflate(labelMargin).contains(at)) {
                        val option = content.options.first { it.route.id == id }
                        ChooseLabel(
                            duration = fr.roadly.core.common.Formatters.duration(option.route.durationSeconds),
                            onClick = { vm.selectRoute(id) },
                            modifier = Modifier.offset { IntOffset(at.x.roundToInt(), at.y.roundToInt()) }
                                .graphicsLayer { translationX = -size.width / 2f; translationY = -size.height / 2f },
                        )
                    }
                }
            }
        }

        val destinationName = (phase as? RouteUiState.Content)?.destinationName ?: (phase as? RouteUiState.NoOrigin)?.destinationName ?: ""
        val originLabel = vm.originName?.ifBlank { null } ?: myPosition
        val onSwapClick: (() -> Unit)? = { vm.swapped(myPosition)?.let(onSwap) }
        val header: @Composable () -> Unit = {
            Column(verticalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
                RouteTopBar(destinationName, favorite, vm::toggleFavorite, onPickTime = { showTimePicker = true }, onClose = onBack)
                RouteFromBar(originLabel, onSwapClick)
                if (state.scooterAvailable) TravelModeSelector(state.travelMode, vm::setTravelMode)
                state.assistantReply?.let { AssistantBubble(it) }
            }
        }
        val panelModifier = if (landscape) {
            Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(0.48f).statusBarsPadding().navigationBarsPadding().padding(RoadlySpacing.screenEdge)
        } else {
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = panelLimit).navigationBarsPadding().padding(RoadlySpacing.screenEdge)
        }

        if (!landscape) {
            Column(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(RoadlySpacing.screenEdge)) {
                Box(Modifier.onGloballyPositioned { headerBounds = it.boundsInRoot() }) { header() }
                // Boutons latéraux : stations à gauche, repli du panneau à droite.
                Row(Modifier.fillMaxWidth().padding(top = RoadlySpacing.sm), verticalAlignment = Alignment.Top) {
                    SideRoundButton(Icons.Default.LocalGasStation, stringResource(R.string.route_fuel), tint = c.textPrimary, onClick = onSearchFuel)
                    Spacer(Modifier.weight(1f))
                    if (canFly) {
                        GlassChip("Survol 3D", { flight = true }, selected = true)
                        Spacer(Modifier.weight(1f))
                    }
                    if (content != null && content.scooter == null) {
                        val angle by animateFloatAsState(if (panelCollapsed) 180f else 0f, label = "chevron")
                        SideRoundButton(
                            Icons.Default.KeyboardArrowDown, stringResource(if (panelCollapsed) R.string.route_expand else R.string.route_collapse),
                            tint = c.textPrimary, onClick = { panelCollapsed = !panelCollapsed }, iconModifier = Modifier.rotate(angle),
                        )
                    }
                }
            }
        }

        // Paysage : l'en-tête et le panneau défilent ensemble, « Rouler » reste épinglé en bas, toujours sous le pouce.
        val panelBody: @Composable () -> Unit = {
            if (landscape) header()
            when (val s = phase) {
                RouteUiState.Loading -> GlassPanel(Modifier.fillMaxWidth()) { LoadingRow(stringResource(R.string.route_loading)) }
                is RouteUiState.NoOrigin -> GlassPanel(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile(Icons.Default.MyLocation, style = IconTileStyle.Warning, size = 44.dp)
                        Spacer(Modifier.width(RoadlySpacing.sm))
                        Column {
                            Text(stringResource(R.string.route_no_origin_title), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                            Text(stringResource(R.string.route_no_origin_body), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                        }
                    }
                }
                is RouteUiState.Error -> GlassPanel(Modifier.fillMaxWidth()) {
                    var busy by remember(s) { mutableStateOf(false) }
                    var issue by remember(s) { mutableStateOf<String?>(null) }
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        ErrorState(s.error.userMessage(), onRetry = vm::retry)
                        Text("Roadly utilise les régions téléchargées dans Réglages → Données. À défaut, le départ et l’arrivée sont transmis à BRouter si installé.")
                        androidx.compose.material3.TextButton(enabled = !busy, onClick = {
                            busy = true
                            saveScope.launch { try { issue = vm.calculateLocal(context) } finally { busy = false } }
                        }) { Text(if (busy) "Calcul local…" else "Calculer hors connexion") }
                        issue?.let { Text(it) }
                    }
                }
                is RouteUiState.Content -> if (s.scooter != null) ScooterChoicePanel(
                    s, offline, onSelect = vm::selectRoute, onPreferences = vm::setScooterPreferences, onBattery = vm::setBattery,
                    onDownload = {
                        val active = s.options.firstOrNull { it.route.id == s.activeId } ?: s.options.first()
                        offlineDownloader.download(state.styleUrl, active.route.geometry, "Roadly · ${s.destinationName}")
                    },
                    onAssistant = listen, onStart = { onStartNavigation(vm::startGuidance) },
                ) else {
                    AnimatedVisibility(!panelCollapsed) {
                        RouteChoicePanel(
                            s, detailsOpen, onToggleDetails = { detailsOpen = !detailsOpen },
                            onSelect = vm::selectRoute, onPickTime = { showTimePicker = true }, onOpenSettings = onOpenSettings,
                            onPreferences = vm::setPreferences,
                            onAddStop = onAddStop, onMoveStop = vm::moveStop, onRemoveStop = vm::removeStop, onOptimize = vm::optimizeStops,
                            onZfe = { zfeShown = it },
                            onTraffic = { trafficShown = it },
                            onBattery = { batteryDialog = true },
                            onChargers = { if (vm.chargersAvailable) vm.loadChargers() else batteryDialog = true },
                            onWeather = { weatherShown = true },
                            onParkings = if (vm.parkingsAvailable) vm::loadParkings else null,
                            parkingChosen = vm.parkedFor != null,
                            onAddChargePlan = vm::addChargePlan,
                            onChargePlan = { chargePlanShown = true },
                            onBreak = { breakShown = true },
                            onCompare = { compare = true },
                            // Carte hors connexion du corridor du trajet choisi, comme en trottinette.
                            offline = offline,
                            onDownload = {
                                val active = s.options.firstOrNull { it.route.id == s.activeId } ?: s.options.first()
                                if (s.stops.isEmpty() && !active.route.id.startsWith("offline-")) prepareId = active.route.id
                                offlineDownloader.download(state.styleUrl, active.route.geometry, "Roadly · ${s.destinationName}")
                            },
                        )
                    }
                }
            }
        }
        Column(panelModifier.onGloballyPositioned { panelBounds = it.boundsInRoot() }, verticalArrangement = Arrangement.spacedBy(RoadlySpacing.sm)) {
            if (landscape) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(RoadlySpacing.sm)) { panelBody() }
            } else {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(RoadlySpacing.sm)) { panelBody() }
            }
            if ((phase as? RouteUiState.Content)?.scooter == null && phase is RouteUiState.Content) RollButton(onClick = { onStartNavigation(vm::startGuidance) })
        }
    }

    zfeShown?.let { z -> ZfeDialog(z, onOpenVehicle = onOpenSettings, onDismiss = { zfeShown = null }) }
    trafficShown?.let { hits -> TrafficDialog(hits, onDismiss = { trafficShown = null }) }
    if (batteryDialog) {
        val ev = (state.phase as? RouteUiState.Content)?.ev
        EvBatteryDialog(
            ev?.batteryKwh, ev?.chargePct, onSave = { kwh, pct -> vm.setEvBattery(kwh, pct); batteryDialog = false }, onDismiss = { batteryDialog = false },
            onChargers = if (vm.chargersAvailable) ({ batteryDialog = false; vm.loadChargers() }) else null,
        )
    }
    val chargers by vm.chargersUi.collectAsStateWithLifecycle()
    if (chargers != ChargersUi.Hidden) ChargersSheet(chargers, onPick = vm::addCharger, onRetry = vm::loadChargers, onDismiss = vm::dismissChargers)
    val parkings by vm.parkingUi.collectAsStateWithLifecycle()
    if (parkings != ParkingUi.Hidden) ParkingSheet(parkings, onPick = vm::chooseParking, onBackToDestination = vm::clearParking, onRetry = vm::loadParkings, onDismiss = vm::dismissParkings)
    if (weatherShown) {
        // La prévision peut disparaître (autre variante, autre heure) pendant que la feuille est ouverte : elle se referme.
        val report = (state.phase as? RouteUiState.Content)?.let { it.weather[it.activeId] }
        if (report != null) WeatherSheet(report, ZoneId.systemDefault(), onDismiss = { weatherShown = false }) else weatherShown = false
    }
    if (chargePlanShown) {
        // Le plan peut disparaître (autre variante, batterie modifiée) pendant que la feuille est ouverte : elle se referme.
        val content = state.phase as? RouteUiState.Content
        val plan = content?.let { it.chargePlan[it.activeId] } as? ChargePlanUi.Plan
        if (plan != null) ChargePlanSheet(plan, content?.stops.orEmpty(),onAdd = { chargePlanShown = false; vm.addChargePlan() }, onDismiss = { chargePlanShown = false }) else chargePlanShown = false
    }
    if (breakShown) {
        val content = state.phase as? RouteUiState.Content
        val suggestion = content?.let { it.restBreak[it.activeId] }
        if (suggestion != null) BreakSheet(suggestion, content?.stops.orEmpty(),ZoneId.systemDefault(), onAdd = { breakShown = false; vm.addRestArea(it) }, onDismiss = { breakShown = false }) else breakShown = false
    }

    if (compare && phase is RouteUiState.Content) TripComparisonSheet(phase, vm, state.styleUrl, offlineDownloader) { compare = false }
    if (showTimePicker) {
        val now = Instant.now().atZone(ZoneId.systemDefault())
        val tp = rememberTimePickerState(initialHour = now.hour, initialMinute = now.minute, is24Hour = true)
        val content = phase as? RouteUiState.Content
        var arriveMode by remember { mutableStateOf(content?.arriveAtEpochMs != null) }
        // TimePickerDialog absent du Material 3 du BOM : AlertDialog + TimePicker ; « Partir à » ou « Arriver à ».
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            containerColor = c.surfaceElevated,
            confirmButton = { GlassButton(stringResource(R.string.route_time_confirm), onClick = {
                var target = now.withHour(tp.hour).withMinute(tp.minute).withSecond(0)
                if (target.isBefore(now)) target = target.plusDays(1)
                val ms = target.toInstant().toEpochMilli()
                if (arriveMode) vm.setArriveAt(ms) else vm.setDepartAt(ms)
                showTimePicker = false
            }) },
            dismissButton = { GlassButton(stringResource(R.string.route_time_now), onClick = { vm.setDepartAt(System.currentTimeMillis()); showTimePicker = false }, style = GlassButtonStyle.Secondary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(RoadlySpacing.sm)) {
                    SegmentedControl(listOf(false, true), arriveMode, { arriveMode = it }, { if (it) arriveLabel else departLabel })
                    if (arriveMode) Text(stringResource(R.string.route_arrive_note), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
                    TimePicker(state = tp)
                }
            },
        )
    }
}

/** Réponse de l'assistant vocal (texte de ce qui a été prononcé). */
@Composable
private fun AssistantBubble(text: String) {
    val c = LocalRoadlyColors.current
    GlassPanel(Modifier.fillMaxWidth(), contentPadding = RoadlySpacing.sm) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = c.textPrimary)
    }
}

private const val departLabel = "Partir à"
private const val arriveLabel = "Arriver à"

private fun Color.toHex(): String = String.format(Locale.ROOT, "#%06X", 0xFFFFFF and toArgb())
