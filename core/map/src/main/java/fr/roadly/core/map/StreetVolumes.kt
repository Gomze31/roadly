package fr.roadly.core.map

import fr.roadly.core.model.GeoPoint
import org.maplibre.geojson.*
import kotlin.math.*

/** Local road surfaces from loaded OpenMapTiles. Heights describe relative levels, not surveyed altitudes. */
internal object StreetVolumes {
    private val widths = mapOf("motorway" to 10.5, "trunk" to 9.0, "primary" to 8.0,
        "secondary" to 7.0, "tertiary" to 6.5, "minor" to 5.5, "service" to 3.8, "track" to 3.0)
    private data class Span(val x: Double, val y: Double, val dx: Double, val dy: Double,
                            val width: Double, val level: Int, val distance: Double)

    fun build(features: List<Feature>, center: GeoPoint, limit: Int = 640): FeatureCollection {
        val scale = 111195.0 * cos(Math.toRadians(center.lat))
        val spans = mutableListOf<Span>()
        if (scale < 1000 || limit <= 0) return FeatureCollection.fromFeatures(emptyList<Feature>())
        for (f in features) {
            val attrs = f.properties() ?: continue
            fun attr(k: String) = attrs[k]?.takeIf { it.isJsonPrimitive }?.asString
            val cls = attr("class") ?: continue
            val default = widths[cls] ?: continue
            val level = attr("layer")?.toDoubleOrNull()?.toInt() ?: 0
            if (level < 0 || attr("brunnel") == "tunnel") continue
            val z = max(level, if (attr("brunnel") == "bridge") 1 else 0).coerceAtMost(4)
            val width = attr("width")?.toDoubleOrNull()?.takeIf { it in 2.0..22.0 }
                ?: attr("lanes")?.toIntOrNull()?.takeIf { it in 1..6 }?.let { it * 3.25 }
                ?: if (attr("ramp") == "1") 4.0 else default
            val lines = when (val g = f.geometry()) {
                is LineString -> listOf(g.coordinates())
                is MultiLineString -> g.coordinates()
                else -> continue
            }
            for (line in lines) for (i in 1 until line.size) {
                val a = line[i-1]
                val b = line[i]
                val x = (a.longitude() - center.lon) * scale
                val y = (a.latitude() - center.lat) * 111195
                val dx = (b.longitude() - a.longitude()) * scale
                val dy = (b.latitude() - a.latitude()) * 111195
                val len = hypot(dx,dy)
                if (len !in 0.3..5000.0) continue
                val t = (-(x*dx+y*dy)/(len*len)).coerceIn(0.0,1.0)
                val d = hypot(x+t*dx,y+t*dy)
                if (d <= 420) spans += Span(x,y,dx,dy,width,z,d)
            }
        }
        // Opposite duplicate tile edges must not consume the proximity budget.
        val seen = HashSet<List<Int>>()
        val out = ArrayList<Feature>()
        for (s in spans.sortedBy { it.distance }) {
            val len = hypot(s.dx,s.dy)
            val u = s.dx/len
            val v = s.dy/len
            val x = s.x + s.dx
            val y = s.y + s.dy
            val key = listOf((s.x*10).roundToInt(), (s.y*10).roundToInt(), (x*10).roundToInt(), (y*10).roundToInt())
            if (!seen.add((if (s.dx < 0 || s.dx == 0.0 && s.dy < 0) key.drop(2)+key.take(2) else key) + s.level)) continue
            fun corner(along: Double, side: Double) = Point.fromLngLat(
                center.lon + (s.x + along*u - side*v)/scale,
                center.lat + (s.y + along*v + side*u)/111195)
            val r = s.width/2
            val pad = min(r*.4, len*.25)
            val start = corner(-pad,-r)
            val ring = listOf(start,corner(len+pad,-r),corner(len+pad,r),corner(-pad,r),start)
            val top = .24 + s.level * 3.6
            out += Feature.fromGeometry(Polygon.fromLngLats(listOf(ring))).apply {
                addNumberProperty("top",top)
                addNumberProperty("base",max(0.0,top-.8))
                addNumberProperty("level",s.level)
            }
            if (out.size == limit) break
        }
        return FeatureCollection.fromFeatures(out)
    }
}
