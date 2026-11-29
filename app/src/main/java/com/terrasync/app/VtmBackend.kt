package com.terrasync.app

import android.content.Context
import android.view.ViewGroup
import android.widget.FrameLayout
import okhttp3.OkHttpClient
import org.oscim.android.MapView as VtmMapView
import org.oscim.core.MapPosition
import org.oscim.core.Tile
import org.oscim.event.Event
import org.oscim.layers.tile.bitmap.BitmapTileLayer
import org.oscim.map.Map as VtmMap
import org.oscim.tiling.source.OkHttpEngine
import org.oscim.tiling.source.bitmap.BitmapTileSource
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow

/**
 * Phase 1 Mapsforge VTM backend shell:
 * - Hosts VTM MapView inside vtmMapContainer when MapEngine.VTM is selected
 * - Provides OSM & ArcGIS Satellite base layers, camera/zoom/compass controls, and accurate scale bar metrics
 * - Phase 2 will attach the 120 FPS single-batch GPU pin layer and tap hit-testing
 */
class VtmBackend(
    private val context: Context,
    private val container: FrameLayout,
    private val getStyleMode: () -> MapStyleMode,
    private val onCameraChanged: (Double) -> Unit
) : MapBackend {

    override val engine: MapEngine = MapEngine.VTM

    private var vtmMapView: VtmMapView? = null
    private var osmLayer: BitmapTileLayer? = null
    private var satLayer: BitmapTileLayer? = null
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
            .url("https://a.tile.openstreetmap.org")
            .tilePath("/{z}/{x}/{y}.png")
            .zoomMin(1)
            .zoomMax(19)
            .httpFactory(httpFactory)
            .build()

        val satSource = BitmapTileSource.builder()
            .url("https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile")
            .tilePath("/{z}/{y}/{x}")
            .zoomMin(1)
            .zoomMax(17)
            .httpFactory(httpFactory)
            .build()

        val vtmMap = mv.map()
        val osm = BitmapTileLayer(vtmMap, osmSource)
        val sat = BitmapTileLayer(vtmMap, satSource)
        osmLayer = osm
        satLayer = sat
        vtmMap.layers().add(osm)
        vtmMap.layers().add(sat)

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
    }

    override fun loadMapStyle() {
        val isSat = getStyleMode() == MapStyleMode.SATELLITE
        osmLayer?.isEnabled = !isSat
        satLayer?.isEnabled = isSat
        vtmMapView?.map()?.updateMap(true)
    }

    override fun renderMapData() {
        vtmMapView?.map()?.updateMap(false)
    }

    override fun setCamera(lat: Double, lng: Double, zoom: Double, animate: Boolean) {
        val m = vtmMapView?.map() ?: return
        val scale = 2.0.pow(zoom.coerceIn(2.0, 20.0))
        m.setMapPosition(lat, lng, scale)
        m.updateMap(true)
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
