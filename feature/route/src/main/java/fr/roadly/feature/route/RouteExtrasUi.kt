package fr.roadly.feature.route

import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.LocalParking
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import fr.roadly.core.common.Formatters
import fr.roadly.core.designsystem.component.EmptyState
import fr.roadly.core.designsystem.component.ErrorState
import fr.roadly.core.designsystem.component.GlassBottomSheet
import fr.roadly.core.designsystem.component.IconTile
import fr.roadly.core.designsystem.component.IconTileStyle
import fr.roadly.core.designsystem.component.LoadingRow
import fr.roadly.core.designsystem.component.OverlineText
import fr.roadly.core.designsystem.component.RowDivider
import fr.roadly.core.designsystem.component.userMessage
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.designsystem.theme.RoadlyShapes
import fr.roadly.core.designsystem.theme.RoadlySpacing
import fr.roadly.core.navigation.RouteWeather
import fr.roadly.core.navigation.RouteWeatherPoint
import fr.roadly.core.navigation.RouteWeatherReport
import fr.roadly.core.navigation.WeatherHazard
import java.time.ZoneId

/** Icône de l'aléa le plus grave d'un point ; soleil ou nuage sans aléa. */
internal fun weatherIcon(worst: WeatherHazard?, dry: Boolean = true): ImageVector = when (worst) {
    WeatherHazard.STORM -> Icons.Default.Thunderstorm
    WeatherHazard.ICE, WeatherHazard.SNOW -> Icons.Default.AcUnit
    WeatherHazard.HEAVY_RAIN, WeatherHazard.RAIN -> Icons.Default.WaterDrop
    WeatherHazard.FOG -> Icons.Default.Cloud
    WeatherHazard.STRONG_GUSTS -> Icons.Default.Air
    null -> if (dry) Icons.Default.WbSunny else Icons.Default.Cloud
}

/** Couleur de la pastille météo : aléa sérieux (forte pluie, neige, verglas, orage), aléa modéré, ou rien à signaler. */
@Composable
internal fun weatherColor(worst: WeatherHazard?): Color {
    val c = LocalRoadlyColors.current
    return when {
        worst == null -> c.success
        worst >= WeatherHazard.HEAVY_RAIN -> c.accent
        else -> c.warning
    }
}

/** Pastille « Pluie à l'arrivée · 6 °C » de l'itinéraire choisi ; un appui ouvre le détail par point. */
@Composable
internal fun WeatherPill(report: RouteWeatherReport, zone: ZoneId, onClick: () -> Unit) {
    val worst = report.points.flatMap { it.hazards }.maxOrNull()
    val dry = report.points.none { (it.weather.precipitationMm ?: 0.0) >= RouteWeather.DRY_MM_H }
    StatusPill(RouteWeather.summary(report, zone), weatherIcon(worst, dry), weatherColor(worst), onClick = onClick)
}

/** Détail de la météo : une ligne par point interrogé (repère, heure de passage, temps, température) et la source. */
@Composable
internal fun WeatherSheet(report: RouteWeatherReport, zone: ZoneId, onDismiss: () -> Unit) {
    val c = LocalRoadlyColors.current
    GlassBottomSheet(onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = RoadlySpacing.l).padding(bottom = RoadlySpacing.l).navigationBarsPadding()) {
            OverlineText(stringResource(R.string.route_weather_overline))
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.route_weather_title), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
            Spacer(Modifier.height(RoadlySpacing.s))
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                report.points.forEachIndexed { i, p ->
                    if (i > 0) RowDivider(inset = 0.dp)
                    WeatherRow(p, zone)
                    if (p.lowSun) Text("Soleil bas possible face à la route", color = c.textSecondary)
                    p.crosswind?.let { Text("Vent latéral estimé · $it km/h", color = c.textSecondary) }
                    p.sunset?.let { Text("Coucher du soleil à destination · " + Formatters.clockTime(it, zone), color = c.textPrimary) }
                }
            }
            Spacer(Modifier.height(RoadlySpacing.s))
            Text(stringResource(R.string.route_weather_note), style = MaterialTheme.typography.labelSmall, color = c.textTertiary)
            Text(stringResource(R.string.route_weather_source), style = MaterialTheme.typography.labelSmall, color = c.textTertiary)
        }
    }
}

@Composable
private fun WeatherRow(p: RouteWeatherPoint, zone: ZoneId) {
    val c = LocalRoadlyColors.current
    val worst = p.hazards.firstOrNull()
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = RoadlySpacing.s), verticalAlignment = Alignment.CenterVertically) {
        IconTile(
            weatherIcon(worst, dry = (p.weather.precipitationMm ?: 0.0) < RouteWeather.DRY_MM_H),
            style = when {
                worst == null -> IconTileStyle.Neutral
                worst >= WeatherHazard.HEAVY_RAIN -> IconTileStyle.Danger
                else -> IconTileStyle.Warning
            },
            size = 40.dp,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.route_weather_point, RouteWeather.placeHint(p), Formatters.clockTime(p.passingEpochMs, zone)),
                style = MaterialTheme.typography.titleSmall, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(RouteWeather.condition(p), style = MaterialTheme.typography.bodySmall, color = if (worst == null) c.textSecondary else weatherColor(worst), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        p.weather.temperatureC?.let {
            Spacer(Modifier.width(8.dp))
            Text(RouteWeather.temperature(it), style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
        }
    }
}

/** Bouton rond « Parkings à l'arrivée », à côté de « Ajouter un arrêt » (aucune hauteur ajoutée au panneau). */
@Composable
internal fun ParkingButton(onClick: () -> Unit, modifier: Modifier = Modifier, chosen: Boolean = false) {
    val c = LocalRoadlyColors.current
    val label = stringResource(R.string.route_parking_action)
    Box(
        modifier.size(48.dp).clip(RoadlyShapes.Button).background(c.surfaceElevated).border(1.dp, if (chosen) c.success.copy(alpha = 0.6f) else c.glassBorder, RoadlyShapes.Button)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Default.LocalParking, contentDescription = label, tint = if (chosen) c.success else c.textPrimary, modifier = Modifier.size(22.dp)) }
}

/** Parkings autour de la destination, du plus proche au plus éloigné ; un appui en fait l'arrivée du trajet. */
@Composable
internal fun ParkingSheet(ui: ParkingUi, onPick: (ParkingNearArrival) -> Unit, onBackToDestination: () -> Unit, onRetry: () -> Unit, onDismiss: () -> Unit) {
    val c = LocalRoadlyColors.current
    GlassBottomSheet(onDismiss = onDismiss) {
        Column(Modifier.padding(horizontal = RoadlySpacing.l).padding(bottom = RoadlySpacing.l).navigationBarsPadding()) {
            (ui as? ParkingUi.Content)?.forName?.ifBlank { null }?.let { OverlineText(stringResource(R.string.route_parking_for, it)) }
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.route_parking_action), style = MaterialTheme.typography.titleLarge, color = c.textPrimary)
            Spacer(Modifier.height(RoadlySpacing.s))
            when (ui) {
                ParkingUi.Hidden -> Unit
                ParkingUi.Loading -> LoadingRow(stringResource(R.string.route_parking_loading))
                is ParkingUi.Error -> ErrorState(ui.error.userMessage(), onRetry = onRetry)
                is ParkingUi.Content -> {
                    if (ui.chosenId != null) {
                        ParkingBackRow(ui.forName, onBackToDestination)
                        RowDivider(inset = 0.dp)
                    }
                    if (ui.parkings.isEmpty()) {
                        EmptyState(Icons.Default.LocalParking, stringResource(R.string.route_parking_empty))
                    } else {
                        Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                            ui.parkings.forEachIndexed { i, p ->
                                if (i > 0) RowDivider(inset = 0.dp)
                                ParkingRow(p, chosen = p.place.id == ui.chosenId, onClick = { onPick(p) })
                            }
                        }
                        Spacer(Modifier.height(RoadlySpacing.s))
                        Text(stringResource(R.string.route_parking_source), style = MaterialTheme.typography.labelSmall, color = c.textTertiary)
                    }
                }
            }
        }
    }
}

@Composable
private fun ParkingRow(p: ParkingNearArrival, chosen: Boolean, onClick: () -> Unit) {
    val c = LocalRoadlyColors.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = RoadlySpacing.touchTargetDriving)
            .clickable(onClickLabel = stringResource(R.string.route_parking_choose), role = Role.Button, onClick = onClick).padding(vertical = RoadlySpacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(Icons.Default.LocalParking, style = if (chosen) IconTileStyle.Brand else IconTileStyle.Neutral, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, style = MaterialTheme.typography.titleSmall, color = c.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(stringResource(R.string.route_parking_distance, Formatters.distance(p.distanceM)), p.place.address).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (chosen) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Default.CheckCircle, contentDescription = stringResource(R.string.route_parking_chosen), tint = c.success, modifier = Modifier.size(22.dp))
        }
    }
}

/** « Revenir à <destination> » : l'arrivée du trajet redevient la destination demandée. */
@Composable
private fun ParkingBackRow(forName: String, onClick: () -> Unit) {
    val c = LocalRoadlyColors.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = RoadlySpacing.touchTargetDriving).clickable(role = Role.Button, onClick = onClick).padding(vertical = RoadlySpacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(Icons.Default.Place, style = IconTileStyle.Neutral, size = 40.dp)
        Spacer(Modifier.width(12.dp))
        Text(
            if (forName.isBlank()) stringResource(R.string.route_parking_back_generic) else stringResource(R.string.route_parking_back, forName),
            style = MaterialTheme.typography.titleSmall, color = c.brandBright, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Points prévus à l’heure de passage. Aucune interpolation entre les prévisions. */
@Composable
internal fun PrecipitationMarkers(map: fr.roadly.core.map.MapController, report: RouteWeatherReport) {
    val wet = report.points.filter { !it.isStart && !it.isArrival && (it.weather.precipitationMm ?: 0.0) >= .5 }
    if (wet.isEmpty()) return
    val tick = map.cameraTick.collectAsStateWithLifecycle()
    val paint = androidx.compose.runtime.remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textAlign = android.graphics.Paint.Align.CENTER }
    }
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        tick.value
        var last: androidx.compose.ui.geometry.Offset? = null
        for (p in wet) {
            val xy = p.location?.let(map::toScreen) ?: continue
            val at = androidx.compose.ui.geometry.Offset(xy.x, xy.y)
            if ((last?.minus(at)?.getDistance() ?: Float.MAX_VALUE) < 80.dp.toPx()) continue
            last = at
            val anchor = at - androidx.compose.ui.geometry.Offset(0f, 20.dp.toPx())
            drawLine(androidx.compose.ui.graphics.Color(0xff0055ab), at, anchor, 2.dp.toPx())
            paint.textSize = 12.dp.toPx()
            val text = String.format(java.util.Locale.FRANCE, "%.1f mm", p.weather.precipitationMm)
            val half = paint.measureText(text) / 2 + 8.dp.toPx()
            val h = 12.dp.toPx()
            drawRoundRect(androidx.compose.ui.graphics.Color(0xff06376a), anchor - androidx.compose.ui.geometry.Offset(half, h),
                androidx.compose.ui.geometry.Size(half*2, h*2), androidx.compose.ui.geometry.CornerRadius(h))
            paint.color = android.graphics.Color.WHITE
            drawContext.canvas.nativeCanvas.drawText(text, anchor.x, anchor.y + 4.dp.toPx(), paint)
        }
    }
}
