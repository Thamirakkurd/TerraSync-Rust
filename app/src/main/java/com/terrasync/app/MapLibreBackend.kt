package com.terrasync.app

import android.graphics.PointF
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView

/**
 * Thin MapBackend wrapper around the existing MapLibre MapView + MapLayerRenderer.
 */
class MapLibreBackend(
    private val mapView: MapView,
    private val renderer: MapLayerRenderer,
    private val density: Float
) : MapBackend {
    override val engine: MapEngine = MapEngine.MAPLIBRE

    override fun loadMapStyle() = renderer.loadMapStyle()
    override fun renderMapData() = renderer.renderMapData()

    override fun setCamera(lat: Double, lng: Double, zoom: Double, animate: Boolean) {
        val m = renderer.map ?: return
        val update = CameraUpdateFactory.newLatLngZoom(LatLng(lat, lng), zoom)
        if (animate) m.animateCamera(update, 350) else m.moveCamera(update)
    }

    override fun zoomBy(delta: Double) {
        val m = renderer.map ?: return
        val target = (m.cameraPosition.zoom + delta).coerceIn(3.0, 20.0)
        m.animateCamera(CameraUpdateFactory.zoomTo(target), 250)
    }

    override fun resetNorth() {
        val m = renderer.map ?: return
        val reset = CameraPosition.Builder(m.cameraPosition)
            .bearing(0.0)
            .tilt(0.0)
            .build()
        m.animateCamera(CameraUpdateFactory.newCameraPosition(reset), 280)
    }

    override fun getCenterLatLng(): Pair<Double, Double>? {
        val t = renderer.map?.cameraPosition?.target ?: return null
        return t.latitude to t.longitude
    }

    override fun getZoom(): Double = renderer.map?.cameraPosition?.zoom ?: 11.0

    override fun getMetersPerPhysicalPixel(): Double? {
        val m = renderer.map ?: return null
        val center = m.cameraPosition.target ?: return null
        if (mapView.width > 0 && mapView.height > 0) {
            val midX = mapView.width * 0.5f
            val midY = mapView.height * 0.5f
            val halfSpan = (55f * density).coerceAtMost(mapView.width * 0.25f)
            val left = m.projection.fromScreenLocation(PointF(midX - halfSpan, midY))
            val right = m.projection.fromScreenLocation(PointF(midX + halfSpan, midY))
            val spanM = RoutingEngine.haversineMeters(left.latitude, left.longitude, right.latitude, right.longitude)
            if (spanM > 0.0 && spanM.isFinite()) return spanM / (halfSpan * 2.0)
        }
        val fallback = m.projection.getMetersPerPixelAtLatitude(center.latitude) / density
        return if (fallback.isFinite() && fallback > 0.0) fallback else null
    }
}
