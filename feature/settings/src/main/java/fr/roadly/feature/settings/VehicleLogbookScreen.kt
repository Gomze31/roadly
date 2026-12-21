package fr.roadly.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EvStation
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TireRepair
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import fr.roadly.core.data.logbook.Due
import fr.roadly.core.data.logbook.DueStatus
import fr.roadly.core.data.logbook.FuelFill
import fr.roadly.core.data.logbook.Logbook
import fr.roadly.core.data.logbook.MaintenanceItem
import fr.roadly.core.data.logbook.MaintenanceKind
import fr.roadly.core.designsystem.component.GlassBottomSheet
import fr.roadly.core.designsystem.component.GlassButton
import fr.roadly.core.designsystem.component.GlassButtonStyle
import fr.roadly.core.designsystem.component.IconTileStyle
import fr.roadly.core.designsystem.component.ListRow
import fr.roadly.core.designsystem.component.RoadlyScreen
import fr.roadly.core.designsystem.component.RoadlyTopBar
import fr.roadly.core.designsystem.component.RoundIconButton
import fr.roadly.core.designsystem.component.SegmentedControl
import fr.roadly.core.designsystem.component.SettingsGroup
import fr.roadly.core.designsystem.component.StatRow
import fr.roadly.core.designsystem.component.Tag
import fr.roadly.core.designsystem.component.ToggleRow
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.designsystem.theme.RoadlySpacing
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.serialization.Serializable

/** Carnet du véhicule : échéances d'entretien et pleins. Ouvert depuis Réglages › Véhicule et depuis « Mon profil ». */
@Serializable object VehicleLogbookRoute

fun NavGraphBuilder.vehicleLogbookScreen(onBack: () -> Unit) { composable<VehicleLogbookRoute> { VehicleLogbookScreen(onBack = onBack) } }

/** Nombre de pleins affichés avant « Afficher les pleins plus anciens ». */
private const val FILLS_SHOWN = 12

private sealed interface LogbookSheet {
    data object Odometer : LogbookSheet
    /** [item] null = nouvelle entrée libre. */
    data class Item(val item: MaintenanceItem?) : LogbookSheet
    data object Fill : LogbookSheet
}

private fun km(value: Int): String = String.format(Locale.FRANCE, "%,d", value)
private fun decimal(value: Double, digits: Int = 1): String = String.format(Locale.FRANCE, "%.${digits}f", value)

@Composable
fun VehicleLogbookScreen(onBack: () -> Unit, vm: VehicleLogbookViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val undo by vm.undo.collectAsStateWithLifecycle()
    var sheet by remember { mutableStateOf<LogbookSheet?>(null) }
    val c = LocalRoadlyColors.current
    RoadlyScreen {
        RoadlyTopBar(title = stringResource(R.string.logbook_title), overline = "Mon véhicule", onBack = onBack, backDescription = stringResource(R.string.settings_back))
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = RoadlySpacing.m, vertical = RoadlySpacing.s)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            undo?.let { last ->
                SettingsGroup(title = null) {
                    Row(Modifier.fillMaxWidth().padding(start = RoadlySpacing.m, end = RoadlySpacing.s), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(if (last is LogbookUndo.Fill) R.string.logbook_fill_removed else R.string.logbook_item_removed),
                            style = MaterialTheme.typography.bodyMedium, color = c.textPrimary, modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = vm::undoRemove) { Text(stringResource(R.string.logbook_undo), color = c.brandBright) }
                    }
                }
            }
            OdometerGroup(ui, onEdit = { sheet = LogbookSheet.Odometer })
            var fuel by rememberSaveable { mutableStateOf(false) }
            val dueCount = ui.snapshot.maintenance.count { (_, due) -> due.status == DueStatus.LATE || due.status == DueStatus.SOON }
            SegmentedControl(
                options = listOf(false, true), selected = fuel, onSelect = { fuel = it },
                label = { if (it) "Pleins · " + ui.fills.size else "Entretien" + if (dueCount > 0) " · $dueCount" else "" },
            )
            if (!fuel) MaintenanceGroup(ui, onOpen = { sheet = LogbookSheet.Item(it) }, onAdd = { sheet = LogbookSheet.Item(null) })
            else FuelGroup(ui, onAdd = { sheet = LogbookSheet.Fill }, onDelete = vm::removeFill, onUseConsumption = vm::useMeasuredConsumption)
            Text(stringResource(R.string.logbook_footer), style = MaterialTheme.typography.bodySmall, color = c.textTertiary, modifier = Modifier.padding(horizontal = 6.dp))
            Spacer(Modifier.height(RoadlySpacing.s))
        }
    }
    when (val s = sheet) {
        null -> Unit
        LogbookSheet.Odometer -> OdometerSheet(ui.snapshot.logbook.odometer?.km, onSave = vm::setOdometer, onDismiss = { sheet = null })
        is LogbookSheet.Item -> ItemSheet(
            item = s.item,
            stored = s.item != null && ui.snapshot.logbook.maintenance.any { it.id == s.item.id },
            newItem = vm::newCustomItem,
            onSave = vm::saveMaintenance,
            onDoneToday = { vm.markDoneToday(it); true },
            onRemove = vm::removeMaintenance,
            onDismiss = { sheet = null },
        )
        LogbookSheet.Fill -> FillSheet(ui.electric, onSave = vm::addFill, onDismiss = { sheet = null })
    }
}

// ── Kilométrage ─────────────────────────────────────────────────────────────

@Composable
private fun OdometerGroup(ui: LogbookUi, onEdit: () -> Unit) {
    val reading = ui.snapshot.logbook.odometer
    val odometer = ui.snapshot.odometer
    SettingsGroup(stringResource(R.string.logbook_odometer)) {
        if (reading == null || odometer == null) {
            ListRow(stringResource(R.string.logbook_odometer_unknown), subtitle = stringResource(R.string.logbook_odometer_unknown_sub), icon = Icons.Default.Speed, iconStyle = IconTileStyle.Neutral, onClick = onEdit, divider = false)
        } else {
            val readOn = LogbookInput.date(Logbook.epochDay(reading.atEpochMs))
            ListRow(
                // « ≈ » dès que le relevé est prolongé par les trajets enregistrés : ce n'est plus une lecture du compteur.
                stringResource(if (odometer.estimated) R.string.logbook_odometer_estimated else R.string.logbook_odometer_exact, km(odometer.km)),
                subtitle = if (odometer.estimated) stringResource(R.string.logbook_odometer_estimated_sub, readOn, km(reading.km)) else stringResource(R.string.logbook_odometer_read_on, readOn),
                icon = Icons.Default.Speed, onClick = onEdit, divider = false,
            )
        }
    }
}

@Composable
private fun OdometerSheet(current: Int?, onSave: (String) -> Boolean, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(current?.toString().orEmpty()) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    LogbookSheetFrame(stringResource(R.string.logbook_odometer), onDismiss) {
        SettingsField(stringResource(R.string.logbook_odometer_field), text, { text = it; invalid = false }, KeyboardType.Number)
        SheetHint(stringResource(if (invalid) R.string.logbook_invalid else R.string.logbook_odometer_hint), error = invalid)
        GlassButton(stringResource(R.string.settings_save), onClick = { if (onSave(text)) onDismiss() else invalid = true }, modifier = Modifier.fillMaxWidth())
    }
}

// ── Entretien ───────────────────────────────────────────────────────────────

@Composable
private fun kindLabel(item: MaintenanceItem): String = when (Logbook.kindOf(item)) {
    MaintenanceKind.TECHNICAL_INSPECTION -> stringResource(R.string.logbook_kind_technical_inspection)
    MaintenanceKind.SERVICE -> stringResource(R.string.logbook_kind_service)
    MaintenanceKind.INSURANCE -> stringResource(R.string.logbook_kind_insurance)
    MaintenanceKind.TYRES -> stringResource(R.string.logbook_kind_tyres)
    MaintenanceKind.TIMING_BELT -> stringResource(R.string.logbook_kind_timing_belt)
    else -> item.label.orEmpty()
}

private fun kindIcon(item: MaintenanceItem): ImageVector = when (Logbook.kindOf(item)) {
    MaintenanceKind.TECHNICAL_INSPECTION -> Icons.Default.Verified
    MaintenanceKind.SERVICE -> Icons.Default.Build
    MaintenanceKind.INSURANCE -> Icons.Default.Shield
    MaintenanceKind.TYRES -> Icons.Default.TireRepair
    MaintenanceKind.TIMING_BELT -> Icons.Default.Settings
    else -> Icons.Default.Event
}

@Composable
private fun dueText(due: Due): String {
    val parts = listOfNotNull(
        due.dueEpochDay?.let { stringResource(R.string.logbook_due_date, LogbookInput.date(it)) },
        due.dueKm?.let { stringResource(if (due.kmLeft == null) R.string.logbook_due_km_missing_odometer else R.string.logbook_due_km, km(it)) },
    )
    return if (parts.isEmpty()) stringResource(R.string.logbook_due_unknown) else parts.joinToString(" · ")
}

/** Pastille d'état d'une échéance ; rien tant que l'échéance n'est pas calculable. */
@Composable
internal fun DueStatusTag(status: DueStatus) {
    val c = LocalRoadlyColors.current
    when (status) {
        DueStatus.OK -> Tag(stringResource(R.string.logbook_status_ok), c.success)
        DueStatus.SOON -> Tag(stringResource(R.string.logbook_status_soon), c.warning)
        DueStatus.LATE -> Tag(stringResource(R.string.logbook_status_late), c.danger)
        DueStatus.UNKNOWN -> Unit
    }
}

@Composable
private fun MaintenanceGroup(ui: LogbookUi, onOpen: (MaintenanceItem) -> Unit, onAdd: () -> Unit) {
    SettingsGroup(stringResource(R.string.logbook_maintenance)) {
        ui.snapshot.maintenance.forEach { (item, due) ->
            ListRow(
                kindLabel(item), subtitle = dueText(due), icon = kindIcon(item),
                iconStyle = when (due.status) { DueStatus.LATE -> IconTileStyle.Danger; DueStatus.SOON -> IconTileStyle.Warning; DueStatus.OK -> IconTileStyle.Brand; DueStatus.UNKNOWN -> IconTileStyle.Neutral },
                onClick = { onOpen(item) },
                trailing = if (due.status == DueStatus.UNKNOWN) null else ({ DueStatusTag(due.status) }),
            )
        }
        if (ui.snapshot.logbook.maintenance.size < Logbook.MAX_MAINTENANCE) {
            ListRow(stringResource(R.string.logbook_add_item), icon = Icons.Default.Add, iconStyle = IconTileStyle.Neutral, onClick = onAdd, chevron = false, divider = false)
        }
    }
}

@Composable
private fun ItemSheet(
    item: MaintenanceItem?,
    stored: Boolean,
    newItem: (String) -> MaintenanceItem,
    onSave: (MaintenanceItem) -> Boolean,
    onDoneToday: (MaintenanceItem) -> Boolean,
    onRemove: (MaintenanceItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val custom = item == null || Logbook.kindOf(item) == MaintenanceKind.CUSTOM
    var label by rememberSaveable { mutableStateOf(item?.label.orEmpty()) }
    var lastDate by rememberSaveable { mutableStateOf(item?.lastDoneEpochDay?.let { LogbookInput.date(it) }.orEmpty()) }
    var lastKm by rememberSaveable { mutableStateOf(item?.lastDoneKm?.toString().orEmpty()) }
    var months by rememberSaveable { mutableStateOf(item?.intervalMonths?.toString().orEmpty()) }
    var intervalKm by rememberSaveable { mutableStateOf(item?.intervalKm?.toString().orEmpty()) }
    var invalid by rememberSaveable { mutableStateOf(false) }

    // Champ vide = non renseigné ; champ rempli mais illisible = saisie refusée (jamais remplacé par une valeur devinée).
    fun form(): MaintenanceItem? {
        fun <T> parse(text: String, read: (String) -> T?): Result<T?> = if (text.isBlank()) Result.success(null) else read(text)?.let { Result.success(it) } ?: Result.failure(IllegalArgumentException())
        val day = parse(lastDate) { LogbookInput.date(it) }.getOrElse { return null }
        val doneKm = parse(lastKm) { LogbookInput.km(it) }.getOrElse { return null }
        val everyMonths = parse(months) { LogbookInput.positiveInt(it, Logbook.MAX_INTERVAL_MONTHS) }.getOrElse { return null }
        val everyKm = parse(intervalKm) { LogbookInput.positiveInt(it, Logbook.MAX_INTERVAL_KM) }.getOrElse { return null }
        val base = item ?: newItem(label)
        return base.copy(label = if (custom) label else null, lastDoneEpochDay = day, lastDoneKm = doneKm, intervalMonths = everyMonths, intervalKm = everyKm)
    }

    LogbookSheetFrame(if (item == null) stringResource(R.string.logbook_add_item) else kindLabel(item), onDismiss) {
        if (custom) SettingsField(stringResource(R.string.logbook_field_label), label, { label = it.take(Logbook.MAX_LABEL_CHARS); invalid = false }, KeyboardType.Text)
        SettingsField(stringResource(R.string.logbook_field_last_date), lastDate, { lastDate = it; invalid = false }, KeyboardType.Number)
        SettingsField(stringResource(R.string.logbook_field_last_km), lastKm, { lastKm = it; invalid = false }, KeyboardType.Number)
        SettingsField(stringResource(R.string.logbook_field_interval_months), months, { months = it; invalid = false }, KeyboardType.Number)
        SettingsField(stringResource(R.string.logbook_field_interval_km), intervalKm, { intervalKm = it; invalid = false }, KeyboardType.Number)
        SheetHint(stringResource(if (invalid) R.string.logbook_invalid else R.string.logbook_item_hint), error = invalid)
        GlassButton(stringResource(R.string.settings_save), onClick = { if (form()?.let(onSave) == true) onDismiss() else invalid = true }, modifier = Modifier.fillMaxWidth())
        GlassButton(stringResource(R.string.logbook_done_today), onClick = { if (form()?.let(onDoneToday) == true) onDismiss() else invalid = true }, modifier = Modifier.fillMaxWidth(), icon = Icons.Default.Check, style = GlassButtonStyle.Secondary)
        if (item != null && stored) {
            GlassButton(stringResource(if (custom) R.string.logbook_delete else R.string.logbook_clear), onClick = { onRemove(item); onDismiss() }, modifier = Modifier.fillMaxWidth(), style = GlassButtonStyle.Danger)
        }
    }
}

// ── Carburant ───────────────────────────────────────────────────────────────

@Composable
private fun consumptionText(value: Double, electric: Boolean?): String = stringResource(
    when (electric) { true -> R.string.logbook_consumption_kwh; false -> R.string.logbook_consumption_l; null -> R.string.logbook_consumption_unit_unknown },
    decimal(value),
)

@Composable
private fun FuelGroup(ui: LogbookUi, onAdd: () -> Unit, onDelete: (FuelFill) -> Unit, onUseConsumption: () -> Unit) {
    val electric = ui.electric == true
    var showAll by rememberSaveable { mutableStateOf(false) }
    val month = remember { DateTimeFormatter.ofPattern("MMMM yyyy", Locale.FRANCE) }
    SettingsGroup(stringResource(if (electric) R.string.logbook_fuel_electric else R.string.logbook_fuel)) {
        if (ui.fills.isNotEmpty()) {
            Column(Modifier.padding(horizontal = RoadlySpacing.m, vertical = RoadlySpacing.s)) {
                // Mesure entre pleins complets seulement : sans elle, la ligne dit ce qu'il manque plutôt qu'un chiffre.
                StatRow(stringResource(R.string.logbook_consumption), ui.stats.averagePer100Km?.let { consumptionText(it, ui.electric) } ?: stringResource(R.string.logbook_consumption_pending))
                ui.stats.costPerKmEur?.let { StatRow(stringResource(R.string.logbook_cost_per_km), stringResource(R.string.logbook_cost_per_km_value, decimal(it, 3))) }
                ui.stats.monthlySpend.take(3).forEach { (m, eur) -> StatRow(stringResource(R.string.logbook_month_spend, m.format(month)), stringResource(R.string.logbook_eur, decimal(eur, 2))) }
            }
        }
        ui.suggestedConsumption?.let { value ->
            ListRow(
                stringResource(R.string.logbook_use_consumption, consumptionText(value, ui.electric)), subtitle = stringResource(R.string.logbook_use_consumption_sub),
                icon = Icons.Default.Check, iconStyle = IconTileStyle.Accent, onClick = onUseConsumption, chevron = false,
            )
        }
        ListRow(
            stringResource(if (electric) R.string.logbook_add_fill_electric else R.string.logbook_add_fill),
            icon = if (electric) Icons.Default.EvStation else Icons.Default.LocalGasStation, onClick = onAdd, chevron = false, divider = ui.fills.isNotEmpty(),
        )
        val perFill = ui.stats.segments.associateBy { it.fillId }
        val shown = if (showAll) ui.fills else ui.fills.take(FILLS_SHOWN)
        shown.forEachIndexed { i, fill ->
            val row = when (ui.electric) { true -> R.string.logbook_fill_row_kwh; false -> R.string.logbook_fill_row_l; null -> R.string.logbook_fill_row_unknown }
            val sub = stringResource(if (fill.full) R.string.logbook_fill_sub_full else R.string.logbook_fill_sub_partial, km(fill.odometerKm))
            val measured = perFill[fill.id]?.let { " · " + consumptionText(it.per100Km, ui.electric) }.orEmpty()
            ListRow(
                stringResource(row, LogbookInput.date(fill.epochDay), decimal(fill.quantity, 2), decimal(fill.totalEur, 2)),
                subtitle = sub + measured, chevron = false, divider = i < shown.lastIndex || shown.size < ui.fills.size,
                trailing = { RoundIconButton(Icons.Default.Delete, stringResource(R.string.logbook_fill_delete), onClick = { onDelete(fill) }, size = 48.dp) },
            )
        }
        if (shown.size < ui.fills.size) {
            ListRow(stringResource(R.string.logbook_fills_more, ui.fills.size - shown.size), onClick = { showAll = true }, chevron = false, divider = false)
        }
    }
}

@Composable
private fun FillSheet(electric: Boolean?, onSave: (Long?, Int?, Double?, Double?, Boolean) -> Boolean, onDismiss: () -> Unit) {
    var date by rememberSaveable { mutableStateOf(LogbookInput.date(LocalDate.now().toEpochDay())) }
    var odometer by rememberSaveable { mutableStateOf("") }
    var quantity by rememberSaveable { mutableStateOf("") }
    var price by rememberSaveable { mutableStateOf("") }
    var full by rememberSaveable { mutableStateOf(true) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    val quantityLabel = when (electric) { true -> R.string.logbook_fill_kwh; false -> R.string.logbook_fill_litres; null -> R.string.logbook_fill_quantity_unknown }
    LogbookSheetFrame(stringResource(if (electric == true) R.string.logbook_add_fill_electric else R.string.logbook_add_fill), onDismiss) {
        SettingsField(stringResource(R.string.logbook_fill_date), date, { date = it; invalid = false }, KeyboardType.Number)
        SettingsField(stringResource(R.string.logbook_fill_odometer), odometer, { odometer = it; invalid = false }, KeyboardType.Number)
        SettingsField(stringResource(quantityLabel), quantity, { quantity = it; invalid = false }, KeyboardType.Decimal)
        SettingsField(stringResource(R.string.logbook_fill_price), price, { price = it; invalid = false }, KeyboardType.Decimal)
        ToggleRow(stringResource(R.string.logbook_fill_full), checked = full, onCheckedChange = { full = it }, subtitle = stringResource(R.string.logbook_fill_full_sub), divider = false)
        if (invalid) SheetHint(stringResource(R.string.logbook_invalid), error = true)
        GlassButton(
            stringResource(R.string.settings_save),
            onClick = {
                val saved = onSave(LogbookInput.date(date), LogbookInput.km(odometer), LogbookInput.decimal(quantity, Logbook.MAX_QUANTITY), LogbookInput.decimal(price, Logbook.MAX_FILL_EUR), full)
                if (saved) onDismiss() else invalid = true
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ── Briques ─────────────────────────────────────────────────────────────────

@Composable
private fun LogbookSheetFrame(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    GlassBottomSheet(onDismiss = onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = RoadlySpacing.m).padding(bottom = RoadlySpacing.l).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(RoadlySpacing.sm),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = LocalRoadlyColors.current.textPrimary)
            content()
        }
    }
}

@Composable
private fun SheetHint(text: String, error: Boolean) {
    val c = LocalRoadlyColors.current
    Text(text, style = MaterialTheme.typography.bodySmall, color = if (error) c.danger else c.textTertiary)
}

// ── Entrée du carnet dans une liste (Réglages › Véhicule) ───────────────────

/** Sous-titre de l'entrée « Carnet du véhicule » : ce qui demande l'attention, sinon la description. */
@Composable
internal fun logbookEntrySubtitle(late: Int, soon: Int): String = when {
    late > 0 -> stringResource(R.string.logbook_entry_late, late)
    soon > 0 -> stringResource(R.string.logbook_entry_soon, soon)
    else -> stringResource(R.string.logbook_entry_subtitle)
}

/** État à signaler sur l'entrée du carnet (pastille), ou null si rien n'est dû. */
internal fun logbookEntryStatus(late: Int, soon: Int): DueStatus? = when {
    late > 0 -> DueStatus.LATE
    soon > 0 -> DueStatus.SOON
    else -> null
}
