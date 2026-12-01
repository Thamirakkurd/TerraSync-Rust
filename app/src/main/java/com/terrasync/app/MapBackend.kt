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
    /** Crew live positions shown to the folder owner (and the users the owner allowed). */
    fun setTeamPositions(positions: List<TeamMemberPosition>) {}
    fun setSelectedCoordinate(lat: Double?, lng: Double?) {}
    fun setCamera(lat: Double, lng: Double, zoom: Double, animate: Boolean = false)
    /** Centers [lat]/[lng] in the part of the map left visible above a bottom sheet of [bottomInsetPx]. */
    fun setCameraAboveInset(lat: Double, lng: Double, zoom: Double, bottomInsetPx: Int, animate: Boolean = true) =
        setCamera(lat, lng, zoom, animate)
    fun setNavigationCamera(lat: Double, lng: Double, bearing: Float, tilt: Float, zoom: Double) {}
    fun animateNavigationCamera(lat: Double, lng: Double, bearing: Float, tilt: Float, zoom: Double, durationMs: Long) =
        setNavigationCamera(lat, lng, bearing, tilt, zoom)
    fun invalidatePinStyle() {}
    fun reloadOfflineMap() {}
    fun zoomToBounds(minLat: Double, maxLat: Double, minLng: Double, maxLng: Double) {}
    /** Category search results on the map (null: none), with the name each shows. */
    fun setPlaceMarkers(places: List<PlacesIndex.Place>?, names: List<String>?) {}
    /** Fits the box into the part of the map above a bottom sheet of [bottomInsetPx]. */
    fun fitBoundsAboveInset(minLat: Double, maxLat: Double, minLng: Double, maxLng: Double, bottomInsetPx: Int) =
        zoomToBounds(minLat, maxLat, minLng, maxLng)
    fun fromScreenPoint(x: Float, y: Float): Pair<Double, Double>? = null
    fun toScreenPoint(lat: Double, lng: Double): Pair<Float, Float>? = null
    fun zoomBy(delta: Double)
    fun resetNorth()
    fun getCenterLatLng(): Pair<Double, Double>?
    fun getZoom(): Double
    fun getBearing(): Double = 0.0
    fun getMetersPerPhysicalPixel(): Double?
    /** Hooks for the hidden performance test; null when the map engine has none. */
    fun perfHost(): MapPerfHost? = null
}

/** What the performance test needs from the map (all calls on the main thread). */
interface MapPerfHost {
    /** Moves the camera to [lat]/[lng] at [zoom] and [bearing] over [durationMs] (0 = jump), at constant speed. */
    fun perfMoveTo(lat: Double, lng: Double, zoom: Double, bearing: Float, durationMs: Long)
    /** Camera that fits the box, keeping [paddingFraction] of the view free on each side. */
    fun perfFitZoom(minLat: Double, minLng: Double, maxLat: Double, maxLng: Double, paddingFraction: Double): Triple<Double, Double, Double>?
    fun perfStartFrames()
    /** Times (System.nanoTime) of the map frames drawn since [perfStartFrames]. */
    fun perfStopFrames(): LongArray
    /** One pin tap check at a screen point, exactly as a real tap does it. */
    fun perfHitTest(x: Float, y: Float): Boolean
    fun perfViewSize(): Pair<Int, Int>
    /** Camera to put back after the test: lat, lng, zoom, bearing. */
    fun perfCamera(): DoubleArray?
    /** "Offline map", "Satellite" or "No map downloaded", for the result. */
    fun perfMapMode(): String
    /** Hides the pins (and their names) for a check, and puts them back. */
    fun perfSetPinsVisible(on: Boolean)
    /** Hides the map itself (streets, buildings, labels, satellite, terrain) for a check, and puts it back. */
    fun perfSetMapVisible(on: Boolean)
}
