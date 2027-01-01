package fr.roadly.feature.car

import android.app.Activity
import android.graphics.*
import android.view.View
import fr.roadly.core.map.MapController
import fr.roadly.core.map.SurfaceArea
import fr.roadly.core.model.GeoPoint
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Fond de test fixe, sans hôte ni données géographiques. Le calque et le compteur utilisent le rendu de production. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w800dp-h480dp-mdpi")
class CarRoadViewTest {
    @Test fun elevatedDeckProjectsInPerspectiveAndFallsBackOnBadData() {
        val origin = GeoPoint(43.0, 1.0)
        val path = listOf(origin, GeoPoint(43.001, 1.0))
        fun deck(samples: List<Double>) = fr.roadly.core.map.RoadDeck.build(path, samples, 30.0, 0.0, 180.0)
        assertNull(deck(listOf(0.0, -32768.0)))
        assertNull(deck(listOf(1.0, 100.0)))
        val pitch = Math.toRadians(55.0)
        val project: (GeoPoint) -> PointF = { point ->
            val x = (point.lon - 1) * 111195 * kotlin.math.cos(Math.toRadians(43.0))
            val y = (point.lat - 43) * 111195
            PointF((400 + 4*x/(1+.005*y)).toFloat(), (340 - 4*y*kotlin.math.cos(pitch)/(1+.005*y)).toFloat())
        }
        fun render(z: Double): Bitmap {
            val bmp = Bitmap.createBitmap(800, 480, Bitmap.Config.ARGB_8888)
            val mesh = requireNotNull(deck(List(6) { it * z }))
            val camera = fr.roadly.core.map.CameraSnapshot(43.0,1.0,17.0,0.0,55.0)
            val overlay = fr.roadly.core.map.DriveOverlay()
            assertFalse(mesh.draw(Canvas(bmp), camera.copy(tilt = 0.0), project, overlay, 1f, false, emptyList(), 180.0))
            assertTrue(mesh.draw(Canvas(bmp), camera, project, overlay, 1f, false, emptyList(), 180.0))
            return bmp
        }
        val rising = render(3.0)
        assertFalse(rising.sameAs(render(-3.0)))
        assertNotEquals(0, rising.getPixel(400, 290))
    }

    @Test fun onlyKnownLanesBeforeIntersectionArePainted() {
        val bmp = Bitmap.createBitmap(800, 480, Bitmap.Config.ARGB_8888)
        val overlay = fr.roadly.core.map.DriveOverlay()
        val path = listOf(GeoPoint(43.0, 1.0), GeoPoint(43.001, 1.0))
        val right = fr.roadly.core.model.Lane(setOf(fr.roadly.core.model.LaneDirection.RIGHT), true, true)
        val left = right.copy(valid = false, active = false)
        fun paint(distance: Double) = overlay.lanes(Canvas(bmp), path, listOf(left, right), distance, 1f) {
            PointF(400f, if (it == path.first()) 350f else 100f)
        }
        paint(8.0)
        assertEquals(0, bmp.getPixel(402, 320))
        paint(70.0)
        assertTrue(Color.green(bmp.getPixel(402, 320)) > Color.green(bmp.getPixel(397, 320)))
        assertEquals(0, bmp.getPixel(402, 115))
    }

    @Test fun projectedIndicatorTurnAndLightOnWideDisplay() {
        val ctx = Robolectric.buildActivity(Activity::class.java).setup().get()
        val bmp = Bitmap.createBitmap(800, 480, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bg = 0xff142439.toInt()
        canvas.drawColor(bg)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0xff233a50.toInt()
            strokeWidth = 19f
        }
        for (x in -2..8) canvas.drawLine(130f + x * 90f, 0f, -250f + x * 170f, 480f, paint)
        for (y in listOf(80f, 164f, 284f, 450f)) canvas.drawLine(0f, y, 800f, y, paint)
        val path = Path().apply {
            moveTo(484f, 480f)
            lineTo(484f, 184f)
            quadTo(484f, 164f, 504f, 164f)
            lineTo(800f, 164f)
        }
        paint.color = 0xff55f2ce.toInt()
        paint.strokeWidth = 9f
        canvas.drawPath(path, paint)
        val tip = listOf(GeoPoint(0.0, 0.0), GeoPoint(0.0, 1.0))
        val light = GeoPoint(0.0, 2.0)
        val view = CarRoadView(ctx, MapController(ctx, guidance = true))
        view.drawRoad(canvas, MapController.Indicator(484f, 332f, 0f),
            RoadRibbon(emptyList(), 0f, tip, listOf(light), 0.68f)) {
            when (it) {
                tip.first() -> PointF(520f, 164f)
                tip.last() -> PointF(612f, 164f)
                else -> PointF(484f, 210f)
            }
        }
        assertEquals(0xff061e3e.toInt(), bmp.getPixel(467, 332))
        assertEquals(Color.WHITE, bmp.getPixel(466, 190))
        assertEquals(0xff61f9ea.toInt(), bmp.getPixel(617, 164))
        val hud = CarHudView(ctx)
        hud.layout(0, 0, 800, 480)
        hud.setArea(SurfaceArea(176, 0, 800, 480))
        hud.update(CarHudModel(44, 50, false, null, traffic = "1,8 km · Bouchon · A620"))
        hud.draw(canvas)
        view.suv = true
        view.drawRoad(canvas, MapController.Indicator(484f, 332f, 0f),
            RoadRibbon(emptyList(), 0f, emptyList(), emptyList(), 0.68f)) { null }
        assertTrue((316..347).count { Color.blue(bmp.getPixel(484, it)) > 200 } >= 4)
        System.getProperty("roadly.screenshots.dir")?.let {
            File(it).mkdirs()
            File(it, "roadly-auto-test.png").outputStream().use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
        }
    }
}
