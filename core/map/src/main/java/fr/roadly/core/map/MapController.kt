package fr.roadly.core.map

import android.animation.ValueAnimator
import android.content.Context
import kotlinx.coroutines.*
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.util.Log
import android.view.Gravity
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import fr.roadly.core.model.BoundingBox
import fr.roadly.core.model.CommunityReport
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.LocationFix
import fr.roadly.core.model.MapDetail
import fr.roadly.core.model.Place
import fr.roadly.core.model.Route
import fr.roadly.core.scooter.map.RouteDisplayGroup
import fr.roadly.core.scooter.map.ScooterRouteFeatures
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.expressions.Expression.all
import org.maplibre.android.style.expressions.Expression.coalesce
import org.maplibre.android.style.expressions.Expression.eq
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.expressions.Expression.match
import org.maplibre.android.style.expressions.Expression.stop
import org.maplibre.android.style.expressions.Expression.toColor
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory.fillOpacity
import org.maplibre.android.style.layers.PropertyFactory.fillColor
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.PropertyFactory.rasterBrightnessMax
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleOpacity
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.fillExtrusionBase
import org.maplibre.android.style.layers.PropertyFactory.fillExtrusionColor
import org.maplibre.android.style.layers.PropertyFactory.fillExtrusionHeight
import org.maplibre.android.style.layers.PropertyFactory.fillExtrusionOpacity
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconRotate
import org.maplibre.android.style.layers.PropertyFactory.iconPitchAlignment
import org.maplibre.android.style.layers.PropertyFactory.iconRotationAlignment
import org.maplibre.android.style.layers.PropertyFactory.iconSize
import org.maplibre.android.style.layers.PropertyFactory.lineBlur
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.visibility
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import java.util.Locale

enum class CameraMode { FREE, CENTERED, FOLLOW }

/**
 * Pont entre l'état Compose et la MapLibreMap. Toutes les commandes reçues avant que le style soit prêt
 * sont mémorisées et rejouées (`replayState`), y compris après un changement de style clair/sombre.
 */
class MapController(internal val context: Context, private val routePreview: Boolean = false, private val guidance: Boolean = false) {
    private val sweep = if (routePreview) RouteSweep() else null
    private var sweepPending = false

    private fun playPreview(style: Style) {
        if (!sweepPending) return
        sweepPending = false
        if (context.getSystemService(android.os.PowerManager::class.java).isPowerSaveMode) return
        val layer = style.getLayer(MapIds.LYR_PREVIEW) as? LineLayer ?: return
        sweep?.play(layer)
    }

    private var map: MapLibreMap? = null
    private var styleReady = false
    private var currentStyleUrl: String? = null

    private var lastFix: LocationFix? = null
    private var lastRoutes: List<Route> = emptyList()
    private var lastActiveRouteId: String? = null
    private var lastMarkers: List<Place> = emptyList()
    private var lastReports: List<CommunityReport> = emptyList()
    private var lastTraversed: String = TraversedFeatureBuilder.EMPTY
    private var lastScooter: String = ScooterRouteFeatures.EMPTY
    private var lastTraversedTail: String = TraversedFeatureBuilder.EMPTY
    private val traversed = TraversedLine()
    // Valeurs par défaut = palette de l'app (Android Auto n'appelle pas setRouteColors).
    private var routeColorActive = "#55F2CE"
    private var routeColorInactive = "#5A616B"
    private var routeColorCasing = "#073654"
    private var userIconRes = R.drawable.ic_user_arrow
    private var placesVisible = true
    private var arrowColorBody = "#FFFFFF"
    private var arrowColorCasing = "#0058CA"
    private var lastArrow: String = ManeuverArrowBuilder.EMPTY
    private var lastFlow = DangerZoneFeatures.EMPTY
    private var lastDanger: String = DangerZoneFeatures.EMPTY
    private var overlayScale = 1f
    private var lastZfe: String = ZfeFeatures.EMPTY
    private var buildingOpacity = .85f
    fun setApproachDepth(amount: Float) {
        val opacity = .85f - .6f * (amount.coerceIn(0f, 1f) * 10).toInt() / 10f
        if (buildingOpacity == opacity) return
        buildingOpacity = opacity
        if (styleReady) map?.style?.let { applyBuildings(it) }
    }
    private var buildings3d = false
    private var buildingsColor = "#2A2D33"
    /** Photos aériennes IGN sous les routes et les étiquettes ([AerialImagery]) ; [aerialNight] = assombries. */
    private var aerial = false
    private var aerialNight = false

    /** Commande caméra reçue avant que la carte et son style soient prêts ; la dernière l'emporte, rejouée en fin de `replayState`. */
    private var pendingCamera: ((MapLibreMap) -> Unit)? = null

    private var lastSnapshot: CameraSnapshot? = null

    /** C1 : animation en cours du marqueur, et pose affichée (point de départ de la prochaine animation). */
    private var markerAnimator: ValueAnimator? = null
    private var aheadJson = """{ "type":"FeatureCollection","features":[] }"""
    private var customMarker = false
    private var shownPose: MarkerPose? = null
    /** C3 : écritures du marqueur animé calées sur le plafond de rendu de la carte (voir [setMaximumFps]). */
    private val markerGate = FrameGate(FrameGate.intervalFor(MapRendering.MAX_FPS))

    /** C2 : niveau de détail courant ; visibilité et filtres d'origine des calques touchés (style courant), pour revenir au niveau normal. */
    private var detail = MapDetail.NORMAL
    private val baseVisibility = mutableMapOf<String, String>()
    private val baseNameFilters = mutableMapOf<String, Expression?>()

    var onRouteClick: ((String) -> Unit)? = null

    /** Signalement communautaire touché sur la carte (son identifiant) : il passe avant le tracé, plus petit et posé dessus. */
    var onReportClick: ((String) -> Unit)? = null

    /** Incrémenté à chaque mouvement de caméra : les étiquettes Compose posées sur la carte se recalculent. */
    private val _cameraTick = kotlinx.coroutines.flow.MutableStateFlow(0)
    val cameraTick: kotlinx.coroutines.flow.StateFlow<Int> = _cameraTick

    /** Position à l'écran (px, dans la vue de la carte) d'un point ; null tant que la carte n'est pas attachée. */
    fun toScreen(point: GeoPoint): android.graphics.PointF? =
        map?.projection?.toScreenLocation(org.maplibre.android.geometry.LatLng(point.lat, point.lon))

    /** D5 : coin et marges (px) de l'icône d'attribution, appliqués à l'attache et à chaque changement. */
    private var attributionTop = false
    private var attributionEnd = false
    private var attributionMargins = intArrayOf(0, 0, 0, 0)

    /** Détache la carte (la vue est détruite) ; l'état mémorisé reste pour un futur `attach`. */
    internal fun detach() {
        stopStreets()
        sweep?.cancel()
        markerAnimator?.cancel()
        markerAnimator = null
        map = null
        styleReady = false
        onRouteClick = null
        onReportClick = null
    }

    internal fun attach(map: MapLibreMap) {
        this.map = map
        map.uiSettings.isCompassEnabled = false
        map.uiSettings.isAttributionEnabled = true
        map.uiSettings.isLogoEnabled = false
        map.uiSettings.isRotateGesturesEnabled = true
        map.uiSettings.isTiltGesturesEnabled = false
        applyAttribution(map)
        if ((context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            // C3 : mesure du rendu de la carte (SurfaceView, invisible pour `dumpsys gfxinfo`), builds débogables : adb logcat -s RoadlyFps
            val window = FpsWindow()
            map.setOnFpsChangedListener { fps ->
                window.add(fps, SystemClock.elapsedRealtime())?.let { Log.d(FPS_TAG, String.format(Locale.ROOT, "carte %.1f i/s (moyenne 5 s)", it)) }
            }
        }
        map.addOnCameraMoveListener { _cameraTick.value++ }
        map.addOnCameraIdleListener { _cameraTick.value++ }
        map.addOnMapClickListener { latLng ->
            val m = this.map ?: return@addOnMapClickListener false
            val pt = m.projection.toScreenLocation(latLng)
            val report = onReportClick?.let { m.queryRenderedFeatures(pt, MapIds.LYR_REPORTS).firstOrNull()?.getStringProperty("id") }
            if (report != null) { onReportClick?.invoke(report); return@addOnMapClickListener true }
            val hit = m.queryRenderedFeatures(pt, MapIds.LYR_ROUTE_INACTIVE, MapIds.LYR_ROUTE_ACTIVE).firstOrNull()
            val id = hit?.getStringProperty("id")
            if (id != null) { onRouteClick?.invoke(id); true } else false
        }
        currentStyleUrl?.let { loadStyle(it) }
    }

    /** Couleurs CSS `#RRGGBB` : tracé actif (halo + trait), tracés inactifs et parcourus, liseré sombre/clair sous le tracé actif. */
    fun setRouteColors(active: String, inactive: String, casing: String = routeColorCasing) {
        routeColorActive = active; routeColorInactive = inactive; routeColorCasing = casing
        if (styleReady) map?.style?.let { applyRouteColors(it) }
    }

    /**
     * Échelle des tracés, flèches et repères dessinés par Roadly (1 = téléphone). Écran de voiture : plus épais, lus à bout de bras.
     * Les calques sont recréés avec le style : un changement recharge le style courant.
     */
    fun setOverlayScale(scale: Float) {
        val v = scale.coerceIn(0.5f, 3f)
        if (v == overlayScale) return
        overlayScale = v
        if (styleReady) currentStyleUrl?.let { loadStyle(it) }
    }

    /** C3 : plafond d'images par seconde du rendu (posé avec `MapView.setMaximumFps`) ; le marqueur animé n'écrit pas plus souvent. */
    fun setMaximumFps(fps: Int) {
        markerGate.minIntervalMs = FrameGate.intervalFor(fps)
    }

    /** D5 : place l'icône d'attribution ([top] / [end] = coin ; marges en px depuis les bords de la carte, barres système comprises). */
    fun setAttribution(top: Boolean, end: Boolean, verticalPx: Int, sidePx: Int) {
        attributionTop = top
        attributionEnd = end
        attributionMargins = AttributionMargins.of(top, end, verticalPx, sidePx)
        map?.let { applyAttribution(it) }
    }

    private fun applyAttribution(m: MapLibreMap) {
        m.uiSettings.attributionGravity = (if (attributionTop) Gravity.TOP else Gravity.BOTTOM) or (if (attributionEnd) Gravity.END else Gravity.START)
        val (left, top, right, bottom) = attributionMargins
        m.uiSettings.setAttributionMargins(left, top, right, bottom)
    }

    fun setStyle(url: String) {
        if (url == currentStyleUrl && styleReady) return
        currentStyleUrl = url
        if (map != null) loadStyle(url)
    }

    private fun loadStyle(url: String) {
        stopStreets()
        sweep?.cancel()
        styleReady = false
        baseVisibility.clear()
        baseNameFilters.clear()
        map?.setStyle(Style.Builder().fromUri(url)) { style -> installLayers(style); styleReady = true; replayState() }
    }

    private fun installLayers(style: Style) {
        val s = overlayScale
        style.addImage(MapIds.IMG_ARROW, drawableToBitmap(userIconRes))
        style.addImage(MapIds.IMG_PIN, drawableToBitmap(R.drawable.ic_place_pin))
        style.addImage(MapIds.IMG_REPORT, drawableToBitmap(R.drawable.ic_report))
        style.addImage(MapIds.IMG_ARROW_HEAD, drawableToBitmap(R.drawable.ic_arrow_head))
        style.addSource(GeoJsonSource(MapIds.SRC_ARROW))
        style.addSource(GeoJsonSource(MapIds.SRC_FLOW))
        style.addSource(GeoJsonSource(MapIds.SRC_DANGER))
        style.addSource(GeoJsonSource(MapIds.SRC_ZFE))
        style.addSource(GeoJsonSource(MapIds.SRC_REPORTS))
        style.addSource(if (routePreview) GeoJsonSource(MapIds.SRC_ROUTES,
            org.maplibre.android.style.sources.GeoJsonOptions().withLineMetrics(true))
            else GeoJsonSource(MapIds.SRC_ROUTES))
        style.addSource(GeoJsonSource(MapIds.SRC_TRAVERSED))
        style.addSource(GeoJsonSource(MapIds.SRC_SCOOTER))
        style.addSource(GeoJsonSource(MapIds.SRC_TRAVERSED_TAIL))
        style.addSource(GeoJsonSource(MapIds.SRC_MARKERS))
        style.addSource(GeoJsonSource(MapIds.SRC_USER))
        // Bâtiments d'abord : leur ancrage ne voit que les calques du style, et le repli `addLayer` reste sous ceux de Roadly.
        installBuildings(style)
        installStreets(style)

        // Zones à faibles émissions : remplissage translucide et contour pointillé, sous les tracés.
        val zfeColor = toColor(match(get("state"), literal(ZfeFeatures.OK_COLOR), stop("forbidden", ZfeFeatures.FORBIDDEN_COLOR), stop("caution", ZfeFeatures.CAUTION_COLOR)))
        style.addLayer(FillLayer(MapIds.LYR_ZFE_FILL, MapIds.SRC_ZFE).withProperties(fillColor(zfeColor), fillOpacity(0.10f)))
        style.addLayer(LineLayer(MapIds.LYR_ZFE_LINE, MapIds.SRC_ZFE).withProperties(
            lineColor(zfeColor), lineWidth(2.5f), lineOpacity(0.9f), lineDasharray(arrayOf(2f, 1.2f)), lineJoin(Property.LINE_JOIN_ROUND),
        ))
        // Halo lumineux large et translucide sous le tracé actif (lueur), puis liseré, puis trait.
        style.addLayer(LineLayer(MapIds.LYR_ROUTE_GLOW, MapIds.SRC_ROUTES).withProperties(
            lineColor(routeColorActive), lineWidth(18f * s), lineOpacity(0.22f), lineBlur(6f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        ).withFilter(eq(get("active"), literal(true))))
        style.addLayer(LineLayer(MapIds.LYR_ROUTE_CASING, MapIds.SRC_ROUTES).withProperties(
            lineColor(routeColorCasing), lineWidth(10f * s), lineOpacity(0.7f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        ).withFilter(eq(get("active"), literal(true))))
        style.addLayer(LineLayer(MapIds.LYR_ROUTE_INACTIVE, MapIds.SRC_ROUTES).withProperties(
            lineColor(routeColorInactive), lineWidth(5f * s), lineOpacity(0.85f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        ).withFilter(eq(get("active"), literal(false))))
        style.addLayer(LineLayer(MapIds.LYR_ROUTE_ACTIVE, MapIds.SRC_ROUTES).withProperties(
            lineColor(routeColorActive), lineWidth(6f * s), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        ).withFilter(eq(get("active"), literal(true))))
        // Le reflet ne recouvre ni les indications de trafic ni les zones de vigilance.
        if (routePreview) style.addLayer(LineLayer(MapIds.LYR_PREVIEW, MapIds.SRC_ROUTES).withProperties(
            lineWidth(3.2f * s), lineOpacity(0f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        ).withFilter(eq(get("active"), literal(true))))
        if (guidance) {
            style.addSource(GeoJsonSource("roadly-ahead", org.maplibre.android.style.sources.GeoJsonOptions().withLineMetrics(true)))
            style.addLayer(LineLayer("roadly-beam", "roadly-ahead").withProperties(
                lineWidth(3.2f * s), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
                org.maplibre.android.style.layers.PropertyFactory.lineGradient(Expression.interpolate(
                    Expression.linear(), Expression.lineProgress(),
                    stop(0, Expression.rgba(255, 255, 255, 1)),
                    stop(0.38, Expression.rgba(82, 245, 255, 0.94)),
                    stop(1, Expression.rgba(82, 245, 255, 0)),
                )),
            ))
        }
        style.addLayer(LineLayer(MapIds.LYR_FLOW, MapIds.SRC_FLOW).withProperties(
            lineColor(toColor(get("color"))), lineWidth(6f * s), lineCap(Property.LINE_CAP_BUTT), lineJoin(Property.LINE_JOIN_ROUND),
        ))
        // Mode trottinette : tracé coloré par type de voie (piste, bande, voie verte, route partagée, chemin), puis vigilance en pointillés.
        RouteDisplayGroup.entries.filter { it != RouteDisplayGroup.CAUTION }.forEach { g ->
            style.addLayer(LineLayer(MapIds.LYR_SCOOTER_PREFIX + g.key, MapIds.SRC_SCOOTER).withProperties(
                lineColor(g.colorHex), lineWidth(6.5f * s), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
            ).withFilter(eq(get("group"), literal(g.key))))
        }
        style.addLayer(LineLayer(MapIds.LYR_SCOOTER_CAUTION, MapIds.SRC_SCOOTER).withProperties(
            lineColor(RouteDisplayGroup.CAUTION.colorHex), lineWidth(3.5f * s), lineDasharray(arrayOf(1.2f, 1.2f)), lineCap(Property.LINE_CAP_BUTT),
        ).withFilter(eq(get("caution"), literal(true))))
        // Zones de danger sur le tracé : ambre devant, rouge pour celle que l'on traverse (jamais de point d'équipement).
        style.addLayer(LineLayer(MapIds.LYR_DANGER_CASING, MapIds.SRC_DANGER).withProperties(
            lineColor(DangerZoneFeatures.CASING), lineWidth(11f * s), lineOpacity(0.85f), lineCap(Property.LINE_CAP_BUTT), lineJoin(Property.LINE_JOIN_ROUND),
        ))
        style.addLayer(LineLayer(MapIds.LYR_DANGER, MapIds.SRC_DANGER).withProperties(
            lineColor(toColor(match(get("state"), literal(DangerZoneFeatures.AHEAD_COLOR), stop("inside", DangerZoneFeatures.INSIDE_COLOR)))),
            lineWidth(6.5f * s), lineCap(Property.LINE_CAP_BUTT), lineJoin(Property.LINE_JOIN_ROUND),
        ))
        // Tronçon déjà parcouru, dessiné par-dessus le tracé actif (spec §5 : « tracé parcouru atténué »).
        style.addLayer(LineLayer(MapIds.LYR_ROUTE_TRAVERSED, MapIds.SRC_TRAVERSED).withProperties(
            lineColor(routeColorInactive), lineWidth(6.5f * s), lineOpacity(0.9f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        ))
        style.addLayer(LineLayer(MapIds.LYR_ROUTE_TRAVERSED_TAIL, MapIds.SRC_TRAVERSED_TAIL).withProperties(
            lineColor(routeColorInactive), lineWidth(6.5f * s), lineOpacity(0.9f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        ))
        // Flèche de manœuvre (approche d'une intersection) : liseré, trait clair, tête orientée selon le dernier segment.
        style.addLayer(LineLayer(MapIds.LYR_ARROW_CASING, MapIds.SRC_ARROW).withProperties(
            lineColor(arrowColorCasing), lineWidth(14f * s), lineOpacity(0.9f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
        ).withFilter(eq(get("kind"), literal("arrow"))))
        style.addLayer(LineLayer(MapIds.LYR_ARROW, MapIds.SRC_ARROW).withProperties(
            lineColor(arrowColorBody), lineWidth(8f * s), lineCap(Property.LINE_CAP_BUTT), lineJoin(Property.LINE_JOIN_ROUND),
        ).withFilter(eq(get("kind"), literal("arrow"))))
        style.addLayer(SymbolLayer(MapIds.LYR_ARROW_HEAD, MapIds.SRC_ARROW).withProperties(
            iconImage(MapIds.IMG_ARROW_HEAD), iconRotate(get("bearing")), iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP),
            iconAnchor(Property.ICON_ANCHOR_CENTER), iconAllowOverlap(true), iconIgnorePlacement(true), iconSize(s),
        ).withFilter(eq(get("kind"), literal("head"))))
        style.addLayer(SymbolLayer(MapIds.LYR_MARKERS, MapIds.SRC_MARKERS).withProperties(
            iconImage(MapIds.IMG_PIN), iconAnchor(Property.ICON_ANCHOR_BOTTOM), iconAllowOverlap(true), iconSize(s),
        ))
        style.addLayer(SymbolLayer(MapIds.LYR_REPORTS, MapIds.SRC_REPORTS).withProperties(
            iconImage(MapIds.IMG_REPORT), iconAnchor(Property.ICON_ANCHOR_CENTER), iconAllowOverlap(true), iconSize(s),
        ))
        style.addLayer(CircleLayer(MapIds.LYR_ACCURACY, MapIds.SRC_USER).withProperties(
            circleColor(routeColorActive), circleOpacity(0.15f), circleRadius(18f * s),
        ))
        style.addLayer(SymbolLayer(MapIds.LYR_USER, MapIds.SRC_USER).withProperties(
            iconImage(MapIds.IMG_ARROW), iconRotate(get("bearing")), iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP), iconAllowOverlap(true), iconSize(s),
            // Dressé face à l'écran : couché sur la carte inclinée du guidage, le curseur était écrasé de moitié.
            iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT),
        ))
    }

    /** Bâtiments extrudés (guidage 3D) sous le premier calque d'étiquettes ; seulement si le style a la source OpenMapTiles. */
    private fun facade(): Expression {
        val base = android.graphics.Color.parseColor(buildingsColor)
        fun shade(scale: Double) = Expression.rgba(
            (android.graphics.Color.red(base) * scale).toInt().coerceAtMost(255),
            (android.graphics.Color.green(base) * scale).toInt().coerceAtMost(255),
            (android.graphics.Color.blue(base) * scale).toInt().coerceAtMost(255), 1)
        return Expression.interpolate(Expression.linear(), coalesce(get("render_height"), literal(0f)),
            stop(0, shade(.92)), stop(15, shade(1.0)), stop(65, shade(1.13)))
    }

    private var streetsEnabled = false
    private var darkStreets = false
    private var streetJob: Job? = null

    fun setStreetVolumes(enabled: Boolean, dark: Boolean) {
        if (streetsEnabled == enabled && darkStreets == dark) return
        streetsEnabled = enabled
        darkStreets = dark
        if (styleReady) map?.style?.let(::installStreets)
    }

    private fun stopStreets() {
        streetJob?.cancel()
        streetJob = null
    }

    private fun installStreets(style: Style) {
        stopStreets()
        val id = "roadly-street-volumes"
        style.getLayer(id)?.let { style.removeLayer(it) }
        style.getSource(id)?.let { style.removeSource(it) }
        if (!streetsEnabled) return
        val tiles = style.getSourceAs<org.maplibre.android.style.sources.VectorSource>(MapIds.STYLE_SRC_OPENMAPTILES) ?: return
        val source = GeoJsonSource(id)
        style.addSource(source)
        val layer = FillExtrusionLayer(id, id).withProperties(
            fillExtrusionBase(get("base")), fillExtrusionHeight(get("top")),
            fillExtrusionColor(if (darkStreets) "#52718D" else "#A3B4C7"),
            fillExtrusionOpacity(if (darkStreets) .46f else .38f),
            visibility(Property.NONE))
        layer.minZoom = 15f
        val below = style.layers.firstOrNull { it is SymbolLayer || it.id == MapIds.LYR_BUILDINGS_3D || it.id == MapIds.LYR_ZFE_FILL }
        if (below != null) style.addLayerBelow(layer, below.id) else style.addLayer(layer)
        // Thread principal pour MapLibre uniquement. Pas de reconstruction à chaque image.
        streetJob = CoroutineScope(Dispatchers.Main).launch {
            var last: GeoPoint? = null
            var refresh = 0L
            var shown = false
            while (isActive) {
                delay(750L)
                val camera = liveCamera() ?: continue
                val visible = camera.zoom >= 15 && camera.tilt >= 23
                if (shown != visible) {
                    layer.setProperties(visibility(if (visible) Property.VISIBLE else Property.NONE))
                    shown = visible
                }
                if (!visible) continue
                val center = GeoPoint(camera.lat, camera.lon)
                val now = SystemClock.elapsedRealtime()
                if (last?.let { it.distanceTo(center) < 70 } == true && now < refresh) continue
                val features = runCatching {
                    tiles.querySourceFeatures(arrayOf("transportation"), null)
                }.getOrNull() ?: continue
                val volumes = withContext(Dispatchers.Default) { StreetVolumes.build(features, center) }
                source.setGeoJson(volumes)
                refresh = now + if (volumes.features().isNullOrEmpty()) 2000L else 12000L
                last = center
            }
        }
    }

    private fun installBuildings(style: Style) {
        if (style.getSource(MapIds.STYLE_SRC_OPENMAPTILES) == null) return
        val layer = FillExtrusionLayer(MapIds.LYR_BUILDINGS_3D, MapIds.STYLE_SRC_OPENMAPTILES).withSourceLayer(MapIds.STYLE_LYR_BUILDING).withProperties(
            fillExtrusionHeight(coalesce(get("render_height"), literal(0f))),
            fillExtrusionBase(coalesce(get("render_min_height"), literal(0f))),
            fillExtrusionOpacity(buildingOpacity),
            fillExtrusionColor(facade()),
            visibility(if (buildings3d) Property.VISIBLE else Property.NONE),
        )
        layer.minZoom = 15f
        val firstSymbol = style.layers.firstOrNull { it is SymbolLayer }?.id
        if (firstSymbol != null) style.addLayerBelow(layer, firstSymbol) else style.addLayer(layer)
    }

    /**
     * Rejoue tout l'état mémorisé dans un style tout juste chargé (seul appelant : `loadStyle`). Les réglages de couleurs et de
     * bâtiments ne touchent ensuite que leurs calques ; le niveau de détail n'est réappliqué qu'ici ou quand il change.
     */
    private fun replayState() {
        val style = map?.style ?: return
        // Le marqueur reprend la pose affichée (pas la cible de l'animation en cours) : aucun saut en avant puis en arrière.
        markerAnimator?.cancel()
        markerAnimator = null
        val pose = shownPose ?: lastFix?.let { MarkerInterpolation.pose(it) }
        val fix = lastFix
        if (pose != null && fix != null) {
            shownPose = pose
            style.getSourceAs<GeoJsonSource>(MapIds.SRC_USER)?.setGeoJson(PointFeatureBuilder.user(pose, fix.accuracyM))
        }
        style.getSourceAs<GeoJsonSource>(MapIds.SRC_ROUTES)?.setGeoJson(RouteFeatureBuilder.build(lastRoutes, lastActiveRouteId))
        if (guidance) applyAhead(style)
        style.getSourceAs<GeoJsonSource>(MapIds.SRC_TRAVERSED)?.setGeoJson(lastTraversed)
        style.getSourceAs<GeoJsonSource>(MapIds.SRC_SCOOTER)?.setGeoJson(lastScooter)
        style.getSourceAs<GeoJsonSource>(MapIds.SRC_TRAVERSED_TAIL)?.setGeoJson(lastTraversedTail)
        style.getSourceAs<GeoJsonSource>(MapIds.SRC_MARKERS)?.setGeoJson(PointFeatureBuilder.markers(lastMarkers))
        style.getSourceAs<GeoJsonSource>(MapIds.SRC_REPORTS)?.setGeoJson(PointFeatureBuilder.reports(lastReports))
        style.getSourceAs<GeoJsonSource>(MapIds.SRC_ARROW)?.setGeoJson(lastArrow)
        style.getSourceAs<GeoJsonSource>(MapIds.SRC_FLOW)?.setGeoJson(lastFlow)
        style.getSourceAs<GeoJsonSource>(MapIds.SRC_DANGER)?.setGeoJson(lastDanger)
        style.getSourceAs<GeoJsonSource>(MapIds.SRC_ZFE)?.setGeoJson(lastZfe)
        applyRouteColors(style)
        applyArrowColors(style)
        applyBuildings(style)
        applyDetailTo(style)
        applyAerial(style)
        map?.let { m -> pendingCamera?.let { it(m); pendingCamera = null } }
        playPreview(style)
    }

    private fun applyRouteColors(style: Style) {
        (style.getLayer(MapIds.LYR_ROUTE_ACTIVE) as? LineLayer)?.setProperties(lineColor(routeColorActive))
        (style.getLayer(MapIds.LYR_ROUTE_GLOW) as? LineLayer)?.setProperties(lineColor(routeColorActive))
        (style.getLayer(MapIds.LYR_ROUTE_CASING) as? LineLayer)?.setProperties(lineColor(routeColorCasing))
        (style.getLayer(MapIds.LYR_ROUTE_INACTIVE) as? LineLayer)?.setProperties(lineColor(routeColorInactive))
        (style.getLayer(MapIds.LYR_ROUTE_TRAVERSED) as? LineLayer)?.setProperties(lineColor(routeColorInactive))
        (style.getLayer(MapIds.LYR_ROUTE_TRAVERSED_TAIL) as? LineLayer)?.setProperties(lineColor(routeColorInactive))
    }

    private fun applyArrowColors(style: Style) {
        (style.getLayer(MapIds.LYR_ARROW_CASING) as? LineLayer)?.setProperties(lineColor(arrowColorCasing))
        (style.getLayer(MapIds.LYR_ARROW) as? LineLayer)?.setProperties(lineColor(arrowColorBody))
    }

    private fun applyBuildings(style: Style) {
        (style.getLayer(MapIds.LYR_BUILDINGS_3D) as? FillExtrusionLayer)?.setProperties(
            // Sur les photos aériennes, les toits réels sont visibles : des volumes gris par-dessus brouilleraient l'image.
            fillExtrusionOpacity(buildingOpacity), fillExtrusionColor(facade()), visibility(if (buildings3d && !aerial) Property.VISIBLE else Property.NONE),
        )
    }

    /**
     * Vue « photos aériennes » : active ou non, assombrie la nuit. La désactivation recharge le style (retour exact aux réglages du
     * style, sans mémoriser chaque propriété modifiée) ; l'état de Roadly est rejoué comme après tout changement de style.
     */
    fun setAerial(enabled: Boolean, night: Boolean) {
        val turnedOff = aerial && !enabled
        aerial = enabled
        aerialNight = night
        if (!styleReady) return
        if (turnedOff) { currentStyleUrl?.let { loadStyle(it) }; return }
        map?.style?.let { applyAerial(it); applyBuildings(it) }
    }

    /** Photo sous la première ligne de route du style : les routes, les étiquettes et les calques de Roadly restent au-dessus. */
    private fun applyAerial(style: Style) {
        if (!aerial) return
        if (style.getSource(MapIds.SRC_AERIAL) == null) {
            val tiles = TileSet("2.1.0", AerialImagery.TILE_URL).apply {
                attribution = AerialImagery.ATTRIBUTION
                maxZoom = AerialImagery.MAX_ZOOM.toFloat()
            }
            style.addSource(RasterSource(MapIds.SRC_AERIAL, tiles, 256))
            val layer = RasterLayer(MapIds.LYR_AERIAL, MapIds.SRC_AERIAL)
            val anchor = style.layers.firstOrNull { (it as? LineLayer)?.sourceLayer == MapIds.STYLE_LYR_TRANSPORTATION }?.id
                ?: style.layers.firstOrNull { it is SymbolLayer }?.id
            if (anchor != null) style.addLayerBelow(layer, anchor) else style.addLayer(layer)
        }
        (style.getLayer(MapIds.LYR_AERIAL) as? RasterLayer)?.setProperties(
            rasterBrightnessMax(if (aerialNight) AerialImagery.NIGHT_BRIGHTNESS_MAX else 1f),
        )
        for (layer in style.layers) {
            when {
                // Bâtiments plats du style : ils cacheraient les toits de la photo.
                layer is FillLayer && layer.sourceLayer == MapIds.STYLE_LYR_BUILDING -> layer.setProperties(visibility(Property.NONE))
                // Routes du style allégées : la photo montre déjà la chaussée, le tracé de Roadly reste opaque.
                layer is LineLayer && layer.sourceLayer == MapIds.STYLE_LYR_TRANSPORTATION -> layer.setProperties(lineOpacity(0.55f))
            }
        }
    }

    /** La ligne lumineuse reste sous les couleurs de trafic et la flèche de manœuvre. */
    fun setAhead(points: List<GeoPoint>, marker: Boolean) {
        if (!guidance) return
        val json = if (points.size < 2) """{"type":"FeatureCollection","features":[]}""" else
            points.joinToString(",", """{"type":"LineString","coordinates":[""", "]}") { "[${it.lon},${it.lat}]" }
        if (json == aheadJson && marker == customMarker) return
        aheadJson = json
        customMarker = marker
        if (styleReady) map?.style?.let(::applyAhead)
    }

    private fun applyAhead(style: Style) {
        style.getSourceAs<GeoJsonSource>("roadly-ahead")?.setGeoJson(aheadJson)
        val native = if (customMarker) Property.NONE else Property.VISIBLE
        style.getLayer(MapIds.LYR_USER)?.setProperties(visibility(native))
        style.getLayer(MapIds.LYR_ARROW_HEAD)?.setProperties(visibility(native))
    }

    data class Indicator(val x: Float, val y: Float, val degrees: Float)

    fun indicator(): Indicator? {
        val pose = shownPose ?: return null
        val m = map ?: return null
        val p = toScreen(GeoPoint(pose.lat, pose.lon)) ?: return null
        return Indicator(p.x, p.y, (pose.bearingDeg - m.cameraPosition.bearing).toFloat())
    }

    /**
     * Position de l'utilisateur. C1 : le marqueur glisse de la pose affichée vers [fix] en [animateMs] (linéaire, comme `easeCamera`)
     * pour avancer avec la caméra ; 0 = pose immédiate ; un saut de plus de 200 m est posé directement.
     */
    fun setUserLocation(fix: LocationFix?, animateMs: Long = USER_ANIMATION_MS) {
        lastFix = fix
        markerAnimator?.cancel()
        markerAnimator = null
        val target = fix?.let { MarkerInterpolation.pose(it) }
        if (!styleReady) { shownPose = target; return }
        val src = map?.style?.getSourceAs<GeoJsonSource>(MapIds.SRC_USER) ?: return
        if (fix == null || target == null) {
            shownPose = null
            src.setGeoJson("""{"type":"FeatureCollection","features":[]}""")
            return
        }
        val from = shownPose
        // À l'arrêt, la dérive GPS ne déplace pas le marqueur : ni saut à l'écran, ni animation, ni image rendue pour rien.
        if (from != null && MarkerInterpolation.isStandstillJitter(from, target, fix.speedMps, fix.accuracyM)) return
        if (from == null || !MarkerInterpolation.shouldAnimate(from, target, animateMs)) {
            shownPose = target
            if (customMarker) _cameraTick.value++
            src.setGeoJson(PointFeatureBuilder.user(target, fix.accuracyM))
            return
        }
        markerGate.reset()
        markerAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = animateMs
            interpolator = LinearInterpolator()
            addUpdateListener { a ->
                // Écran à 90-120 Hz, carte rendue à 60 / 30 i/s : une image trop proche de la précédente n'est pas écrite (la dernière toujours).
                if (!markerGate.pass(a.currentPlayTime, last = a.animatedFraction >= 1f)) return@addUpdateListener
                val pose = MarkerInterpolation.lerp(from, target, (a.animatedValue as Float).toDouble())
                shownPose = pose
                if (customMarker) _cameraTick.value++
                map?.style?.getSourceAs<GeoJsonSource>(MapIds.SRC_USER)?.setGeoJson(PointFeatureBuilder.user(pose, fix.accuracyM))
            }
            start()
        }
    }

    fun setRoutes(routes: List<Route>, activeId: String?) {
        if (lastRoutes == routes && lastActiveRouteId == activeId) return
        sweep?.cancel()
        sweepPending = routePreview && routes.any { it.id == activeId && it.geometry.size > 1 }
        lastRoutes = routes; lastActiveRouteId = activeId
        if (styleReady) map?.style?.let { style ->
            style.getSourceAs<GeoJsonSource>(MapIds.SRC_ROUTES)?.setGeoJson(RouteFeatureBuilder.build(routes, activeId))
            playPreview(style)
        }
    }

    /** Signalements communautaires actifs autour de la position (couche dédiée, icône ambre). */
    fun setReports(reports: List<CommunityReport>) {
        if (lastReports == reports) return
        lastReports = reports
        if (styleReady) map?.style?.getSourceAs<GeoJsonSource>(MapIds.SRC_REPORTS)?.setGeoJson(PointFeatureBuilder.reports(reports))
    }

    fun setMarkers(places: List<Place>) {
        if (lastMarkers == places) return
        lastMarkers = places
        if (styleReady) map?.style?.getSourceAs<GeoJsonSource>(MapIds.SRC_MARKERS)?.setGeoJson(PointFeatureBuilder.markers(places))
    }

    /** Atténue la portion parcourue de l'itinéraire actif (écran de guidage). C3 : préfixe renvoyé seulement s'il change, queue à chaque position. */
    fun setTraversed(geometry: List<GeoPoint>, segmentIndex: Int, snapped: GeoPoint?) {
        val u = traversed.update(geometry, segmentIndex, snapped)
        u.prefix?.let { lastTraversed = it }
        lastTraversedTail = u.tail
        if (!styleReady) return
        val style = map?.style ?: return
        u.prefix?.let { style.getSourceAs<GeoJsonSource>(MapIds.SRC_TRAVERSED)?.setGeoJson(it) }
        style.getSourceAs<GeoJsonSource>(MapIds.SRC_TRAVERSED_TAIL)?.setGeoJson(u.tail)
    }

    fun clearTraversed() = setTraversed(emptyList(), -1, null)

    /** Tracé trottinette par type de voie ([ScooterRouteFeatures.build]) ; [ScooterRouteFeatures.EMPTY] pour l'effacer. */
    fun setScooterRoute(geoJson: String) {
        lastScooter = geoJson
        if (styleReady) map?.style?.getSourceAs<GeoJsonSource>(MapIds.SRC_SCOOTER)?.setGeoJson(geoJson)
    }

    /**
     * Caméra de guidage en perspective : [tiltDeg] d'inclinaison, position décalée vers le bas de l'écran
     * ([topPaddingPx]) pour montrer davantage la route devant soi ; transition animée continue.
     */
    fun followNavigation(fix: LocationFix, zoom: Double, tiltDeg: Double, topPaddingPx: Int, durationMs: Int = 900) {
        val action: (MapLibreMap) -> Unit = { m ->
            val pos = CameraPosition.Builder()
                .target(LatLng(fix.point.lat, fix.point.lon)).zoom(zoom).bearing((fix.bearingDeg ?: 0f).toDouble()).tilt(tiltDeg)
                .padding(0.0, topPaddingPx.toDouble(), 0.0, 0.0)
                .build()
            m.animateCamera(CameraUpdateFactory.newCameraPosition(pos), durationMs)
        }
        val m = map
        if (m == null || !styleReady) { pendingCamera = action; return }
        action(m)
    }

    /** Flèche de manœuvre (GeoJSON de `ManeuverArrowBuilder`) ; vide = aucune flèche. */
    fun setManeuverArrow(geoJson: String) {
        if (lastArrow == geoJson) return
        lastArrow = geoJson
        if (styleReady) map?.style?.getSourceAs<GeoJsonSource>(MapIds.SRC_ARROW)?.setGeoJson(geoJson)
    }

    fun clearManeuverArrow() = setManeuverArrow(ManeuverArrowBuilder.EMPTY)

    fun setTraffic(json: String) {
        if (lastFlow == json) return
        lastFlow = json
        if (styleReady) map?.style?.getSourceAs<GeoJsonSource>(MapIds.SRC_FLOW)?.setGeoJson(json)
    }

    /** Zones de danger peintes sur le tracé (GeoJSON de [DangerZoneFeatures.build]) ; [DangerZoneFeatures.EMPTY] pour les effacer. */
    fun setDangerZones(geoJson: String) {
        if (geoJson == lastDanger) return
        lastDanger = geoJson
        if (styleReady) map?.style?.getSourceAs<GeoJsonSource>(MapIds.SRC_DANGER)?.setGeoJson(geoJson)
    }

    /** Périmètres ZFE (GeoJSON de [ZfeFeatures.build]) ; [ZfeFeatures.EMPTY] pour les effacer. */
    fun setZfeZones(geoJson: String) {
        if (geoJson == lastZfe) return
        lastZfe = geoJson
        if (styleReady) map?.style?.getSourceAs<GeoJsonSource>(MapIds.SRC_ZFE)?.setGeoJson(geoJson)
    }

    /**
     * Curseur de position : voiture vue de dessus ([car], guidage automobile) ou flèche dans son disque (défaut : accueil,
     * trottinette). L'image garde le même identifiant : le calque du curseur n'est ni retiré ni rajouté.
     */
    fun setUserVehicleIcon(car: Boolean) {
        val res = if (car) R.drawable.ic_user_car else R.drawable.ic_user_arrow
        if (res == userIconRes) return
        userIconRes = res
        if (styleReady) map?.style?.addImage(MapIds.IMG_ARROW, drawableToBitmap(res))
    }

    /** Couleurs CSS de la flèche : trait et liseré propres, contrastés quel que soit le thème du fond de carte. */
    fun setArrowColor(body: String, casing: String) {
        arrowColorBody = body; arrowColorCasing = casing
        if (styleReady) map?.style?.let { applyArrowColors(it) }
    }

    /**
     * Bâtiments extrudés : visibles ou non, couleur CSS des façades. Sans effet si le style n'a pas la source OpenMapTiles.
     * Ne touche que le calque des bâtiments : la bascule 2D / 3D ne renvoie ni le tracé ni le marqueur (pas de clignotement).
     */
    fun setBuildings3d(enabled: Boolean, colorHex: String) {
        buildings3d = enabled; buildingsColor = colorHex
        if (styleReady) map?.style?.let { applyBuildings(it) }
    }

    /**
     * C2 : niveau de détail. REDUCED masque les points d'intérêt, les flèches de sens unique et les noms des rues `minor` / `service` / `track` ; les calques
     * sont repérés par leur `source-layer` (pas par leur identifiant, propre à chaque style). Rejoué après un changement de style.
     */
    fun applyDetail(level: MapDetail) {
        if (level == detail) return
        detail = level
        if (styleReady) map?.style?.let { applyDetailTo(it) }
    }

    /**
     * Commerces et lieux des tuiles (noms et pictogrammes) : masqués pendant la conduite, où ils couvrent la route sans rien
     * apporter. Les noms de rues et de communes restent ; le niveau de détail ([applyDetail]) s'applique par-dessus.
     */
    fun setPlacesVisible(visible: Boolean) {
        if (visible == placesVisible) return
        placesVisible = visible
        if (styleReady) map?.style?.let { applyDetailTo(it) }
    }

    private fun applyDetailTo(style: Style) {
        val reduced = detail == MapDetail.REDUCED
        for (layer in style.layers) {
            if (layer !is SymbolLayer) continue
            when (layer.sourceLayer) {
                // Flèches de sens unique (symboles du calque des routes) : bruit visuel en vue réduite (écran de voiture).
                MapIds.STYLE_LYR_POI, MapIds.STYLE_LYR_TRANSPORTATION -> {
                    val base = baseVisibility.getOrPut(layer.id) { layer.visibility.value ?: Property.VISIBLE }
                    val hidden = reduced || (!placesVisible && layer.sourceLayer == MapIds.STYLE_LYR_POI)
                    layer.setProperties(visibility(if (hidden) Property.NONE else base))
                }
                MapIds.STYLE_LYR_TRANSPORTATION_NAME -> {
                    if (layer.id !in baseNameFilters) baseNameFilters[layer.id] = layer.filter
                    val base = baseNameFilters[layer.id]
                    layer.setFilter(if (reduced) withoutMinorStreets(base) else base ?: literal(true))
                }
            }
        }
    }

    private fun withoutMinorStreets(base: Expression?): Expression {
        val notMinor = match(get("class"), literal(true), stop("minor", false), stop("service", false), stop("track", false))
        return if (base == null) notMinor else all(base, notMinor)
    }

    /**
     * Caméra de guidage : cible, zoom, cap, inclinaison et marges (fractions de la vue → pixels) ;
     * transition de [durationMs], linéaire pour suivre le rythme des positions (~1 Hz), adoucie si [eased] (bascule 2D/3D, recentrage).
     * Carte ou style pas encore prêts : la commande attend et sera rejouée sans transition (`moveCamera`), quelle que soit
     * [durationMs] — sinon, au retour sur l'écran, la caméra glisserait 1 s depuis la position par défaut de la vue.
     */
    fun applyGuidanceCamera(point: GeoPoint, camera: GuidanceCamera, durationMs: Int = 1000, eased: Boolean = false) {
        fun action(ms: Int): (MapLibreMap) -> Unit = { m ->
            val w = m.width.toDouble(); val h = m.height.toDouble()
            val p = camera.padding
            val pos = CameraPosition.Builder()
                .target(LatLng(point.lat, point.lon)).zoom(camera.zoom).bearing(camera.bearing).tilt(camera.pitch)
                .padding(p.left * w, p.top * h, p.right * w, p.bottom * h)
                .build()
            val update = CameraUpdateFactory.newCameraPosition(pos)
            // `easeCamera` refuse une durée nulle ou négative : déplacement immédiat dans ce cas.
            if (ms > 0) m.easeCamera(update, ms, eased) else m.moveCamera(update)
        }
        val m = map
        if (m == null || !styleReady) { pendingCamera = action(0); return }
        action(durationMs)(m)
    }

    fun moveTo(point: GeoPoint, zoom: Double, bearing: Double = 0.0, animate: Boolean = true, tilt: Double = 0.0) {
        val action: (MapLibreMap) -> Unit = { m ->
            val pos = CameraPosition.Builder().target(LatLng(point.lat, point.lon)).zoom(zoom).bearing(bearing).tilt(tilt).padding(0.0, 0.0, 0.0, 0.0).build()
            val update = CameraUpdateFactory.newCameraPosition(pos)
            if (animate) m.animateCamera(update, 600) else m.moveCamera(update)
        }
        val m = map
        if (m == null || !styleReady) { pendingCamera = action; return }
        action(m)
    }

    /** Boussole : remet le nord en haut sans changer le centre ni le zoom. */
    fun resetBearing() {
        val m = map ?: return
        val pos = m.cameraPosition
        m.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder(pos).bearing(0.0).build()), 400)
    }

    /** Caméra courante, ou le dernier instantané pris au détachement ; null si aucune carte n'a jamais existé. */
    /**
     * Vue 3D de carrefour : routes et bâtiments des tuiles déjà chargées dans [radiusM] autour de [center] (hors ligne compris).
     * Contexte vide tant que le style n'est pas prêt. Thread principal uniquement.
     */
    fun junctionContext(center: GeoPoint, radiusM: Double): fr.roadly.core.model.junction.JunctionMapContext {
        val style = map?.style?.takeIf { styleReady && it.isFullyLoaded } ?: return fr.roadly.core.model.junction.JunctionMapContext.empty(center)
        return fr.roadly.core.map.junction.JunctionTileQuery.query(style, center, radiusM)
    }

    fun cameraPosition(): CameraSnapshot? = liveCamera() ?: lastSnapshot

    /** Restaure [snapshot] ; l'inclinaison n'est reprise que si [keepTilt] (écran de guidage) — l'accueil reste à plat. */
    fun restore(snapshot: CameraSnapshot, keepTilt: Boolean = false) =
        moveTo(GeoPoint(snapshot.lat, snapshot.lon), snapshot.zoom, snapshot.bearing, animate = false, tilt = if (keepTilt) snapshot.tilt else 0.0)

    private fun liveCamera(): CameraSnapshot? = map?.cameraPosition?.let { CameraSnapshot(it.target?.latitude ?: return null, it.target?.longitude ?: return null, it.zoom, it.bearing, it.tilt) }

    /** Mémorise la caméra juste avant la destruction de la vue (l'ordre de sortie de composition n'est pas garanti). */
    internal fun captureCamera() { liveCamera()?.let { lastSnapshot = it } }

    fun fitBounds(points: List<GeoPoint>, paddingPx: Int) = fitBounds(points, paddingPx, paddingPx, paddingPx, paddingPx)

    /** Marges distinctes (px) pour laisser le tracé visible sous les panneaux du haut et du bas. */
    fun fitBounds(points: List<GeoPoint>, left: Int, top: Int, right: Int, bottom: Int) {
        val bbox = BoundingBox.of(points) ?: return
        if (bbox.north == bbox.south && bbox.east == bbox.west) { moveTo(points.first(), 15.0); return }
        val action: (MapLibreMap) -> Unit = { m ->
            val bounds = LatLngBounds.Builder().include(LatLng(bbox.south, bbox.west)).include(LatLng(bbox.north, bbox.east)).build()
            val overview = if (routePreview) {
                m.getCameraForLatLngBounds(bounds, intArrayOf(left, top, right, bottom), 0.0, 0.0)
            } else null
            val update = if (overview != null) CameraUpdateFactory.newCameraPosition(overview)
                else CameraUpdateFactory.newLatLngBounds(bounds, left, top, right, bottom)
            if (!ValueAnimator.areAnimatorsEnabled()) m.moveCamera(update)
            else if (routePreview) m.easeCamera(update, 680, true)
            else m.animateCamera(update, 600)
        }
        val m = map
        if (m == null || !styleReady) { pendingCamera = action; return }
        action(m)
    }

    fun applyCameraMode(mode: CameraMode, fix: LocationFix?) {
        if (fix == null) return
        when (mode) {
            CameraMode.FREE -> Unit
            CameraMode.CENTERED -> moveTo(fix.point, 15.5, bearing = 0.0)
            CameraMode.FOLLOW -> moveTo(fix.point, 17.0, bearing = (fix.bearingDeg ?: 0f).toDouble())
        }
    }

    private fun drawableToBitmap(resId: Int): Bitmap {
        val d = ContextCompat.getDrawable(context, resId)!!
        val bmp = Bitmap.createBitmap(d.intrinsicWidth.coerceAtLeast(1), d.intrinsicHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp); d.setBounds(0, 0, c.width, c.height); d.draw(c)
        return bmp
    }

    companion object {
        /** Durée (ms) du glissement du marqueur entre deux positions, égale à celle de la caméra (C1). */
        const val USER_ANIMATION_MS = 1_000L
        /** Étiquette logcat du journal des images par seconde de la carte (builds débogables). */
        const val FPS_TAG = "RoadlyFps"
    }
}
