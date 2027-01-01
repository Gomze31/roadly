package fr.roadly.feature.car

import fr.roadly.core.model.Garage
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.View
import fr.roadly.core.map.MapController
import fr.roadly.core.map.ManeuverArrowBuilder
import fr.roadly.core.map.RoadAhead
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.HazardKind
import fr.roadly.core.model.ManeuverType
import fr.roadly.core.navigation.NavigationState
import kotlinx.coroutines.*
import kotlin.math.atan2
import kotlin.math.hypot

internal data class RoadRibbon(
    val line: List<GeoPoint>, val heading: Float?, val turn: List<GeoPoint>,
    val lights: List<GeoPoint>, val approach: Float,
    val travel: Double = 0.0, val side: Int = 0, val wet: Boolean = false, val speed: Double? = null,
    val curve: Double = 0.0, val grade: Double = 0.0,
    val lanes: List<fr.roadly.core.model.Lane> = emptyList(), val distance: Double = 0.0,
    val weather: Int? = null, val tunnel: Boolean = false, val bridge: Boolean = false,
    val deck: fr.roadly.core.map.RoadDeck? = null,
) {
    companion object {
        fun from(g: NavigationState.Guiding): RoadRibbon? {
            if (g.gpsLost || g.rerouting) return null
            val p = g.progress
            val speed = g.speedKmh?.takeIf { it.isFinite() } ?: 0.0
            val shape = g.route.geometry
            fun ahead(m: Double) = RoadAhead.slice(shape, p.segmentIndex, p.snapped, m)
            val maneuver = g.route.maneuvers.getOrNull(p.nextManeuverIndex)
            val type = maneuver?.type ?: ManeuverType.CONTINUE
            val turn = if (maneuver == null || type == ManeuverType.ARRIVE) emptyList()
                else ManeuverArrowBuilder.path(shape, maneuver.beginShapeIndex).takeLast(2)
            val ratio = CarCameraPolicy.approachOf(type, speed)?.let {
                CarCameraPolicy.approachProgress(p.distanceToNextManeuverM, it).toFloat()
            } ?: 0f
            val lights = g.hazards.asSequence().filter { it.kind == HazardKind.TRAFFIC_LIGHT }
                .map { it.startAlongM - p.distanceAlongM }.filter { it in 15.0..350.0 }.sorted().take(3)
                .mapNotNull { m -> ahead(m).let { line ->
                    line.lastOrNull()?.takeIf { line.zipWithNext().sumOf { (a,b) -> a.distanceTo(b) } >= m - 1 }
                } }.toList()
            val heading = if (g.junction?.phase?.visible == true) p.bearingDeg
                else RoadAhead.look(p.bearingDeg, speed, ahead((speed * 0.65).coerceIn(14.0, 70.0)))
            val corridor = ahead((speed * 2.4).coerceIn(65.0, 260.0))
            val structure = g.profile?.takeIf { it.routeId == g.route.id }?.structures
                ?.firstOrNull { p.distanceAlongM >= it.start && p.distanceAlongM < it.end }
            return RoadRibbon(corridor, heading, turn, lights, ratio,
                p.distanceAlongM, fr.roadly.core.map.approachSide(type, p.distanceToNextManeuverM), g.raining == true, g.speedKmh,
                RoadAhead.curvature(corridor), RoadAhead.grade(g.route.elevationM, g.route.elevationIntervalM, p.distanceAlongM),
                g.lanes, p.distanceToNextManeuverM, g.atmosphere?.code, structure?.tunnel == true, structure?.tunnel == false,
                if (structure?.tunnel == true) null else fr.roadly.core.map.RoadDeck.build(corridor,
                    g.route.elevationM, g.route.elevationIntervalM, p.distanceAlongM, p.distanceToNextManeuverM, structure?.tunnel == false))
        }
    }
}

/** Calque non interactif sous le compteur. Projection à chaque mouvement réel de la caméra ou du marqueur. */
@SuppressLint("ViewConstructor")
internal class CarRoadView(context: Context, private val map: MapController) : View(context) {
    private val overlay = fr.roadly.core.map.DriveOverlay()
    var garage = Garage()
    var suv = false
    var bodyColor = 0xff2289ea.toInt()
    private val dp = resources.displayMetrics.density
    private val ink = 0xff061e3e.toInt()
    private val mint = 0xff61f9ea.toInt()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }
    private val arrow = Path().apply {
        moveTo(0f, -18f); lineTo(14f, 13f); lineTo(0f, 7f); lineTo(-14f, 13f); close()
    }
    private val facet = Path().apply { moveTo(0f, -18f); lineTo(14f, 13f); lineTo(0f, 7f); close() }
    private var frame: RoadRibbon? = null
    private var painting: Job? = null
    private val position = kotlinx.coroutines.flow.MutableStateFlow<GeoPoint?>(null)
    private var terrain: fr.roadly.core.map.Terrain? = null
    private var terrainJob: Job? = null
    var terrainEnabled = false
        set(value) {
            field = value
            refreshTerrain()
        }

    private fun refreshTerrain() {
        terrainJob?.cancel()
        terrain = null
        invalidate()
        if (terrainEnabled && isAttachedToWindow) {
            terrainJob = CoroutineScope(Dispatchers.Main.immediate).launch {
                fr.roadly.core.map.Terrain.observe(position).collect { terrain = it; invalidate() }
            }
        }
    }

    fun update(next: RoadRibbon?) {
        frame = next
        position.value = next?.takeUnless { it.tunnel }?.line?.firstOrNull()
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refreshTerrain()
        painting = CoroutineScope(Dispatchers.Main.immediate).launch {
            map.cameraTick.collect { if (frame != null) invalidate() }
        }
    }

    override fun onDetachedFromWindow() {
        painting?.cancel()
        terrainJob?.cancel()
        terrain = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val road = frame ?: return
        val car = map.indicator() ?: return
        overlay.sky(canvas, width.toFloat(), height.toFloat(), road.line.firstOrNull(), road.wet, road.weather, road.tunnel)
        if (!road.tunnel) terrain?.draw(canvas, map.cameraPosition(), position.value)
        if (road.deck?.draw(canvas, map.cameraPosition(), map::toScreen, overlay, dp, road.wet, road.lanes, road.distance) != true) {
            overlay.guide(canvas, road.line, dp, road.wet, map::toScreen, road.bridge, road.grade)
            overlay.lanes(canvas, road.line, road.lanes, road.distance, dp, map::toScreen)
        }
        drawRoad(canvas, car, road, map::toScreen)
    }

    internal fun drawRoad(canvas: Canvas, car: MapController.Indicator, road: RoadRibbon, project: (GeoPoint) -> PointF?) {
        if (!car.x.isFinite() || !car.y.isFinite() || !car.degrees.isFinite()) return
        paint.style = Paint.Style.FILL
        var last: PointF? = null
        for (light in road.lights) {
            val p = project(light) ?: continue
            if (hypot(p.x-car.x, p.y-car.y) < 44*dp || last?.let { hypot(p.x-it.x, p.y-it.y) < 40*dp } == true) continue
            last = p
            canvas.save()
            canvas.translate(p.x, p.y)
            canvas.scale(dp, dp)
            paint.color = ink
            paint.strokeWidth = 2f
            canvas.drawLine(0f, 0f, -18f, -12f, paint)
            canvas.drawRoundRect(-26f, -35f, -10f, -5f, 5f, 5f, paint)
            paint.color = Color.WHITE
            for (i in 0..2) canvas.drawCircle(-18f, -29f + 9f*i, 3f, paint)
            canvas.restore()
        }
        if (road.turn.size == 2) {
            val a = project(road.turn.first())
            val b = project(road.turn.last())
            if (a != null && b != null && hypot(b.x-car.x, b.y-car.y) > 40*dp && hypot(b.x-a.x, b.y-a.y) > 0.1f) {
                canvas.save()
                canvas.translate(b.x, b.y)
                canvas.rotate(Math.toDegrees(atan2(b.x-a.x, a.y-b.y).toDouble()).toFloat())
                canvas.scale(dp*0.8f, dp*0.8f)
                paint.color = ink
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 5f
                canvas.drawPath(arrow, paint)
                paint.style = Paint.Style.FILL
                paint.color = mint
                canvas.drawPath(arrow, paint)
                canvas.restore()
            }
        }
        canvas.save()
        canvas.translate(car.x, car.y)
        canvas.scale(dp, dp)
        paint.color = ink
        canvas.drawCircle(0f, 0f, 24f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f
        paint.color = Color.WHITE
        canvas.drawCircle(0f, 0f, 23f, paint)
        paint.color = mint
        paint.strokeWidth = 3.5f
        canvas.drawArc(-23f,-23f,23f,23f,-90f,360f*road.approach,false,paint)
        if (suv) {
            canvas.restore()
            overlay.suv(canvas, car.x, car.y, car.degrees, dp, map.cameraPosition()?.tilt ?: 48.0, garage.paint.rgb ?: bodyColor, road.travel, road.side, road.wet, garage, road.speed, road.grade)
            return
        }
        canvas.rotate(car.degrees)
        paint.style = Paint.Style.FILL
        canvas.drawPath(arrow, paint)
        paint.color = 0xff1287ef.toInt()
        canvas.drawPath(facet, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f
        paint.color = Color.WHITE
        canvas.drawPath(arrow, paint)
        canvas.restore()
    }
}
