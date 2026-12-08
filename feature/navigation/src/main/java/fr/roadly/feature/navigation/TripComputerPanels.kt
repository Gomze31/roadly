package fr.roadly.feature.navigation

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import fr.roadly.core.common.Formatters
import fr.roadly.core.designsystem.component.GlassBottomSheet
import fr.roadly.core.designsystem.component.GlassButton
import fr.roadly.core.designsystem.component.GlassButtonStyle
import fr.roadly.core.designsystem.component.StatTile
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.designsystem.theme.Overline
import fr.roadly.core.designsystem.theme.RoadlyShapes
import fr.roadly.core.designsystem.theme.RoadlySpacing
import fr.roadly.core.navigation.TripStats
import fr.roadly.core.navigation.TripSummary
import java.util.Locale
import kotlin.math.roundToInt

private const val UNKNOWN = "—"

@Composable
private fun speedText(kmh: Double?): String = kmh?.let { stringResource(R.string.trip_speed_kmh, it.roundToInt()) } ?: UNKNOWN

/**
 * « Ordinateur de bord » de la conduite libre : bandeau repliable sous les compteurs. Une valeur que le GPS ne donne pas
 * s'affiche « — ».
 */
@Composable
internal fun TripComputerSection(trip: TripStats, expanded: Boolean, onToggle: () -> Unit, onReset: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalRoadlyColors.current
    Column(modifier.fillMaxWidth().animateContentSize(), verticalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
        Row(
            Modifier.fillMaxWidth().clip(RoadlyShapes.Chip)
                .clickable(
                    onClickLabel = stringResource(if (expanded) R.string.trip_computer_hide else R.string.trip_computer_show),
                    role = Role.Button, onClick = onToggle,
                )
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.trip_computer_title).uppercase(Locale.FRANCE), style = Overline, color = c.textSecondary, modifier = Modifier.weight(1f))
            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null, tint = c.textSecondary)
        }
        if (expanded) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
                StatTile(speedText(trip.averageMovingKmh), stringResource(R.string.trip_computer_average), Modifier.weight(1f))
                StatTile(speedText(trip.maxSpeedKmh), stringResource(R.string.trip_computer_max), Modifier.weight(1f))
                StatTile(
                    trip.altitudeM?.let { stringResource(R.string.trip_altitude_m, it.roundToInt()) } ?: UNKNOWN,
                    stringResource(R.string.trip_computer_altitude), Modifier.weight(1f),
                )
            }
            Text(stringResource(R.string.trip_computer_note), style = MaterialTheme.typography.labelSmall, color = c.textTertiary)
            GlassButton(stringResource(R.string.trip_computer_reset), onClick = onReset, style = GlassButtonStyle.Secondary, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** « Votre trajet » : distance, durée, moyenne, maximum, arrêts, puis le décompte « conduite souple » s'il a pu être mesuré. */
@Composable
internal fun TripSummaryContent(summary: TripSummary, modifier: Modifier = Modifier) {
    val c = LocalRoadlyColors.current
    val s = summary.stats
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
        Text(stringResource(R.string.trip_summary_title), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
            StatTile(Formatters.distance(s.distanceM), stringResource(R.string.trip_summary_distance), Modifier.weight(1f))
            StatTile(Formatters.duration(s.durationMs / 1000.0), stringResource(R.string.trip_summary_duration), Modifier.weight(1f))
            StatTile("${s.stops}", stringResource(R.string.trip_summary_stops), Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
            StatTile(speedText(s.averageMovingKmh), stringResource(R.string.trip_computer_average), Modifier.weight(1f))
            StatTile(speedText(s.maxSpeedKmh), stringResource(R.string.trip_computer_max), Modifier.weight(2f))
        }
        val details = listOfNotNull(
            s.stoppedMs.takeIf { it >= 60_000L }?.let { stringResource(R.string.trip_summary_stopped, Formatters.duration(it / 1000.0)) },
            s.elevationGainM?.takeIf { it >= 1.0 }?.let { stringResource(R.string.trip_summary_gain, it.roundToInt()) },
        )
        if (details.isNotEmpty()) Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = c.textSecondary)
        if (s.harshMeasured) SmoothDriving(s)
    }
}

@Composable
private fun SmoothDriving(s: TripStats) {
    val c = LocalRoadlyColors.current
    val brakings = s.harshBrakings.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.trip_summary_brakings, it, it) }
    val accelerations = s.harshAccelerations.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.trip_summary_accelerations, it, it) }
    val counts = when {
        brakings != null && accelerations != null -> stringResource(R.string.trip_summary_smooth_both, brakings, accelerations)
        else -> brakings ?: accelerations
    }
    Column {
        Text(
            counts?.let { stringResource(R.string.trip_summary_smooth, it) } ?: stringResource(R.string.trip_summary_smooth_none),
            style = MaterialTheme.typography.titleSmall, color = c.textPrimary,
        )
        val rate = s.harshPer100Km?.takeIf { counts != null }?.let { stringResource(R.string.trip_summary_smooth_rate, String.format(Locale.FRANCE, "%.1f", it)) }
        Text(
            listOfNotNull(rate, stringResource(R.string.trip_summary_smooth_note)).joinToString(" "),
            style = MaterialTheme.typography.bodySmall, color = c.textSecondary,
        )
    }
}

/** Fin d'une conduite libre : le résumé dans un panneau, fermé par « Fermer » ou un glissement. */
@Composable
internal fun TripSummarySheet(summary: TripSummary, onDismiss: () -> Unit) {
    GlassBottomSheet(onDismiss = onDismiss) {
        Column(
            Modifier.padding(horizontal = RoadlySpacing.l).padding(bottom = RoadlySpacing.l).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(RoadlySpacing.m),
        ) {
            TripSummaryContent(summary)
            GlassButton(stringResource(R.string.trip_summary_close), onClick = onDismiss, style = GlassButtonStyle.Brand, modifier = Modifier.fillMaxWidth())
        }
    }
}
