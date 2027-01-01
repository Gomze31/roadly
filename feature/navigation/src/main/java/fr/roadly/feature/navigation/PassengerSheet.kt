package fr.roadly.feature.navigation

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.roadly.core.common.Formatters
import fr.roadly.core.designsystem.component.GlassBottomSheet
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import java.util.Locale
import java.time.ZoneId
import kotlin.math.*

@Composable
internal fun PassengerSheet(vm: NavigationViewModel, state: NavigationUiState, close: () -> Unit) {
    val route = state.route ?: return
    val traffic by vm.routeTraffic.collectAsStateWithLifecycle()
    val progress = state.progress
    val context = LocalContext.current
    val colors = LocalRoadlyColors.current
    val now by produceState(System.currentTimeMillis()) {
        while (true) { kotlinx.coroutines.delay(2000); value = System.currentTimeMillis() }
    }
    val pos = remember(now, state.gpsLost) { if (state.gpsLost) null else vm.positionNow() }
    val coordinates = pos?.let { String.format(Locale.ROOT, "%.5f, %.5f", it.point.lat, it.point.lon) }
    var failed by remember { mutableStateOf(false) }
    val forecast by produceState<fr.roadly.core.navigation.RouteWeatherReport?>(null, route.id) {
        val elapsed = route.durationSeconds - (progress?.remainingDurationS ?: route.durationSeconds)
        value = vm.forecastForTrip(route, now - (elapsed.coerceAtLeast(0.0) * 1000).toLong())
    }
    val line = remember(route.id) {
        val points = route.geometry
        val scale = cos(Math.toRadians(points.first().lat))
        val left = points.minOf { it.lon }
        val north = points.maxOf { it.lat }
        val width = (points.maxOf { it.lon } - left) * scale
        val height = north - points.minOf { it.lat }
        val span = max(width, height).coerceAtLeast(.00001)
        fun project(p: fr.roadly.core.model.GeoPoint) = Offset(
            (((p.lon - left) * scale - width / 2) / span).toFloat(),
            (((north - p.lat) - height / 2) / span).toFloat())
        val sampled = points.indices.step(maxOf(1,points.size / 600)).map { project(points[it]) } + project(points.last())
        sampled to ::project
    }
    GlassBottomSheet(onDismiss = close) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Vue passager", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Text(state.etaClock + "  ·  " + state.remainingDuration + "  ·  " + state.remainingDistance,
                style = MaterialTheme.typography.titleLarge)
            Canvas(Modifier.fillMaxWidth().height(170.dp)) {
                fun project(p: Offset) = center + p * (size.minDimension * .88f)
                val path = Path()
                line.first.forEachIndexed { index, p ->
                    val q = project(p)
                    if (index == 0) path.moveTo(q.x, q.y) else path.lineTo(q.x, q.y)
                }
                drawPath(path, colors.brandBright, style = Stroke(4.dp.toPx()))
                drawCircle(colors.textPrimary, 6.dp.toPx(), project(line.first.last()))
                if (progress != null && !state.gpsLost && !state.rerouting) {
                    val car = project(line.second(progress.snapped))
                    drawCircle(colors.textPrimary, 9.dp.toPx(), car)
                    drawCircle(colors.brandBright, 6.dp.toPx(), car)
                }
            }
            if (traffic.routeId == route.id) Text(traffic.delay.label)
            forecast?.points?.filter { it.alongM >= (progress?.distanceAlongM ?: 0.0) }?.forEach { p ->
                val label = if (p.isArrival) "Arrivée" else Formatters.clockTime(p.passingEpochMs, ZoneId.systemDefault())
                val conditions = (p.hazards.map { it.label } + listOfNotNull(
                    "Soleil bas de face".takeIf { p.lowSun },
                    p.crosswind?.takeIf { it >= 35 }?.let { "Vent latéral · $it km/h" }
                )).joinToString()
                Text(listOfNotNull(label, p.weather.temperatureC?.let { "${it.roundToInt()} °C" },
                    p.weather.precipitationMm?.let { "$it mm" }, conditions.ifBlank { null }).joinToString(" · "))
            }
            HorizontalDivider()
            Text("Ma position GPS", style = MaterialTheme.typography.titleMedium)
            Text(if (pos != null) "$coordinates · précision ± ${ceil(pos.accuracyM).toInt()} m" else "Position récente indisponible")
            Button(onClick = {
                val fix = vm.positionNow()
                if (fix == null) { failed = true; return@Button }
                val coords = String.format(Locale.ROOT, "%.5f, %.5f", fix.point.lat, fix.point.lon)
                val body = "Position ponctuelle à " + Formatters.clockTime(fix.timestampMs, ZoneId.systemDefault()) +
                    " · " + coords + " (± " + ceil(fix.accuracyM).toInt() + " m). Arrivée estimée " + state.etaClock
                val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body)
                failed = runCatching { context.startActivity(Intent.createChooser(share, "Partager une fois")) }.isFailure
            }, enabled = pos != null) { Text("Partager ma position et mon arrivée") }
            if (failed) Text("Partage indisponible. Vérifiez la position GPS.")
            val host by vm.family.server.collectAsStateWithLifecycle()
            val live by vm.family.status.collectAsStateWithLifecycle()
            HorizontalDivider()
            Text("Suivi familial", style = MaterialTheme.typography.titleMedium)
            if (live.message.isNotEmpty()) Text(live.message)
            if (live.active) {
                Button(onClick = vm.family::stop) { Text("Arrêter le partage") }
                live.code?.let { code ->
                    OutlinedButton(onClick = {
                        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, code)
                        failed = runCatching { context.startActivity(Intent.createChooser(intent, "Code privé Roadly")) }.isFailure
                    }) { Text("Envoyer le code de suivi") }
                }
            } else if (host.isNotBlank()) {
                Text("Pendant 30 minutes maximum, $host recevra ma position arrondie à 0,001° et mon heure d’arrivée. Toute personne disposant du code pourra me suivre sur ce serveur, même si je ferme ce panneau. Arrêt à la fin du guidage.")
                OutlinedButton(onClick = vm.family::start, enabled = pos != null && !state.gpsLost) {
                    Text("Partager pendant 30 min")
                }
            } else Text("Configurez un serveur commun dans Réglages → Communauté pour partager en direct.")
            TextButton(onClick = close) { Text("Retour aux indications") }
        }
    }
}
