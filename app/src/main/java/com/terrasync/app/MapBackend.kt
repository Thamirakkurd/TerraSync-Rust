package com.terrasync.app

interface MapBackend {
    fun onStart() {}
    fun onResume() {}
    fun onPause() {}
    fun onStop() {}
    fun onLowMemory() {}
    fun onDestroy() {}
    fun loadMapStyle()
    fun renderMapData()
    fun syncOverlays() {}
    fun setSelectedCoordinate(lat: Double?, lng: Double?) {}
    fun setCamera(lat: Double, lng: Double, zoom: Double, animate: Boolean = false)
    fun setNavigationCamera(lat: Double, lng: Double, bearing: Float, tilt: Float, zoom: Double) {}
    fun invalidatePinStyle() {}
    fun reloadOfflineMap() {}
    fun zoomToBounds(minLat: Double, maxLat: Double, minLng: Double, maxLng: Double) {}
    fun fromScreenPoint(x: Float, y: Float): Pair<Double, Double>? = null
    fun toScreenPoint(lat: Double, lng: Double): Pair<Float, Float>? = null
    fun zoomBy(delta: Double)
    fun resetNorth()
    fun getCenterLatLng(): Pair<Double, Double>?
    fun getZoom(): Double
    fun getBearing(): Double = 0.0
    fun getMetersPerPhysicalPixel(): Double?
}
