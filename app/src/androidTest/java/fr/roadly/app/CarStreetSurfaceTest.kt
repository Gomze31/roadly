package fr.roadly.app

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import androidx.test.platform.app.InstrumentationRegistry
import fr.roadly.core.map.SurfaceMapHost
import fr.roadly.core.model.GeoPoint
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.maplibre.android.maps.MapView
import org.maplibre.android.style.sources.GeoJsonSource
import java.util.concurrent.atomic.AtomicInteger

/** Opt-in network smoke test. Uses the projected map host with no route and a fixed public location. */
class CarStreetSurfaceTest {
    @Test fun projectedFreeDrive() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("roadlyTiles") == "true")
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val frames = AtomicInteger()
        val count = AtomicInteger()
        val reader = ImageReader.newInstance(960, 540, PixelFormat.RGBA_8888, 3)
        lateinit var host: SurfaceMapHost
        var capture = false
        val saved = java.util.concurrent.atomic.AtomicBoolean()
        var name = "street-before.png"
        try {
            inst.runOnMainSync {
                reader.setOnImageAvailableListener({ r ->
                    r.acquireLatestImage()?.use { frame ->
                        frames.incrementAndGet()
                        if (capture && !saved.get()) {
                            val plane = frame.planes[0]
                            val bmp = Bitmap.createBitmap(plane.rowStride/4,540,Bitmap.Config.ARGB_8888)
                            bmp.copyPixelsFromBuffer(plane.buffer)
                            context.openFileOutput(name,0).use { bmp.compress(Bitmap.CompressFormat.PNG,100,it) }
                            saved.set(true)
                        }
                    }
                },Handler(Looper.getMainLooper()))
                host = SurfaceMapHost(context, reader.surface,960,540,160)
                host.controller.setBuildings3d(true,"#37465D")
                host.controller.setStyle("asset://styles/roadly-car-dark.json")
            }
            for (i in 1..45) {
                Thread.sleep(1000)
                inst.runOnMainSync {
                    host.follow(GeoPoint(43.59956,1.43955),17.1,48.0,55.0,.65f,0)
                    val map = (host.overlay.parent as ViewGroup).getChildAt(0) as MapView
                    map.getMapAsync { m ->
                        val src = m.style?.getSourceAs<GeoJsonSource>("roadly-street-volumes")
                        count.set(src?.querySourceFeatures(null)?.size ?: 0)
                    }
                    if (name == "street-before.png" && i >= 6) capture = true
                    if (name == "street-test.png" && count.get()>5 && i >= 12) capture = true
                }
                if (saved.get()) {
                    if (name == "street-test.png") break
                    inst.runOnMainSync {
                        capture = false
                        name = "street-test.png"
                        saved.set(false)
                        host.controller.setStreetVolumes(true,true)
                    }
                }
            }
            assertTrue("No frames", frames.get()>0)
            assertTrue("No street surface with loaded tiles", count.get()>5 && saved.get())
            inst.runOnMainSync { host.controller.setStreetVolumes(false,true) }
        } finally {
            inst.runOnMainSync {
                reader.setOnImageAvailableListener(null,null)
                host.release()
                reader.close()
            }
        }
    }
}
