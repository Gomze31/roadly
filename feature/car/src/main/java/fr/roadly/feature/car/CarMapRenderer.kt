package fr.roadly.feature.car

import fr.roadly.core.model.Garage
import fr.roadly.core.data.repository.DrivePalette
import android.graphics.Point
import android.graphics.Rect
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.car.app.CarContext
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import fr.roadly.core.map.DangerZoneFeatures
import fr.roadly.core.map.DangerZoneSpan
import fr.roadly.core.map.ManeuverArrowBuilder
import fr.roadly.core.map.MapController
import fr.roadly.core.map.MapDetailPolicy
import fr.roadly.core.map.SurfaceArea
import fr.roadly.core.map.SurfaceMapHost
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.LocationFix
import fr.roadly.core.model.MapDetail
import fr.roadly.core.model.Place
import fr.roadly.core.model.PlaceKind
import fr.roadly.core.model.Route
import kotlin.math.ln
import kotlinx.coroutines.launch

/** Cadrages de la caméra qui suit le véhicule sur l'écran de la voiture. */
internal enum class FollowProfile(val zoom: Double, val tilt: Double, val anchorY: Float, val headingUp: Boolean) {
    /** Accueil, recherche : vue à plat, véhicule au centre. */
    BROWSE(15.0, 0.0, 0.5f, false),
    /** Guidage : perspective, véhicule bas pour montrer la route devant. */
    GUIDANCE(16.5, 45.0, 0.72f, true),
    /** Conduite libre : un peu plus large que le guidage. */
    FREE_DRIVE(16.0, 40.0, 0.66f, true),
}

/**
 * Carte de l'écran de la voiture (une seule par session, `AppManager.setSurfaceCallback`). L'état voulu (tracés, position, caméra,
 * indications) est gardé ici et rejoué à chaque nouvelle surface : l'hôte la détruit et la recrée (rotation, changement de taille).
 */
internal class CarMapRenderer(
    private val carContext: CarContext,
    private val cluster: Boolean = false,
    private val onClusterSurface: (Boolean) -> Unit = {},
) : SurfaceCallback {
    private var host: SurfaceMapHost? = null
    private var road: CarRoadView? = null
    private var ribbon: RoadRibbon? = null
    private var garageStyle = Garage()
    fun setGarage(value: Garage) {
        garageStyle = value
        road?.garage = value
        road?.invalidate()
    }
    private var suv = false
    fun setSuv(enabled: Boolean) {
        suv = enabled
        road?.suv = enabled
        road?.invalidate()
    }
    private var palette = DrivePalette.DEFAULT
    fun setPalette(value: DrivePalette) {
        palette = value
        road?.bodyColor = value.vehicleColor
        host?.controller?.let(::applyPalette)
    }
    private var terrainEnabled = false
    fun setTerrain(enabled: Boolean) {
        terrainEnabled = enabled
        road?.terrainEnabled = enabled && !reduceDetail
    }
    private var buildings = true
    fun setBuildings(enabled: Boolean) {
        buildings = enabled
        host?.controller?.let(::applyPalette)
    }

    fun setRibbon(value: RoadRibbon?) {
        host?.controller?.setApproachDepth(if (value?.tunnel == true || value?.bridge == true) 1f else maxOf(value?.approach ?: 0f, value?.curve?.toFloat() ?: 0f))
        ribbon = value
        if (overviewJob == null) road?.update(value)
        host?.controller?.setAhead(value?.line.orEmpty(), value != null)
    }

    private var hud: CarHudView? = null
    private var visible: SurfaceArea? = null

    private var styleUrl = ""
    private var aerial = false
    private var aerialNight = false
    private var routes: List<Route> = emptyList()
    private var activeRouteId: String? = null
    private var traversed: Pair<Int, GeoPoint?>? = null
    private var trafficJson = fr.roadly.core.map.TrafficFeatures.EMPTY

    private var trafficVisible = true
    private fun displayedTraffic() = if (trafficVisible) trafficJson else fr.roadly.core.map.TrafficFeatures.EMPTY
    fun showTraffic(enabled: Boolean) {
        trafficVisible = enabled
        setHud(hudModel)
        host?.controller?.setTraffic(displayedTraffic())
    }

    fun setTraffic(json: String) {
        if (trafficJson == json) return
        trafficJson = json
        host?.controller?.setTraffic(displayedTraffic())
    }

    private var arrow: String = ManeuverArrowBuilder.EMPTY
    private var dangerSpans: List<DangerZoneSpan> = emptyList()
    private var danger: String = DangerZoneFeatures.EMPTY
    private var dangerRouteId: String? = null
    private var user: LocationFix? = null
    private var hudModel = CarHudModel.EMPTY

    private var follow: Triple<GeoPoint, Double?, FollowProfile>? = null
    /** Cadrage calculé par l'écran (guidage, conduite libre) ; null = celui du profil. */
    private var camera: CarCamera? = null
    private var detail = MapDetail.REDUCED
    private var reduceDetail = false
    private var thermalCheck = -1L
    private var powerSave = false
    private var thermal = 0

    private fun adaptFrames(speed: Double?) {
        val surface = host ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        if (thermalCheck < 0 || now - thermalCheck >= 5_000) {
            thermalCheck = now
            val power = carContext.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
            powerSave = power?.isPowerSaveMode == true
            thermal = power?.currentThermalStatus ?: 0
        }
        val limit = CarFramePolicy.limit(cluster, speed, powerSave, thermal)
        surface.frameLimit(limit)
        val reduced = powerSave || thermal >= android.os.PowerManager.THERMAL_STATUS_MODERATE
        if (reduced != reduceDetail) {
            reduceDetail = reduced
            applyPalette(surface.controller)
            road?.terrainEnabled = terrainEnabled && !reduced
        }
    }
    private var night = true
    var command: ((String) -> Unit)? = null
    private var overview: List<GeoPoint>? = null
    private var overviewJob: kotlinx.coroutines.Job? = null
    fun showTrip(points: List<GeoPoint>, scope: kotlinx.coroutines.CoroutineScope) {
        overviewJob?.cancel()
        overview(points)
        road?.update(null)
        overviewJob = scope.launch {
            kotlinx.coroutines.delay(8500)
            restoreGuidance()
        }
    }

    private fun restoreGuidance() {
        overviewJob = null
        overview = null
        road?.update(ribbon)
        applyCamera(durationMs = FOLLOW_ANIMATION_MS)
    }
    /** Défilement manuel : la caméra ne suit plus jusqu'à [recenter]. */
    private var panned = false
    private var zoomOffset = 0.0

    fun setStyle(url: String) {
        if (url.isEmpty() || url == styleUrl) return
        styleUrl = url
        host?.controller?.setStyle(url)
    }

    /** Photos aériennes IGN (assombries de nuit), comme sur le téléphone. */
    fun setAerial(enabled: Boolean, night: Boolean) {
        if (enabled == aerial && night == aerialNight) return
        aerial = enabled; aerialNight = night
        host?.controller?.setAerial(enabled, night)
        host?.controller?.let(::applyPalette)
    }

    fun setRoutes(routes: List<Route>, activeId: String?) {
        this.routes = routes
        activeRouteId = activeId
        host?.controller?.setRoutes(routes, activeId)
        host?.controller?.setMarkers(destinationMarkers())
        if (routes.isEmpty()) setTraversed(null, null)
    }

    /** Repère sur l'arrivée du tracé actif (aperçu et guidage) : le dernier point réel de la géométrie, rien sans tracé. */
    private fun destinationMarkers(): List<Place> {
        if (cluster) return emptyList()
        val end = (routes.firstOrNull { it.id == activeRouteId } ?: routes.firstOrNull())?.geometry?.lastOrNull() ?: return emptyList()
        return listOf(Place(id = "car-destination", name = "", address = null, point = end, kind = PlaceKind.COORDINATES, source = "android-auto"))
    }

    /** Portion parcourue du tracé actif (segment courant et point projeté) ; null = rien d'atténué. */
    fun setTraversed(segmentIndex: Int?, snapped: GeoPoint?) {
        traversed = segmentIndex?.let { it to snapped }
        val c = host?.controller ?: return
        val geometry = routes.firstOrNull { it.id == activeRouteId }?.geometry
        if (segmentIndex == null || geometry == null) c.clearTraversed() else c.setTraversed(geometry, segmentIndex, snapped)
    }

    fun setManeuverArrow(geoJson: String) {
        if (geoJson == arrow) return
        arrow = geoJson
        host?.controller?.setManeuverArrow(geoJson)
    }

    /** Zones de danger peintes sur le tracé actif (même rendu que le téléphone). */
    fun setDangerZones(spans: List<DangerZoneSpan>) {
        val geometry = routes.firstOrNull { it.id == activeRouteId }?.geometry
        if (spans == dangerSpans && activeRouteId == dangerRouteId) return
        dangerSpans = spans
        dangerRouteId = activeRouteId
        danger = if (geometry == null) DangerZoneFeatures.EMPTY else DangerZoneFeatures.build(geometry, spans)
        host?.controller?.setDangerZones(danger)
    }

    fun clearRoutes() {
        overviewJob?.cancel()
        overviewJob = null
        setRibbon(null)
        setTraffic(fr.roadly.core.map.TrafficFeatures.EMPTY)
        setDangerZones(emptyList())
        setRoutes(emptyList(), null)
        setManeuverArrow(ManeuverArrowBuilder.EMPTY)
        overview = null
    }

    fun setUser(fix: LocationFix?) {
        user = fix
        host?.controller?.setUserLocation(fix)
    }

    /** Cadrage en cours (point de départ du prochain calcul de [CarCameraPolicy]) ; null hors guidage et conduite libre. */
    val currentCamera: CarCamera? get() = camera

    /**
     * Niveau de détail : complet à l'arrêt et en ville (noms de rues, repères), réduit à vitesse soutenue (lecture d'un coup d'œil).
     * Hystérésis de [MapDetailPolicy] : pas de clignotement autour du seuil.
     */
    fun setSpeed(speedKmh: Double?) {
        adaptFrames(speedKmh)
        val next = MapDetailPolicy.effective(MapDetail.NORMAL, speedKmh, detail)
        if (next == detail) return
        detail = next
        host?.controller?.applyDetail(next)
    }

    /** Jour / nuit : couleurs du tracé, de la flèche de manœuvre et des bâtiments, accordées au style de la voiture. */
    fun setNight(night: Boolean) {
        this.night = night
        host?.controller?.let(::applyPalette)
    }

    private fun applyPalette(c: MapController) {
        // Écran de voiture : le curseur est la voiture, de jour comme de nuit.
        c.setUserVehicleIcon(car = true)
        c.setStreetVolumes(buildings && !cluster && !reduceDetail && !aerial, night)
        if (night) {
            // Mêmes valeurs que RoadlyColors.Night : tracé volt cerné de noir.
            c.setRouteColors(active = palette.night, inactive = "#7994B3", casing = palette.shadow)
            c.setArrowColor(body = "#FFFFFF", casing = "#032331")
            c.setBuildings3d(buildings && !cluster && !reduceDetail, palette.buildings)
        } else {
            // Mêmes valeurs que RoadlyColors.Day : tracé à l'encre, liseré volt.
            c.setRouteColors(active = palette.day, inactive = "#AEB3BB", casing = "#FFFFFF")
            c.setArrowColor(body = "#FFFFFF", casing = "#032331")
            c.setBuildings3d(buildings && !cluster && !reduceDetail, "#D9DCE1")
        }
    }

    fun setHud(model: CarHudModel) {
        hudModel = model
        hud?.update(if (trafficVisible) model else model.copy(sections = emptyList()))
    }

    /** Suit [point] avec le cadrage [profile] ; [bearingDeg] = cap du véhicule (null = nord en haut ou cap précédent). */
    fun follow(point: GeoPoint, bearingDeg: Double?, profile: FollowProfile, camera: CarCamera? = null) {
        val previousBearing = follow?.second
        val bearing = bearingDeg?.takeIf { it.isFinite() }
        val stable = if (bearing == null || previousBearing == null || profile != FollowProfile.GUIDANCE ||
            follow?.third != profile) bearing ?: previousBearing else {
            val delta = fr.roadly.core.model.normalizeSignedDeg(bearing - previousBearing)
            when {
                (ribbon?.speed ?: 10.0) < 2.0 && kotlin.math.abs(delta) < 40 -> previousBearing
                kotlin.math.abs(delta) < 1.8 -> previousBearing
                kotlin.math.abs(delta) > 85 -> bearing
                else -> (previousBearing + delta * .74 + 360) % 360
            }
        }
        follow = Triple(point, stable, profile)
        this.camera = camera
        if (overviewJob != null) {
            if (ribbon != null && (ribbon?.approach ?: 0f) < .35f) return
            overviewJob?.cancel()
            restoreGuidance()
        }
        overview = null
        applyCamera(durationMs = FOLLOW_ANIMATION_MS)
    }

    /** Cadre [points] (aperçu d'itinéraire) ; annule le suivi jusqu'au prochain [follow]. */
    fun overview(points: List<GeoPoint>) {
        overview = points
        panned = false
        applyCamera(durationMs = 0)
    }

    fun recenter() {
        if (overviewJob != null) {
            overviewJob?.cancel()
            restoreGuidance()
        }
        panned = false
        zoomOffset = 0.0
        applyCamera(durationMs = FOLLOW_ANIMATION_MS)
    }

    fun zoom(delta: Double) {
        if (panned || overview != null) { host?.zoomBy(delta); return }
        zoomOffset = (zoomOffset + delta).coerceIn(MIN_ZOOM_OFFSET, MAX_ZOOM_OFFSET)
        applyCamera(durationMs = ZOOM_ANIMATION_MS)
    }

    private fun applyCamera(durationMs: Int) {
        val h = host ?: return
        if (panned) return
        overview?.let { pts -> if (pts.isNotEmpty()) h.fit(pts, OVERVIEW_MARGIN_PX); return }
        val (point, bearing, profile) = follow ?: return
        val heading = if (profile.headingUp) bearing ?: 0.0 else 0.0
        val c = camera
        h.follow(point, (c?.zoom ?: profile.zoom) + zoomOffset, heading, c?.tilt ?: profile.tilt, c?.anchorY ?: profile.anchorY, durationMs)
    }

    override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
        val surface = surfaceContainer.surface ?: return
        releaseHost()
        val h = SurfaceMapHost(carContext, surface, surfaceContainer.width, surfaceContainer.height, surfaceContainer.dpi)
        host = h
        adaptFrames(ribbon?.speed)
        if (cluster) {
            onClusterSurface(true)
            visible?.let(h::setVisibleArea)
        } else {
            val indicator = CarRoadView(h.overlay.context, h.controller)
            indicator.terrainEnabled = terrainEnabled && !reduceDetail
            indicator.garage = garageStyle
            indicator.suv = suv
            indicator.bodyColor = palette.vehicleColor
            road = indicator
            h.overlay.addView(indicator, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            setRibbon(ribbon)
            val view = CarHudView(h.overlay.context)
            h.overlay.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            hud = view
            h.bottomStartReservePx = CarHudView.bottomStartHeightPx(view.context)
            visible?.let { h.setVisibleArea(it); view.setArea(it) }
            setHud(hudModel)
        }
        // Écran de voiture : tracés et repères plus épais ; détail selon la vitesse ([setSpeed]).
        h.controller.setOverlayScale(OVERLAY_SCALE)
        applyPalette(h.controller)
        h.controller.applyDetail(detail)
        h.controller.setAerial(aerial, aerialNight)
        if (styleUrl.isNotEmpty()) h.controller.setStyle(styleUrl)
        h.controller.setRoutes(routes, activeRouteId)
        h.controller.setMarkers(destinationMarkers())
        setTraversed(traversed?.first, traversed?.second)
        h.controller.setTraffic(displayedTraffic())
        h.controller.setManeuverArrow(arrow)
        h.controller.setDangerZones(danger)
        h.controller.setUserLocation(user, 0)
        applyCamera(durationMs = 0)
    }

    override fun onVisibleAreaChanged(visibleArea: Rect) {
        val area = SurfaceArea(visibleArea.left, visibleArea.top, visibleArea.right, visibleArea.bottom)
        if (area == visible) return
        visible = area
        host?.setVisibleArea(area)
        hud?.setArea(area)
        applyCamera(durationMs = 0)
    }

    override fun onStableAreaChanged(stableArea: Rect) = Unit

    override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) = releaseHost()

    override fun onScroll(distanceX: Float, distanceY: Float) {
        if (cluster) return
        panned = true
        host?.scrollBy(distanceX, distanceY)
    }

    override fun onFling(velocityX: Float, velocityY: Float) = Unit

    override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
        if (cluster || scaleFactor <= 0f) return
        val delta = ln(scaleFactor.toDouble()) / ln(2.0)
        // Carte libre ou aperçu : zoom autour du point touché ; en suivi, le zoom s'ajoute au cadrage (le véhicule reste en place).
        if (panned || overview != null || follow == null) {
            host?.zoomBy(delta, if (focusX >= 0f && focusY >= 0f) Point(focusX.toInt(), focusY.toInt()) else null)
        } else {
            zoom(delta)
        }
    }

    fun release() {
        command = null
        overviewJob?.cancel()
        releaseHost()
    }

    private fun releaseHost() {
        if (cluster && host != null) onClusterSurface(false)
        road = null
        hud = null
        host?.release()
        host = null
    }

    private companion object {
        const val FOLLOW_ANIMATION_MS = 1000
        const val ZOOM_ANIMATION_MS = 300
        const val OVERVIEW_MARGIN_PX = 48
        const val MIN_ZOOM_OFFSET = -5.0
        const val MAX_ZOOM_OFFSET = 3.0
        const val OVERLAY_SCALE = 1.5f
    }
}
