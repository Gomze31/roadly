package fr.roadly.feature.navigation

import fr.roadly.core.navigation.measuredAhead
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import fr.roadly.core.common.Formatters
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.roadly.core.designsystem.component.GlassPanel
import fr.roadly.core.designsystem.component.GlassBottomSheet
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.map.MapController
import fr.roadly.core.map.TrafficFeatures
import fr.roadly.core.model.Route
import fr.roadly.core.model.TrafficLevel
import fr.roadly.core.navigation.RouteTraffic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Composable
internal fun TrafficOverlay(vm: NavigationViewModel, map: MapController, route: Route?) {
    LaunchedEffect(map, route) {
        map.setTraffic(TrafficFeatures.EMPTY)
        if (route != null && !vm.scooterMode && !vm.bicycleMode) {
            vm.routeTraffic.map { if (it.routeId == route.id) it.spans else emptyList() }.distinctUntilChanged().collect { spans ->
                map.setTraffic(withContext(Dispatchers.Default) { TrafficFeatures.build(route.geometry, spans) })
            }
        }
    }
    DisposableEffect(map) { onDispose { map.setTraffic(TrafficFeatures.EMPTY) } }
}

@Composable
internal fun TrafficPanel(vm: NavigationViewModel, landscape: Boolean, expanded: Boolean) {
    val data by vm.routeTraffic.collectAsStateWithLifecycle()
    if (landscape && !expanded && data.notices.isEmpty() && data.offer == null && data.delay.seconds < 60 && (data.deltaS ?: 0) < 60) return
    val configured by vm.communityEnabled.collectAsStateWithLifecycle()
    TrafficCard(data, vm::loadAlternatives, vm::answerDetour, vm::setAutomaticDetours) {
        ConvoyPanel(vm.convoy, configured)
    }
}

@Composable
internal fun TrafficCard(
    data: RouteTraffic, onAlternatives: () -> Unit = {},
    onDetour: (Boolean) -> Unit = {}, onAutomatic: (Boolean) -> Unit = {},
    convoy: @Composable () -> Unit = {},
) {
    val c = LocalRoadlyColors.current
    var details by remember { mutableStateOf(false) }
    val first = data.notices.firstOrNull()
    GlassPanel(Modifier.fillMaxWidth().padding(bottom = 6.dp).heightIn(min = 48.dp), contentPadding = 12.dp,
        onClick = { details = true }, onClickLabel = "Voir le trafic du trajet") {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                val dot = first?.level?.let { Color(android.graphics.Color.parseColor(it.color)) }
                    ?: if (first == null) c.textSecondary else c.warning
                Box(Modifier.size(10.dp).background(dot, CircleShape))
                Text(data.headline, Modifier.weight(1f), color = c.textPrimary, style = MaterialTheme.typography.labelLarge,
                    maxLines = if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.2f) 2 else 1,
                    overflow = TextOverflow.Ellipsis)
                Text(if (data.delay.seconds >= 60) "+${data.delay.minutes} min ›" else "Trafic ›", color = c.textSecondary, style = MaterialTheme.typography.labelLarge)
            }
            TrafficStrip(data)
            data.offer?.let { offer ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Détour · −${offer.gainMinutes} min", Modifier.weight(1f), color = c.textPrimary)
                    TextButton(onClick = { onDetour(false) }) { Text("Garder") }
                    Button(onClick = { onDetour(true) }) { Text("Prendre") }
                }
            }
        }
    }
    if (details) GlassBottomSheet(onDismiss = { details = false }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Trafic sur le trajet", modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Text("Bison Futé · Rennes Métropole / Autoroutes Trafic · Bordeaux Métropole · Nantes Métropole · Eurométropole de Strasbourg (SIRAC)", style = MaterialTheme.typography.bodyMedium)
            val horizon = minOf(30_000.0, data.remainingM)
            if (horizon > 0 && data.routeId != null) {
                val covered = measuredAhead(data.spans, data.positionM, horizon)
                Text("Circulation mesurée sur " + Formatters.distance(covered) + " / " + Formatters.distance(horizon),
                    style = MaterialTheme.typography.titleMedium)
                TrafficStrip(data)
                Text(if (covered == 0.0) "Aucune mesure sur cette portion. Des incidents peuvent néanmoins être signalés."
                    else "Les parties grises ne sont pas renseignées.", style = MaterialTheme.typography.bodySmall)
            }
            val delay = data.delay
            Text(delay.label, style = MaterialTheme.typography.titleLarge)
            Text(delay.coverageLabel(data.remainingM, data.now))
            delay.projectedSeconds?.let { forecast ->
                Text("Au passage · retard possible " + delayText(forecast) + " selon la tendance des tronçons mesurés")
            }
            delay.oldestMs?.let {
                Text("Vitesses moyennes sur ${Formatters.distance(delay.measuredM)} · mesure la plus ancienne il y a ${age(data, it)}. Retard déjà inclus dans l’arrivée.")
            }
            if (delay.sections.isNotEmpty()) {
                Text("Ralentissements à venir", style = MaterialTheme.typography.titleMedium)
                delay.sections.take(5).forEach { s ->
                    val where = if (s.distanceM < 30) "Ici" else "Dans " + Formatters.distance(s.distanceM)
                    val projection = s.projectedKmh?.let { " · tendance au passage ≈ $it km/h" }.orEmpty()
                    Text("$where sur ${Formatters.distance(s.lengthM)} · +${delayText(s.seconds)}\n${s.speedKmh} km/h mesurés$projection")
                }
                if (delay.sections.take(5).any { it.projectedKmh != null })
                    Text("Projection indicative sur deux relevés récents. Le guidage utilise les vitesses mesurées.", style = MaterialTheme.typography.bodySmall)
            }
            data.usual?.let {
                Text("Durée habituelle · ${Formatters.duration(it.medianS.toDouble())}", style = MaterialTheme.typography.titleMedium)
                it.slowZones.firstOrNull { zone -> zone.atM > data.positionM }?.let { zone ->
                    Text("Allure souvent lente dans " + Formatters.distance(zone.atM - data.positionM) +
                        " · ${zone.slow} trajets sur ${zone.samples} sous 18 km/h en moyenne sur 500 m. Historique local, cause inconnue.")
                }
                data.usualDeltaS?.let { delta ->
                    val sign = if (delta > 0) "de plus" else "de moins"
                    Text(if (kotlin.math.abs(delta) < 60) "Arrivée prévue dans vos temps habituels"
                        else "Estimation avec trafic · ${kotlin.math.abs(delta) / 60} min $sign que d’habitude")
                }
                Text("Médiane de ${it.count} trajets similaires à cette heure, enregistrés sur ce téléphone. Hors calcul du trafic actuel.")
            }
            data.deltaS?.let { delta ->
                val label = when {
                    delta >= 60 -> "${delta / 60} min de retard"
                    delta <= -60 -> "${-delta / 60} min d’avance"
                    else -> "Moins d’une minute d’écart"
                }
                Text("$label depuis le dernier calcul, pauses comprises.")
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                value = data.automatic, role = Role.Switch, onValueChange = onAutomatic,
            ), verticalAlignment = Alignment.CenterVertically) {
                Text("Détours automatiques pour ce trajet", Modifier.weight(1f))
                Switch(checked = data.automatic, onCheckedChange = null)
            }
            Text("Gain estimé d’au moins 3 min et 5 %. Les étapes sont conservées. Sans cette option, Roadly demande votre accord.", style = MaterialTheme.typography.bodySmall)
            Button(onClick = { details = false; onAlternatives() }, modifier = Modifier.fillMaxWidth()) {
                Text("Comparer les itinéraires")
            }
            if (data.incidentTime == null) Text("Incidents indisponibles ou trop anciens.")
            else Text("Incidents publiés il y a ${age(data, data.incidentTime ?: 0)}.")
            if (data.spans.isEmpty()) Text("Pas de couleurs de circulation disponibles sur la suite du trajet.")
            if (data.notices.isEmpty()) Text(data.headline)
            data.notices.sortedBy { it.distanceM }.forEach { item ->
                HorizontalDivider()
                Text(item.text, style = MaterialTheme.typography.titleMedium)
                Text(if (item.level == null) "Incident signalé" else "Mesure de circulation · ${age(data, item.stamp)}",
                    style = MaterialTheme.typography.bodySmall)
            }
            HorizontalDivider()
            TrafficLevel.entries.forEach { level ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(12.dp).background(Color(android.graphics.Color.parseColor(level.color)), CircleShape))
                    Text(level.label)
                }
            }
            Text("La couleur habituelle du trajet indique une absence de mesure. Les zones de vigilance restent prioritaires.")
            convoy()
        }
    }
}

private fun age(data: RouteTraffic, time: Long): String {
    val minutes = (data.now - time) / 60_000
    return if (minutes < 1) "moins d’une minute" else "$minutes min"
}

/** Les portions grises gardent leur longueur, y compris les lacunes entre stations. */
@Composable
private fun TrafficStrip(data: RouteTraffic) {
    val horizon = minOf(30_000.0, data.remainingM)
    if (horizon <= 0 || data.spans.isEmpty()) return
    val neutral = LocalRoadlyColors.current.textSecondary.copy(alpha = .35f)
    Canvas(Modifier.fillMaxWidth().padding(top = 6.dp).height(5.dp)) {
        fun x(m: Double) = ((m - data.positionM) / horizon).coerceIn(0.0, 1.0).toFloat() * size.width
        drawRect(neutral)
        for (span in data.spans) {
            val left = x(span.startM)
            val width = x(span.endM) - left
            if (width > 0) drawRect(Color(android.graphics.Color.parseColor(span.level.color)), Offset(left, 0f), Size(width, size.height))
        }
    }
}

private fun delayText(seconds: Int) = if (seconds < 60) "$seconds s" else Formatters.duration(seconds.toDouble())

@Composable
internal fun JourneySheet(vm: NavigationViewModel, state: NavigationUiState,
    events: List<fr.roadly.core.designsystem.component.HorizonItem>, close: () -> Unit) {
    val data by vm.routeTraffic.collectAsStateWithLifecycle()
    val c = LocalRoadlyColors.current
    var trafficOnly by remember { mutableStateOf(false) }
    GlassBottomSheet(onDismiss = close) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)) {
            Text("Sur mon trajet", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            if (state.gpsLost || state.rerouting) {
                Text("En attente du guidage")
                return@Column
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Ma position", Modifier.weight(1f), color = c.brandBright)
                FilterChip(trafficOnly, { trafficOnly = !trafficOnly }, { Text("Trafic seul") })
            }
            val upcoming = buildList {
                if (!trafficOnly) events.filter { it.kind != fr.roadly.core.designsystem.component.HorizonKind.ARRIVAL }
                    .forEach { add(it.distanceM to it.label) }
                if (data.routeId == state.route?.id) {
                    data.notices.filter { it.level != TrafficLevel.FREE }.forEach { add(it.distanceM to it.text) }
                    data.delay.sections.forEach {
                        add(it.distanceM to (Formatters.distance(it.distanceM) + " · retard estimé +" + delayText(it.seconds)))
                    }
                }
            }.sortedBy { it.first }.take(30)
            if (upcoming.isEmpty()) Text("Aucun événement renseigné")
            upcoming.forEach { (_, label) ->
                Row(Modifier.heightIn(min = 48.dp).height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.width(24.dp).fillMaxHeight()) {
                        drawLine(c.brandBright, Offset(center.x, 0f), Offset(center.x, size.height), 2.dp.toPx())
                        drawCircle(c.brandBright, 6.dp.toPx())
                        drawCircle(c.textPrimary, 2.dp.toPx())
                    }
                    Text(label, Modifier.padding(8.dp), color = c.textPrimary)
                }
            }
            Text("Arrivée · " + state.etaClock + " · " + state.remainingDistance, style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = close) { Text("Retour à la carte") }
        }
    }
}
