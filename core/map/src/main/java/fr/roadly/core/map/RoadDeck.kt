package fr.roadly.core.map

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import fr.roadly.core.model.GeoPoint
import kotlin.math.*

/** Sections en mètres locaux, repère est, nord, haut. Pas de hauteur déduite d'un type de route. */
class RoadDeck private constructor(internal val rows: List<Row>, private val bridge: Boolean) {
    internal data class Row(val point: GeoPoint, val x: Double, val y: Double, val z: Double,
                            val nx: Double, val ny: Double, val distance: Double)
    private val line = rows.map { it.point }
    private val index = line.withIndex().associate { it.value to it.index }
    private val vertices = Array(rows.size * 5) { PointF() }
    private val face = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lookup: (GeoPoint) -> PointF? = { p -> index[p]?.let { vertices[it * 5 + 2] } }

    /** Reconstitue la perspective depuis deux bases transversales projetées par la caméra réelle.
     * Le rapport des échelles donne le coefficient de profondeur, même en écran partagé. */
    fun draw(canvas: Canvas, camera: CameraSnapshot?, project: (GeoPoint) -> PointF?, overlay: DriveOverlay, dp: Float, wet: Boolean,
             lanes: List<fr.roadly.core.model.Lane>, distance: Double): Boolean {
        if (camera == null) return false
        if (camera.tilt !in 24.0..70.0 || !camera.bearing.isFinite()) return false
        val origin = line.first()
        val yaw = Math.toRadians(camera.bearing)
        val pitch = Math.toRadians(camera.tilt)
        val c = cos(yaw)
        val s = sin(yaw)
        val mx = 111195.0 * cos(Math.toRadians(origin.lat))
        fun ground(right: Double, forward: Double) = project(GeoPoint(
            origin.lat + (forward*c - right*s) / 111195.0, origin.lon + (right*c + forward*s) / mx))
        val anchor = ground(0.0, 0.0) ?: return false
        val right = ground(12.0, 0.0) ?: return false
        val far = ground(0.0, 50.0) ?: return false
        val farRight = ground(12.0, 50.0) ?: return false
        val scale = (right.x - anchor.x) / 12.0
        val depth = ((right.x - anchor.x) / (farRight.x - far.x).toDouble() - 1) / 50.0
        if (scale !in .45..40.0 || depth !in .00001..0.1) return false
        val fx = (far.x - anchor.x) * (1 + 50 * depth) / 50
        val fy = (far.y - anchor.y) * (1 + 50 * depth) / 50
        val upX = -fx / tan(pitch)
        val upY = -scale * sin(pitch) - (fy + scale * cos(pitch)) / tan(pitch)
        val half = if (lanes.size in 2..6 && distance in 20.0..300.0) min(5.3, lanes.size * 1.55) else 2.45
        for ((i, row) in rows.withIndex()) {
            for (j in 0..4) {
                val k = when (j) { 0,1 -> -half; 2 -> 0.0; else -> half }
                val x = row.x + k * row.nx
                val y = row.y + k * row.ny
                val lateral = x*c - y*s
                val forward = x*s + y*c
                val h = row.z - when (j) { 0,4 -> if (bridge) .95 else .28; 2 -> 0.0; else -> .055 }
                val w = 1 + depth * (forward - h / tan(pitch))
                if (w < .35) return false
                val px = anchor.x + (lateral * scale + fx * forward + h * upX) / w
                val py = anchor.y + (fy * forward + h * upY) / w
                if (!px.isFinite() || !py.isFinite()) return false
                vertices[i*5+j].set(px.toFloat(), py.toFloat())
            }
        }
        // Segments lointains d'abord. La bande centrale laisse apparaître les couleurs du trafic.
        for (i in rows.lastIndex downTo 1) {
            val a = (i-1)*5
            val b = i*5
            val grade = (rows[i].z - rows[i-1].z) / (rows[i].distance - rows[i-1].distance)
            val tone = (grade * 120).toInt().coerceIn(-18, 18)
            for (j in 0..3) {
                paint.style = Paint.Style.FILL
                paint.color = when (j) {
                    0,3 -> 0xc312233b.toInt()
                    1 -> android.graphics.Color.argb(108, 38 + tone, 68 + tone, 96 + tone)
                    else -> android.graphics.Color.argb(if (wet) 114 else 90, 62 + tone, 99 + tone, 131 + tone)
                }
                face.rewind()
                face.moveTo(vertices[a+j].x, vertices[a+j].y)
                face.lineTo(vertices[b+j].x, vertices[b+j].y)
                face.lineTo(vertices[b+j+1].x, vertices[b+j+1].y)
                face.lineTo(vertices[a+j+1].x, vertices[a+j+1].y)
                face.close()
                canvas.drawPath(face, paint)
            }
            paint.strokeWidth = dp * if (bridge) 1.4f else .85f
            paint.color = if (wet) 0xb9c3edff.toInt() else 0x88e2f6ff.toInt()
            for (j in 1..3 step 2) canvas.drawLine(vertices[a+j].x, vertices[a+j].y,
                vertices[b+j].x, vertices[b+j].y, paint)
        }
        overlay.guide(canvas, line, dp, wet, lookup)
        overlay.lanes(canvas, line, lanes, distance, dp, lookup)
        return true
    }

    companion object {
        fun build(line: List<GeoPoint>, heights: List<Double>?, interval: Double?, start: Double,
                  turnM: Double, bridge: Boolean = false): RoadDeck? {
            if (line.size < 2 || heights == null || interval == null || interval !in 5.0..500.0 ||
                !start.isFinite() || start < 0 || abs(line.first().lat) > 80 || turnM.isNaN()) return null
            fun sample(d: Double): Double? {
                val t = (start + d) / interval
                val i = floor(t).toInt()
                if (i !in 0 until heights.lastIndex) return null
                val a = heights[i]
                val b = heights[i+1]
                if (a !in -450.0..9000.0 || b !in -450.0..9000.0 || abs(b-a) > .27 * interval) return null
                return a + (b-a) * (t-i)
            }
            val base = sample(0.0) ?: return null
            val origin = line.first()
            val mx = 111195.0 * cos(Math.toRadians(origin.lat))
            val nodes = ArrayList<Row>()
            var along = 0.0
            nodes += Row(origin, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
            for (i in 1 until line.size) {
                val a = line[i-1]
                val b = line[i]
                val length = a.distanceTo(b)
                if (length < .25) continue
                if (!length.isFinite() || length > 350 || abs(a.lon - b.lon) > 180) return null
                val n = ceil(length / 6).toInt()
                for (j in 1..n) {
                    val f = j.toDouble() / n
                    val p = GeoPoint(a.lat + f*(b.lat-a.lat), a.lon + f*(b.lon-a.lon))
                    val d = along + length * f
                    val z = (sample(d) ?: return null) - base
                    nodes += Row(p, (p.lon-origin.lon)*mx, (p.lat-origin.lat)*111195, z, 0.0, 0.0, d)
                    if (nodes.size >= 76) break
                }
                along += length
                if (nodes.size >= 76) break
            }
            if (nodes.size < 3) return null
            val end = nodes.last().distance
            val rows = nodes.mapIndexed { i, row ->
                val a = nodes[max(0,i-1)]
                val b = nodes[min(nodes.lastIndex,i+1)]
                val len = hypot(b.x-a.x,b.y-a.y)
                if (len < .2) return null
                // Raccord progressif avec la carte au bout du tronçon et aux intersections.
                val fade = (min(end-row.distance, abs(turnM-row.distance)) / 28).coerceIn(0.0,1.0)
                row.copy(z = row.z.coerceIn(-7.0,7.0) * fade, nx = (b.y-a.y)/len, ny = (a.x-b.x)/len)
            }
            return RoadDeck(rows, bridge)
        }
    }
}
