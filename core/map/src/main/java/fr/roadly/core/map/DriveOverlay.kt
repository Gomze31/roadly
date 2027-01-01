package fr.roadly.core.map

import fr.roadly.core.model.Garage
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.Color
import kotlin.math.*
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import fr.roadly.core.common.SunTimes
import fr.roadly.core.model.GeoPoint

/** Tracé en unités indépendantes de la densité, partagé entre les deux surfaces. */
class DriveOverlay {
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG)
    private val atmosphere = Paint()
    private var minute = -1L
    private var lastHeight = 0f
    private var skyCode: Int? = null

    fun sky(canvas: Canvas, width: Float, height: Float, location: GeoPoint?, wet: Boolean = false, weather: Int? = null, tunnel: Boolean = false) {
        if (location == null || height <= 0f) return
        val now = System.currentTimeMillis()
        val edge = height * .21f
        val code = if (tunnel) -1 else weather
        if (lastHeight != height || minute != now / 60000 || skyCode != code) {
            skyCode = code
            val elevation = SunTimes.solarElevationDegrees(location.lat, location.lon, now)
            shade = (1.0 - elevation.coerceIn(0.0, 70.0) / 80.0).toFloat()
            val color = when {
                tunnel -> 0xe509101c.toInt()
                code == 45 || code == 48 -> if (elevation < -6) 0x80657991.toInt() else 0x93d4dde2.toInt()
                code in 71..77 || code == 85 || code == 86 -> if (elevation < -6) 0x86506c98.toInt() else 0x85e2f5ff.toInt()
                elevation < -6 -> 0x8204183d.toInt()
                elevation < 6 -> 0x5aff9860
                else -> 0x4d79cbff
            }
            atmosphere.shader = LinearGradient(0f, 0f, 0f, edge, color, color and 0xffffff, Shader.TileMode.CLAMP)
            lastHeight = height
            minute = now / 60000
        }
        canvas.drawRect(0f, 0f, width, edge, atmosphere)
        if (wet && !tunnel) {
            brush.color = 0x2266788d
            canvas.drawRect(0f, 0f, width, edge * .45f, brush)
        }
    }


    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val ribbon = Path()
    private val chevron = Path()

    /** Halo translucide et chevrons espacés en pixels écran, sans masquer le trafic sous-jacent. */
    fun guide(canvas: Canvas, points: List<GeoPoint>, dp: Float, wet: Boolean,
              project: (GeoPoint) -> android.graphics.PointF?, bridge: Boolean = false, grade: Double = 0.0) {
        if (points.size < 2) return
        ribbon.rewind()
        chevron.rewind()
        var last: android.graphics.PointF? = null
        var next = 54f * dp
        for (i in 0 until minOf(80, points.size)) {
            val p = project(points[i]) ?: break
            if (!p.x.isFinite() || !p.y.isFinite()) break
            val a = last
            if (a == null) ribbon.moveTo(p.x, p.y)
            else {
                val dx = p.x - a.x
                val dy = p.y - a.y
                val len = hypot(dx, dy)
                if (len > 2f * max(canvas.width, canvas.height)) break
                if (len < .2f) continue
                ribbon.lineTo(p.x, p.y)
                val u = dx / len
                val v = dy / len
                while (next < len) {
                    val x = a.x + next * u
                    val y = a.y + next * v
                    val w = 3.3f * dp
                    chevron.moveTo(x - (u + v) * w, y + (u - v) * w)
                    chevron.lineTo(x, y)
                    chevron.lineTo(x - (u - v) * w, y - (u + v) * w)
                    next += 84f * dp
                }
                next -= len
            }
            last = p
        }
        // Les ombres sont décalées, le tracé principal reste exactement sur la projection du fond.
        if (bridge || abs(grade) >= 1.5) {
            canvas.save()
            canvas.translate(0f, (if (bridge) 5f else (abs(grade) * .55).toFloat()) * dp)
            edgePaint.color = 0x48041931
            edgePaint.strokeWidth = (if (bridge) 17f else 12f) * dp
            canvas.drawPath(ribbon, edgePaint)
            canvas.restore()
        }
        edgePaint.strokeWidth = (if (wet) 18 else 14) * dp
        edgePaint.color = if (wet) 0x332999ee else 0x1f00dac9
        canvas.drawPath(ribbon, edgePaint)
        edgePaint.strokeWidth = 3.4f * dp
        edgePaint.color = 0x9c032545.toInt()
        canvas.drawPath(chevron, edgePaint)
        edgePaint.strokeWidth = 1.8f * dp
        edgePaint.color = Color.WHITE
        canvas.drawPath(chevron, edgePaint)
    }

    /** Faisceau indicatif. Aucune extrapolation après le carrefour ni sur une voie inconnue. */
    fun lanes(canvas: Canvas, points: List<GeoPoint>, lanes: List<fr.roadly.core.model.Lane>,
              distance: Double, dp: Float, project: (GeoPoint) -> android.graphics.PointF?) {
        if (lanes.size !in 2..6 || distance !in 18.0..450.0 ||
            lanes.any { it.directions.isEmpty() } || lanes.none { it.valid }) return
        val active = lanes.any { it.active && it.valid }
        var along = 0.0
        var prev = points.firstOrNull()?.let(project) ?: return
        val limit = minOf(distance - 6, 105.0)
        for (i in 1 until minOf(points.size, 40)) {
            val p = project(points[i]) ?: return
            val span = points[i-1].distanceTo(points[i])
            if (span < .01) continue
            val dx = p.x - prev.x
            val dy = p.y - prev.y
            val len = hypot(dx, dy)
            if (!len.isFinite() || len > canvas.width * 2f) return
            val t = minOf(1.0, (limit - along) / span).toFloat()
            val near = (1 - along / 150).toFloat() * 5.2f * dp
            val far = (1 - (along + span*t) / 150).toFloat() * 5.2f * dp
            if (len > .1f) for (j in lanes.indices) {
                val lane = lanes[j]
                val offset = j - (lanes.size - 1) / 2f
                val u = -dy / len * offset
                val v = dx / len * offset
                edgePaint.strokeWidth = (near + far) * .34f
                edgePaint.color = when {
                    lane.valid && (!active || lane.active) -> 0xd745ffe0.toInt()
                    lane.valid -> 0x9de8f7ff.toInt()
                    else -> 0x800e2539.toInt()
                }
                canvas.drawLine(prev.x + u * near, prev.y + v * near,
                    prev.x + t * dx + u * far, prev.y + t * dy + v * far, edgePaint)
            }
            along += span
            if (along >= limit) break
            prev = p
        }
    }

    private var shade = .5f
    private val polygon = Path()
    private var previousSpeed: Double? = null
    private var lastSpeedTime = 0L
    private var brakeUntil = 0L
    private val lettering = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK; textSize = 1.3f; textAlign = Paint.Align.CENTER
    }
    private val px = FloatArray(24)
    private val py = FloatArray(24)

    /** Projection perspective des sections du SUV, dans le repère du véhicule. */
    fun suv(canvas: Canvas, x: Float, y: Float, degrees: Float, scale: Float,
        tilt: Double = 48.0, paint: Int = 0xff2289ea.toInt(), travel: Double = 0.0,
        side: Int = 0, wet: Boolean = false, garage: Garage = Garage(), speed: Double? = null, grade: Double = 0.0) {
        val now = android.os.SystemClock.elapsedRealtime()
        val delta = now - lastSpeedTime
        if (speed != null && delta >= 600L) {
            val old = previousSpeed
            if (old != null && delta <= 2500 && old - speed >= 5 * delta / 1000.0) brakeUntil = now + 1100L
            previousSpeed = speed
            lastSpeedTime = now
        }
        val brake = speed != null && now < brakeUntil
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(scale, scale)
        canvas.rotate(degrees)
        val pitch = Math.toRadians((tilt - grade).coerceIn(0.0, 65.0))
        val si = sin(pitch).toFloat()
        val co = cos(pitch).toFloat()
        for (i in body.indices step 3) {
            // Silhouette EcoSport européen, dimensions hors tout ramenées à 20 unités de large.
            val z = (body[i+1] + .5f) * (4096f / 1816f * 20f / 33f)
            val h = body[i+2] * (1653f / 1816f * 20f / 14f) - 7f
            val k = 95f / (95f - z * si - h * co)
            px[i/3] = body[i] * k
            py[i/3] = (z * co - h * si) * k
        }
        brush.color = if (wet) 0x604483ac else 0x70001028
        canvas.drawOval(-12f, -21f * co, 12f, 21f * co + shade * 5, brush)
        fun face(a: Int, b: Int, c: Int, d: Int, color: Int) {
            polygon.rewind()
            polygon.moveTo(px[a], py[a]); polygon.lineTo(px[b], py[b])
            polygon.lineTo(px[c], py[c]); polygon.lineTo(px[d], py[d]); polygon.close()
            brush.color = color
            canvas.drawPath(polygon, brush)
        }
        fun lit(f: Float) = Color.rgb((Color.red(paint)*f).toInt().coerceAtMost(255),
            (Color.green(paint)*f).toInt().coerceAtMost(255), (Color.blue(paint)*f).toInt().coerceAtMost(255))
        val glass = if (garage.tinted) 0xff092544.toInt() else 0xff74a1bd.toInt()
        for (i in 0..4) {
            val j = i*4
            face(j, j+4, j+5, j+1, if (i in 1..3) glass else lit(.72f))
            face(j+2, j+6, j+7, j+3, if (i in 1..3) glass else lit(.63f))
            face(j+1, j+5, j+6, j+2, when (i) {
                1, 3 -> glass
                2 -> if (garage.contrastRoof) 0xff182336.toInt() else lit(1.24f)
                else -> paint
            })
        }
        face(20,21,22,23,lit(.76f))
        val sport = garage.trim == fr.roadly.core.model.SuvTrim.SPORT
        val chrome = garage.trim == fr.roadly.core.model.SuvTrim.TITANIUM
        brush.strokeWidth = .52f
        for (i in 9..10) {
            val offset = if (i == 9) 1.4f else -1.4f
            brush.color = if (garage.contrastRoof) 0xff364356.toInt() else lit(1.05f)
            canvas.drawLine(px[i] + offset, py[i] + 1f, px[i+4] + offset, py[i+4] - 1f, brush)
        }
        brush.color = if (sport) 0xff101724.toInt() else lit(.88f)
        canvas.drawRoundRect(px[13]-.6f, py[13]-1f, px[14]+.6f, py[14]+(if (sport) 2f else .7f), .55f,.55f,brush)
        if (chrome) {
            brush.color = 0xffe6f4ff.toInt()
            canvas.drawLine(px[17], py[17], px[18], py[18], brush)
        }
        // Lèvre du hayon, troisième feu, bandeau de protection et lunette arrière.
        if (si > .25f) {
            brush.color = lit(.54f)
            canvas.drawRoundRect(-8.2f, py[17]-1.2f, 8.2f, py[17]+.3f, .5f,.5f,brush)
            brush.color = if (brake) 0xffff4358.toInt() else 0xff9f1931.toInt()
            canvas.drawRoundRect(-3.2f, py[17]-.8f, 3.2f, py[17], .3f,.3f,brush)
            // Essuie-glace arrière et charnière latérale du hayon.
            brush.strokeWidth = .55f
            brush.color = 0xff101c2c.toInt()
            canvas.drawLine(1f, py[17] - 1f, -4.8f, py[17] - 1.65f, brush)
            canvas.drawRoundRect(7.5f, py[21] + 3f, 8.6f, py[21] + 4f, .3f, .3f, brush)
            brush.color = 0xff202f43.toInt()
            canvas.drawRoundRect(-8.6f,py[20]-1.8f,8.6f,py[20]+.5f,.9f,.9f,brush)
            brush.color = 0xffb7ccdb.toInt()
            canvas.drawRoundRect(-5.4f,py[20]-.8f,5.4f,py[20]+.2f,.4f,.4f,brush)
        }
        if (si > .25f) {
            // Vitre de hayon, dégivrage et réflecteurs des protections arrière.
            brush.strokeWidth = .34f
            brush.color = 0x6683bfda
            for (j in 1..3) {
                val y = py[13] + (py[17] - py[13]) * j / 4
                canvas.drawLine(-6f,y,6f,y,brush)
            }
            brush.color = if (brake) 0xffff5965.toInt() else 0xffad263a.toInt()
            for (i in -1..1 step 2) canvas.drawRoundRect(i*6f-1f,py[20]-1f,i*6f+1f,py[20],.4f,.4f,brush)
        }
        val wheelPhase = (travel / .33 % (2 * PI)).toFloat()
        for (i in -1..1 step 2) {
            val j = if (i == -1) 9 else 10
            brush.color = 0xffdfedfa.toInt()
            brush.strokeWidth = 1.15f
            if (garage.rails) canvas.drawLine(px[j], py[j], px[j+4], py[j+4], brush)
            val lateral = 9.6f * i
            brush.color = glass
            canvas.drawRoundRect(lateral-1.6f,py[6],lateral+1.6f,py[6]+3f,1f,1f,brush)
            if (si > .3f) {
                val hubY = py[20] - 1f
                val hubX = 9f*i
                canvas.drawOval(hubX-1.6f,hubY-3f,hubX+1.6f,hubY+2f,brush)
                brush.color = if (garage.darkRims) 0xff45526b.toInt() else 0xff9cbbd4.toInt()
                brush.strokeWidth = .44f
                for (spoke in 0..4) {
                    val a = wheelPhase + spoke * 1.256637f
                    canvas.drawLine(hubX, hubY, hubX + cos(a) * 1.25f, hubY + sin(a) * 2.1f, brush)
                }
            }
            brush.color = if (side == i) 0xffffb320.toInt() else if (brake) 0xffff4358.toInt() else 0xffb9253e.toInt()
            val tail = 6.7f * i
            canvas.drawRoundRect(tail-2.7f,py[21],tail+2.7f,py[21]+2.4f,1f,1f,brush)
        }
        brush.color = Color.WHITE
        canvas.drawRoundRect(-3f,py[21]+1f,3f,py[21]+2.6f,.5f,.5f,brush)
        if (garage.plate.isNotBlank() && si > .25f) {
            canvas.drawRoundRect(-4f,py[21]+.7f,4f,py[21]+2.9f,.4f,.4f,brush)
            canvas.drawText(garage.plate,0f,py[21]+2.2f,lettering)
        }
        if (garage.spare && si > .25f) {
            val cy = (py[20]+py[21]) * .5f
            brush.color = 0xff131e2d.toInt()
            canvas.drawOval(-4.3f, cy-4f*si, 4.3f, cy+4f*si, brush)
            brush.color = if (sport) 0xff384459.toInt() else lit(.93f)
            canvas.drawOval(-3.7f, cy-3.5f*si, 3.7f, cy+3.5f*si, brush)
            brush.color = 0xffadc3d3.toInt()
            canvas.drawOval(-1.6f,cy-.65f,1.6f,cy+.65f,brush)
        }
        canvas.restore()
    }

    private companion object {
        val body = floatArrayOf(
            -8f,-17f,2f, -7f,-17f,6f, 7f,-17f,6f, 8f,-17f,2f,
            -10f,-10f,2f, -9f,-10f,8f, 9f,-10f,8f, 10f,-10f,2f,
            -10f,-4f,3f, -7f,-4f,14f, 7f,-4f,14f, 10f,-4f,3f,
            -10f,9f,3f, -7f,9f,14f, 7f,9f,14f, 10f,9f,3f,
            -9f,15f,3f, -8f,15f,9f, 8f,15f,9f, 9f,15f,3f,
            -8f,16f,2f, -8f,16f,8f, 8f,16f,8f, 8f,16f,2f,
        )
    }
}

fun approachSide(turn: fr.roadly.core.model.ManeuverType?, meters: Double) = when {
    meters !in 0.0..90.0 -> 0
    turn?.name?.endsWith("_LEFT") == true -> -1
    turn?.name?.endsWith("_RIGHT") == true -> 1
    else -> 0
}
