package fr.roadly.feature.navigation

import fr.roadly.core.model.Garage
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.nativeCanvas
import fr.roadly.core.map.DriveOverlay
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.roadly.core.map.MapController

internal val LocalImmersion = staticCompositionLocalOf { false }

/** Le curseur suit la position interpolée par la carte, même lors d’un recentrage. */
@Composable
internal fun RoadIndicator(map: MapController, night: Boolean, tip: List<fr.roadly.core.model.GeoPoint>, lights: List<fr.roadly.core.model.GeoPoint>, suv: Boolean = false,
    location: fr.roadly.core.model.GeoPoint? = null, paint: Int = 0xff2289ea.toInt(),
    travel: Double = 0.0, side: Int = 0, wet: Boolean = false, line: List<fr.roadly.core.model.GeoPoint> = emptyList(), garage: Garage = Garage(), speed: Double? = null,
    deck: fr.roadly.core.map.RoadDeck? = null, lanes: List<fr.roadly.core.model.Lane> = emptyList(), distance: Double = 0.0,
    terrainEnabled: Boolean = false, grade: Double = 0.0, weather: Int? = null, tunnel: Boolean = false) {
    val terrain = if (terrainEnabled && !tunnel && line.isNotEmpty()) {
        val point = androidx.compose.runtime.rememberUpdatedState(location)
        androidx.compose.runtime.remember {
            fr.roadly.core.map.Terrain.observe(androidx.compose.runtime.snapshotFlow { point.value })
        }.collectAsStateWithLifecycle(null)
    } else null
    val overlay = androidx.compose.runtime.remember { DriveOverlay() }
    val tick = map.cameraTick.collectAsStateWithLifecycle()
    Canvas(Modifier.fillMaxSize()) {
        tick.value
        val pose = map.indicator() ?: return@Canvas
        if (!pose.x.isFinite() || !pose.y.isFinite() || !pose.degrees.isFinite()) return@Canvas
        overlay.sky(drawContext.canvas.nativeCanvas, size.width, size.height, location, wet, weather, tunnel)
        terrain?.value?.draw(drawContext.canvas.nativeCanvas, map.cameraPosition(), location)
        if (deck?.draw(drawContext.canvas.nativeCanvas, map.cameraPosition(), map::toScreen, overlay,
                density, wet, lanes, distance) != true) {
            overlay.guide(drawContext.canvas.nativeCanvas, line, density, wet, map::toScreen, grade = grade)
            overlay.lanes(drawContext.canvas.nativeCanvas, line, lanes, distance, density, map::toScreen)
        }
        val r = 24.dp.toPx()
        val p = Offset(pose.x, pose.y)
        val ice = Color(0xFF61F9EA)
        val ink = Color(0xFF031C3E)
        // Les trois lentilles identiques indiquent un feu cartographié, jamais son état en direct.
        var last: Offset? = null
        for (light in lights) {
            val anchor = map.toScreen(light) ?: continue
            val q = Offset(anchor.x, anchor.y)
            if ((p - q).getDistance() < r * 1.65f || (last?.minus(q)?.getDistance() ?: Float.MAX_VALUE) < 2 * r) continue
            last = q
            val w = 17.dp.toPx()
            val origin = q - Offset(w * 1.6f, w * 2.2f)
            val rect = androidx.compose.ui.geometry.Size(w, w * 1.9f)
            val corner = androidx.compose.ui.geometry.CornerRadius(w * 0.35f)
            drawLine(ink, q, origin + Offset(w * 0.5f, w * 1.45f), 2.dp.toPx())
            drawRoundRect(ink, origin, rect, corner)
            drawRoundRect(Color.White, origin, rect, corner, style = Stroke(1.dp.toPx()))
            for (i in 0..2) drawCircle(Color.White, w * 0.19f, origin + Offset(w / 2, w * (0.4f + 0.55f * i)))
        }
        // Les deux derniers points projetés donnent le sens apparent du virage, y compris en perspective.
        if (tip.size == 2) {
            val a = map.toScreen(tip.first())
            val b = map.toScreen(tip.last())
            if (a != null && b != null) {
                val end = Offset(b.x, b.y)
                val d = end - Offset(a.x, a.y)
                if (d.getDistance() > 0.1f && (end - p).getDistance() > 1.7f * r) {
                    val u = d / d.getDistance()
                    val wing = Offset(-u.y, u.x) * (r * 0.48f)
                    val point = end + u * (r * 0.55f)
                    val base = end - u * (r * 0.38f)
                    val head = Path().apply {
                        moveTo(point.x, point.y)
                        lineTo(base.x + wing.x, base.y + wing.y)
                        lineTo(end.x, end.y)
                        lineTo(base.x - wing.x, base.y - wing.y)
                        close()
                    }
                    drawPath(head, ink, style = Stroke(5.dp.toPx(), join = StrokeJoin.Round))
                    drawPath(head, Color.White, style = Stroke(1.4.dp.toPx(), join = StrokeJoin.Round))
                    drawPath(head, ice)
                }
            }
        }
        drawCircle(Brush.radialGradient(listOf(ice.copy(alpha = if (night) 0.48f else 0.26f), Color.Transparent), p, r * 1.65f), r * 1.65f, p)
        drawCircle(ink.copy(alpha = 0.84f), r, p)
        drawCircle(ice, r, p, style = Stroke(1.5.dp.toPx()))
        if (suv) {
            overlay.suv(drawContext.canvas.nativeCanvas, p.x, p.y, pose.degrees, density, map.cameraPosition()?.tilt ?: 48.0, garage.paint.rgb ?: paint, travel, side, wet, garage, speed, grade)
            return@Canvas
        }
        rotate(pose.degrees, p) {
            val nose = p - Offset(0f, r * 0.86f)
            val left = p + Offset(-r * 0.67f, r * 0.56f)
            val right = p + Offset(r * 0.67f, r * 0.56f)
            val tail = p + Offset(0f, r * 0.27f)
            val shape = Path().apply {
                moveTo(nose.x, nose.y)
                lineTo(left.x, left.y)
                lineTo(tail.x, tail.y)
                lineTo(right.x, right.y)
                close()
            }
            drawPath(shape, Brush.linearGradient(listOf(Color.White, ice), nose, left))
            drawPath(Path().apply {
                moveTo(nose.x, nose.y)
                lineTo(right.x, right.y)
                lineTo(tail.x, tail.y)
                close()
            }, Brush.linearGradient(listOf(ice, Color(0xFF1387F5)), nose, right))
            drawPath(shape, Color.White, style = Stroke(1.6.dp.toPx(), join = StrokeJoin.Round))
        }
    }
}
