package com.terrasync.app

import org.oscim.backend.CanvasAdapter
import org.oscim.backend.canvas.Bitmap
import org.oscim.core.MapElement
import org.oscim.core.PointF
import org.oscim.core.Tile
import org.oscim.layers.tile.MapTile
import org.oscim.tiling.ITileDataSink
import org.oscim.tiling.ITileDataSource
import org.oscim.tiling.OverzoomDataSink
import org.oscim.tiling.QueryResult
import org.oscim.tiling.source.UrlTileDataSource
import org.oscim.tiling.source.UrlTileSource
import java.util.concurrent.ConcurrentHashMap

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

    /** Shared by the data sources of all tile loader threads of this source. */
    private val decodedTiles = DecodedTileCache(MAX_CACHED_TILES)

    override fun getDataSource(): ITileDataSource {
        val decoder = if (RustCoreBridge.isAvailable()) RustMvtTileDecoder(locale) else MvtTileDecoder(locale)
        return CachingOverzoomDataSource(UrlTileDataSource(this, decoder, httpEngine), mOverZoom, decodedTiles)
    }

    override fun close() {
        decodedTiles.clear()
        super.close()
    }

    companion object {
        const val BASE_URL = "https://tiles.openfreemap.org"
        const val TILE_PATH = "/planet/latest/{Z}/{X}/{Y}.pbf"
        const val MAX_DATA_ZOOM = 14

        /** A street-zoom screen spans at most 2 x 2 zoom-14 tiles; a few more cover panning back. */
        const val MAX_CACHED_TILES = 6
    }
}

/** A decoded zoom-14 tile: its elements and each element's bounding box (minX, minY, maxX, maxY). */
internal class DecodedTile(val elements: List<MapElement>, val bounds: FloatArray)

/** Decoded zoom-14 tiles, newest last; oldest dropped beyond [maxTiles]. */
internal class DecodedTileCache(private val maxTiles: Int) {
    private val map = object : LinkedHashMap<Long, DecodedTile>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, DecodedTile>?): Boolean =
            size > maxTiles
    }
    private val locks = ConcurrentHashMap<Long, Any>()

    fun get(key: Long): DecodedTile? = synchronized(map) { map[key] }

    fun put(key: Long, elements: DecodedTile) {
        synchronized(map) { map[key] = elements }
    }

    fun lockFor(key: Long): Any {
        if (locks.size > 512) locks.clear()
        return locks.getOrPut(key) { Any() }
    }

    fun clear() {
        synchronized(map) { map.clear() }
        locks.clear()
    }
}

/**
 * Replaces VTM's OverzoomTileDataSource. The online data stops at zoom 14, so every tile closer
 * in is cut out of its zoom-14 parent. VTM read (and decoded) the whole parent again for every
 * one of those tiles: dozens of times per screen at street zoom, which made weaker phones
 * stutter. Here each parent is decoded once, kept in [cache], and its elements are copied into
 * VTM's clipping sink for each child tile. The map looks exactly the same.
 */
internal class CachingOverzoomDataSource(
    private val source: ITileDataSource,
    private val overZoom: Int,
    private val cache: DecodedTileCache
) : ITileDataSource {

    override fun query(tile: MapTile, sink: ITileDataSink) {
        if (tile.zoomLevel < overZoom) {
            source.query(tile, sink)
            return
        }
        try {
            val diff = tile.zoomLevel - overZoom
            val px = tile.tileX shr diff
            val py = tile.tileY shr diff
            val key = (px.toLong() shl 32) or (py.toLong() and 0xFFFFFFFFL)
            val parent = if (diff == 0) tile else MapTile(px, py, overZoom)

            var failure: QueryResult = QueryResult.FAILED
            val decoded = cache.get(key) ?: synchronized(cache.lockFor(key)) {
                // Another loader thread may have decoded it while this one waited.
                cache.get(key) ?: run {
                    val (result, elements) = decodeParent(parent)
                    if (result == QueryResult.SUCCESS) {
                        DecodedTile(elements, boundsOf(elements)).also { cache.put(key, it) }
                    } else {
                        failure = result
                        null
                    }
                }
            }
            if (decoded == null) {
                sink.completed(failure)
                return
            }
            // VTM clips, scales and moves elements in place, so each child gets its own copies.
            if (diff == 0) {
                for (e in decoded.elements) sink.process(copyOf(e))
                sink.completed(QueryResult.SUCCESS)
                return
            }
            // Only elements whose box reaches this child tile (plus VTM's clip margin, doubled)
            // are copied; VTM's clipper would drop the rest anyway.
            val scale = (1 shl diff).toFloat()
            val size = Tile.SIZE.toFloat()
            val dx = (tile.tileX - (px shl diff)) * size
            val dy = (tile.tileY - (py shl diff)) * size
            val margin = 64f * CanvasAdapter.getScale()
            val minX = (dx - margin) / scale
            val minY = (dy - margin) / scale
            val maxX = (dx + size + margin) / scale
            val maxY = (dy + size + margin) / scale
            val out = OverzoomDataSink(sink, parent, tile)
            val b = decoded.bounds
            for ((i, e) in decoded.elements.withIndex()) {
                val o = i * 4
                if (b[o] > maxX || b[o + 2] < minX || b[o + 1] > maxY || b[o + 3] < minY) continue
                out.process(copyOf(e))
            }
            out.completed(QueryResult.SUCCESS)
        } catch (t: Throwable) {
            sink.completed(QueryResult.FAILED)
        }
    }

    private fun decodeParent(parent: MapTile): Pair<QueryResult, List<MapElement>> {
        val collected = ArrayList<MapElement>(2048)
        var result: QueryResult = QueryResult.FAILED
        source.query(parent, object : ITileDataSink {
            // Decoders reuse one element object, so keep a copy.
            override fun process(element: MapElement) {
                collected.add(copyOf(element))
            }

            override fun setTileImage(bitmap: Bitmap?) {}

            override fun completed(r: QueryResult) {
                result = r
            }
        })
        return result to collected
    }

    private fun boundsOf(elements: List<MapElement>): FloatArray {
        val out = FloatArray(elements.size * 4)
        for ((i, e) in elements.withIndex()) {
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            val pts = e.points
            var k = 0
            while (k + 1 < e.pointNextPos) {
                val x = pts[k]
                val y = pts[k + 1]
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                k += 2
            }
            if (minX > maxX) {
                // No points: never skip it, let VTM decide.
                minX = Float.NEGATIVE_INFINITY; minY = Float.NEGATIVE_INFINITY
                maxX = Float.POSITIVE_INFINITY; maxY = Float.POSITIVE_INFINITY
            }
            val o = i * 4
            out[o] = minX
            out[o + 1] = minY
            out[o + 2] = maxX
            out[o + 3] = maxY
        }
        return out
    }

    private fun copyOf(e: MapElement): MapElement = MapElement(e).also { c ->
        // The copy constructor shares these points; copy them so scaling one tile can't move another's.
        e.labelPosition?.let { c.labelPosition = PointF(it.x, it.y) }
        e.centroidPosition?.let { c.centroidPosition = PointF(it.x, it.y) }
    }

    override fun dispose() = source.dispose()

    override fun cancel() = source.cancel()
}
