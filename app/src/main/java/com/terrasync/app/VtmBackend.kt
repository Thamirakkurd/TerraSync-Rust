package com.terrasync.app

import android.content.Context
import android.view.ViewGroup
import android.widget.FrameLayout
import okhttp3.OkHttpClient
import org.oscim.android.MapView as VtmMapView
import org.oscim.core.BoundingBox
import org.oscim.core.MapPosition
import org.oscim.core.Tile
import org.oscim.event.Event
import org.oscim.event.Gesture
import org.oscim.event.GestureListener
import org.oscim.event.MotionEvent as VtmMotionEvent
import org.oscim.layers.Layer
import org.oscim.layers.tile.bitmap.BitmapTileLayer
import org.oscim.map.Map as VtmMap
import org.oscim.tiling.source.OkHttpEngine
import org.oscim.tiling.source.bitmap.BitmapTileSource
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow

/**
 * Phase 3A Mapsforge VTM backend:
 * - OSM & ArcGIS Satellite base layers
 * - Single-batch 120 FPS OpenGL VtmGpuPinLayer (3-step zoom sizing, status colors, selection halo)
 * - VtmOverlayLayer (KML tracks, routes, ruler line + waypoints, live GPS arrow)
 * - Tap hit-testing, Ruler tap, Long-press add-pin, Lasso screen->geo projection, and zoomToBounds
 */
class VtmBackend(
    private val context: Context,
    private val container: FrameLayout,
    private val getStyleMode: () -> MapStyleMode,
    private val getVisiblePins: () -> List<PinItem>,
    private val getSelectedPin: () -> PinItem?,
    private val getTracks: () -> Pair<List<TrackItem>, Set<String>>,
    private val getRouteOverlay: () -> Pair<List<Pair<Double, Double>>?, String>,
    private val getRulerPoints: () -> List<GeoPoint>,
    private val getGpsPose: () -> Triple<Double, Double, Float>?,
    private val isRulerMode: () -> Boolean,
    private val onPinTapped: (PinItem) -> Unit,
    private val onMapTapped: (Double, Double) -> Unit,
    private val onMapLongPressed: (Double, Double) -> Unit,
    private val onCameraChanged: (Double) -> Unit
) : MapBackend {

    override val engine: MapEngine = MapEngine.VTM

    private var vtmMapView: VtmMapView? = null
    private var osmLayer: BitmapTileLayer? = null
    private var satLayer: BitmapTileLayer? = null
    private var overlayLayer: VtmOverlayLayer? = null
    private var pinLayer: VtmGpuPinLayer? = null
    private var isResumed = false
    private var isDestroyed = false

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
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header("User-Agent", RoutingEngine.userAgent.ifBlank { "TerraSync/3.23 (Android)" })
                    .build()
                chain.proceed(req)
            }
        val httpFactory = OkHttpEngine.OkHttpFactory(clientBuilder)

        val osmSource = BitmapTileSource.builder()
            .url("https://tile.openstreetmap.org")
            .tilePath("/{Z}/{X}/{Y}.png")
            .zoomMin(1)
            .zoomMax(19)
            .httpFactory(httpFactory)
            .build()

        val satSource = BitmapTileSource.builder()
            .url("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile")
            .tilePath("/{Z}/{Y}/{X}")
            .zoomMin(1)
            .zoomMax(17)
            .httpFactory(httpFactory)
            .build()

        val vtmMap = mv.map()
        val density = context.resources.displayMetrics.density
        val osm = BitmapTileLayer(vtmMap, osmSource)
        val sat = BitmapTileLayer(vtmMap, satSource)
        val overlays = VtmOverlayLayer(vtmMap, density)
        val pins = VtmGpuPinLayer(vtmMap, density)
        osmLayer = osm
        satLayer = sat
        overlayLayer = overlays
        pinLayer = pins

        vtmMap.layers().add(osm)
        vtmMap.layers().add(sat)
        vtmMap.layers().add(overlays)
        vtmMap.layers().add(pins)

        vtmMap.layers().add(object : Layer(vtmMap), GestureListener {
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
                        AppExecutors.postMain {
                            if (!isDestroyed) onPinTapped(hit)
                        }
                        return true
                    }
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
            override fun onMapEvent(e: Event, mapPosition: MapPosition) {
                if (isDestroyed) return
                AppExecutors.postMain {
                    if (!isDestroyed) onCameraChanged(mapPosition.bearing.toDouble())
                }
            }
        })

        setCamera(initialLat, initialLng, initialZoom, animate = false)
        loadMapStyle()
        renderMapData()
    }

    override fun onResume() {
        if (isDestroyed || isResumed) return
        isResumed = true
        runCatching { vtmMapView?.onResume() }
    }

    override fun onPause() {
        if (isDestroyed || !isResumed) return
        isResumed = false
        runCatching { vtmMapView?.onPause() }
    }

    override fun onDestroy() {
        if (isDestroyed) return
        isDestroyed = true
        if (isResumed) {
            isResumed = false
            runCatching { vtmMapView?.onPause() }
        }
        runCatching { vtmMapView?.onDestroy() }
        vtmMapView = null
        osmLayer = null
        satLayer = null
        overlayLayer = null
        pinLayer = null
    }

    override fun loadMapStyle() {
        val isSat = getStyleMode() == MapStyleMode.SATELLITE
        osmLayer?.isEnabled = !isSat
        satLayer?.isEnabled = isSat
        vtmMapView?.map()?.updateMap(true)
    }

    override fun renderMapData() {
        pinLayer?.setPins(getVisiblePins())
        pinLayer?.setSelectedPin(getSelectedPin())
        syncOverlays()
    }

    fun syncOverlays() {
        val ov = overlayLayer ?: return
        val (tracks, hidden) = getTracks()
        ov.setTracks(tracks, hidden)
        val (routeGeom, routeHex) = getRouteOverlay()
        ov.setRoute(routeGeom, routeHex)
        ov.setRuler(getRulerPoints())
        getGpsPose()?.let { (lat, lng, bearing) ->
            ov.setGpsPose(lat, lng, bearing)
        }
        pinLayer?.setSelectedPin(getSelectedPin())
    }

    override fun setCamera(lat: Double, lng: Double, zoom: Double, animate: Boolean) {
        val m = vtmMapView?.map() ?: return
        val scale = 2.0.pow(zoom.coerceIn(2.0, 20.0))
        m.setMapPosition(lat, lng, scale)
        m.updateMap(true)
    }

    override fun zoomToBounds(minLat: Double, maxLat: Double, minLng: Double, maxLng: Double) {
        val m = vtmMapView?.map() ?: return
        val w = container.width.coerceAtLeast(300)
        val h = container.height.coerceAtLeast(300)
        if (maxLat - minLat < 1e-5 && maxLng - minLng < 1e-5) {
            setCamera((minLat + maxLat) * 0.5, (minLng + maxLng) * 0.5, 16.5, animate = true)
            return
        }
        val pos = MapPosition()
        pos.setByBoundingBox(BoundingBox(minLat, minLng, maxLat, maxLng), (w * 0.82).toInt(), (h * 0.72).toInt())
        m.setMapPosition(pos)
        m.updateMap(true)
    }

    override fun fromScreenPoint(x: Float, y: Float): Pair<Double, Double>? {
        val geo = vtmMapView?.map()?.viewport()?.fromScreenPoint(x, y) ?: return null
        return geo.latitude to geo.longitude
    }

    override fun zoomBy(delta: Double) {
        val m = vtmMapView?.map() ?: return
        val pos = m.mapPosition
        val nextZoom = (getZoom() + delta).coerceIn(2.0, 20.0)
        pos.scale = 2.0.pow(nextZoom)
        m.setMapPosition(pos)
        m.updateMap(true)
    }

    override fun resetNorth() {
        val m = vtmMapView?.map() ?: return
        val pos = m.mapPosition
        pos.bearing = 0f
        pos.tilt = 0f
        m.setMapPosition(pos)
        m.updateMap(true)
    }

    override fun getCenterLatLng(): Pair<Double, Double>? {
        val pos = vtmMapView?.map()?.mapPosition ?: return null
        return pos.latitude to pos.longitude
    }

    override fun getZoom(): Double {
        val scale = vtmMapView?.map()?.mapPosition?.scale ?: return 11.0
        return if (scale > 0.0) ln(scale) / ln(2.0) else 11.0
    }

    override fun getMetersPerPhysicalPixel(): Double? {
        val pos = vtmMapView?.map()?.mapPosition ?: return null
        if (pos.scale <= 0.0) return null
        val worldPx = Tile.SIZE.toDouble() * pos.scale
        val mpp = (40075016.68557849 * cos(Math.toRadians(pos.latitude))) / worldPx
        return if (mpp.isFinite() && mpp > 0.0) mpp else null
    }
}
