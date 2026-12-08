package fr.roadly.feature.route

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocalCafe
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.roadly.core.common.Formatters
import fr.roadly.core.designsystem.component.GlassBottomSheet
import fr.roadly.core.designsystem.component.GlassButton
import fr.roadly.core.designsystem.component.IconTile
import fr.roadly.core.designsystem.component.IconTileStyle
import fr.roadly.core.designsystem.component.OverlineText
import fr.roadly.core.designsystem.component.RowDivider
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.designsystem.theme.RoadlySpacing
import fr.roadly.core.model.Place
import fr.roadly.core.routing.StopOrdering
import java.time.ZoneId

/** Pastille « Pause conseillée vers 14:10 · Aire de X (à 182 km) » ; un appui ouvre la feuille des aires (ajout comme arrêt). */
@Composable
internal fun BreakPill(b: BreakSuggestion, zone: ZoneId, onClick: () -> Unit) {
    val c = LocalRoadlyColors.current
    StatusPill(
        stringResource(R.string.route_break_pill, Formatters.clockTime(b.suggested.etaEpochMs, zone), b.suggested.name, Formatters.distance(b.suggested.alongM)),
        Icons.Default.LocalCafe, c.brandBright, onClick = onClick,
    )
}

/** Aire conseillée (bouton d'ajout comme arrêt) puis aires suivantes dans l'ordre du trajet ; un appui sur une ligne l'ajoute. */
@Composable
internal fun BreakSheet(b: BreakSuggestion, stops: List<Place>, zone: ZoneId, onAdd: (RestAreaAhead) -> Unit, onDismiss: () -> Unit) {
    val c = LocalRoadlyColors.current
    val room = stops.size < StopOrdering.MAX_STOPS
    fun added(a: RestAreaAhead) = stops.any { it.id == a.place.id }
    GlassBottomSheet(onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = RoadlySpacing.l).padding(bottom = RoadlySpacing.l).navigationBarsPadding()) {
            OverlineText(stringResource(R.string.route_break_overline))
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.route_break_title), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
            Spacer(Modifier.height(RoadlySpacing.s))
            BreakRow(b.suggested, zone, suggested = true, added = added(b.suggested), onClick = null)
            if (added(b.suggested)) {
                Text(stringResource(R.string.route_break_added), style = MaterialTheme.typography.bodyMedium, color = c.success)
            } else {
                GlassButton(stringResource(R.string.route_break_add), onClick = { onAdd(b.suggested) }, modifier = Modifier.fillMaxWidth(), icon = Icons.Default.Add, enabled = room)
            }
            val others = b.next.filter { it.place.id != b.suggested.place.id }
            if (others.isNotEmpty()) {
                Spacer(Modifier.height(RoadlySpacing.m))
                OverlineText(stringResource(R.string.route_break_next), color = c.textSecondary, dash = false)
                Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    others.forEachIndexed { i, a ->
                        if (i > 0) RowDivider(inset = 0.dp)
                        BreakRow(a, zone, suggested = false, added = added(a), onClick = if (room && !added(a)) ({ onAdd(a) }) else null)
                    }
                }
            }
            Spacer(Modifier.height(RoadlySpacing.s))
            Text(stringResource(R.string.route_break_source), style = MaterialTheme.typography.labelSmall, color = c.textTertiary)
        }
    }
}

@Composable
private fun BreakRow(a: RestAreaAhead, zone: ZoneId, suggested: Boolean, added: Boolean, onClick: (() -> Unit)?) {
    val c = LocalRoadlyColors.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = RoadlySpacing.touchTargetDriving)
            .then(if (onClick != null) Modifier.clickable(onClickLabel = stringResource(R.string.route_break_add), role = Role.Button, onClick = onClick) else Modifier)
            .padding(vertical = RoadlySpacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(Icons.Default.LocalCafe, style = if (suggested) IconTileStyle.Brand else IconTileStyle.Neutral, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(a.name, style = MaterialTheme.typography.titleSmall, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.route_break_row, Formatters.distance(a.alongM), Formatters.clockTime(a.etaEpochMs, zone), Formatters.duration(a.afterS)),
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (added) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Default.CheckCircle, contentDescription = stringResource(R.string.route_break_added), tint = c.success, modifier = Modifier.size(22.dp))
        }
    }
}
