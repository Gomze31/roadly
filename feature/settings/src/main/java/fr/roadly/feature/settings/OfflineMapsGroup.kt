package fr.roadly.feature.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import fr.roadly.core.designsystem.component.IconTileStyle
import fr.roadly.core.designsystem.component.ListRow
import fr.roadly.core.designsystem.component.SettingsGroup
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.map.OfflineMapStore
import fr.roadly.core.map.OfflineMapsSummary
import kotlinx.coroutines.launch

/** Ce que l'écran sait des cartes enregistrées. */
private sealed interface OfflineMapsUi {
    data object Loading : OfflineMapsUi
    data object Unreadable : OfflineMapsUi
    data class Known(val summary: OfflineMapsSummary) : OfflineMapsUi
}

/**
 * Réglages › Données › Cartes hors connexion : nombre de cartes téléchargées depuis l'écran d'itinéraires, taille
 * approximative, et « Tout supprimer » (confirmé : les cartes ne se récupèrent qu'en les retéléchargeant).
 */
@Composable
internal fun OfflineMapsGroup() {
    RoadNetworkGroup()
    val c = LocalRoadlyColors.current
    val context = LocalContext.current.applicationContext
    val store = remember { OfflineMapStore(context) }
    val scope = rememberCoroutineScope()
    var ui by remember { mutableStateOf<OfflineMapsUi>(OfflineMapsUi.Loading) }
    var target by remember { mutableStateOf<fr.roadly.core.map.OfflineMapEntry?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var deleteFailed by remember { mutableStateOf(false) }
    suspend fun refresh() { ui = store.summary()?.let { OfflineMapsUi.Known(it) } ?: OfflineMapsUi.Unreadable }
    LaunchedEffect(Unit) { refresh() }

    val count = (ui as? OfflineMapsUi.Known)?.summary?.count ?: 0
    SettingsGroup(
        stringResource(R.string.settings_offline_maps),
        footer = stringResource(if (deleteFailed) R.string.settings_offline_maps_delete_failed else R.string.settings_offline_maps_footer),
    ) {
        ListRow(
            stringResource(R.string.settings_offline_maps_saved),
            subtitle = when (val u = ui) {
                OfflineMapsUi.Loading -> stringResource(R.string.settings_offline_maps_loading)
                OfflineMapsUi.Unreadable -> stringResource(R.string.settings_offline_maps_unreadable)
                is OfflineMapsUi.Known ->
                    if (u.summary.count == 0) stringResource(R.string.settings_offline_maps_none)
                    else if (u.summary.entries.any { it.bytes == null }) "${u.summary.count} cartes · taille totale inconnue"
                    else stringResource(R.string.settings_offline_maps_summary, u.summary.count, (u.summary.bytes / 1_000_000).toInt())
            },
            icon = Icons.Default.CloudDownload,
        )
        ListRow("Effacer le guidage préparé", subtitle = "Conserve les cartes et le trajet en cours.",
            icon = Icons.Default.Delete, onClick = {
                scope.launch {
                    val ok = fr.roadly.core.navigation.PreparedRoute(context).forget()
                    android.widget.Toast.makeText(context, if (ok) "Guidage préparé effacé" else "Suppression impossible", android.widget.Toast.LENGTH_SHORT).show()
                }
            })
        (ui as? OfflineMapsUi.Known)?.summary?.entries?.forEach { entry ->
            val status = when (entry.complete) {
                true -> "Téléchargée"
                false -> "Incomplète"
                null -> "État inconnu"
            }
            ListRow(entry.name, subtitle = status + (entry.bytes?.let { " · " + android.text.format.Formatter.formatFileSize(context, it) } ?: ""),
                icon = Icons.Default.Delete, onClick = { target = entry; confirm = true })
        }
        ListRow(
            stringResource(R.string.settings_offline_maps_delete), icon = Icons.Default.Delete, iconStyle = IconTileStyle.Danger,
            enabled = count > 0, onClick = { target = null; confirm = true }, divider = false,
        )
    }

    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            containerColor = c.surfaceElevated,
            titleContentColor = c.textPrimary,
            textContentColor = c.textSecondary,
            title = { Text(if (target != null) "Supprimer cette carte ?" else stringResource(R.string.settings_offline_maps_confirm_title)) },
            text = { Text(target?.name ?: stringResource(R.string.settings_offline_maps_confirm_body, count)) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    val entry = target
                    ui = OfflineMapsUi.Loading
                    scope.launch {
                        deleteFailed = !(if (entry == null) store.deleteAll() else store.deleteOne(entry))
                        refresh()
                    }
                }) { Text(stringResource(R.string.settings_offline_maps_confirm_action), color = c.danger) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.settings_cancel), color = c.textSecondary) } },
        )
    }
}
