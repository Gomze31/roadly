package fr.roadly.feature.route

import android.animation.ValueAnimator
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import fr.roadly.core.common.Formatters
import fr.roadly.core.designsystem.component.*
import fr.roadly.core.designsystem.theme.LocalRoadlyColors
import fr.roadly.core.map.*
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material3.Icon
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import fr.roadly.core.model.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Simulation visuelle seulement. Ni session de navigation, ni enregistrement de trajet. */
@Composable
internal fun BoxScope.RouteFlight(map: MapController, route: Route, destination: String, buildings: Boolean, color: String, close: () -> Unit) {
    val c = LocalRoadlyColors.current
    val powerSave by rememberPowerSaveMode()
    val motion = ValueAnimator.areAnimatorsEnabled() && !powerSave
    val path by produceState<FlightPath?>(null, route.geometry) {
        value = withContext(Dispatchers.Default) { FlightPath(route.geometry) }
    }
    var fraction by remember { mutableFloatStateOf(0f) }
    var playing by remember { mutableStateOf(motion) }
    var visible by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        visible = true
        onPauseOrDispose { visible = false; playing = false }
    }
    BackHandler(onBack = close)
    DisposableEffect(map, buildings, powerSave, color) {
        map.setBuildings3d(buildings && !powerSave, color)
        onDispose { map.setBuildings3d(false, color) }
    }
    var heading by remember { mutableStateOf<Double?>(null) }
    val track = path
    LaunchedEffect(track, visible, playing, motion) {
        if (track == null || !visible || !playing || !motion) return@LaunchedEffect
        if (fraction == 0f) delay(760)
        val start = SystemClock.elapsedRealtime()
        val initial = fraction
        while (fraction < 1f) {
            delay(100)
            fraction = (initial + (SystemClock.elapsedRealtime() - start).toFloat() / track.durationMs).coerceAtMost(1f)
        }
        playing = false
    }
    val meters = (track?.length ?: 0.0) * fraction
    LaunchedEffect(track, fraction, motion) {
        if (track == null || !track.length.isFinite() || track.length <= 0) return@LaunchedEffect
        val point = track.pointAt(meters)
        val raw = track.bearing(meters)
        val bearing = if (playing && fraction > 0f) track.smoothHeading(heading, raw) else raw
        heading = bearing
        val ms = when {
            !motion -> 0
            fraction == 0f -> 680
            else -> 100
        }
        val lift = ((fraction - 0.90f) * 10).coerceIn(0f, 1f)
        val camera = GuidanceCamera(track.zoom + lift * 0.5, if (powerSave) 0.0 else 52.0 - lift * 18, bearing, CameraPadding.NONE)
        map.applyGuidanceCamera(point, camera, ms, eased = ms > 100)

    }
    val next = if (track == null) null else route.maneuvers.firstOrNull { track.distanceAt(it.beginShapeIndex) > meters + 0.5 }
    val arrived = fraction >= 1f
    if (arrived) {
        Icon(Icons.Default.Flag, "Arrivée", tint = c.onBrandAuto, modifier = Modifier.align(Alignment.Center)
            .size(42.dp).background(c.brand, CircleShape).padding(8.dp))
    } else if (track != null) {
        Canvas(Modifier.align(Alignment.Center).size(56.dp)) {
            val r = size.minDimension / 2
            drawCircle(c.brand.copy(alpha = 0.21f))
            drawCircle(Color.White.copy(alpha = 0.9f), r * 0.75f, style = Stroke(1.5.dp.toPx()))
            val pointer = Path().apply {
                moveTo(r, r * 0.26f)
                lineTo(r * 1.53f, r * 1.52f)
                lineTo(r, r * 1.27f)
                lineTo(r * 0.47f, r * 1.52f)
                this.close()
            }
            drawPath(pointer, Color(0xFF062153), style = Stroke(6.dp.toPx(), join = StrokeJoin.Round))
            drawPath(pointer, Color.White, style = Stroke(4.dp.toPx(), join = StrokeJoin.Round))
            drawPath(pointer, c.brand)
        }
    }
    GlassPanel(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(12.dp).widthIn(max = 520.dp).fillMaxWidth(), contentPadding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (arrived) Icon(Icons.Default.Flag, null, tint = c.brandBright, modifier = Modifier.size(40.dp))
            else if (next != null) ManeuverIcon(next.type, Modifier.size(44.dp), tint = c.brandBright)
            Column(Modifier.weight(1f)) {
                val remaining = if (next != null && track != null) track.distanceAt(next.beginShapeIndex) - meters else 0.0
                Text(when {
                    track == null -> "PRÉPARATION DU SURVOL"
                    arrived -> "ARRIVÉE  ·  " + Formatters.duration(route.durationSeconds)
                    remaining > 0 -> "APERÇU  ·  " + Formatters.distance(remaining)
                    else -> "APERÇU  ·  DESTINATION"
                },
                    style = MaterialTheme.typography.labelLarge, color = c.brandBright)
                Text(next?.streetName?.takeIf { it.isNotBlank() } ?: next?.instruction ?: destination,
                    style = MaterialTheme.typography.titleMedium, color = c.textPrimary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            GlassIconButton(Icons.Default.Close, "Fermer le survol", close)
        }
    }
    GlassPanel(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).widthIn(max = 520.dp).fillMaxWidth(), contentPadding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (motion) GlassIconButton(
                when { playing -> Icons.Default.Pause; fraction >= 1 -> Icons.Default.Replay; else -> Icons.Default.PlayArrow },
                if (playing) "Pause" else "Lire le survol",
                onClick = { if (fraction >= 1) fraction = 0f; playing = !playing },
            )
            Slider(value = fraction, onValueChange = { playing = false; fraction = it },
                modifier = Modifier.weight(1f).semantics { contentDescription = "Position dans le survol" })
            Text(Formatters.distance(meters), color = c.textPrimary, style = MaterialTheme.typography.labelLarge)
        }
    }
}
