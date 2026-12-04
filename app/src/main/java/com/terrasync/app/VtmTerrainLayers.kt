package com.terrasync.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.opengl.GLES20
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import okhttp3.Request
import org.oscim.android.canvas.AndroidBitmap
import org.oscim.core.GeoPoint as VtmGeoPoint
import org.oscim.core.MapPosition
import org.oscim.core.MercatorProjection
import org.oscim.core.Tile
import org.oscim.layers.Layer
import org.oscim.layers.marker.ItemizedLayer
import org.oscim.layers.marker.MarkerInterface
import org.oscim.layers.marker.MarkerItem
import org.oscim.layers.marker.MarkerSymbol
import org.oscim.layers.tile.MapTile
import org.oscim.layers.tile.bitmap.BitmapTileLayer
import org.oscim.map.Map as VtmMap
import org.oscim.renderer.GLState
import org.oscim.renderer.GLViewport
import org.oscim.renderer.LayerRenderer
import org.oscim.tiling.ITileDataSink
import org.oscim.tiling.ITileDataSource
import org.oscim.tiling.QueryResult
import org.oscim.tiling.TileSource
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan

object VtmTerrariumCache {
    private const val DISK_CACHE_MAX_BYTES = 40L * 1024L * 1024L
    private val diskLock = Any()
    private val writeCounter = AtomicInteger(0)

    private fun cacheDir(ctx: Context): File = File(ctx.cacheDir, "terrarium_dem").apply { mkdirs() }

    fun fetchRawPng(ctx: Context, z: Int, x: Int, y: Int): ByteArray? {
        val dir = cacheDir(ctx)
        val file = File(dir, "${z}_${x}_${y}.png")
        if (file.isFile && file.length() > 64L) {
            return runCatching {
                file.setLastModified(System.currentTimeMillis())
                file.readBytes()
            }.getOrNull()
        }
        if (!NetworkState.hasValidatedInternet(ctx)) return null
        val url = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/$z/$x/$y.png"
        val bytes = runCatching {
            RoutingEngine.sharedOkHttpClient.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.bytes()
            }
        }.getOrNull()?.takeIf { it.size > 64 } ?: return null

        synchronized(diskLock) {
            runCatching {
                val tmp = File(dir, "${z}_${x}_${y}.png.tmp")
                FileOutputStream(tmp).use { it.write(bytes); it.flush() }
                if (!tmp.renameTo(file)) { tmp.copyTo(file, overwrite = true); tmp.delete() }
                if (writeCounter.incrementAndGet() % 16 == 0) {
                    val all = dir.listFiles { f -> f.isFile && f.name.endsWith(".png") } ?: return@runCatching
                    var total = all.sumOf { it.length() }
                    if (total > DISK_CACHE_MAX_BYTES) {
                        for (old in all.sortedBy { it.lastModified() }) {
                            if (total <= (DISK_CACHE_MAX_BYTES * 3L) / 4L) break
                            val len = old.length()
                            if (old.delete()) total -= len
                        }
                    }
                }
            }
        }
        return bytes
    }

    /**
     * Ground height in metres at a point, from the z13 Terrarium tile (about 15 m per pixel here),
     * interpolated between the four nearest pixels. Blocking: call off the main thread.
     * Null when the tile is not cached and there is no internet.
     */
    fun elevationAt(ctx: Context, lat: Double, lng: Double): Double? {
        val z = 13
        val n = 1 shl z
        val fx = (lng + 180.0) / 360.0 * n
        val rad = Math.toRadians(lat.coerceIn(-85.0, 85.0))
        val fy = (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * n
        val tx = floor(fx).toInt().coerceIn(0, n - 1)
        val ty = floor(fy).toInt().coerceIn(0, n - 1)
        val bytes = fetchRawPng(ctx, z, tx, ty) ?: return null
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        return try {
            val w = bmp.width
            val h = bmp.height
            if (w < 2 || h < 2) return null
            val px = ((fx - tx) * w - 0.5).coerceIn(0.0, (w - 1).toDouble())
            val py = ((fy - ty) * h - 0.5).coerceIn(0.0, (h - 1).toDouble())
            val x0 = floor(px).toInt().coerceAtMost(w - 2)
            val y0 = floor(py).toInt().coerceAtMost(h - 2)
            val ax = px - x0
            val ay = py - y0
            fun e(x: Int, y: Int): Double {
                val c = bmp.getPixel(x, y)
                return ((c shr 16) and 0xFF) * 256.0 + ((c shr 8) and 0xFF) + (c and 0xFF) / 256.0 - 32768.0
            }
            val top = e(x0, y0) * (1 - ax) + e(x0 + 1, y0) * ax
            val bottom = e(x0, y0 + 1) * (1 - ax) + e(x0 + 1, y0 + 1) * ax
            val v = top * (1 - ay) + bottom * ay
            v.takeIf { it.isFinite() && it > -500.0 && it < 9000.0 }
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }
}

class VtmHillshadeTileSource(
    private val context: Context,
    private val isDarkTheme: () -> Boolean
) : TileSource(6, 14) {

    override fun getDataSource(): ITileDataSource = object : ITileDataSource {
        override fun query(tile: MapTile, sink: ITileDataSink) {
            val z = tile.zoomLevel.toInt()
            if (z < 6 || z > 14) {
                sink.completed(QueryResult.TILE_NOT_FOUND)
                return
            }
            val png = VtmTerrariumCache.fetchRawPng(context, z, tile.tileX, tile.tileY)
            if (png == null) {
                sink.completed(QueryResult.TILE_NOT_FOUND)
                return
            }
            val src = BitmapFactory.decodeByteArray(png, 0, png.size)
            if (src == null) {
                sink.completed(QueryResult.FAILED)
                return
            }
            try {
                val w = src.width
                val h = src.height
                // Full tile resolution: a 64 px result was stretched up to 11x on screen.
                val n = 256
                val pixels = IntArray(w * h)
                src.getPixels(pixels, 0, w, 0, 0, w, h)
                val elev = decodeTerrariumGrid(pixels, w, h, n)
                val outBmp = renderHillshadeBitmap(elev, n, z, isDarkTheme())
                sink.setTileImage(AndroidBitmap(outBmp))
                sink.completed(QueryResult.SUCCESS)
            } catch (_: Throwable) {
                sink.completed(QueryResult.FAILED)
            } finally {
                if (!src.isRecycled) src.recycle()
            }
        }

        override fun dispose() {}
        override fun cancel() {}
    }

    override fun open(): OpenResult = OpenResult.SUCCESS
    override fun close() {}

    private fun renderHillshadeBitmap(elev: FloatArray, n: Int, z: Int, dark: Boolean): Bitmap {
        val stride = n + 1
        val out = IntArray(n * n)
        val intensity = DevicePrefs.getHillshadeIntensity(context).exaggeration
        val cellMeters = (40075016.0 / ((1 shl z).toDouble() * n)).toFloat().coerceAtLeast(15f)
        val zFactor = (intensity * 4.2f) / cellMeters
        val maxAlpha = if (dark) (110f * intensity).toInt().coerceIn(32, 120) else (125f * intensity).toInt().coerceIn(38, 135)

        for (y in 0 until n) {
            val y0 = (y - 1).coerceAtLeast(0)
            val y1 = (y + 1).coerceAtMost(n)
            for (x in 0 until n) {
                val x0 = (x - 1).coerceAtLeast(0)
                val x1 = (x + 1).coerceAtMost(n)
                val dzdx = (elev[y * stride + x1] - elev[y * stride + x0]) * zFactor
                val dzdy = (elev[y1 * stride + x] - elev[y0 * stride + x]) * zFactor
                val shade = (-dzdx * 0.5f - dzdy * 0.5f + 0.707f) / sqrt(dzdx * dzdx + dzdy * dzdy + 1f)
                val delta = (shade - 0.707f).coerceIn(-0.7f, 0.7f)
                val alpha = (abs(delta) / 0.7f * maxAlpha).toInt().coerceIn(0, 255)
                out[y * n + x] = if (delta < 0f) {
                    if (dark) Color.argb(alpha, 8, 16, 12) else Color.argb(alpha, 48, 72, 36)
                } else {
                    if (dark) Color.argb((alpha * 0.55f).toInt(), 46, 68, 54) else Color.argb((alpha * 0.65f).toInt(), 255, 255, 255)
                }
            }
        }
        val bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
        bmp.setPixels(out, 0, n, 0, 0, n, n)
        return bmp
    }
}

/**
 * Elevation contours from Terrarium DEM tiles (lines extracted in Rust), drawn as smooth,
 * opaque lines by [VtmLineLayer], with height labels on every second line (500 m lines first).
 * Opaque colours avoid darker dots where joins overlap a semi-transparent line.
 */
class VtmContourLayer(
    private val context: Context,
    vtmMap: VtmMap,
    private val density: Float,
    private val isDarkTheme: () -> Boolean
) : VtmLineLayer(vtmMap, density) {

    private data class TileGrid(val z: Int, val x: Int, val y: Int, val n: Int, val elev: FloatArray)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "terrasync-vtm-contours").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }
    }
    private val gridCache = LruCache<String, TileGrid>(24)
    private val seq = AtomicInteger(0)
    private var pendingRunnable: Runnable? = null
    @Volatile private var lastViewportKey = ""

    /** Height labels; added to the map by VtmBackend right above the contour lines. */
    val labelLayer: ItemizedLayer = ItemizedLayer(
        vtmMap,
        MarkerSymbol(AndroidBitmap(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)), MarkerSymbol.HotspotPlace.CENTER)
    )

    fun clear() {
        pendingRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRunnable = null
        seq.incrementAndGet()
        lastViewportKey = ""
        clearLines()
        labelLayer.removeAllItems()
        mMap.updateMap(false)
    }

    fun destroy() {
        pendingRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRunnable = null
        seq.incrementAndGet()
        lastViewportKey = ""
        gridCache.evictAll()
        executor.shutdownNow()
    }

    fun scheduleUpdate(pos: MapPosition, enabled: Boolean, isVectorMode: Boolean) {
        pendingRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRunnable = null
        if (!enabled || !isVectorMode) {
            if (lastViewportKey.isNotEmpty()) clear()
            return
        }
        val zoom = if (pos.scale > 0.0) ln(pos.scale) / ln(2.0) else 11.0
        if (zoom < 10.5) {
            if (lastViewportKey.isNotEmpty()) clear()
            return
        }
        val r = Runnable { triggerUpdate(pos.latitude, pos.longitude, zoom) }
        pendingRunnable = r
        mainHandler.postDelayed(r, 420L)
    }

    private fun triggerUpdate(lat: Double, lng: Double, zoom: Double) {
        val tileZ = when {
            zoom >= 14.0 -> 12
            zoom >= 12.6 -> 11
            else -> 10
        }
        val cx = lngToTileX(lng, tileZ)
        val cy = latToTileY(lat, tileZ)
        val maxIdx = (1 shl tileZ) - 1
        // The 3 x 3 block around the centre tile, so the top edge and corners of the screen get contours too.
        val tiles = LinkedHashSet<Triple<Int, Int, Int>>(12)
        for (dy in -1..1) {
            for (dx in -1..1) {
                tiles.add(Triple(tileZ, (cx + dx).coerceIn(0, maxIdx), (cy + dy).coerceIn(0, maxIdx)))
            }
        }
        val step = when {
            zoom >= 15.0 -> 50
            zoom >= 13.0 -> 100
            else -> 200
        }
        val dark = isDarkTheme()
        val showLabels = zoom >= LABEL_MIN_ZOOM
        // Labels are spaced in pixels, so the zoom (rounded) is part of the key.
        val vpKey = "${tiles.joinToString(",")}|$step|$dark|${if (showLabels) zoom.toInt() else -1}"
        if (vpKey == lastViewportKey) return

        val mySeq = seq.incrementAndGet()
        executor.execute {
            if (seq.get() != mySeq) return@execute
            val minor = VtmLineLayer.Style(if (dark) Color.parseColor("#3A4A3D") else Color.parseColor("#B9C6A6"), 1.0f)
            val major = VtmLineLayer.Style(if (dark) Color.parseColor("#56705A") else Color.parseColor("#8FA37A"), 1.6f)
            val out = ArrayList<VtmLineLayer.Line>(256)
            val labelLines = ArrayList<Triple<Boolean, Int, List<Pair<Double, Double>>>>()
            for ((z, x, y) in tiles) {
                if (seq.get() != mySeq) return@execute
                val grid = getOrLoadGrid(z, x, y) ?: continue
                val lines = RustCoreBridge.extractContourLines(grid.elev, grid.z, grid.x, grid.y, grid.n, step, 500) ?: continue
                for ((isMajor, level, pts) in lines) {
                    if (pts.size < 2) continue
                    out.add(VtmLineLayer.Line(pts, if (isMajor) major else minor))
                    if (showLabels && (isMajor || level % (step * 2) == 0)) labelLines.add(Triple(isMajor, level, pts))
                }
            }
            if (seq.get() != mySeq) return@execute
            // Major lines claim label spots first.
            labelLines.sortByDescending { it.first }
            val labels = if (showLabels) buildLabels(labelLines.map { it.second to it.third }, zoom, dark) else emptyList()
            if (seq.get() != mySeq) return@execute
            lastViewportKey = vpKey
            setBatchedLines(out)
            mainHandler.post {
                if (seq.get() != mySeq) return@post
                labelLayer.removeAllItems(false)
                labelLayer.addItems(labels)
                mMap.updateMap(true)
            }
        }
    }

    /**
     * One height label at the middle of each labelled contour that is long enough on screen,
     * at most one per [LABEL_CELL_DP] grid cell and [MAX_LABELS] in total.
     */
    private fun buildLabels(
        majors: List<Pair<Int, List<Pair<Double, Double>>>>, zoom: Double, dark: Boolean
    ): List<MarkerInterface> {
        val worldPx = Tile.SIZE.toDouble() * Math.pow(2.0, zoom)
        val cellPx = LABEL_CELL_DP * density
        val usedCells = HashSet<Long>()
        val out = ArrayList<MarkerInterface>()
        for ((level, pts) in majors) {
            if (out.size >= MAX_LABELS) break
            var lenPx = 0.0
            for (i in 1 until pts.size) {
                val dx = (MercatorProjection.longitudeToX(pts[i].second) - MercatorProjection.longitudeToX(pts[i - 1].second)) * worldPx
                val dy = (MercatorProjection.latitudeToY(pts[i].first) - MercatorProjection.latitudeToY(pts[i - 1].first)) * worldPx
                lenPx += Math.sqrt(dx * dx + dy * dy)
            }
            if (lenPx < MIN_LINE_PX * density) continue
            val mid = pts[pts.size / 2]
            val mx = MercatorProjection.longitudeToX(mid.second) * worldPx
            val my = MercatorProjection.latitudeToY(mid.first) * worldPx
            val cell = (Math.floor(mx / cellPx).toLong() shl 32) xor (Math.floor(my / cellPx).toLong() and 0xFFFFFFFFL)
            if (!usedCells.add(cell)) continue
            val item = MarkerItem("contour-$level-${out.size}", "$level", "", VtmGeoPoint(mid.first, mid.second))
            item.setMarker(MarkerSymbol(AndroidBitmap(labelBitmap(level, dark)), MarkerSymbol.HotspotPlace.CENTER, true))
            out.add(item)
        }
        return out
    }

    private fun labelBitmap(level: Int, dark: Boolean): Bitmap {
        val text = "$level"
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 10f * context.resources.displayMetrics.scaledDensity
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            color = if (dark) Color.parseColor("#A9B8A0") else Color.parseColor("#6B7A55")
        }
        val halo = Paint(fill).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.4f * density
            strokeJoin = Paint.Join.ROUND
            color = if (dark) Color.parseColor("#1A1C1E") else Color.WHITE
        }
        val fm = fill.fontMetrics
        val pad = halo.strokeWidth + 1f
        val w = (fill.measureText(text) + pad * 2f).toInt().coerceAtLeast(1)
        val h = ((fm.descent - fm.ascent) + pad * 2f).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val baseline = pad - fm.ascent
        c.drawText(text, pad, baseline, halo)
        c.drawText(text, pad, baseline, fill)
        return bmp
    }

    private companion object {
        const val LABEL_MIN_ZOOM = 12.5
        const val LABEL_CELL_DP = 160f
        const val MIN_LINE_PX = 120f
        const val MAX_LABELS = 60
    }

    private fun getOrLoadGrid(z: Int, x: Int, y: Int): TileGrid? {
        val key = "$z/$x/$y"
        synchronized(gridCache) { gridCache.get(key)?.let { return it } }
        val bytes = VtmTerrariumCache.fetchRawPng(context, z, x, y) ?: return null
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        return try {
            val w = bmp.width; val h = bmp.height
            if (w <= 0 || h <= 0) return null
            val pixels = IntArray(w * h)
            bmp.getPixels(pixels, 0, w, 0, 0, w, h)
            val n = 80
            val elev = decodeTerrariumGrid(pixels, w, h, n)
            TileGrid(z, x, y, n, elev).also { g -> synchronized(gridCache) { gridCache.put(key, g) } }
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    private fun lngToTileX(lng: Double, z: Int): Int {
        val n = 1 shl z
        return floor((lng + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
    }

    private fun latToTileY(lat: Double, z: Int): Int {
        val n = 1 shl z
        val rad = Math.toRadians(lat.coerceIn(-85.0, 85.0))
        return floor((1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * n).toInt().coerceIn(0, n - 1)
    }
}

private fun decodeTerrariumGrid(pixels: IntArray, w: Int, h: Int, n: Int): FloatArray =
    FloatArray((n + 1) * (n + 1)).apply {
        for (gy in 0..n) {
            val py = ((gy * (h - 1)) / n).coerceIn(0, h - 1)
            val rowOff = py * w
            for (gx in 0..n) {
                val px = ((gx * (w - 1)) / n).coerceIn(0, w - 1)
                val pxVal = pixels[rowOff + px]
                val r = (pxVal shr 16) and 0xFF
                val g = (pxVal shr 8) and 0xFF
                val b = pxVal and 0xFF
                this[gy * (n + 1) + gx] = (r * 256f + g + b / 256f) - 32768f
            }
        }
    }
