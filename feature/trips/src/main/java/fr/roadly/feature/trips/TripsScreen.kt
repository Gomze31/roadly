package fr.roadly.feature.trips

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ElectricScooter
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PedalBike
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Toll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.roadly.core.common.Formatters
import fr.roadly.core.designsystem.component.EmptyState
import fr.roadly.core.designsystem.component.GlassButton
import fr.roadly.core.designsystem.component.GlassButtonStyle
import fr.roadly.core.designsystem.component.GlassChip
import fr.roadly.core.designsystem.component.GlassSearchBar
import fr.roadly.core.designsystem.component.IconTileStyle
import fr.roadly.core.designsystem.component.ListRow
import fr.roadly.core.designsystem.component.RoadlyScreen
import fr.roadly.core.designsystem.component.RoadlyTopBar
import fr.roadly.core.designsystem.component.RoundIconButton
import fr.roadly.core.designsystem.component.SettingsGroup
import fr.roadly.core.designsystem.component.StatTile
import fr.roadly.core.designsystem.component.SurfaceCard
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.designsystem.theme.RoadlySpacing
import fr.roadly.core.model.MonthStats
import fr.roadly.core.model.Place
import fr.roadly.core.model.TravelMode
import fr.roadly.core.model.Trip
import fr.roadly.core.model.TripStats
import java.text.DateFormat
import java.time.Month
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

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
        RoadlyTopBar(stringResource(R.string.trips_title), overline = "Journal de bord", onBack = onBack, backDescription = stringResource(R.string.trips_back))
        GlassButton(
            stringResource(if (gpxImport == GpxImportState.Working) R.string.gpx_import_working else R.string.gpx_import), icon = Icons.Default.FileOpen, style = GlassButtonStyle.Secondary,
            modifier = Modifier.fillMaxWidth().padding(horizontal = RoadlySpacing.m, vertical = RoadlySpacing.s), enabled = gpxImport != GpxImportState.Working,
            onClick = { runCatching { openGpx.launch(GPX_MIME_TYPES) }.onFailure { noPicker = true } },
        )
        (gpxImport as? GpxImportState.Failed)?.let { failed ->
            GpxNoticeSheet(stringResource(R.string.gpx_import_failed_title), stringResource(failed.error.message()), onDismiss = vm::gpxImportHandled)
        }
        if (noPicker) GpxNoticeSheet(stringResource(R.string.gpx_no_picker_title), stringResource(R.string.gpx_no_picker_body), onDismiss = { noPicker = false })
        if (!state.hasHistory) {
            EmptyState(Icons.Default.History, stringResource(R.string.trips_empty_title), stringResource(R.string.trips_empty_subtitle))
            return@RoadlyScreen
        }
        val filter by vm.filter.collectAsStateWithLifecycle()
        val focus = LocalFocusManager.current
        var deleting by remember { mutableStateOf<Trip?>(null) }
        var expanded by remember { mutableStateOf(false) }
        LazyColumn(contentPadding = PaddingValues(RoadlySpacing.m), verticalArrangement = Arrangement.spacedBy(RoadlySpacing.sm), modifier = Modifier.navigationBarsPadding().imePadding()) {
            item {
                GlassSearchBar(filter.query, { vm.filter.value = filter.copy(query = it.take(100)) },
                    stringResource(R.string.history_search), onSearch = { focus.clearFocus() })
            }
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlassChip(stringResource(R.string.trips_month), { vm.filter.value = filter.copy(month = !filter.month) }, selected = filter.month)
                    TravelMode.entries.forEach { mode ->
                        val label = when (mode) {
                            TravelMode.CAR -> "Voiture"
                            TravelMode.MOTORCYCLE -> "Moto"
                            TravelMode.ELECTRIC_SCOOTER -> "Trottinette"
                            TravelMode.BICYCLE -> "Vélo"
                        }
                        GlassChip(label, { vm.filter.value = filter.copy(mode = mode.takeUnless { filter.mode == it }) }, selected = filter.mode == mode)
                    }
                }
            }
            if (state.trips.isEmpty()) item {
                GlassButton(stringResource(R.string.history_reset), modifier = Modifier.fillMaxWidth(), onClick = { vm.filter.value = HistoryFilter() })
            } else {
                item { StatsCard(stringResource(if (filter == HistoryFilter()) R.string.trips_all else R.string.history_result), state.all) }
                if (!filter.month) item {
                    SettingsGroup(null, footer = if (expanded) stringResource(R.string.trips_by_month_footer) else null) {
                        ListRow(stringResource(R.string.trips_by_month), icon = Icons.Default.CalendarMonth,
                            value = if (expanded) "Réduire" else "Voir", onClick = { expanded = !expanded }, divider = expanded)
                        if (expanded) state.months.forEachIndexed { i, m -> MonthRow(m, divider = i < state.months.lastIndex) }
                    }
                }
                item { Text(stringResource(R.string.trips_footer), style = MaterialTheme.typography.bodySmall, color = c.textSecondary) }
                items(state.trips, key = { it.id }) { t ->
                    SurfaceCard(Modifier.fillMaxWidth()) {
                        TripRow(t, onOpen = { onOpenTrip(t.id) }, onDelete = { deleting = t }, onToll = { tollFor = t }, divider = false)
                    }
                }
            }
        }
        deleting?.let { t ->
            AlertDialog(onDismissRequest = { deleting = null },
                title = { Text(stringResource(R.string.history_remove)) },
                text = { Text(stringResource(R.string.history_remove_detail, t.destinationName)) },
                confirmButton = { TextButton(onClick = { deleting = null; vm.delete(t.id) }) { Text(stringResource(R.string.trips_delete)) } },
                dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.trips_toll_cancel)) } })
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
        Column(Modifier.fillMaxWidth().padding(RoadlySpacing.m), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row {
                StatTile(Formatters.distance(s.distanceM), "Distance", Modifier.weight(1f), valueColor = LocalRoadlyColors.current.brand)
                StatTile(Formatters.duration(s.durationS.toDouble()), stringResource(R.string.trips_stat_time), Modifier.weight(1f))
            }
            Row {
                StatTile(s.trips.toString(), stringResource(R.string.trips_stat_trips), Modifier.weight(1f))
                StatTile(totalOrDash(s), stringResource(if (s.tollEur > 0) R.string.trips_stat_cost_total else R.string.trips_stat_cost), Modifier.weight(1f))
            }
            if (s.uncosted > 0) Text(pluralStringResource(R.plurals.history_unknown_fuel, s.uncosted, s.uncosted), style = MaterialTheme.typography.bodySmall, color = LocalRoadlyColors.current.textSecondary)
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
        onClick = onOpen, chevron = false, divider = divider, subtitleLines = 6,
        trailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(RoadlySpacing.xs)) {
                // Péage : voiture et moto seulement.
                if (t.expectsFuelCost) RoundIconButton(Icons.Default.Toll, stringResource(R.string.trips_toll_title), onClick = onToll, size = 48.dp)
                RoundIconButton(Icons.Default.Delete, stringResource(R.string.trips_delete), onClick = onDelete, size = 48.dp)
            }
        },
    )
}
