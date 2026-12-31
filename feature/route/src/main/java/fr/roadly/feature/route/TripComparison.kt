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

data class TripComparison(val delay: TrafficDelay, val windows: List<Pair<Long, UsualJourney?>>)

@Composable
internal fun TripComparisonSheet(s: RouteUiState.Content, vm: RouteViewModel, close: () -> Unit) {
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
                val percent = ((data?.measuredM ?: 0.0) * 100 / r.distanceMeters.coerceAtLeast(1.0)).roundToInt().coerceIn(0,100)
                Text(if (data == null) "Lecture du trafic…" else if (data.measuredM == 0.0) "Trafic non mesuré"
                    else data.label + " · couverture $percent %")
                Text("Virages serrés ou demi-tours · $turns   /   Incidents connus · " + s.traffic[r.id].orEmpty().size)
                option.cost?.let { Text("Énergie estimée · " + Formatters.euros(it.fuelEur) + " hors péages") }
                result?.windows?.forEach { (start, typical) ->
                    if (typical != null) Text("Départ " + Formatters.clockTime(start, zone) +
                        " · durée habituelle " + Formatters.duration(typical.medianS.toDouble()) + " sur " + typical.count + " trajets")
                }
                Button(onClick = { vm.selectRoute(r.id); close() }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (s.activeId == r.id) "Conserver ce trajet" else "Choisir ce trajet")
                }
            }
            TextButton(onClick = close) { Text("Retour à la carte") }
        }
    }
}
