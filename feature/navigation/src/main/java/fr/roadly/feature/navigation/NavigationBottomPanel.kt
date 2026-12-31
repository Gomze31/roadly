package fr.roadly.feature.navigation

import fr.roadly.core.designsystem.theme.LocalUiScale
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.EvStation
import androidx.compose.material.icons.filled.Search

import android.content.Intent
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import fr.roadly.core.designsystem.theme.ButtonLabel
import fr.roadly.core.designsystem.theme.NavDigits
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AltRoute
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import fr.roadly.core.designsystem.component.GlassButton
import fr.roadly.core.designsystem.component.GlassButtonStyle
import fr.roadly.core.designsystem.component.GlassPanel
import fr.roadly.core.designsystem.component.IconTile
import fr.roadly.core.designsystem.component.IconTileStyle
import fr.roadly.core.designsystem.component.OverlineText
import fr.roadly.core.designsystem.component.RoundButtonStyle
import fr.roadly.core.designsystem.component.RoundIconButton
import fr.roadly.core.designsystem.component.RowDivider
import fr.roadly.core.designsystem.component.StatTile
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.designsystem.theme.RoadlyShapes
import fr.roadly.core.designsystem.theme.RoadlySpacing
import fr.roadly.core.designsystem.theme.RoadlyTheme

/** Étiquette de la ligne résumée (ETA) pour les tests instrumentés. */
internal const val PANEL_SUMMARY_TAG = "bottom_panel_summary"

/** Glissement vertical minimal sur le panneau pour le déplier (vers le haut) ou le replier (vers le bas). */
private val DRAG_THRESHOLD = 24.dp

/** Hauteur de la bande de la poignée, touchable sur toute la largeur du panneau. */
private val HANDLE_BAND_HEIGHT = 24.dp

/**
 * D5 : panneau du bas du guidage.
 * - Replié : poignée, heure d'arrivée, temps et distance restants, « Itinéraires » (Recentrer à sa place quand la carte a été
 *   déplacée : trois boutons de 56 dp ne tiennent pas sur ~433 dp) et Arrêter (rouge).
 * - Toucher la ligne ETA ouvre le trajet complet ([onTripDetails], spec D5).
 * - Déplié (toucher la poignée, ou glisser le panneau vers le haut ; vers le bas pour replier) : destination, « Trajet complet »,
 *   « Envoyer mon arrivée » (partage Android), stations sur le trajet, voix et changement de destination.
 * - [compact] (paysage, passe appareil) : la partie dépliée tient sur une rangée d'environ 64 dp — destination tronquée, puis
 *   « Trajet complet » et « Envoyer mon arrivée » en boutons ronds de 56 dp, libellés en descriptions.
 * L'Horizon reste au-dessus, hors du panneau.
 */
@Composable
fun NavigationBottomPanel(
    state: NavigationUiState,
    expanded: Boolean,
    destinationName: String?,
    onToggleExpanded: () -> Unit,
    onToggleMute: () -> Unit,
    onRecenter: () -> Unit,
    onStop: () -> Unit,
    onTripDetails: () -> Unit,
    onAlternatives: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onChangeDestination: (() -> Unit)? = null,
    onFuelAhead: (() -> Unit)? = null,
    fuelAheadElectric: Boolean = false,
    /** Ouvre la feuille « Appeler un proche » ; null = bouton absent (aperçus, tests). */
    onCall: (() -> Unit)? = null,
) {
    val c = LocalRoadlyColors.current
    val threshold = with(LocalDensity.current) { DRAG_THRESHOLD.toPx() }
    var drag by remember { mutableFloatStateOf(0f) }
    val dragState = rememberDraggableState { delta -> drag += delta }
    val toggleLabel = stringResource(if (expanded) R.string.nav_panel_collapse else R.string.nav_panel_expand)
    val shareEta = rememberShareEta(state, destinationName)
    GlassPanel(
        modifier.fillMaxWidth().draggable(dragState, Orientation.Vertical, onDragStopped = {
            if ((drag < -threshold && !expanded) || (drag > threshold && expanded)) onToggleExpanded()
            drag = 0f
        }),
        shape = RoadlyShapes.Panel, contentPadding = 0.dp,
    ) {
        Column(Modifier.fillMaxWidth()) {
            // Poignée : bande touchable sur toute la largeur, centrée sur le panneau ; déplie / replie (comme le glissement vertical).
            Box(
                Modifier.fillMaxWidth().height(HANDLE_BAND_HEIGHT).clickable(onClickLabel = toggleLabel, role = Role.Button, onClick = onToggleExpanded),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.width(36.dp).height(4.dp).background(c.textTertiary.copy(alpha = 0.6f), RoundedCornerShape(2.dp)))
            }
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                // Spec D5 : toucher l'ETA ouvre le trajet complet.
                Column(
                    Modifier.weight(1f)
                        .testTag(PANEL_SUMMARY_TAG)
                        .defaultMinSize(minHeight = RoadlySpacing.touchTargetDriving)
                        .clickable(onClickLabel = stringResource(R.string.nav_panel_open_trip), role = Role.Button, onClick = onTripDetails),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // Heure d'arrivée en grand, libellé « arrivée » en couleur de marque (référence visuelle).
                        BarStat(state.etaClock, stringResource(R.string.nav_eta_label).lowercase(), labelColor = c.brand, large = true)
                        BarDivider()
                        BarStat(state.remainingDurationSplit.value, state.remainingDurationSplit.unit.lowercase())
                        Spacer(Modifier.width(14.dp))
                        BarStat(state.remainingDistanceSplit.value, state.remainingDistanceSplit.unit.lowercase())
                    }
                }
                BarDivider()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!state.following) {
                        RoundIconButton(Icons.Default.Navigation, stringResource(R.string.nav_recenter), onClick = onRecenter, style = RoundButtonStyle.Brand)
                    } else {
                        // Autres itinéraires, à portée de pouce à côté d'Arrêter (référence visuelle).
                        OutlinedRoundButton(Icons.Default.AltRoute, stringResource(R.string.nav_alternatives), onClick = onAlternatives)
                    }
                    RoundIconButton(Icons.Default.Close, stringResource(R.string.nav_stop), onClick = onStop, style = RoundButtonStyle.Danger, size = 52.dp)
                }
            }
            AnimatedVisibility(expanded && compact) {
                CompactExpandedRow(destinationName, onTripDetails, shareEta, onCall)
            }
            AnimatedVisibility(expanded && !compact) {
                // Seules les actions défilent. La poignée, le résumé et le bouton arrêter restent fixes.
                val actionsHeight = (LocalConfiguration.current.screenHeightDp * 0.21f).dp.coerceAtLeast(116.dp)
                Column(Modifier.fillMaxWidth().heightIn(max = actionsHeight).verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(RoadlySpacing.sm)) {
                    RowDivider(inset = 0.dp)
                    destinationName?.let { name ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconTile(Icons.Default.Flag, style = IconTileStyle.BrandFilled, size = 40.dp)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                OverlineText(stringResource(R.string.nav_destination), color = c.textTertiary, dash = false)
                                Text(name, style = MaterialTheme.typography.titleMedium, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
                        GlassButton(stringResource(R.string.nav_trip_details), onClick = onTripDetails, icon = Icons.AutoMirrored.Filled.List, style = GlassButtonStyle.Secondary, modifier = Modifier.weight(1f))
                        // Envoyer son heure d'arrivée (partage Android : SMS, messagerie…).
                        GlassButton(stringResource(R.string.nav_share_eta_title), onClick = shareEta, icon = Icons.AutoMirrored.Filled.Send, style = GlassButtonStyle.Secondary, modifier = Modifier.weight(1f))
                    }
                    // Stations les moins chères sur le trajet (prix officiels).
                    if (onFuelAhead != null) GlassButton(
                        stringResource(if (fuelAheadElectric) R.string.chargers_ahead_title else R.string.fuel_ahead_title), onClick = onFuelAhead,
                        icon = if (fuelAheadElectric) Icons.Default.EvStation else Icons.Default.LocalGasStation,
                        style = GlassButtonStyle.Secondary, modifier = Modifier.fillMaxWidth(),
                    )
                    // Appeler un proche : le téléphone passe l'appel, le guidage reste dans sa petite fenêtre.
                    if (onCall != null) GlassButton(
                        stringResource(R.string.call_button), onClick = onCall, icon = Icons.Default.Call,
                        style = GlassButtonStyle.Secondary, modifier = Modifier.fillMaxWidth(),
                    )
                    // Voix et changement de destination (déplacés de la colonne d'actions).
                    Row(horizontalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
                        GlassButton(
                            stringResource(if (state.muted) R.string.nav_unmute else R.string.nav_mute), onClick = onToggleMute,
                            icon = if (state.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            style = GlassButtonStyle.Secondary, modifier = Modifier.weight(1f),
                        )
                        if (onChangeDestination != null) GlassButton(
                            stringResource(R.string.nav_change_destination), onClick = onChangeDestination, icon = Icons.Default.Search,
                            style = GlassButtonStyle.Secondary, modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BarStat(value: String, label: String, labelColor: Color = LocalRoadlyColors.current.textSecondary, large: Boolean = false) {
    val c = LocalRoadlyColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val s = LocalUiScale.current
        Text(value, style = NavDigits.copy(fontSize = (if (large) 28.sp else 23.sp) * s, lineHeight = (if (large) 30.sp else 25.sp) * s), color = c.textPrimary, maxLines = 1)
        Text(label, style = ButtonLabel.copy(fontSize = 14.sp * s), color = labelColor, maxLines = 1)
    }
}

@Composable
private fun BarDivider() {
    val c = LocalRoadlyColors.current
    Box(Modifier.padding(horizontal = 8.dp).width(1.dp).height(38.dp).background(c.glassBorder))
}

/** Partage de l'heure d'arrivée : texte prêt à envoyer (heure, durée, destination) remis au sélecteur d'Android. */
@Composable
private fun rememberShareEta(state: NavigationUiState, destinationName: String?): () -> Unit {
    val context = LocalContext.current
    val text = if (destinationName != null) stringResource(R.string.nav_share_eta_to, destinationName, state.etaClock, state.remainingDuration)
        else stringResource(R.string.nav_share_eta, state.etaClock, state.remainingDuration)
    val title = stringResource(R.string.nav_share_eta_title)
    return {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(send, title))
    }
}

/** Bouton rond secondaire de la barre : fond teinté et liseré de marque, pour ne pas concurrencer « Arrêter ». */
@Composable
private fun OutlinedRoundButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    val c = LocalRoadlyColors.current
    Box(
        Modifier.size(48.dp).clip(RoadlyShapes.Pill).background(c.brand.copy(alpha = 0.16f)).border(1.5.dp, c.brand.copy(alpha = 0.6f), RoadlyShapes.Pill)
            .clickable(role = Role.Button, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = description, tint = c.brandBright, modifier = Modifier.size(24.dp)) }
}

/** Paysage : partie dépliée sur une rangée (destination tronquée, « Trajet complet », « Envoyer mon arrivée »), 56 dp + 8 dp de marge. */
@Composable
private fun CompactExpandedRow(destinationName: String?, onTripDetails: () -> Unit, onShareEta: () -> Unit, onCall: (() -> Unit)? = null) {
    val c = LocalRoadlyColors.current
    Row(Modifier.fillMaxWidth().padding(start = RoadlySpacing.m, end = RoadlySpacing.sm, bottom = RoadlySpacing.s), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            destinationName?.let { name ->
                IconTile(Icons.Default.Flag, style = IconTileStyle.BrandFilled, size = 32.dp)
                Spacer(Modifier.width(RoadlySpacing.s))
                Text(name, style = MaterialTheme.typography.titleMedium, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(RoadlySpacing.s))
        RoundIconButton(Icons.AutoMirrored.Filled.List, stringResource(R.string.nav_trip_details), onClick = onTripDetails)
        Spacer(Modifier.width(RoadlySpacing.s))
        RoundIconButton(Icons.AutoMirrored.Filled.Send, stringResource(R.string.nav_share_eta_title), onClick = onShareEta)
        if (onCall != null) {
            Spacer(Modifier.width(RoadlySpacing.s))
            RoundIconButton(Icons.Default.Call, stringResource(R.string.call_button), onClick = onCall)
        }
    }
}

private val samplePanel = NavigationUiState(
    phase = NavigationPhase.GUIDING, etaClock = "23:24",
    remainingDurationSplit = SplitValue("19", "min"), remainingDistanceSplit = SplitValue("4,6", "km"),
)

@Preview(name = "Nuit", showBackground = true, backgroundColor = 0xFF0A0B0D, widthDp = 440)
@Composable
private fun BottomPanelNightPreview() {
    RoadlyTheme(darkTheme = true, drivingMode = true) {
        NavigationBottomPanel(samplePanel, expanded = true, destinationName = "Capitole, Toulouse", onToggleExpanded = {}, onToggleMute = {}, onRecenter = {}, onStop = {}, onTripDetails = {}, onAlternatives = {})
    }
}

@Preview(name = "Jour", showBackground = true, backgroundColor = 0xFFF2F3F5, widthDp = 440)
@Composable
private fun BottomPanelDayPreview() {
    RoadlyTheme(darkTheme = false, drivingMode = true) {
        NavigationBottomPanel(samplePanel.copy(following = false), expanded = false, destinationName = null, onToggleExpanded = {}, onToggleMute = {}, onRecenter = {}, onStop = {}, onTripDetails = {}, onAlternatives = {})
    }
}
