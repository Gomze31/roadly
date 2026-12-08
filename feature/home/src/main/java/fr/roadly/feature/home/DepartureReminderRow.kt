package fr.roadly.feature.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.roadly.core.common.Formatters
import fr.roadly.core.data.repository.DepartureReminder
import fr.roadly.core.designsystem.component.GlassButton
import fr.roadly.core.designsystem.component.GlassButtonStyle
import fr.roadly.core.designsystem.component.GlassPanel
import fr.roadly.core.designsystem.component.SegmentedControl
import fr.roadly.core.designsystem.component.ToggleRow
import fr.roadly.core.designsystem.theme.RoadlyShapes
import fr.roadly.core.designsystem.theme.RoadlySpacing
import java.time.ZoneId

/**
 * « Me prévenir » sous la carte « Départ » : notification dix minutes avant le départ vers Domicile ou Travail.
 * [targets] = raccourcis définis ; [reminder] = rappel posé ; [problem] = pourquoi il n'a pas pu l'être (expliqué, jamais silencieux).
 */
@Composable
internal fun DepartureReminderRow(
    targets: List<Shortcut>,
    selected: Shortcut?,
    onSelect: (Shortcut) -> Unit,
    reminder: DepartureReminder?,
    problem: ReminderProblem?,
    onToggle: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val names = mapOf(Shortcut.HOME to stringResource(R.string.home_home), Shortcut.WORK to stringResource(R.string.home_work))
    val selectedName = selected?.let { names.getValue(it) }
    val zone = ZoneId.systemDefault()
    val subtitle = when {
        reminder != null -> stringResource(
            // « Arriver à » : l'heure de départ découle d'une durée estimée, elle est donc approximative.
            if (reminder.plan.arrive) R.string.home_reminder_set_estimated else R.string.home_reminder_set,
            Formatters.clockTime(reminder.notifyAtEpochMs, zone), reminder.destinationName, Formatters.clockTime(reminder.departAtEpochMs, zone),
        )
        selectedName == null -> stringResource(R.string.home_reminder_no_destination)
        problem == ReminderProblem.NOTIFICATIONS_OFF -> stringResource(R.string.home_reminder_notifications_off)
        problem == ReminderProblem.DURATION_UNKNOWN -> stringResource(R.string.home_reminder_duration_unknown, selectedName)
        problem == ReminderProblem.TOO_SOON -> stringResource(R.string.home_reminder_too_soon)
        else -> stringResource(R.string.home_reminder_default, selectedName)
    }
    GlassPanel(Modifier.fillMaxWidth(), shape = RoadlyShapes.Panel, contentPadding = 0.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            ToggleRow(
                stringResource(R.string.home_reminder_title), checked = reminder != null, onCheckedChange = onToggle,
                subtitle = subtitle, icon = Icons.Default.Notifications, enabled = reminder != null || selected != null, divider = false,
            )
            // Deux raccourcis définis : choix de la destination tant que le rappel n'est pas posé.
            if (reminder == null && selected != null && targets.size > 1) {
                SegmentedControl(targets, selected, onSelect, label = { names.getValue(it) })
                Spacer(Modifier.height(RoadlySpacing.s))
            }
            if (reminder == null && problem == ReminderProblem.NOTIFICATIONS_OFF) {
                GlassButton(stringResource(R.string.home_reminder_open_settings), onClick = onOpenSettings, style = GlassButtonStyle.Secondary, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(RoadlySpacing.s))
            }
        }
    }
}
