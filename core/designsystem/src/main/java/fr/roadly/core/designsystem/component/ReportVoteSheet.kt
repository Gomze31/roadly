package fr.roadly.core.designsystem.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import fr.roadly.core.designsystem.R
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.designsystem.theme.RoadlySpacing
import fr.roadly.core.model.CommunityReport

/** Ce qu'on peut dire d'un signalement avant de voter : son âge, et si le vote est ouvert à cet appareil. */
object ReportVote {
    /** Âge en minutes entières, jamais négatif (horloges du téléphone et du serveur légèrement décalées). */
    fun ageMinutes(report: CommunityReport, nowEpochMs: Long): Int = ((nowEpochMs - report.createdAtEpochMs) / 60_000L).coerceAtLeast(0L).toInt()

    /** On ne vote ni sur son propre signalement (le serveur le refuse aussi), ni sur un incident officiel. */
    fun canVote(report: CommunityReport): Boolean = !report.mine && !report.official
}

/**
 * Fiche d'un signalement touché sur la carte : son type, son âge, les avis déjà donnés, et les deux votes « Toujours là » /
 * « Plus là ». Une confirmation prolonge le signalement ; trois démentis le retirent (règles du serveur).
 */
@Composable
fun ReportVoteSheet(report: CommunityReport, nowEpochMs: Long, onVote: (confirm: Boolean) -> Unit, onDismiss: () -> Unit) {
    val c = LocalRoadlyColors.current
    val minutes = ReportVote.ageMinutes(report, nowEpochMs)
    GlassBottomSheet(onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = RoadlySpacing.l).padding(bottom = RoadlySpacing.l).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(report.kind.icon(), style = IconTileStyle.Warning, size = 44.dp)
                Spacer(Modifier.width(RoadlySpacing.sm))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(report.kind.labelRes()), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
                    Text(
                        if (minutes < 1) stringResource(R.string.report_vote_age_now) else pluralStringResource(R.plurals.report_vote_age, minutes, minutes),
                        style = MaterialTheme.typography.bodyMedium, color = c.textSecondary,
                    )
                }
            }
            Spacer(Modifier.height(RoadlySpacing.s))
            Text(report.confidence(nowEpochMs), style = MaterialTheme.typography.titleSmall, color = c.textPrimary)
            Text(
                stringResource(R.string.report_vote_counts, report.confirmations, report.denials),
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary,
            )
            Spacer(Modifier.height(RoadlySpacing.m))
            if (ReportVote.canVote(report)) {
                Row(horizontalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
                    GlassButton(stringResource(R.string.report_vote_still_there), onClick = { onVote(true) }, style = GlassButtonStyle.Brand, icon = Icons.Default.Check, modifier = Modifier.weight(1f))
                    GlassButton(stringResource(R.string.report_vote_gone), onClick = { onVote(false) }, style = GlassButtonStyle.Secondary, icon = Icons.Default.Close, modifier = Modifier.weight(1f))
                }
            } else {
                Text(stringResource(R.string.report_vote_mine), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
