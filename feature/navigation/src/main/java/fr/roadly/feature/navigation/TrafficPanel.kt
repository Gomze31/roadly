package fr.roadly.feature.navigation

import androidx.compose.foundation.Canvas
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
    if (landscape && !expanded && data.notices.isEmpty()) return
    TrafficCard(data, vm::loadAlternatives)
}

@Composable
internal fun TrafficCard(data: RouteTraffic, onAlternatives: () -> Unit = {}) {
    val c = LocalRoadlyColors.current
    var details by remember { mutableStateOf(false) }
    val first = data.notices.firstOrNull()
    GlassPanel(Modifier.fillMaxWidth().padding(bottom = 6.dp), contentPadding = 12.dp,
        onClick = { details = true }, onClickLabel = "Voir le trafic du trajet") {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                val dot = first?.level?.let { Color(android.graphics.Color.parseColor(it.color)) }
                    ?: if (first == null) c.textSecondary else c.warning
                Box(Modifier.size(10.dp).background(dot, CircleShape))
                Text(data.headline, Modifier.weight(1f), color = c.textPrimary, style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Trafic ›", color = c.textSecondary, style = MaterialTheme.typography.labelLarge)
            }
            TrafficStrip(data)
        }
    }
    if (details) GlassBottomSheet(onDismiss = { details = false }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Trafic sur le trajet", style = MaterialTheme.typography.headlineSmall)
            Text("Bison Futé · réseau national non concédé", style = MaterialTheme.typography.bodyMedium)
            if (data.remainingM > 0 && data.spans.isNotEmpty()) {
                Text("Maintenant → ${Formatters.distance(minOf(30_000.0, data.remainingM))}")
                TrafficStrip(data)
                Text("Gris · aucune mesure", style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = { details = false; onAlternatives() }, modifier = Modifier.fillMaxWidth()) {
                Text("Comparer les itinéraires")
            }
            if (data.incidentTime == null) Text("Incidents indisponibles ou trop anciens.")
            else Text("Incidents publiés il y a ${age(data, data.incidentTime ?: 0)}.")
            if (data.spans.isEmpty()) Text("Aucune mesure récente de circulation sur la suite du trajet.")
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
