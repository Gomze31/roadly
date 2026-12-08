package fr.roadly.feature.trips

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import fr.roadly.core.data.logbook.LogbookSnapshot
import fr.roadly.core.data.logbook.VehicleLogbookStatus
import fr.roadly.core.designsystem.component.IconTileStyle
import fr.roadly.core.designsystem.component.ListRow
import fr.roadly.core.designsystem.component.Tag
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/** État du carnet du véhicule pour son entrée dans « Mon profil » (lecture seule). */
@HiltViewModel
class LogbookEntryViewModel @Inject constructor(status: VehicleLogbookStatus) : ViewModel() {
    val snapshot: StateFlow<LogbookSnapshot> = status.snapshot.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LogbookSnapshot())
}

/** Entrée « Carnet du véhicule » : une échéance due ou en retard s'y signale (sous-titre et pastille), sans notification. */
@Composable
internal fun LogbookEntryRow(onClick: () -> Unit, vm: LogbookEntryViewModel = hiltViewModel()) {
    val snapshot by vm.snapshot.collectAsStateWithLifecycle()
    val c = LocalRoadlyColors.current
    val late = snapshot.late
    val soon = snapshot.soon
    ListRow(
        stringResource(R.string.profile_logbook),
        subtitle = when {
            late > 0 -> stringResource(R.string.profile_logbook_late, late)
            soon > 0 -> stringResource(R.string.profile_logbook_soon, soon)
            else -> stringResource(R.string.profile_logbook_subtitle)
        },
        icon = Icons.Default.Build,
        iconStyle = when { late > 0 -> IconTileStyle.Danger; soon > 0 -> IconTileStyle.Warning; else -> IconTileStyle.Brand },
        onClick = onClick,
        divider = false,
        trailing = when {
            late > 0 -> ({ Tag(stringResource(R.string.profile_logbook_tag_late), c.danger) })
            soon > 0 -> ({ Tag(stringResource(R.string.profile_logbook_tag_soon), c.warning) })
            else -> null
        },
    )
}
