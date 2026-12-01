package fr.roadly.core.map

import fr.roadly.core.model.GeoPoint
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.tan

/**
 * Corridor d'un tracé pour la carte hors connexion : le tracé échantillonné, chaque segment élargi de [HALF_WIDTH_M] de chaque
 * côté (et au-delà de ses bouts), sans réunir les rectangles (ils se recouvrent, la couverture en tuiles est la même).
 * Le rectangle englobant, lui, couvre des milliers de km² inutiles dès que le trajet est long et en diagonale.
 * Géométrie pure, testée sur JVM.
 */
object OfflineCorridor {
    const val HALF_WIDTH_M = 500.0
    /** Zooms téléchargés : vue d'ensemble du pays jusqu'au zoom maximal des tuiles vectorielles (OpenFreeMap : 14). */
    const val MIN_ZOOM = 6
    const val MAX_ZOOM = 14
    /** En dessous, la carte de guidage n'est plus lisible : on refuse plutôt que de descendre. */
    const val LOWEST_MAX_ZOOM = 12
    /** Garde-fou de Roadly (stockage, usage raisonnable du serveur de tuiles), estimé avant de lancer. */
    const val TILE_BUDGET = 6_000
    const val STEP_MIN_M = 250.0
    const val STEP_MAX_M = 1_000.0
    const val MAX_SEGMENTS = 1_500

    /** Zooms retenus et nombre de tuiles estimé (par excès : emprise de chaque segment). */
    data class Plan(val minZoom: Int, val maxZoom: Int, val tiles: Int)

    fun lengthM(route: List<GeoPoint>): Double = route.zipWithNext { a, b -> a.distanceTo(b) }.sum()

    /** Un point au moins tous les [STEP_MIN_M] à [STEP_MAX_M] selon la longueur, extrémités gardées. */
    fun sample(route: List<GeoPoint>): List<GeoPoint> {
        if (route.size < 3) return route
        val step = (lengthM(route) / MAX_SEGMENTS).coerceIn(STEP_MIN_M, STEP_MAX_M)
        val out = ArrayList<GeoPoint>()
        out += route.first()
        var since = 0.0
        for (i in 1 until route.size) {
            since += route[i - 1].distanceTo(route[i])
            if (since >= step) { out += route[i]; since = 0.0 }
        }
        if (out.last() != route.last()) out += route.last()
        return out
    }

    /** Un anneau fermé (5 points) par segment du tracé échantillonné ; vide sans segment réel. */
    fun quads(route: List<GeoPoint>, halfWidthM: Double = HALF_WIDTH_M): List<List<GeoPoint>> =
        sample(route).zipWithNext().mapNotNull { (a, b) -> quad(a, b, halfWidthM) }

    private fun quad(a: GeoPoint, b: GeoPoint, h: Double): List<GeoPoint>? {
        val mLat = 111_320.0
        val mLon = 111_320.0 * cos(Math.toRadians((a.lat + b.lat) / 2))
        if (mLon <= 0.0) return null
        val dx = (b.lon - a.lon) * mLon
        val dy = (b.lat - a.lat) * mLat
        val len = hypot(dx, dy)
        if (len < 1.0) return null
        val ux = dx / len
        val uy = dy / len
        // Décalage en mètres (le long du segment, en travers) ramené en degrés autour du point.
        fun at(p: GeoPoint, along: Double, across: Double) =
            GeoPoint(p.lat + (uy * along + ux * across) / mLat, p.lon + (ux * along - uy * across) / mLon)
        val c1 = at(a, -h, h)
        return listOf(c1, at(b, h, h), at(b, h, -h), at(a, -h, -h), c1)
    }

    fun tileX(lon: Double, zoom: Int): Int {
        val n = 1 shl zoom
        return floor((lon + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
    }

    fun tileY(lat: Double, zoom: Int): Int {
        val n = 1 shl zoom
        val phi = Math.toRadians(lat.coerceIn(-85.05112878, 85.05112878))
        return floor((1.0 - ln(tan(phi) + 1.0 / cos(phi)) / PI) / 2.0 * n).toInt().coerceIn(0, n - 1)
    }

    /** Tuiles distinctes touchées par l'emprise des anneaux à ce zoom (majorant de la couverture réelle). */
    fun tiles(rings: List<List<GeoPoint>>, zoom: Int): Int {
        val seen = HashSet<Long>()
        for (ring in rings) {
            if (ring.isEmpty()) continue
            val x0 = tileX(ring.minOf { it.lon }, zoom)
            val x1 = tileX(ring.maxOf { it.lon }, zoom)
            val y0 = tileY(ring.maxOf { it.lat }, zoom)
            val y1 = tileY(ring.minOf { it.lat }, zoom)
            for (x in x0..x1) for (y in y0..y1) seen += x.toLong() shl 32 or y.toLong()
        }
        return seen.size
    }

    /**
     * Zooms [MIN_ZOOM] à [MAX_ZOOM] si l'estimation tient dans [budget] ; sinon le zoom maximal descend, jusqu'à
     * [LOWEST_MAX_ZOOM]. Null : pas de tracé, ou trajet trop long même au zoom plancher.
     */
    fun plan(route: List<GeoPoint>, budget: Int = TILE_BUDGET): Plan? {
        val rings = quads(route)
        if (rings.isEmpty()) return null
        val perZoom = (MIN_ZOOM..MAX_ZOOM).associateWith { tiles(rings, it) }
        for (max in MAX_ZOOM downTo LOWEST_MAX_ZOOM) {
            val total = (MIN_ZOOM..max).sumOf { perZoom.getValue(it) }
            if (total <= budget) return Plan(MIN_ZOOM, max, total)
        }
        return null
    }
}
