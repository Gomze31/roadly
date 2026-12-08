package fr.roadly.feature.route

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EvStation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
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
import fr.roadly.core.designsystem.theme.RoadlyShapes
import fr.roadly.core.designsystem.theme.RoadlySpacing
import fr.roadly.core.model.Place
import fr.roadly.core.navigation.ChargerAhead
import fr.roadly.core.routing.ChargePlanner
import fr.roadly.core.routing.ChargeStop
import fr.roadly.core.routing.StopOrdering

/** Arrêt du plan de recharge : la borne trouvée le long du trajet et ce que le plan y prévoit. */
data class PlannedChargeStop(val charger: ChargerAhead, val stop: ChargeStop) {
    val place: Place get() = charger.station.toPlace()
}

/** Carte « Plan de recharge » de l'écran d'itinéraires (véhicule électrique, charge estimée à l'arrivée sous la réserve). */
sealed interface ChargePlanUi {
    /** Arrêts dans l'ordre du trajet ; [arrivalPct] = charge estimée à destination en suivant le plan. */
    data class Plan(val stops: List<PlannedChargeStop>, val arrivalPct: Int, val totalMinutes: Int) : ChargePlanUi {
        /** Tous les arrêts du plan figurent déjà parmi les [current] arrêts du trajet. */
        fun allIn(current: List<Place>): Boolean = stops.all { s -> current.any { it.id == s.place.id } }
        /** Les arrêts manquants tiennent dans la limite d'arrêts du trajet. */
        fun fitsIn(current: List<Place>): Boolean = current.size + stops.count { s -> current.none { it.id == s.place.id } } <= StopOrdering.MAX_STOPS
    }
    /** Aucune suite de bornes rapides connues ne permet d'arriver avec la réserve. */
    data object Infeasible : ChargePlanUi
}

/**
 * Carte compacte sous les pastilles (le panneau n'a pas la place pour le détail : il est dans la feuille ouverte par un appui) :
 * nombre d'arrêts et temps de recharge estimé, bouton « Ajouter ces arrêts ».
 */
@Composable
internal fun ChargePlanCard(plan: ChargePlanUi, stops: List<Place>, onAdd: () -> Unit, onDetails: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalRoadlyColors.current
    val feasible = plan as? ChargePlanUi.Plan
    val tint = if (feasible != null) c.brand else c.danger
    Row(
        modifier.fillMaxWidth().clip(RoadlyShapes.Tile).background(tint.copy(alpha = 0.10f)).border(1.dp, tint.copy(alpha = 0.45f), RoadlyShapes.Tile)
            .then(if (feasible != null) Modifier.clickable(onClickLabel = stringResource(R.string.route_plan_details), role = Role.Button, onClick = onDetails) else Modifier)
            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.EvStation, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(stringResource(R.string.route_plan_title), style = MaterialTheme.typography.titleSmall, color = c.textPrimary, maxLines = 1)
            Text(
                if (feasible != null) pluralStringResource(R.plurals.route_plan_summary, feasible.stops.size, feasible.stops.size, Formatters.duration(feasible.totalMinutes * 60.0))
                else stringResource(R.string.route_plan_infeasible, ChargePlanner.RESERVE_PCT),
                style = MaterialTheme.typography.bodySmall, color = if (feasible != null) c.textSecondary else c.danger, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        if (feasible != null) {
            if (feasible.allIn(stops)) {
                Icon(Icons.Default.CheckCircle, contentDescription = stringResource(R.string.route_plan_added), tint = c.success, modifier = Modifier.padding(horizontal = 12.dp).size(22.dp))
            } else {
                TextButton(onClick = onAdd, enabled = feasible.fitsIn(stops)) { Text(stringResource(R.string.route_plan_add), color = if (feasible.fitsIn(stops)) c.brandBright else c.textTertiary, maxLines = 1) }
            }
        }
    }
}

/** Détail du plan : chaque arrêt (borne, distance depuis le départ, charge à l'arrivée, charge visée, durée), total et ajout. */
@Composable
internal fun ChargePlanSheet(plan: ChargePlanUi.Plan, stops: List<Place>, onAdd: () -> Unit, onDismiss: () -> Unit) {
    val c = LocalRoadlyColors.current
    GlassBottomSheet(onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = RoadlySpacing.l).padding(bottom = RoadlySpacing.l).navigationBarsPadding()) {
            OverlineText(stringResource(R.string.route_ev_dialog_title))
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.route_plan_title), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
            Spacer(Modifier.height(RoadlySpacing.s))
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                plan.stops.forEachIndexed { i, s ->
                    if (i > 0) RowDivider(inset = 0.dp)
                    ChargePlanRow(s)
                }
            }
            Spacer(Modifier.height(RoadlySpacing.s))
            Text(
                stringResource(R.string.route_plan_total, Formatters.duration(plan.totalMinutes * 60.0), plan.arrivalPct),
                style = MaterialTheme.typography.titleSmall, color = c.textPrimary,
            )
            Spacer(Modifier.height(RoadlySpacing.sm))
            when {
                plan.allIn(stops) -> Text(stringResource(R.string.route_plan_added), style = MaterialTheme.typography.bodyMedium, color = c.success)
                plan.fitsIn(stops) -> GlassButton(stringResource(R.string.route_plan_add), onClick = onAdd, modifier = Modifier.fillMaxWidth(), icon = Icons.Default.EvStation)
                else -> Text(stringResource(R.string.route_plan_too_many, StopOrdering.MAX_STOPS), style = MaterialTheme.typography.bodyMedium, color = c.warning)
            }
            Spacer(Modifier.height(RoadlySpacing.s))
            Text(stringResource(R.string.route_plan_note, ChargePlanner.DEFAULT_VEHICLE_MAX_KW.toInt()), style = MaterialTheme.typography.labelSmall, color = c.textTertiary)
        }
    }
}

@Composable
private fun ChargePlanRow(s: PlannedChargeStop) {
    val c = LocalRoadlyColors.current
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = RoadlySpacing.s), verticalAlignment = Alignment.CenterVertically) {
        IconTile(Icons.Default.EvStation, style = if (s.charger.station.maxKw >= 150) IconTileStyle.Brand else IconTileStyle.Neutral, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.charger.station.name, style = MaterialTheme.typography.titleSmall, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stringResource(R.string.route_plan_stop_where, Formatters.distance(s.charger.aheadM), s.charger.station.maxKw),
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.route_plan_stop_charge, s.stop.arrivalPct, s.stop.targetPct),
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.route_plan_stop_minutes, s.stop.minutes), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
    }
}
