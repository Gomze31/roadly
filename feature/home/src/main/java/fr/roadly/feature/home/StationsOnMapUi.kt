package fr.roadly.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.roadly.core.designsystem.theme.ButtonLabel
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.designsystem.theme.RoadlyShapes
import fr.roadly.core.designsystem.theme.RoadlySpacing
import fr.roadly.core.map.MapController
import fr.roadly.core.model.FuelStation
import fr.roadly.core.model.FuelType
import java.util.Locale
import kotlin.math.roundToInt

/** Emprise d'une étiquette : sa zone tactile (48 dp de haut), plus large que la pastille dessinée. Sert aussi à écarter les chevauchements. */
private val TAG_WIDTH = 84.dp
private val TAG_HEIGHT = 48.dp

/**
 * Étiquettes de prix posées sur la carte, à l'emplacement des stations. Elles suivent la caméra ([MapController.cameraTick]) ;
 * quand deux étiquettes se recouvriraient, la moins chère reste. À composer juste au-dessus de la carte, sous les panneaux.
 */
@Composable
internal fun StationTagsOverlay(map: MapController, tags: List<StationTag>, blocked: List<Rect>, onPick: (StationTag) -> Unit) {
    if (tags.isEmpty()) return
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val tick by map.cameraTick.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    val widthPx = with(density) { TAG_WIDTH.toPx() }
    val heightPx = with(density) { TAG_HEIGHT.toPx() }
    val shown = remember(tick, tags, blocked, viewport) {
        val placed = tags.mapNotNull { tag -> map.toScreen(tag.station.point)?.let { tag to TagBox(it.x, it.y, widthPx, heightPx) } }
        val panels = blocked.map { TagBox(it.center.x, it.center.y, it.width, it.height) }
        val visible = StationsOnMap.visible(placed, viewport.width.toFloat(), viewport.height.toFloat(), panels)
        // La moins chère est choisie parmi les étiquettes lisibles à l'écran, pas parmi toutes les stations chargées.
        val cheapestId = visible.minByOrNull { it.first.eurPerLitre }?.first?.station?.id
        StationsOnMap.declutter(visible.map { (tag, box) -> tag.copy(cheapest = tag.station.id == cheapestId) to box }, cheapest = { it.cheapest }, price = { it.eurPerLitre })
    }
    Box(Modifier.fillMaxSize().onSizeChanged { viewport = it }) {
        shown.forEach { (tag, box) ->
            key(tag.station.id) {
                StationPriceTag(
                    tag, onClick = { onPick(tag) },
                    modifier = Modifier.offset { IntOffset(box.centerX.roundToInt(), box.centerY.roundToInt()) }
                        .graphicsLayer { translationX = -size.width / 2f; translationY = -size.height / 2f },
                )
            }
        }
    }
}

@Composable
private fun StationPriceTag(tag: StationTag, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = LocalRoadlyColors.current
    val fill = if (tag.cheapest) c.accent else c.surfaceElevated
    val ink = if (tag.cheapest) c.onAccent else c.textPrimary
    val description = stringResource(if (tag.cheapest) R.string.home_station_tag_cheapest else R.string.home_station_tag, tag.station.name, tag.priceText)
    Box(
        modifier.size(TAG_WIDTH, TAG_HEIGHT).clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics { contentDescription = description; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.clip(RoadlyShapes.Tile).background(fill).border(1.dp, if (tag.cheapest) c.onAccent.copy(alpha = 0.25f) else c.glassBorder, RoadlyShapes.Tile)
                .padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.LocalGasStation, contentDescription = null, tint = ink, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(tag.priceText, style = ButtonLabel.copy(fontSize = 13.sp, lineHeight = 16.sp), color = ink, maxLines = 1)
        }
    }
}

/** Prix publiés par la station (jamais inventés), dans la fiche ouverte depuis une étiquette ; la source est citée. */
@Composable
internal fun StationPrices(station: FuelStation, modifier: Modifier = Modifier) {
    val c = LocalRoadlyColors.current
    Column(modifier.fillMaxWidth().clip(RoadlyShapes.Tile).background(c.glassBorder).padding(RoadlySpacing.sm), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(RoadlySpacing.s)) {
            station.prices.forEach { p ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(p.fuel.labelRes()), style = MaterialTheme.typography.labelSmall, color = c.textTertiary, maxLines = 1)
                    Text(String.format(Locale.FRANCE, "%.3f", p.eurPerLitre), style = MaterialTheme.typography.titleMedium, color = c.textPrimary, maxLines = 1)
                }
            }
        }
        Text(stringResource(R.string.home_station_source), style = MaterialTheme.typography.labelSmall, color = c.textTertiary)
    }
}

private fun FuelType.labelRes(): Int = when (this) {
    FuelType.SP95 -> R.string.home_fuel_sp95
    FuelType.SP98 -> R.string.home_fuel_sp98
    FuelType.E10 -> R.string.home_fuel_e10
    FuelType.E85 -> R.string.home_fuel_e85
    FuelType.DIESEL -> R.string.home_fuel_diesel
    FuelType.LPG -> R.string.home_fuel_lpg
    FuelType.ELECTRIC -> R.string.home_fuel_electric
}
