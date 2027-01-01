package fr.roadly.feature.route

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import fr.roadly.core.common.Formatters
import fr.roadly.core.designsystem.component.GlassBottomSheet
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.navigation.TrafficDelay
import fr.roadly.core.navigation.UsualJourney
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import fr.roadly.core.map.OfflineDownloadState
import fr.roadly.core.map.OfflineMapDownloader

data class TripComparison(val delay: TrafficDelay, val windows: List<Pair<Long, UsualJourney?>>)

@Composable
internal fun TripComparisonSheet(s: RouteUiState.Content, vm: RouteViewModel, style: String, maps: OfflineMapDownloader, close: () -> Unit) {
    val colors = LocalRoadlyColors.current
    val zone = ZoneId.systemDefault()
    val key = s.options.map { it.route.id }
    val results = remember(key, s.departAtEpochMs) { mutableStateMapOf<String, TripComparison>() }
    LaunchedEffect(key, s.departAtEpochMs) {
        while (true) {
            for (option in s.options) results[option.route.id] = vm.compare(option, s.departAtEpochMs)
            kotlinx.coroutines.delay(120_000L)
        }
    }
    GlassBottomSheet(onDismiss = close) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Comparer les trajets", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Text("Le retard s’applique uniquement aux portions mesurées. Les durées habituelles viennent des trajets enregistrés sur ce téléphone.")
            for (option in s.options) {
                val r = option.route
                val result = results[r.id]
                val data = result?.delay
                val seconds = data?.seconds ?: 0
                val scheduled = s.departAtEpochMs.coerceAtLeast(System.currentTimeMillis())
                val eta = scheduled + ((r.durationSeconds + seconds) * 1000).toLong()
                val turns = r.maneuvers.count { it.type.name.startsWith("SHARP_") || it.type.name.startsWith("UTURN_") }
                HorizontalDivider()
                Text(option.label, style = MaterialTheme.typography.titleMedium, color = colors.brandBright)
                Text(Formatters.clockTime(eta, zone) + "  ·  " + Formatters.duration(r.durationSeconds + seconds) +
                    "  ·  " + Formatters.distance(r.distanceMeters), style = MaterialTheme.typography.titleLarge)
                val heights = r.elevationM
                if (heights != null && heights.size > 1 && heights.all { it in -450.0..9000.0 }) {
                    val low = heights.min()
                    val high = heights.max()
                    Text("Altitude du trajet · ${low.roundToInt()} à ${high.roundToInt()} m")
                    val line = remember(heights) {
                        androidx.compose.ui.graphics.Path().apply {
                            heights.forEachIndexed { index, h ->
                                val x = index.toFloat() / heights.lastIndex
                                val y = (0.5 - (h - (high + low) / 2) / maxOf(20.0, high - low) * 0.86).toFloat()
                                if (index == 0) moveTo(x, y) else lineTo(x, y)
                            }
                        }
                    }
                    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(54.dp)) {
                        val path = androidx.compose.ui.graphics.Path().apply {
                            addPath(line)
                            transform(androidx.compose.ui.graphics.Matrix().apply { scale(size.width, size.height) })
                        }
                        drawPath(path, colors.brandBright, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                    }
                }
                val percent = ((data?.measuredM ?: 0.0) * 100 / r.distanceMeters.coerceAtLeast(1.0)).roundToInt().coerceIn(0,100)
                Text(if (data == null) "Lecture du trafic…" else if (data.measuredM == 0.0) "Trafic non mesuré"
                    else data.label + " · couverture $percent %")
                Text("Virages serrés ou demi-tours · $turns   /   Incidents connus · " + s.traffic[r.id].orEmpty().size)
                option.cost?.let { Text("Énergie estimée · " + Formatters.euros(it.fuelEur) + " hors péages") }
                if (s.activeId == r.id && s.stops.isEmpty()) FuelPlan(vm, r, close)
                val observed = result?.windows.orEmpty().mapNotNull { (start, usual) -> usual?.let { start to it } }
                val earliest = observed.minByOrNull { (start, usual) -> start + usual.medianS * 1000L }
                if (observed.size >= 2 && earliest != null) {
                    Text("Arrivée habituelle la plus tôt · " + Formatters.clockTime(earliest.first + earliest.second.medianS * 1000L, zone) +
                        " en partant à " + Formatters.clockTime(earliest.first, zone), color = colors.brandBright)
                }
                result?.windows?.forEach { (start, typical) ->
                    if (typical != null) Text("Départ " + Formatters.clockTime(start, zone) +
                        " · durée habituelle " + Formatters.duration(typical.medianS.toDouble()) + " sur " + typical.count + " trajets")
                }
                Button(onClick = { vm.selectRoute(r.id); close() }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (s.activeId == r.id) "Conserver ce trajet" else "Choisir ce trajet")
                }
            }
            val context = androidx.compose.ui.platform.LocalContext.current
            val scope = rememberCoroutineScope()
            var busy by remember { mutableStateOf(false) }
            var issue by remember { mutableStateOf<String?>(null) }
            s.options.firstOrNull { it.route.id == s.activeId }?.let { CorridorDownloads(it.route, vm, maps, style) }
            if (s.options.none { it.route.id.startsWith("local-") }) {
                Text("Le calcul local remplace les options. Les évitements sont des préférences. Sans étapes ni options, BRouter installé sur ce téléphone peut recevoir les deux points.")
                OutlinedButton(onClick = {
                    busy = true
                    scope.launch {
                        try {
                            issue = vm.calculateLocal(context)
                            if (issue == null) close()
                        } finally { busy = false }
                    }
                }, enabled = !busy) { Text(if (busy) "Calcul local…" else "Calculer hors connexion") }
                issue?.let { Text(it) }
            }
            TextButton(onClick = close) { Text("Retour à la carte") }
        }
    }
}

@Composable
private fun FuelPlan(vm: RouteViewModel, route: fr.roadly.core.model.Route, close: () -> Unit) {
    var now by remember { mutableStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (true) { kotlinx.coroutines.delay(15000); now = android.os.SystemClock.elapsedRealtime() }
    }
    val range = vm.usableRange(now) ?: return
    if (route.distanceMeters < range * 1000.0) return
    val scope = rememberCoroutineScope()
    var loading by remember(route.id) { mutableStateOf(false) }
    var places by remember(route.id) { mutableStateOf<List<fr.roadly.core.model.Place>?>(null) }
    Text("Plein à prévoir · $range km estimés avec une marge de 20 %. Vérifiez la jauge et le détour.")
    OutlinedButton(enabled = !loading, onClick = {
        scope.launch {
            loading = true
            try { places = vm.planFuel(route) } finally { loading = false }
        }
    }) { Text(if (loading) "Recherche…" else "Stations avant la réserve") }
    if (places?.isEmpty() == true) Text("Aucun prix récent à proximité du point de recherche.")
    places.orEmpty().forEach { station ->
        TextButton(onClick = { vm.addStop(station); close() }) { Text("Ajouter · " + station.name) }
    }
}

@Composable
private fun CorridorDownloads(route: fr.roadly.core.model.Route, vm: RouteViewModel, maps: OfflineMapDownloader, style: String) {
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val network = fr.roadly.core.map.RoadNetwork
    val scope = rememberCoroutineScope()
    val zones = remember(route.id) { network.corridor(route.geometry) }
    var inventory by remember { mutableStateOf<Map<String, Long>?>(null) }
    var active by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var status by remember { mutableStateOf("") }
    LaunchedEffect(route.id) { inventory = network.inventory(context) }
    val sizes = inventory ?: return
    val missing = zones.filter { it in network.areas && (sizes[it] ?: 0L) == 0L }
    Text("Réseau routier BRouter · " + zones.joinToString { network.areas[it] ?: it })
    if (zones.any { it !in network.areas }) Text("Certaines portions sont hors des zones proposées.")
    var includeMap by remember(route.id) { mutableStateOf(false) }
    var department by remember(route.id) { mutableStateOf("") }
    val mapState by maps.state.collectAsState()
    val address = vm.addressIndex
    val canAdd = department.isEmpty() || fr.roadly.core.data.OfflineAddresses.valid(department)
    if (active == null) {
        if (style.isNotBlank()) FilterChip(selected = includeMap, onClick = { includeMap = !includeMap },
            label = { Text("Inclure la carte du trajet") })
        if (address != null) OutlinedTextField(department, { department = it.uppercase().trim().take(3) },
            label = { Text("Adresses · département facultatif") }, singleLine = true, isError = !canAdd)
    }
    if (status.isNotBlank()) Text(status)
    if (active != null) {
        TextButton(onClick = { active?.cancel() }) { Text("Annuler les téléchargements") }
    } else if (missing.isNotEmpty() || includeMap || department.isNotEmpty()) {
        Text("Fichiers volumineux. Gardez cet écran ouvert en Wi-Fi. Une carte déjà lancée poursuit son téléchargement indépendamment.")
        OutlinedButton(enabled = canAdd && mapState !is OfflineDownloadState.Downloading, onClick = {
            active = scope.launch {
                try {
                    missing.forEachIndexed { index, tile ->
                        network.download(context, tile) { pct -> status = "Zone ${index + 1}/${missing.size} · $tile · $pct %" }
                        inventory = network.inventory(context)
                    }
                    if (department.isNotBlank() && address != null) {
                        status = "Préparation des adresses"
                        address.download(department) { count -> status = "Indexation · $count adresses" }
                    }
                    if (includeMap) {
                        status = "Téléchargement du fond de carte"
                        maps.download(style, route.geometry, "Roadly · corridor")
                        val result = maps.state.first { it !is OfflineDownloadState.Downloading }
                        if (result is OfflineDownloadState.Failed) {
                            status = "Échec de la carte · " + result.reason
                            return@launch
                        }
                    }
                    includeMap = false
                    department = ""
                    status = "Téléchargement terminé"
                } catch (e: kotlinx.coroutines.CancellationException) {
                    status = "Interrompu. Les zones terminées restent disponibles."
                    throw e
                } catch (_: Exception) { status = "Vérifiez la connexion, les transferts en cours et l’espace disponible." }
                finally { active = null }
            }
        }) { Text("Préparer hors ligne · ${missing.size} zone(s) routière(s)") }
    } else if (zones.isNotEmpty() && zones.all { it in network.areas }) Text("Réseau des zones traversées installé")
}
