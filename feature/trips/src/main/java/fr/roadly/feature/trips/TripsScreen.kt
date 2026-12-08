package fr.roadly.feature.trips

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import fr.roadly.core.designsystem.component.GlassButton
import fr.roadly.core.designsystem.component.GlassButtonStyle
import fr.roadly.core.model.Place
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Toll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.input.KeyboardType
import fr.roadly.core.model.MonthStats
import java.time.Month
import java.time.format.TextStyle
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Route
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.roadly.core.common.Formatters
import fr.roadly.core.designsystem.component.EmptyState
import fr.roadly.core.designsystem.component.IconTileStyle
import fr.roadly.core.designsystem.component.ListRow
import fr.roadly.core.designsystem.component.RoadlyScreen
import fr.roadly.core.designsystem.component.RoadlyTopBar
import fr.roadly.core.designsystem.component.RoundButtonStyle
import fr.roadly.core.designsystem.component.RoundIconButton
import fr.roadly.core.designsystem.component.SettingsGroup
import fr.roadly.core.designsystem.component.StatTile
import fr.roadly.core.designsystem.component.SurfaceCard
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.designsystem.theme.RoadlySpacing
import fr.roadly.core.model.Trip
import fr.roadly.core.model.TravelMode
import androidx.compose.material.icons.filled.ElectricScooter
import androidx.compose.material.icons.filled.PedalBike
import kotlin.math.roundToInt
import fr.roadly.core.model.TripStats
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Historique des trajets : bilan du mois, totaux, liste (touchez un trajet pour le rejouer). */
@Composable
fun TripsScreen(onBack: () -> Unit, onOpenTrip: (Long) -> Unit, onFollowTrack: (Place) -> Unit = {}, vm: TripsViewModel = hiltViewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val c = LocalRoadlyColors.current
    // Trajet dont on saisit le péage (boîte de dialogue), null sinon.
    var tollFor by remember { mutableStateOf<Trip?>(null) }
    // Import GPX : sélecteur de documents du système (aucune permission de stockage), lecture bornée dans le ViewModel.
    val gpxImport by vm.gpxImport.collectAsStateWithLifecycle()
    val resolver = LocalContext.current.contentResolver
    val labels = GpxImportLabels(stringResource(R.string.gpx_default_name), stringResource(R.string.gpx_track_start), stringResource(R.string.gpx_via).let { format -> { n: Int -> String.format(Locale.FRANCE, format, n) } })
    var noPicker by remember { mutableStateOf(false) }
    val openGpx = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importGpx(labels) { resolver.openInputStream(uri) }
    }
    LaunchedEffect(gpxImport) {
        (gpxImport as? GpxImportState.Ready)?.let { ready -> vm.gpxImportHandled(); onFollowTrack(ready.destination) }
    }
    RoadlyScreen {
        RoadlyTopBar(stringResource(R.string.trips_title), onBack = onBack, backDescription = stringResource(R.string.trips_back))
        GlassButton(
            stringResource(if (gpxImport == GpxImportState.Working) R.string.gpx_import_working else R.string.gpx_import), icon = Icons.Default.FileOpen, style = GlassButtonStyle.Secondary,
            modifier = Modifier.fillMaxWidth().padding(horizontal = RoadlySpacing.m, vertical = RoadlySpacing.s), enabled = gpxImport != GpxImportState.Working,
            onClick = { runCatching { openGpx.launch(GPX_MIME_TYPES) }.onFailure { noPicker = true } },
        )
        (gpxImport as? GpxImportState.Failed)?.let { failed ->
            GpxNoticeSheet(stringResource(R.string.gpx_import_failed_title), stringResource(failed.error.message()), onDismiss = vm::gpxImportHandled)
        }
        if (noPicker) GpxNoticeSheet(stringResource(R.string.gpx_no_picker_title), stringResource(R.string.gpx_no_picker_body), onDismiss = { noPicker = false })
        if (state.trips.isEmpty()) {
            EmptyState(Icons.Default.History, stringResource(R.string.trips_empty_title), stringResource(R.string.trips_empty_subtitle))
            return@RoadlyScreen
        }
        LazyColumn(contentPadding = PaddingValues(start = RoadlySpacing.m, end = RoadlySpacing.m, top = RoadlySpacing.s, bottom = RoadlySpacing.l), verticalArrangement = Arrangement.spacedBy(RoadlySpacing.l), modifier = Modifier.navigationBarsPadding()) {
            item { StatsCard(stringResource(R.string.trips_month), state.month) }
            item { StatsCard(stringResource(R.string.trips_all), state.all) }
            item {
                SettingsGroup(stringResource(R.string.trips_by_month), footer = stringResource(R.string.trips_by_month_footer)) {
                    state.months.forEachIndexed { i, m -> MonthRow(m, divider = i < state.months.lastIndex) }
                }
            }
            item {
                SettingsGroup(stringResource(R.string.trips_list), footer = stringResource(R.string.trips_footer)) {
                    state.trips.forEachIndexed { i, t ->
                        TripRow(t, onOpen = { onOpenTrip(t.id) }, onDelete = { vm.delete(t.id) }, onToll = { tollFor = t }, divider = i < state.trips.lastIndex)
                    }
                }
            }
        }
    }
    tollFor?.let { t -> TollDialog(t, onSave = { text -> vm.setToll(t.id, text) }, onDismiss = { tollFor = null }) }
}

/** Types proposés au sélecteur : les GPX sont rarement déclarés comme tels, souvent comme XML ou fichier binaire. */
private val GPX_MIME_TYPES = arrayOf("application/gpx+xml", "application/xml", "text/xml", "application/octet-stream")

private fun GpxImportError.message(): Int = when (this) {
    GpxImportError.TOO_LARGE -> R.string.gpx_import_too_large
    GpxImportError.TOO_MANY_POINTS -> R.string.gpx_import_too_many_points
    GpxImportError.INVALID -> R.string.gpx_import_invalid
    GpxImportError.EMPTY -> R.string.gpx_import_empty
    GpxImportError.UNREADABLE -> R.string.gpx_import_unreadable
}

/** Coût d'une période : carburant estimé + péages saisis ; « — » si rien n'est connu. */
private fun totalOrDash(s: TripStats): String = if (s.totalEur > 0) Formatters.euros(s.totalEur) else "—"

@Composable
private fun StatsCard(title: String, s: TripStats) {
    SettingsGroup(title) {
        Row(Modifier.fillMaxWidth().padding(RoadlySpacing.m), horizontalArrangement = Arrangement.SpaceBetween) {
            StatTile(s.trips.toString(), stringResource(R.string.trips_stat_trips))
            StatTile(String.format(Locale.FRANCE, "%.0f", s.distanceM / 1000), stringResource(R.string.trips_stat_km))
            StatTile(Formatters.duration(s.durationS.toDouble()), stringResource(R.string.trips_stat_time))
            // Avec des péages saisis, la tuile additionne les deux et le dit ; sinon c'est le carburant seul, comme avant.
            StatTile(totalOrDash(s), stringResource(if (s.tollEur > 0) R.string.trips_stat_cost_total else R.string.trips_stat_cost))
        }
    }
}

/** Un mois de l'historique : trajets, kilomètres, carburant et péages séparés, puis ce qui manque au total. */
@Composable
private fun MonthRow(m: MonthStats, divider: Boolean) {
    val s = m.stats
    val name = Month.of(m.month).getDisplayName(TextStyle.FULL_STANDALONE, Locale.FRANCE).replaceFirstChar { it.titlecase(Locale.FRANCE) }
    val parts = buildList {
        add(pluralStringResource(R.plurals.trips_month_trips, s.trips, s.trips))
        add(String.format(Locale.FRANCE, "%.0f km", s.distanceM / 1000))
        if (s.costEur > 0) add(stringResource(R.string.trips_month_fuel, Formatters.euros(s.costEur)))
        if (s.tollEur > 0) add(stringResource(R.string.trips_month_toll, Formatters.euros(s.tollEur)))
        if (s.uncosted > 0) add(pluralStringResource(R.plurals.trips_month_uncosted, s.uncosted, s.uncosted))
    }
    ListRow(title = "$name ${m.year}", subtitle = parts.joinToString(" · "), icon = Icons.Default.CalendarMonth, value = totalOrDash(s), divider = divider)
}

/** Saisie du péage payé sur un trajet : aucun barème public fiable, c'est le conducteur qui le sait. */
@Composable
private fun TollDialog(trip: Trip, onSave: (String) -> Boolean, onDismiss: () -> Unit) {
    val c = LocalRoadlyColors.current
    var text by remember { mutableStateOf(trip.tollEur?.let { String.format(Locale.FRANCE, "%.2f", it) } ?: "") }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surfaceElevated,
        titleContentColor = c.textPrimary,
        textContentColor = c.textSecondary,
        title = { Text(stringResource(R.string.trips_toll_title)) },
        text = {
            Column {
                Text(stringResource(R.string.trips_toll_body, trip.destinationName))
                Spacer(Modifier.height(RoadlySpacing.s))
                OutlinedTextField(
                    value = text, onValueChange = { text = it; error = false }, singleLine = true, isError = error,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    label = { Text(stringResource(R.string.trips_toll_label)) },
                    supportingText = { Text(stringResource(if (error) R.string.trips_toll_error else R.string.trips_toll_hint)) },
                )
            }
        },
        confirmButton = { TextButton(onClick = { if (onSave(text)) onDismiss() else error = true }) { Text(stringResource(R.string.trips_toll_save), color = c.brand) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.trips_toll_cancel), color = c.textSecondary) } },
    )
}

@Composable
private fun TripRow(t: Trip, onOpen: () -> Unit, onDelete: () -> Unit, onToll: () -> Unit, divider: Boolean) {
    val c = LocalRoadlyColors.current
    val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.FRANCE).format(Date(t.startedAtEpochMs))
    // Carburant estimé + péage saisi ; le péage est rappelé à part pour qu'on sache ce qui a été tapé.
    val cost = (t.totalCostEur?.let { " · " + Formatters.euros(it) } ?: "") +
        (t.tollEur?.let { " " + stringResource(R.string.trips_row_toll, Formatters.euros(it)) } ?: "")
    // Trottinette : vitesse moyenne et dénivelé (estimé d'après l'analyse de l'itinéraire) en plus.
    val bicycle = t.travelMode == TravelMode.BICYCLE
    val scooter = if (t.travelMode == TravelMode.ELECTRIC_SCOOTER || bicycle) " · ${t.averageSpeedKmh.roundToInt()} km/h" + (t.ascentM?.let { " · D+ ${it.roundToInt()} m" } ?: "") else ""
    ListRow(
        title = (if (t.travelMode == TravelMode.ELECTRIC_SCOOTER) "Trottinette · " else if (bicycle) "Vélo · " else "") + t.destinationName,
        subtitle = "$date · ${Formatters.distance(t.distanceM)} · ${Formatters.duration(t.durationS.toDouble())}$cost$scooter · " + stringResource(if (t.arrived) R.string.trips_arrived else R.string.trips_stopped),
        icon = if (t.travelMode == TravelMode.ELECTRIC_SCOOTER) Icons.Default.ElectricScooter else if (bicycle) Icons.Default.PedalBike else if (t.arrived) Icons.Default.Flag else Icons.Default.Route,
        iconStyle = if (t.arrived) IconTileStyle.Brand else IconTileStyle.Neutral,
        onClick = onOpen, divider = divider,
        trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(RoadlySpacing.xs)) {
                // Péage : voiture et moto seulement.
                if (t.expectsFuelCost) RoundIconButton(Icons.Default.Toll, stringResource(R.string.trips_toll_title), onClick = onToll, size = 36.dp)
                RoundIconButton(Icons.Default.Delete, stringResource(R.string.trips_delete), onClick = onDelete, size = 36.dp)
            }
        },
    )
}
