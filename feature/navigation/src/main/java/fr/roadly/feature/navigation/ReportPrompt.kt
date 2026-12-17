package fr.roadly.feature.navigation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.roadly.core.designsystem.component.GlassButton
import fr.roadly.core.designsystem.component.GlassButtonStyle
import fr.roadly.core.designsystem.component.GlassPanel
import fr.roadly.core.designsystem.component.IconTile
import fr.roadly.core.designsystem.component.IconTileStyle
import fr.roadly.core.designsystem.component.ReportVote
import fr.roadly.core.designsystem.component.icon
import fr.roadly.core.designsystem.component.labelRes
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.designsystem.theme.RoadlySpacing
import fr.roadly.core.model.CommunityReport

/**
 * « Toujours là ? » : à l'approche d'un signalement d'un autre conducteur, le guidage demande de le confirmer ou de le démentir,
 * une seule fois par signalement et par trajet. Sans réponse, la question disparaît d'elle-même : on ne répond pas en conduisant
 * si la route demande autre chose.
 */
object ReportPrompt {
    /** Distance, le long du tracé, à partir de laquelle la question est posée : le conducteur voit alors l'endroit. */
    const val ASK_WITHIN_M = 150.0
    /** Durée d'affichage sans réponse. */
    const val SHOWN_MS = 12_000L

    /**
     * Signalement sur lequel poser la question maintenant : le plus proche devant soi, à portée, votable (ni le sien, ni un incident
     * officiel) et pas déjà demandé ([asked]). Aucun : null.
     */
    fun next(ahead: List<ReportAheadUi>, asked: Set<String>): CommunityReport? =
        ahead.filter { it.distanceM <= ASK_WITHIN_M && ReportVote.canVote(it.report) && it.report.id !in asked }.minByOrNull { it.distanceM }?.report
}

/** Carte de la question, à deux grands boutons : lisible et touchable d'un coup d'œil. */
@Composable
internal fun ReportPromptCard(report: CommunityReport, onAnswer: (confirm: Boolean) -> Unit, modifier: Modifier = Modifier) {
    val c = LocalRoadlyColors.current
    GlassPanel(modifier.widthIn(max = 360.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(report.kind.icon(), style = IconTileStyle.Warning, size = 40.dp)
                Spacer(Modifier.width(RoadlySpacing.sm))
                Column {
                    Text(stringResource(report.kind.labelRes()), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                    Text(stringResource(R.string.nav_report_prompt_question), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary)
                }
            }
            Spacer(Modifier.height(RoadlySpacing.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
                GlassButton(stringResource(R.string.nav_report_prompt_yes), onClick = { onAnswer(true) }, style = GlassButtonStyle.Brand, icon = Icons.Default.Check, modifier = Modifier.weight(1f))
                GlassButton(stringResource(R.string.nav_report_prompt_no), onClick = { onAnswer(false) }, style = GlassButtonStyle.Secondary, icon = Icons.Default.Close, modifier = Modifier.weight(1f))
            }
        }
    }
}
