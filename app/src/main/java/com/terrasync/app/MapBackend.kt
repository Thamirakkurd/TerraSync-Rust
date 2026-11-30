package com.terrasync.app

/**
 * Engine-agnostic map backend contract enabling MapLibre GL and Mapsforge VTM
 * to coexist cleanly during the staged VTM migration.
 */
interface MapBackend {
    val engine: MapEngine
    fun onStart() {}
    fun onResume() {}
    fun onPause() {}
    fun onStop() {}
    fun onLowMemory() {}
    fun onDestroy() {}
    fun loadMapStyle()
    fun renderMapData()
    fun setCamera(lat: Double, lng: Double, zoom: Double, animate: Boolean = false)
    fun setNavigationCamera(lat: Double, lng: Double, bearing: Float, tilt: Float, zoom: Double) {}
    fun invalidatePinStyle() {}
    fun reloadOfflineMap() {}
    fun zoomToBounds(minLat: Double, maxLat: Double, minLng: Double, maxLng: Double) {}
    fun fromScreenPoint(x: Float, y: Float): Pair<Double, Double>? = null
    fun zoomBy(delta: Double)
    fun resetNorth()
    fun getCenterLatLng(): Pair<Double, Double>?
    fun getZoom(): Double
    fun getMetersPerPhysicalPixel(): Double?
}
