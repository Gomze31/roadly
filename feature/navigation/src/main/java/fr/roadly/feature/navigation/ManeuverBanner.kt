package fr.roadly.feature.navigation

import fr.roadly.core.designsystem.theme.LocalUiScale
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Traffic

import androidx.compose.foundation.layout.size

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import fr.roadly.core.designsystem.component.GlassPanel
import fr.roadly.core.designsystem.component.IconTile
import fr.roadly.core.designsystem.component.IconTileStyle
import fr.roadly.core.designsystem.component.icon
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.designsystem.theme.NavDigits
import fr.roadly.core.designsystem.theme.RoadlyShapes
import fr.roadly.core.designsystem.theme.RoadlySpacing
import fr.roadly.core.designsystem.theme.RoadlyTheme
import fr.roadly.core.model.ManeuverType
import fr.roadly.core.navigation.RoundaboutInfo

/** Encre du numéro de sortie sur sa pastille blanche (nuit) ; fond de la pastille inversée (jour). */
private val EXIT_BADGE_INK = Color(0xFF0E1428)

/** Étiquette du bandeau pour les tests instrumentés. */
internal const val BANNER_TAG = "maneuver_banner"

/**
 * Bandeau de manœuvre : tuile de manœuvre (marque) ou schéma de rond-point compact (D2), distance en grand, rue et pastille de sortie.
 * [expanded] = false réduit le bandeau à la tuile, à la distance et à la direction de sortie (bouton « replier »).
 * Au rond-point, la ligne « vers {rue de sortie} » ([bannerStreet]) remplace le nom de l'anneau et reste visible bandeau replié (D2).
 * [onClick] : tout le panneau (≥ 56 dp) ouvre l'aperçu de la manœuvre (D1), annoncé « Aperçu de la manœuvre » par TalkBack (bouton).
 * [signShownBelow] : le panneau de direction est affiché dessous (D3) ; la pastille, la ligne « Direction … » et l'instruction sur
 * 2 lignes s'effacent pour ne pas doubler (≈ 48 dp gagnés) ; la distance et la ligne de rue restent.
 */
@Composable
fun ManeuverBanner(
    banner: BannerUi,
    modifier: Modifier = Modifier,
    expanded: Boolean = true,
    onClick: (() -> Unit)? = null,
    roundabout: RoundaboutInfo? = null,
    signShownBelow: Boolean = false,
    /** 0..1 : avancement de la préparation de la manœuvre ; > 0 dessine une barre qui se remplit jusqu'au point de manœuvre. */
    urgency: Float = 0f,
    /** Position inconnue ou en recalcul : la distance est le dernier chiffre connu, elle est montrée estompée plutôt qu'affirmée. */
    distanceUncertain: Boolean = false,
) {
    val immersive = LocalImmersion.current
    val c = if (immersive) fr.roadly.core.designsystem.theme.RoadlyColors.Night.copy(
        glass = Color(0xF40A1C33), brand = Color(0xFF67F5DA), glassBorder = Color(0x685CA3B9)
    ) else LocalRoadlyColors.current
    androidx.compose.runtime.CompositionLocalProvider(LocalRoadlyColors provides c) {
        val street = bannerStreet(banner, roundabout)
        // La barre glisse entre deux positions (1 Hz) ; lue au dessin seulement.
        val fill by animateFloatAsState(urgency.coerceIn(0f, 1f), tween(900, easing = LinearEasing), label = "bannerUrgency")
        val track = c.textSecondary.copy(alpha = 0.22f)
        val bar = c.routeActive
        GlassPanel(
            modifier.testTag(BANNER_TAG).defaultMinSize(minHeight = RoadlySpacing.touchTargetDriving)
                .drawWithContent {
                    drawContent()
                    if (!immersive && fill > 0.001f) {
                        val h = 4.dp.toPx()
                        val inset = 14.dp.toPx()
                        val y = size.height - h - 5.dp.toPx()
                        val w = size.width - 2 * inset
                        drawRoundRect(track, Offset(inset, y), Size(w, h), CornerRadius(h / 2))
                        drawRoundRect(bar, Offset(inset, y), Size(w * fill, h), CornerRadius(h / 2))
                    }
                },
            contentPadding = 12.dp, onClick = onClick,
            onClickLabel = stringResource(R.string.nav_preview_title), role = Role.Button,
        ) {
            val s = LocalUiScale.current
            // Barre d'urgence dessinée au bas du panneau : le contenu lui laisse sa place.
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp).padding(bottom = if (!immersive && urgency > 0f) 8.dp else 0.dp)) {
                // Pictogramme posé sur le panneau, en couleur de marque (référence visuelle), sans tuile.
                Box(Modifier.size(58.dp * s).drawWithContent {
                    if (immersive && roundabout == null) {
                        val r = size.minDimension / 2
                        drawCircle(Brush.radialGradient(listOf(Color(0xFF144962), Color(0xFF102E4C)), radius = r))
                        val edge = 2.dp.toPx()
                        drawCircle(Color(0xFF356074), r - edge, style = Stroke(edge))
                        if (fill > 0f) drawArc(c.brand, -90f, fill * 360f, false, Offset(edge, edge),
                            Size(size.width - 2 * edge, size.height - 2 * edge), style = Stroke(edge * 1.65f, cap = StrokeCap.Round))
                    }
                    drawContent()
                }, contentAlignment = Alignment.Center) {
                    if (roundabout != null) {
                        RoundaboutManeuverView(roundabout, banner.roundaboutExit ?: roundabout.exitNumber, compact = true)
                    } else {
                        Icon(banner.type.icon(), contentDescription = null, tint = c.brand, modifier = Modifier.size((if (immersive) 40.dp else 50.dp) * s))
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(banner.distanceText, style = NavDigits.copy(fontSize = 34.sp * s, lineHeight = 38.sp * s, textAlign = TextAlign.Start), color = if (distanceUncertain) c.textSecondary.copy(alpha = 0.6f) else if (immersive) Color.White else c.brand, maxLines = 1)
                        // Numéro de sortie en pastille de panneau, à côté de la distance (référence visuelle) ; lu « Sortie 7 » par TalkBack.
                        val exitBadge = banner.exitNumber?.takeUnless { signShownBelow }
                        if (exitBadge != null) {
                            val exitDescription = stringResource(R.string.nav_exit_number, exitBadge)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                exitBadge, style = NavDigits.copy(fontSize = 20.sp * s, lineHeight = 24.sp * s), color = if (c.isDark) EXIT_BADGE_INK else Color.White, maxLines = 1,
                                // Blanche sur les panneaux de nuit ; de jour le panneau est déjà blanc, la pastille s'inverse.
                                modifier = Modifier.background(if (c.isDark) Color.White else EXIT_BADGE_INK, RoundedCornerShape(8.dp)).padding(horizontal = 9.dp, vertical = 2.dp)
                                    .semantics { contentDescription = exitDescription },
                            )
                        }
                        // Repère « au feu » (feu OSM au point de manœuvre), comme les directions par repère de Google Maps.
                        if (banner.atTrafficLight) {
                            Spacer(Modifier.width(10.dp))
                            Row(
                                Modifier.background(c.success.copy(alpha = 0.16f), RoadlyShapes.Pill).padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Default.Traffic, contentDescription = null, tint = c.success, modifier = Modifier.size(18.dp * s))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.nav_at_light), style = MaterialTheme.typography.labelLarge, color = c.success, maxLines = 1)
                            }
                        }
                    }
                    // Ligne principale : « 2e sortie · rue » (la sortie numérotée est en pastille près de la distance), en gras ;
                    // l'instruction complète si rien d'autre.
                    val exit = if (signShownBelow) null else exitLabel(banner)
                    val mainLine = listOfNotNull(exit, street).joinToString(" · ").ifEmpty { null }
                    if (mainLine != null) {
                        Text(
                            mainLine, style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp * s, lineHeight = 23.sp * s), color = c.textPrimary,
                            maxLines = if (expanded) 2 else 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // Direction de sortie visible, bandeau replié ou non (spec §3) ; à l'approche, le panneau D3 la reprend.
                    if (!signShownBelow) {
                        banner.exitToward?.let {
                            Text(stringResource(R.string.nav_exit_toward, it), style = MaterialTheme.typography.bodyMedium, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    AnimatedVisibility(expanded && mainLine == null && !signShownBelow) {
                        Text(banner.instruction, style = MaterialTheme.typography.titleMedium, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun exitLabel(b: BannerUi): String? {
    val roundabout = b.roundaboutExit
    return when {
        // Sortie numérotée : montrée en pastille à côté de la distance, pas répétée ici.
        b.exitNumber != null -> null
        roundabout == 1 -> stringResource(R.string.nav_roundabout_exit_first)
        roundabout != null -> stringResource(R.string.nav_roundabout_exit_n, roundabout)
        else -> null
    }
}

private val sampleBanner = BannerUi(ManeuverType.ROUNDABOUT_ENTER, "150 m", "Au rond-point, prenez la 2e sortie.", "Avenue des Champs-Élysées", null, 2)

@Preview(name = "Nuit", showBackground = true, backgroundColor = 0xFF0A0B0D, widthDp = 420)
@Composable
private fun ManeuverBannerNightPreview() {
    RoadlyTheme(darkTheme = true, drivingMode = true) { ManeuverBanner(sampleBanner, onClick = {}, roundabout = previewRoundabout(180.0, 2, "Avenue des Champs-Élysées")) }
}

@Preview(name = "Jour", showBackground = true, backgroundColor = 0xFFF2F3F5, widthDp = 420)
@Composable
private fun ManeuverBannerDayPreview() {
    RoadlyTheme(darkTheme = false, drivingMode = true) { ManeuverBanner(sampleBanner.copy(type = ManeuverType.TURN_RIGHT, roundaboutExit = null), onClick = {}) }
}
