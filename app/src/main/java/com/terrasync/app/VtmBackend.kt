package com.terrasync.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.FrameLayout
import okhttp3.OkHttpClient
import org.oscim.android.MapView as VtmMapView
import org.oscim.core.BoundingBox
import org.oscim.core.MapPosition
import org.oscim.core.MercatorProjection
import org.oscim.core.Tile
import org.oscim.event.Event
import org.oscim.event.Gesture
import org.oscim.event.GestureListener
import org.oscim.event.MotionEvent as VtmMotionEvent
import android.graphics.Color
import org.oscim.core.GeoPoint as VtmGeoPoint
import org.oscim.layers.marker.ItemizedLayer
import org.oscim.layers.marker.MarkerItem
import org.oscim.layers.marker.MarkerSymbol
import org.oscim.android.canvas.AndroidBitmap
import org.oscim.layers.Layer
import org.oscim.layers.tile.bitmap.BitmapTileLayer
import org.oscim.layers.tile.buildings.BuildingLayer
import org.oscim.layers.tile.vector.VectorTileLayer
import org.oscim.layers.tile.vector.VectorTileLoader
import org.oscim.layers.tile.vector.labeling.LabelLayer
import org.oscim.map.Map as VtmMap
import org.oscim.renderer.MapRenderer
import org.oscim.theme.IRenderTheme
import org.oscim.theme.StreamRenderTheme
import org.oscim.theme.ThemeLoader
import org.oscim.tiling.source.OkHttpEngine
import org.oscim.tiling.source.bitmap.BitmapTileSource
import org.oscim.tiling.source.mapfile.MapFileTileSource
import org.oscim.tiling.source.mapfile.MultiMapFileTileSource
import org.oscim.utils.animation.Easing
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

/**
 * Mapsforge VTM backend:
 * - The street map is offline only: every downloaded map ([RegionMapStore], filesDir/vtm_maps)
 *   is drawn together with the TerraSync day/night styles, 3D BuildingLayer and the RTL-aware
 *   LabelLayer. Where nothing is downloaded only the background shows (the download card asks).
 * - ArcGIS satellite imagery, hillshade and contours stay online layers.
 * - Single-batch OpenGL VtmGpuPinLayer + VtmOverlayLayer (GPS, Routes, Ruler, Lasso, Tracks)
 */
class VtmBackend(
    private val context: Context,
    private val container: FrameLayout,
    private val getStyleMode: () -> MapStyleMode,
    private val isDarkTheme: () -> Boolean,
    private val getVisiblePins: () -> List<PinItem>,
    private val getSelectedPin: () -> PinItem?,
    private val getTracks: () -> Pair<List<TrackItem>, Set<String>>,
    private val getRouteOverlay: () -> RouteOverlay,
    private val getRulerPoints: () -> List<GeoPoint>,
    private val getGpsPose: () -> Triple<Double, Double, Float>?,
    private val isRulerMode: () -> Boolean,
    /** Ruler drawn as a closed shape (area tool). */
    private val isRulerAreaMode: () -> Boolean = { false },
    private val onPinTapped: (PinItem) -> Unit,
    private val onMapTapped: (Double, Double) -> Unit,
    private val onMapLongPressed: (Double, Double) -> Unit,
    private val onCameraChanged: (Double) -> Unit,
    /** Called once per touch when the user drags, pinches or rotates the map (ends GPS follow). */
    private val onUserMovedMap: () -> Unit = {},
    /** A category search result (restaurant, fuel, ...) was tapped on the map. */
    private val onPlaceMarkerTapped: (PlacesIndex.Place) -> Unit = {}
) : MapBackend {


    private var vtmMapView: VtmMapView? = null
    private val regionMaps = RegionMapStore.getInstance(context)
    private var httpFactory: OkHttpEngine.OkHttpFactory? = null
    private var satLayer: BitmapTileLayer? = null
    private var hillshadeLayer: BitmapTileLayer? = null
    private var contourLayer: VtmContourLayer? = null
    private var offlineVectorLayer: VectorTileLayer? = null
    private var buildingLayer: BuildingLayer? = null
    private var labelLayer: LabelLayer? = null
    // Smooth lines: tracks under the pins; route and ruler line above them (v3 order).
    private var trackLineLayer: VtmLineLayer? = null
    private var routeLineLayer: VtmLineLayer? = null
    private var routePillLayer: ItemizedLayer? = null
    private var lastTracks: List<TrackItem>? = null
    private var lastHidden: Set<String>? = null
    private var lastRouteKey: String? = null
    private var lastRuler: List<GeoPoint>? = null
    private var lastRulerSize = -1
    private var lastRulerClosed = false
    private var overlayLayer: VtmOverlayLayer? = null
    private var pinLayer: VtmGpuPinLayer? = null
    private var pinLabels: VtmPinLabelLayer? = null
    private var placeMarkers: VtmPlaceMarkerLayer? = null
    private var teamLayer: VtmTeamLayer? = null
    private var frameProbe: VtmFrameProbe? = null
    private var lastTeam: List<TeamMemberPosition> = emptyList()
    private val labelHandler = Handler(Looper.getMainLooper())
    private val labelRefresh = Runnable { refreshPinLabels() }
    private var activeOfflineMapPath: String? = null
    private var lastAppliedDarkTheme: Boolean? = null
    private var lastHillshadeKey: String? = null
    private var navPivotActive = false
    private var isResumed = false
    private var isDestroyed = false

    /** Route to draw: geometry as (lng, lat); [etaLabel] is shown on the route while previewing. */
    data class RouteOverlay(
        val geometry: List<Pair<Double, Double>>?,
        val colorHex: String,
        val walking: Boolean,
        val etaLabel: String?
    )

    private companion object {
        const val CAMERA_ANIM_MS = 450L
        const val ZOOM_ANIM_MS = 220L
        // Navigation keeps the car about 72% down the screen so more road ahead is visible.
        const val NAV_PIVOT_Y = 0.45f
        const val CAMERA_PREFS = "vtm_camera"
    }

    fun attach(initialLat: Double, initialLng: Double, initialZoom: Double) {
        if (vtmMapView != null) return
        val mv = VtmMapView(context)
        container.removeAllViews()
        container.addView(
            mv,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        vtmMapView = mv

        val clientBuilder = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .cache(okhttp3.Cache(File(context.cacheDir, "vtm_raster"), 100L * 1024L * 1024L))
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("User-Agent", RoutingEngine.userAgent.ifBlank { "TerraSync/3.23 (Android)" })
                    .build()
                chain.proceed(req)
            }
        val httpFactory = OkHttpEngine.OkHttpFactory(clientBuilder)
        this.httpFactory = httpFactory

        val satSource = BitmapTileSource.builder()
            .url("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile")
            .tilePath("/{Z}/{Y}/{X}")
            .zoomMin(1)
            .zoomMax(17)
            .httpFactory(httpFactory)
            .build()

        val vtmMap = mv.map()
        val density = context.resources.displayMetrics.density
        val sat = BitmapTileLayer(vtmMap, satSource)
        satLayer = sat

        // The downloaded maps go in at index 1 (setBaseMap), under these layers.
        vtmMap.layers().add(sat)
        val hill = BitmapTileLayer(vtmMap, VtmHillshadeTileSource(context, isDarkTheme))
        val contours = VtmContourLayer(context, vtmMap, density, isDarkTheme)
        hillshadeLayer = hill
        contourLayer = contours
        vtmMap.layers().add(hill)
        vtmMap.layers().add(contours)
        vtmMap.layers().add(contours.labelLayer)

        mountOfflineMapIfChanged()

        val trackLines = VtmLineLayer(vtmMap, density)
        val pins = VtmGpuPinLayer(context, vtmMap, density)
        val routeLines = VtmLineLayer(vtmMap, density)
        val labels = VtmPinLabelLayer(context, vtmMap, density, isDarkTheme)
        val places = VtmPlaceMarkerLayer(context, vtmMap, density, isDarkTheme)
        val overlays = VtmOverlayLayer(vtmMap, density)
        val team = VtmTeamLayer(context, vtmMap, density, isDarkTheme)
        val routePill = ItemizedLayer(
            vtmMap,
            MarkerSymbol(AndroidBitmap(android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)), MarkerSymbol.HotspotPlace.CENTER)
        )
        trackLineLayer = trackLines
        pinLayer = pins
        routeLineLayer = routeLines
        pinLabels = labels
        placeMarkers = places
        overlayLayer = overlays
        routePillLayer = routePill
        teamLayer = team
        vtmMap.layers().add(trackLines)
        vtmMap.layers().add(pins)
        vtmMap.layers().add(routeLines)
        vtmMap.layers().add(labels.layer)
        vtmMap.layers().add(places.layer)
        vtmMap.layers().add(team.layer)
        vtmMap.layers().add(routePill)
        vtmMap.layers().add(overlays)
        val probe = VtmFrameProbe(vtmMap)
        frameProbe = probe
        vtmMap.layers().add(probe)

        val touchSlopPx = 10f * density
        vtmMap.layers().add(object : Layer(vtmMap), GestureListener, VtmMap.InputListener {
            private var downX = 0f
            private var downY = 0f
            private var movedThisTouch = false

            // VTM's MapView fires input events with a null Event, so it must be nullable here.
            override fun onInputEvent(e: Event?, ev: VtmMotionEvent) {
                when (ev.action and 0xFF) {
                    VtmMotionEvent.ACTION_DOWN -> {
                        downX = ev.x
                        downY = ev.y
                        movedThisTouch = false
                    }
                    VtmMotionEvent.ACTION_MOVE -> {
                        if (movedThisTouch) return
                        val dx = ev.x - downX
                        val dy = ev.y - downY
                        if (ev.pointerCount > 1 || dx * dx + dy * dy > touchSlopPx * touchSlopPx) {
                            movedThisTouch = true
                            AppExecutors.postMain { if (!isDestroyed) onUserMovedMap() }
                        }
                    }
                }
            }

            override fun onGesture(g: Gesture, e: VtmMotionEvent): Boolean {
                if (g === Gesture.TAP) {
                    val geo = vtmMap.viewport().fromScreenPoint(e.x, e.y) ?: return false
                    if (isRulerMode()) {
                        AppExecutors.postMain {
                            if (!isDestroyed) onMapTapped(geo.latitude, geo.longitude)
                        }
                        return true
                    }
                    val mpp = getMetersPerPhysicalPixel() ?: return false
                    val hit = pinLayer?.hitTest(e.x, e.y, mpp)
                    if (hit != null) {
                        overlayLayer?.setTappedPoint(null, null)
                        AppExecutors.postMain {
                            if (!isDestroyed) onPinTapped(hit)
                        }
                        return true
                    }
                    val place = placeMarkers?.hitTest(e.x, e.y)
                    if (place != null) {
                        AppExecutors.postMain {
                            if (!isDestroyed) onPlaceMarkerTapped(place)
                        }
                        return true
                    }
                    // The tap marker is placed by selectCoordinateOnMap(), which skips navigation,
                    // lasso and full-screen taps; setting it here left a stray marker in those modes.
                    AppExecutors.postMain {
                        if (!isDestroyed) onMapTapped(geo.latitude, geo.longitude)
                    }
                    return true
                }
                if (g === Gesture.LONG_PRESS) {
                    val geo = vtmMap.viewport().fromScreenPoint(e.x, e.y) ?: return false
                    AppExecutors.postMain {
                        if (!isDestroyed) {
                            UiAnimations.hapticLongPress(container)
                            onMapLongPressed(geo.latitude, geo.longitude)
                        }
                    }
                    return true
                }
                return false
            }
        })

        vtmMap.events.bind(object : VtmMap.UpdateListener {
            /** Zoom last reported to the screen (scale bar, labels). */
            private var reportedScale = Double.NaN

            override fun onMapEvent(e: Event, mapPosition: MapPosition) {
                // UPDATE_EVENT fires on every redraw (each GPS tick, each pin change); only react
                // when the camera actually moved. A camera set before the map had its size (the
                // saved camera at start) moves it without a POSITION_EVENT: the first redraw at a
                // new zoom counts as a move too, so the scale bar is right from the start.
                if (isDestroyed) return
                val moved = e === VtmMap.POSITION_EVENT ||
                    (e === VtmMap.UPDATE_EVENT && mapPosition.scale != reportedScale)
                if (!moved) return
                reportedScale = mapPosition.scale
                pinLayer?.onBearingChanged(mapPosition.bearing)
                pinLayer?.onZoomChanged(mapPosition.scale, mapPosition.latitude)
                pinLabels?.onCameraMoved(mapPosition.scale)
                schedulePinLabels()
                contourLayer?.scheduleUpdate(
                    mapPosition,
                    DevicePrefs.isContoursEnabled(context),
                    getStyleMode() == MapStyleMode.VECTOR
                )
                AppExecutors.postMain {
                    if (!isDestroyed) onCameraChanged(mapPosition.bearing.toDouble())
                }
            }
        })

        val saved = loadSavedCamera()
        if (saved != null) {
            setCamera(saved.first, saved.second, saved.third, animate = false)
        } else {
            setCamera(initialLat, initialLng, initialZoom, animate = false)
        }
        loadMapStyle()
        renderMapData()
    }

    private fun loadSavedCamera(): Triple<Double, Double, Double>? {
        val p = context.getSharedPreferences(CAMERA_PREFS, Context.MODE_PRIVATE)
        if (!p.contains("lat")) return null
        val lat = p.getFloat("lat", Float.NaN).toDouble()
        val lng = p.getFloat("lng", Float.NaN).toDouble()
        val zoom = p.getFloat("zoom", Float.NaN).toDouble()
        if (!lat.isFinite() || !lng.isFinite() || !zoom.isFinite()) return null
        if (lat !in -85.0..85.0 || lng !in -180.0..180.0) return null
        return Triple(lat, lng, zoom.coerceIn(3.0, 19.0))
    }

    private fun saveCamera() {
        val pos = vtmMapView?.map()?.mapPosition ?: return
        if (!pos.latitude.isFinite() || !pos.longitude.isFinite() || pos.scale <= 0.0) return
        context.getSharedPreferences(CAMERA_PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("lat", pos.latitude.toFloat())
            .putFloat("lng", pos.longitude.toFloat())
            .putFloat("zoom", getZoom().toFloat())
            .apply()
    }

    private fun loadThemeAsset(assetPath: String): IRenderTheme? = runCatching {
        context.assets.open(assetPath).use { stream -> ThemeLoader.load(StreamRenderTheme("", stream)) }
    }.getOrNull()

    /** Themes are set per layer: Map.setTheme() only reaches the first vector layer. */
    private fun applyVectorTheme(vtmMap: VtmMap, dark: Boolean) {
        if (lastAppliedDarkTheme == dark) return
        val layer = offlineVectorLayer ?: return
        val theme = loadThemeAsset(if (dark) "vtm_themes/terrasync_night.xml" else "vtm_themes/terrasync_day.xml") ?: return
        lastAppliedDarkTheme = dark
        layer.setTheme(theme)
        MapRenderer.setBackgroundColor(theme.mapBackground)
        vtmMap.clearMap()
    }

    private var backgroundDark: Boolean? = null

    /** No map downloaded here: show the style's background colour, as the map would. */
    private fun applyBackgroundOnly(vtmMap: VtmMap, dark: Boolean) {
        if (backgroundDark == dark) return
        val theme = loadThemeAsset(if (dark) "vtm_themes/terrasync_night.xml" else "vtm_themes/terrasync_day.xml") ?: return
        backgroundDark = dark
        MapRenderer.setBackgroundColor(theme.mapBackground)
        vtmMap.updateMap(true)
    }

    override fun onResume() {
        if (isDestroyed || isResumed) return
        isResumed = true
        pinLayer?.onGlResume()
        runCatching { vtmMapView?.onResume() }
    }

    override fun onPause() {
        if (isDestroyed || !isResumed) return
        if (!navPivotActive) runCatching { saveCamera() }
        isResumed = false
        runCatching { vtmMapView?.onPause() }
    }

    override fun onDestroy() {
        if (isDestroyed) return
        isDestroyed = true
        labelHandler.removeCallbacks(labelRefresh)
        if (isResumed) {
            isResumed = false
            runCatching { vtmMapView?.onPause() }
        }
        runCatching { vtmMapView?.onDestroy() }
        vtmMapView = null
        contourLayer?.destroy()
        contourLayer = null
        hillshadeLayer = null
        satLayer = null
        offlineVectorLayer = null
        buildingLayer = null
        labelLayer = null
        trackLineLayer = null
        routeLineLayer = null
        routePillLayer = null
        teamLayer = null
        overlayLayer = null
        frameProbe = null
        pinLayer = null
        pinLabels = null
        placeMarkers = null
    }

    override fun loadMapStyle() {
        val vtmMap = vtmMapView?.map() ?: return
        mountOfflineMapIfChanged()
        val isSat = getStyleMode() == MapStyleMode.SATELLITE
        val dark = isDarkTheme()
        val hasOfflineVec = offlineVectorLayer != null

        val buildings3d = DevicePrefs.is3dBuildingsEnabled(context)
        if (hasOfflineVec) {
            applyVectorTheme(vtmMap, dark)
            offlineVectorLayer?.isEnabled = !isSat
            labelLayer?.isEnabled = !isSat
            buildingLayer?.isEnabled = !isSat && buildings3d
        } else {
            applyBackgroundOnly(vtmMap, dark)
        }
        satLayer?.isEnabled = isSat
        val showHill = !isSat && DevicePrefs.isHillshadeEnabled(context)
        val showContours = !isSat && DevicePrefs.isContoursEnabled(context)
        // Hillshade colours are baked into cached tiles, so a theme or strength change needs a fresh layer.
        val hillKey = "$dark|${DevicePrefs.getHillshadeIntensity(context).id}"
        if (lastHillshadeKey != null && lastHillshadeKey != hillKey) rebuildHillshadeLayer(vtmMap)
        lastHillshadeKey = hillKey
        hillshadeLayer?.isEnabled = showHill
        contourLayer?.isEnabled = showContours
        contourLayer?.labelLayer?.isEnabled = showContours
        if (showContours) contourLayer?.scheduleUpdate(vtmMap.mapPosition, true, true) else contourLayer?.clear()
        vtmMap.mapPosition.let { pinLayer?.onZoomChanged(it.scale, it.latitude) }
        schedulePinLabels()
        if (lastTeam.isNotEmpty()) teamLayer?.update(lastTeam)
        vtmMap.updateMap(true)
    }

    private fun rebuildHillshadeLayer(vtmMap: VtmMap) {
        val old = hillshadeLayer ?: return
        val layers = vtmMap.layers()
        val idx = layers.indexOf(old)
        if (idx < 0) return
        runCatching {
            val fresh = BitmapTileLayer(vtmMap, VtmHillshadeTileSource(context, isDarkTheme))
            layers.remove(old)
            layers.add(idx, fresh)
            hillshadeLayer = fresh
        }
    }

    override fun renderMapData() {
        pinLayer?.setPins(getVisiblePins())
        pinLayer?.setSelectedPin(getSelectedPin())
        syncOverlays()
        schedulePinLabels()
    }

    /** Pin names are re-chosen once the camera has settled (debounced). */
    private fun schedulePinLabels() {
        labelHandler.removeCallbacks(labelRefresh)
        labelHandler.postDelayed(labelRefresh, 180L)
    }

    private fun refreshPinLabels() {
        if (isDestroyed) return
        placeMarkers?.let { pm -> if (pm.isShowing) runCatching { pm.update() } }
        val labels = pinLabels ?: return
        runCatching {
            labels.update(
                pinLayer,
                DevicePrefs.isShowBookmarkTitles(context),
                getSelectedPin()?.id
            )
        }
    }

    override fun setSelectedCoordinate(lat: Double?, lng: Double?) {
        overlayLayer?.setTappedPoint(lat, lng)
    }

    override fun toScreenPoint(lat: Double, lng: Double): Pair<Float, Float>? {
        val m = vtmMapView?.map() ?: return null
        val out = org.oscim.core.Point()
        m.viewport().toScreenPoint(lat, lng, out)
        return (out.x.toFloat() + container.width * 0.5f) to (out.y.toFloat() + container.height * 0.5f)
    }

    override fun getBearing(): Double = vtmMapView?.map()?.mapPosition?.bearing?.toDouble() ?: 0.0

    override fun syncOverlays() {
        syncOverlays(false)
    }

    fun syncOverlays(followNavGps: Boolean) {
        val ov = overlayLayer ?: return
        // syncOverlays runs on every GPS animation frame: only rebuild lines when their data changed.
        val (tracks, hidden) = getTracks()
        if (tracks !== lastTracks || hidden != lastHidden) {
            lastTracks = tracks
            lastHidden = hidden
            trackLineLayer?.setLines(buildTrackLines(tracks, hidden))
        }
        val ruler = getRulerPoints()
        val route = getRouteOverlay()
        val routeKey = route.geometry?.let { g ->
            "${System.identityHashCode(g)}|${g.size}|${route.colorHex}|${route.walking}|${route.etaLabel}"
        }
        val rulerClosed = isRulerAreaMode() && ruler.size >= 3
        if (routeKey != lastRouteKey || ruler !== lastRuler || ruler.size != lastRulerSize || rulerClosed != lastRulerClosed) {
            lastRouteKey = routeKey
            lastRuler = ruler
            lastRulerSize = ruler.size
            lastRulerClosed = rulerClosed
            routeLineLayer?.setLines(buildRouteLines(route, ruler, rulerClosed))
            updateRoutePill(route)
        }
        ov.setRuler(ruler)
        getGpsPose()?.let { (lat, lng, bearing) ->
            ov.setGpsPose(lat, lng, bearing)
            if (followNavGps) setNavigationCamera(lat, lng, bearing, 42f, 17.2)
        }
        pinLayer?.setSelectedPin(getSelectedPin())
    }

    private fun buildTrackLines(tracks: List<TrackItem>, hidden: Set<String>): List<VtmLineLayer.Line> {
        val style = VtmLineLayer.Style(Color.parseColor("#06B6D4"), 3.6f)
        val out = ArrayList<VtmLineLayer.Line>()
        for (tr in tracks) {
            if (tr.layerId in hidden) continue
            val pts = ArrayList<Pair<Double, Double>>()
            val raw = tr.coords
            var start = 0
            val len = raw.length
            while (start < len) {
                val semi = raw.indexOf(';', start).let { if (it < 0) len else it }
                val comma = raw.indexOf(',', start)
                if (comma in (start + 1) until semi) {
                    val comma2 = raw.indexOf(',', comma + 1).let { if (it < 0 || it > semi) semi else it }
                    val lng = raw.substring(start, comma).trim().toDoubleOrNull()
                    val lat = raw.substring(comma + 1, comma2).trim().toDoubleOrNull()
                    if (lng != null && lat != null && lat.isFinite() && lng.isFinite()) pts.add(lat to lng)
                }
                start = semi + 1
            }
            if (pts.size >= 2) out.add(VtmLineLayer.Line(pts, style))
        }
        return out
    }

    /** v3 styles: car/bike solid 6.2 dp on a 9.5 dp white casing; walking dashed 4.8 dp on 7.2 dp. */
    private fun buildRouteLines(route: RouteOverlay, ruler: List<GeoPoint>, rulerClosed: Boolean): List<VtmLineLayer.Line> {
        val out = ArrayList<VtmLineLayer.Line>(2)
        val g = route.geometry
        if (g != null && g.size >= 2) {
            val color = runCatching { Color.parseColor(route.colorHex) }.getOrDefault(Color.parseColor("#1E88E5"))
            val style = if (route.walking) {
                VtmLineLayer.Style(color, 4.8f, Color.WHITE, 7.2f, dashDp = 11.5f, gapDp = 8.6f)
            } else {
                VtmLineLayer.Style(color, 6.2f, Color.WHITE, 9.5f)
            }
            out.add(VtmLineLayer.Line(g.map { it.second to it.first }, style))
        }
        if (ruler.size >= 2) {
            val pts = ruler.map { it.lat to it.lng }
            out.add(VtmLineLayer.Line(if (rulerClosed) pts + pts[0] else pts, VtmLineLayer.Style(Color.parseColor("#F0651F"), 3.8f)))
        }
        return out
    }

    /** ETA pill at the route's halfway point (by distance), as in v3's route preview. */
    private fun updateRoutePill(route: RouteOverlay) {
        val layer = routePillLayer ?: return
        layer.removeAllItems()
        val g = route.geometry
        val label = route.etaLabel
        if (g != null && g.size >= 2 && !label.isNullOrBlank()) {
            val segLen = DoubleArray(g.size - 1)
            var total = 0.0
            for (i in 0 until g.size - 1) {
                segLen[i] = RoutingEngine.haversineMeters(g[i].second, g[i].first, g[i + 1].second, g[i + 1].first)
                total += segLen[i]
            }
            var target = total / 2.0
            var idx = 0
            while (idx < segLen.size - 1 && target > segLen[idx]) {
                target -= segLen[idx]
                idx++
            }
            val f = if (segLen[idx] > 0.0) (target / segLen[idx]).coerceIn(0.0, 1.0) else 0.0
            val lng = g[idx].first + (g[idx + 1].first - g[idx].first) * f
            val lat = g[idx].second + (g[idx + 1].second - g[idx].second) * f
            runCatching {
                val bmp = MapBitmaps.createRoutePill(context, label, route.colorHex)
                val item = MarkerItem("route-pill", label, "", VtmGeoPoint(lat, lng))
                item.setMarker(MarkerSymbol(AndroidBitmap(bmp), MarkerSymbol.HotspotPlace.CENTER, true))
                layer.addItem(item)
            }
        }
        vtmMapView?.map()?.updateMap(true)
    }

    override fun setTeamPositions(positions: List<TeamMemberPosition>) {
        if (!AppExecutors.isMainThread()) {
            AppExecutors.postMain { setTeamPositions(positions) }
            return
        }
        if (isDestroyed) return
        lastTeam = positions
        teamLayer?.update(positions)
    }

    override fun setNavigationCamera(lat: Double, lng: Double, bearing: Float, tilt: Float, zoom: Double) {
        animateNavigationCamera(lat, lng, bearing, tilt, zoom, 0L)
    }

    /**
     * [bearing] is a compass heading (0 = north, clockwise). VTM rotates the map the opposite way,
     * so heading-up means map bearing = -heading. The rotation is wrapped to the short way round
     * because VTM's animator interpolates the raw difference.
     */
    override fun animateNavigationCamera(
        lat: Double, lng: Double, bearing: Float, tilt: Float, zoom: Double, durationMs: Long
    ) {
        if (!AppExecutors.isMainThread()) {
            AppExecutors.postMain { if (!isDestroyed) animateNavigationCamera(lat, lng, bearing, tilt, zoom, durationMs) }
            return
        }
        val m = vtmMapView?.map() ?: return
        if (!navPivotActive) {
            m.viewport().setMapViewCenter(0f, NAV_PIVOT_Y)
            navPivotActive = true
        }
        val pos = m.mapPosition
        val current = pos.bearing
        var delta = (-bearing - current) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        pos.setPosition(lat, lng)
        pos.setScale(2.0.pow(zoom.coerceIn(2.0, 20.0)))
        pos.bearing = current + delta
        pos.tilt = tilt.coerceIn(0f, 55f)
        if (durationMs <= 0L || !isResumed) {
            m.setMapPosition(pos)
            m.updateMap(true)
        } else {
            m.animator().animateTo(durationMs, pos)
        }
    }

    override fun invalidatePinStyle() {
        pinLayer?.invalidatePinStyle()
    }

    override fun reloadOfflineMap() {
        loadMapStyle()
    }

    private var activeOfflineMapKey: String? = null

    /** Draws every downloaded map together; remounts when one is added, updated or deleted. */
    private fun mountOfflineMapIfChanged() {
        val vtmMap = vtmMapView?.map() ?: return
        val files = regionMaps.installedFiles().filter { it.isFile && it.length() > 1024L }
        // Built-in world overview (land and sea), drawn up to zoom WORLD_MAX_ZOOM.
        val world = regionMaps.worldMapFile()?.takeIf { it.isFile && it.length() > 1024L }
        if (files.isEmpty() && world == null) {
            if (offlineVectorLayer != null) {
                val layers = vtmMap.layers()
                buildingLayer?.let { layers.remove(it) }
                labelLayer?.let { layers.remove(it) }
                offlineVectorLayer?.let { layers.remove(it) }
                offlineVectorLayer = null
                buildingLayer = null
                labelLayer = null
                activeOfflineMapPath = null
                activeOfflineMapKey = null
                backgroundDark = null
                vtmMap.clearMap()
            }
            return
        }
        val lang = preferredMapLanguage()
        val key = files.joinToString("|") { it.absolutePath + ":" + it.length() + ":" + it.lastModified() } +
            ":" + (lang ?: "local") + ":" + (world?.absolutePath ?: "-")
        if (key == activeOfflineMapKey) return
        runCatching {
            val layers = vtmMap.layers()
            buildingLayer?.let { layers.remove(it) }
            labelLayer?.let { layers.remove(it) }
            // setBaseMap() inserts a new layer at index 1 and never removes the previous one.
            offlineVectorLayer?.let { layers.remove(it) }
            val ts = MultiMapFileTileSource().apply {
                // Neighbouring regions overlap a little at their border: draw shared ways once.
                setDeduplicate(true)
                // The world overview (land and sea only) goes first so it lies under the
                // downloaded maps; it stops at WORLD_MAX_ZOOM, so closer in only downloaded maps show.
                if (world != null) {
                    add(MapFileTileSource().apply { setMapFile(world.absolutePath) }, 0, RegionMapStore.WORLD_MAX_ZOOM)
                }
                for (f in files) add(MapFileTileSource().apply { setMapFile(f.absolutePath) })
                if (lang != null) setPreferredLanguage(lang)
            }
            // Areas as triangles drawn in one pass instead of the stencil fill (two passes):
            // about twice as fast on the A16 when zoomed out (tested with the prepared map).
            VectorTileLoader.USE_MESH_POLY = true
            val vec = vtmMap.setBaseMap(ts)
            val bld = BuildingLayer(vtmMap, vec)
            val lbl = LabelLayer(vtmMap, vec)
            var at = trackLineLayer?.let { layers.indexOf(it) } ?: -1
            if (at < 0) at = layers.size
            layers.add(at, bld)
            layers.add(at + 1, lbl)
            offlineVectorLayer = vec
            buildingLayer = bld
            labelLayer = lbl
            activeOfflineMapPath = files.joinToString("|") { it.absolutePath }
            activeOfflineMapKey = key
            lastAppliedDarkTheme = null
        }
    }

    /** Label language for the offline map; null keeps each place's default (local) name. */
    private fun preferredMapLanguage(): String? = when (DevicePrefs.getMapLabelLanguage(context)) {
        MapLabelLanguage.ENGLISH -> "en"
        MapLabelLanguage.KURDISH -> "ku"
        MapLabelLanguage.ARABIC -> "ar"
        else -> null
    }

    // VTM's animator and viewport pivot must be used on the main thread; callers on other threads are re-posted.
    override fun setCamera(lat: Double, lng: Double, zoom: Double, animate: Boolean) {
        if (!AppExecutors.isMainThread()) {
            AppExecutors.postMain { if (!isDestroyed) setCamera(lat, lng, zoom, animate) }
            return
        }
        val m = vtmMapView?.map() ?: return
        val scale = 2.0.pow(zoom.coerceIn(2.0, 20.0))
        if (!animate || !isResumed) {
            m.setMapPosition(lat, lng, scale)
            m.updateMap(true)
            return
        }
        val pos = m.mapPosition
        pos.setPosition(lat, lng)
        pos.setScale(scale)
        m.animator().animateTo(CAMERA_ANIM_MS, pos, Easing.Type.SINE_INOUT)
    }

    override fun setCameraAboveInset(lat: Double, lng: Double, zoom: Double, bottomInsetPx: Int, animate: Boolean) {
        if (!AppExecutors.isMainThread()) {
            AppExecutors.postMain { if (!isDestroyed) setCameraAboveInset(lat, lng, zoom, bottomInsetPx, animate) }
            return
        }
        val m = vtmMapView?.map() ?: return
        val scale = 2.0.pow(zoom.coerceIn(2.0, 20.0))
        val pos = m.mapPosition
        // Move the camera target below the point by half the sheet height, along the screen's
        // "down" direction expressed in map coordinates (rotated by the current bearing).
        val shift = (bottomInsetPx.coerceAtLeast(0) * 0.5) / (Tile.SIZE.toDouble() * scale)
        val b = Math.toRadians(pos.bearing.toDouble())
        val x = MercatorProjection.longitudeToX(lng) + shift * sin(b)
        val y = MercatorProjection.latitudeToY(lat) + shift * cos(b)
        pos.x = x.coerceIn(0.0, 1.0)
        pos.y = y.coerceIn(0.0, 1.0)
        pos.setScale(scale)
        if (!animate || !isResumed) {
            m.setMapPosition(pos)
            m.updateMap(true)
        } else {
            m.animator().animateTo(CAMERA_ANIM_MS, pos, Easing.Type.SINE_INOUT)
        }
    }

    override fun setPlaceMarkers(places: List<PlacesIndex.Place>?, names: List<String>?) {
        if (!AppExecutors.isMainThread()) {
            AppExecutors.postMain { if (!isDestroyed) setPlaceMarkers(places, names) }
            return
        }
        placeMarkers?.setPlaces(places, names)
    }

    override fun fitBoundsAboveInset(minLat: Double, maxLat: Double, minLng: Double, maxLng: Double, bottomInsetPx: Int) {
        if (!AppExecutors.isMainThread()) {
            AppExecutors.postMain { if (!isDestroyed) fitBoundsAboveInset(minLat, maxLat, minLng, maxLng, bottomInsetPx) }
            return
        }
        val w = container.width.coerceAtLeast(300)
        val h = (container.height - bottomInsetPx).coerceAtLeast(240)
        val zoom = if (maxLat - minLat < 1e-5 && maxLng - minLng < 1e-5) {
            16.0
        } else {
            val pos = MapPosition()
            pos.setByBoundingBox(BoundingBox(minLat, minLng, maxLat, maxLng), (w * 0.8).toInt(), (h * 0.75).toInt())
            (ln(pos.scale) / ln(2.0)).coerceIn(5.0, 16.5)
        }
        setCameraAboveInset((minLat + maxLat) / 2.0, (minLng + maxLng) / 2.0, zoom, bottomInsetPx, animate = true)
    }

    override fun zoomToBounds(minLat: Double, maxLat: Double, minLng: Double, maxLng: Double) {
        if (!AppExecutors.isMainThread()) {
            AppExecutors.postMain { if (!isDestroyed) zoomToBounds(minLat, maxLat, minLng, maxLng) }
            return
        }
        val m = vtmMapView?.map() ?: return
        val w = container.width.coerceAtLeast(300)
        val h = container.height.coerceAtLeast(300)
        if (maxLat - minLat < 1e-5 && maxLng - minLng < 1e-5) {
            setCamera((minLat + maxLat) * 0.5, (minLng + maxLng) * 0.5, 16.5, animate = true)
            return
        }
        val pos = MapPosition()
        pos.setByBoundingBox(BoundingBox(minLat, minLng, maxLat, maxLng), (w * 0.82).toInt(), (h * 0.72).toInt())
        if (isResumed) {
            m.animator().animateTo(600L, pos, Easing.Type.SINE_INOUT)
        } else {
            m.setMapPosition(pos)
            m.updateMap(true)
        }
    }

    override fun fromScreenPoint(x: Float, y: Float): Pair<Double, Double>? {
        val geo = vtmMapView?.map()?.viewport()?.fromScreenPoint(x, y) ?: return null
        return geo.latitude to geo.longitude
    }

    override fun zoomBy(delta: Double) {
        if (!AppExecutors.isMainThread()) {
            AppExecutors.postMain { if (!isDestroyed) zoomBy(delta) }
            return
        }
        val m = vtmMapView?.map() ?: return
        if (isResumed) {
            // animateZoom compounds with a zoom already in progress, so fast repeated taps add up.
            m.animator().animateZoom(ZOOM_ANIM_MS, 2.0.pow(delta), 0f, 0f, Easing.Type.SINE_OUT)
            return
        }
        val pos = m.mapPosition
        val nextZoom = (getZoom() + delta).coerceIn(2.0, 20.0)
        pos.setScale(2.0.pow(nextZoom))
        m.setMapPosition(pos)
        m.updateMap(true)
    }

    override fun resetNorth() {
        if (!AppExecutors.isMainThread()) {
            AppExecutors.postMain { if (!isDestroyed) resetNorth() }
            return
        }
        val m = vtmMapView?.map() ?: return
        if (navPivotActive) {
            m.viewport().setMapViewCenter(0f, 0f)
            navPivotActive = false
        }
        val pos = m.mapPosition
        pos.bearing = 0f
        pos.tilt = 0f
        if (isResumed) {
            m.animator().animateTo(CAMERA_ANIM_MS, pos, Easing.Type.SINE_INOUT)
        } else {
            m.setMapPosition(pos)
            m.updateMap(true)
        }
    }

    override fun getCenterLatLng(): Pair<Double, Double>? {
        val pos = vtmMapView?.map()?.mapPosition ?: return null
        return pos.latitude to pos.longitude
    }

    override fun getZoom(): Double {
        val scale = vtmMapView?.map()?.mapPosition?.scale ?: return 11.0
        return if (scale > 0.0) ln(scale) / ln(2.0) else 11.0
    }

    override fun perfHost(): MapPerfHost = perfHostImpl

    private val perfHostImpl = object : MapPerfHost {
        override fun perfMoveTo(lat: Double, lng: Double, zoom: Double, bearing: Float, durationMs: Long) {
            val m = vtmMapView?.map() ?: return
            val pos = m.mapPosition
            pos.setPosition(lat, lng)
            pos.setZoom(zoom)
            pos.setBearing(bearing)
            pos.setTilt(0f)
            if (durationMs <= 0L) {
                m.animator().cancel()
                m.setMapPosition(pos)
            } else {
                m.animator().animateTo(durationMs, pos, org.oscim.utils.animation.Easing.Type.LINEAR)
            }
            m.updateMap(true)
        }

        override fun perfFitZoom(
            minLat: Double, minLng: Double, maxLat: Double, maxLng: Double, paddingFraction: Double
        ): Triple<Double, Double, Double>? {
            val mv = vtmMapView ?: return null
            val w = mv.width
            val h = mv.height
            if (w <= 0 || h <= 0) return null
            val pad = (1.0 - 2.0 * paddingFraction).coerceIn(0.2, 1.0)
            val pos = org.oscim.core.MapPosition()
            pos.setByBoundingBox(
                org.oscim.core.BoundingBox(minLat, minLng, maxLat, maxLng),
                (w * pad).toInt().coerceAtLeast(1),
                (h * pad).toInt().coerceAtLeast(1)
            )
            return Triple(pos.latitude, pos.longitude, pos.zoom.coerceIn(3.0, 18.0))
        }

        override fun perfStartFrames() {
            frameProbe?.start()
        }

        override fun perfStopFrames(): LongArray = frameProbe?.stop() ?: LongArray(0)

        override fun perfHitTest(x: Float, y: Float): Boolean {
            val mpp = getMetersPerPhysicalPixel() ?: return false
            return pinLayer?.hitTest(x, y, mpp) != null
        }

        override fun perfViewSize(): Pair<Int, Int> {
            val mv = vtmMapView ?: return 0 to 0
            return mv.width to mv.height
        }

        /** Layers a check switched off, by check, to switch back on afterwards. */
        private val hiddenForCheck = HashMap<String, List<Layer>>()

        private fun hideForCheck(key: String, layers: List<Layer?>) {
            if (hiddenForCheck.containsKey(key)) return
            val hidden = layers.filterNotNull().filter { it.isEnabled }
            hidden.forEach { it.isEnabled = false }
            hiddenForCheck[key] = hidden
            vtmMapView?.map()?.updateMap(true)
        }

        private fun showAfterCheck(key: String) {
            val hidden = hiddenForCheck.remove(key) ?: return
            hidden.forEach { it.isEnabled = true }
            vtmMapView?.map()?.updateMap(true)
        }

        override fun perfSetPinsVisible(on: Boolean) {
            if (on) showAfterCheck("pins") else hideForCheck("pins", listOf(pinLayer, pinLabels?.layer))
        }

        override fun perfSetMapVisible(on: Boolean) {
            if (on) {
                showAfterCheck("map")
            } else {
                hideForCheck(
                    "map",
                    listOf(
                        offlineVectorLayer, buildingLayer, labelLayer,
                        satLayer, hillshadeLayer, contourLayer, contourLayer?.labelLayer
                    )
                )
            }
        }

        override fun perfMapMode(): String = when {
            getStyleMode() == MapStyleMode.SATELLITE -> "Satellite"
            offlineVectorLayer != null && activeOfflineMapPath.isNullOrEmpty() -> "World overview only (no map downloaded)"
            offlineVectorLayer != null -> "Offline map"
            else -> "No map downloaded"
        }

        override fun perfCamera(): DoubleArray? {
            val pos = vtmMapView?.map()?.mapPosition ?: return null
            return doubleArrayOf(pos.latitude, pos.longitude, pos.zoom, pos.bearing.toDouble())
        }
    }

    override fun getMetersPerPhysicalPixel(): Double? {
        val pos = vtmMapView?.map()?.mapPosition ?: return null
        if (pos.scale <= 0.0) return null
        val worldPx = Tile.SIZE.toDouble() * pos.scale
        val mpp = (40075016.68557849 * cos(Math.toRadians(pos.latitude))) / worldPx
        return if (mpp.isFinite() && mpp > 0.0) mpp else null
    }
}
