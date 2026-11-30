package com.terrasync.app

import org.oscim.tiling.ITileDataSource
import org.oscim.tiling.OverzoomTileDataSource
import org.oscim.tiling.source.UrlTileDataSource
import org.oscim.tiling.source.UrlTileSource

/**
 * OpenFreeMap vector tiles (OpenMapTiles schema, data up to zoom 14) for the online map.
 * Free, no API key; attribution to OpenFreeMap, OpenMapTiles and OpenStreetMap is shown
 * on the About page.
 */
class OpenFreeMapTileSource private constructor(
    builder: Builder,
    private val locale: String?
) : UrlTileSource(builder) {

    class Builder : UrlTileSource.Builder<Builder>(BASE_URL, TILE_PATH) {
        var locale: String? = null

        init {
            overZoom(MAX_DATA_ZOOM)
        }

        override fun build(): OpenFreeMapTileSource = OpenFreeMapTileSource(this, locale)
    }

    override fun getDataSource(): ITileDataSource =
        OverzoomTileDataSource(UrlTileDataSource(this, MvtTileDecoder(locale), httpEngine), mOverZoom)

    companion object {
        const val BASE_URL = "https://tiles.openfreemap.org"
        const val TILE_PATH = "/planet/latest/{Z}/{X}/{Y}.pbf"
        const val MAX_DATA_ZOOM = 14
    }
}
