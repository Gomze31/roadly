package fr.roadly.core.map

import android.graphics.*
import fr.roadly.core.model.GeoPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.*

/** Profil angulaire par azimut, deux plans indépendants. Aucun accès réseau au dessin. */
class Terrain private constructor(val origin: GeoPoint, private val bands: Array<FloatArray>) {
    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun draw(canvas: Canvas, camera: CameraSnapshot?, position: GeoPoint?) {
        if (camera == null || position == null || !camera.bearing.isFinite() || camera.tilt < 35 ||
            origin.distanceTo(position) > 1600) return
        val h = canvas.height.toFloat()
        val w = canvas.width.toFloat()
        val strength = ((camera.tilt - 35) / 18).coerceIn(0.0, 1.0).toFloat()
        val horizon = h * .135f
        val focal = h * 1.5
        for ((layer, angles) in bands.withIndex()) {
            path.rewind()
            path.moveTo(0f, horizon)
            for (i in 0..128) {
                val x = w * i / 128
                val az = ((camera.bearing + Math.toDegrees(atan((x - w / 2) / focal))) % 360 + 360) % 360
                val a = az.toInt()
                val slope = angles[a] + (angles[(a + 1) % 360] - angles[a]) * (az - a)
                path.lineTo(x, horizon - min(h * .13f, (focal * slope).toFloat()))
            }
            path.lineTo(w, horizon)
            path.close()
            paint.color = if (layer == 0) 0x6880aac6 else 0x75345572
            paint.alpha = (paint.alpha * strength).toInt()
            canvas.drawPath(path, paint)
        }
    }

    companion object {
        internal fun metres(rgb: Int) = ((rgb shr 16) and 255) * 256.0 + ((rgb shr 8) and 255) +
            (rgb and 255) / 256.0 - 32768
        internal fun skyline(pixelSize: Double, sample: (Int, Int) -> Double?): Array<FloatArray>? {
            val base = sample(0, 0) ?: return null
            val bands = Array(2) { FloatArray(360) }
            for (a in 0..359) {
                val angle = Math.toRadians(a.toDouble())
                val east = sin(angle)
                val north = cos(angle)
                for (r in 4..48) {
                    val z = sample((east * r).roundToInt(), (-north * r).roundToInt()) ?: continue
                    val band = bands[if (r > 18) 0 else 1]
                    band[a] = max(band[a], ((z - base - 2) / (pixelSize * r)).toFloat())
                }
            }
            return bands
        }

        /** Tuiles Terrarium z9 en mémoire uniquement. Origine et azimuts calculés localement. */
        fun observe(points: Flow<GeoPoint?>): Flow<Terrain?> = flow {
            val tiles = TileWindow()
            var previous: GeoPoint? = null
            points.collect { p ->
                if (p == null || p.lat !in 41.0..51.2 || p.lon !in -5.3..9.7) {
                    previous = null
                    emit(null)
                } else if (previous?.distanceTo(p)?.let { it < 480 } != true) {
                    previous = p
                    val lat = Math.toRadians(p.lat)
                    val x = ((p.lon + 180) / 360 * 131072).toInt()
                    val y = ((1 - asinh(tan(lat)) / PI) * 65536).toInt()
                    tiles.load(x, y)
                    val profile = skyline(40075017 * cos(lat) / 131072) { dx, dy -> tiles.height(x + dx, y + dy) }
                    emit(profile?.let { Terrain(p, it) })
                }
            }
        }.flowOn(Dispatchers.IO)
    }
}

private class TileWindow {
    private val data = mutableMapOf<Int, IntArray>()
    private fun key(x: Int, y: Int) = (x shr 8) + (y shr 8) * 512
    fun height(x: Int, y: Int): Double? {
        val tile = data[key(x, y)] ?: return null
        return Terrain.metres(tile[(y and 255) * 256 + (x and 255)])
    }

    suspend fun load(x: Int, y: Int) {
        val keys = linkedSetOf(key(x, y))
        for (i in listOf(-48, 48)) for (j in listOf(-48, 48)) keys.add(key(x + i, y + j))
        data.keys.retainAll(keys)
        for (k in keys) {
            currentCoroutineContext().ensureActive()
            if (k in data) continue
            val url = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/9/${k % 512}/${k / 512}.png"
            try {
                client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val body = response.body ?: return@use
                    if (body.contentLength() !in 1L..500000L) return@use
                    val bytes = body.bytes()
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bounds.outWidth != 256 || bounds.outHeight != 256) return@use
                    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@use
                    data[k] = IntArray(65536).also { bitmap.getPixels(it, 0, 256, 0, 0, 256, 256) }
                    bitmap.recycle()
                }
            } catch (_: IOException) { return }
        }
    }

    companion object {
        private val client by lazy {
            OkHttpClient.Builder().callTimeout(4, TimeUnit.SECONDS).followRedirects(false).build()
        }
    }
}
