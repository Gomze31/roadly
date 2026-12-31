package fr.roadly.core.map

import android.graphics.Canvas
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

    fun sky(canvas: Canvas, width: Float, height: Float, location: GeoPoint?) {
        if (location == null || height <= 0f) return
        val now = System.currentTimeMillis()
        val edge = height * .21f
        if (lastHeight != height || minute != now / 60000) {
            val elevation = SunTimes.solarElevationDegrees(location.lat, location.lon, now)
            val color = when {
                elevation < -6 -> 0x8204183d.toInt()
                elevation < 6 -> 0x5aff9860
                else -> 0x4d79cbff
            }
            atmosphere.shader = LinearGradient(0f, 0f, 0f, edge, color, color and 0xffffff, Shader.TileMode.CLAMP)
            lastHeight = height
            minute = now / 60000
        }
        canvas.drawRect(0f, 0f, width, edge, atmosphere)
    }

    fun suv(canvas: Canvas, x: Float, y: Float, degrees: Float, scale: Float) {
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(degrees)
        canvas.scale(scale, scale)
        fun panel(l: Float, t: Float, r: Float, b: Float, radius: Float, rgb: Int) {
            brush.color = rgb or 0xff000000.toInt()
            canvas.drawRoundRect(l, t, r, b, radius, radius, brush)
        }
        panel(-11f,-17f,11f,18f,6f,0xeaffff)
        panel(-10f,-16f,10f,17f,5f,0x1265bd)
        panel(-8f,-15f,8f,13f,4f,0x43caff)
        panel(-9f,-10f,9f,12f,4f,0x062b52)
        panel(-7f,-5f,7f,8f,2f,0x137dda)
        panel(-5f,-5f,5f,7f,2f,0x54c5ff)
        for (i in -1..1 step 2) {
            val side = 6f * i
            panel(side-2f,-16f,side+2f,-13f,1f,0xffffff)
            panel(side-3f,13f,side+3f,16f,1f,0xff484b)
            panel(11f*i-1.6f,-6f,11f*i+1.6f,-3f,1f,0xbce6ff)
        }
        canvas.restore()
    }
}
