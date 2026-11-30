package com.terrasync.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.opengl.GLES20
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import okhttp3.Request
import org.oscim.android.canvas.AndroidBitmap
import org.oscim.core.MapPosition
import org.oscim.core.MercatorProjection
import org.oscim.core.Tile
import org.oscim.layers.Layer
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
        return bytes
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

class VtmContourLayer(
    private val context: Context,
    vtmMap: VtmMap,
    private val density: Float,
    private val isDarkTheme: () -> Boolean
) : Layer(vtmMap) {

    private data class ContourBatch(
        val anchorX: Double,
        val anchorY: Double,
        val buf: FloatBuffer,
        val count: Int,
        val isMajor: Boolean
    )

    private data class TileGrid(val z: Int, val x: Int, val y: Int, val n: Int, val elev: FloatArray)

    private val lock = Any()
    private var batches: List<ContourBatch> = emptyList()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "terrasync-vtm-contours").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }
    }
    private val gridCache = LruCache<String, TileGrid>(24)
    private val seq = AtomicInteger(0)
    private var pendingRunnable: Runnable? = null
    private var lastViewportKey = ""

    init {
        mRenderer = ContourRenderer()
    }

    fun clear() {
        pendingRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRunnable = null
        seq.incrementAndGet()
        lastViewportKey = ""
        synchronized(lock) { batches = emptyList() }
        mMap.updateMap(false)
    }

    fun destroy() {
        clear()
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
        val vpKey = "${tiles.joinToString(",")}|$step"
        if (vpKey == lastViewportKey) return

        val mySeq = seq.incrementAndGet()
        executor.execute {
            if (seq.get() != mySeq) return@execute
            val out = ArrayList<ContourBatch>(128)
            for ((z, x, y) in tiles) {
                if (seq.get() != mySeq) return@execute
                val grid = getOrLoadGrid(z, x, y) ?: continue
                val lines = RustCoreBridge.extractContourLines(grid.elev, grid.z, grid.x, grid.y, grid.n, step, 500) ?: continue
                for ((isMajor, _, pts) in lines) {
                    if (pts.size < 2) continue
                    val ax = MercatorProjection.longitudeToX(pts[0].second)
                    val ay = MercatorProjection.latitudeToY(pts[0].first)
                    val arr = FloatArray(pts.size * 2)
                    var j = 0
                    for ((la, lnVal) in pts) {
                        arr[j++] = (MercatorProjection.longitudeToX(lnVal) - ax).toFloat()
                        arr[j++] = (MercatorProjection.latitudeToY(la) - ay).toFloat()
                    }
                    val buf = ByteBuffer.allocateDirect(arr.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
                    buf.put(arr)
                    buf.position(0)
                    out.add(ContourBatch(ax, ay, buf, pts.size, isMajor))
                }
            }
            if (seq.get() != mySeq) return@execute
            lastViewportKey = vpKey
            synchronized(lock) { batches = out }
            mMap.updateMap(false)
        }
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

    private inner class ContourRenderer : LayerRenderer() {
        private var program = 0
        private var uMvp = -1
        private var uOrigin = -1
        private var uScale = -1
        private var uColor = -1
        private var aRelPos = -1

        private fun ensureProgram(): Boolean {
            if (program != 0) return true
            val vs = """
                uniform mat4 u_mvp;
                uniform vec2 u_origin;
                uniform float u_scale;
                attribute vec2 a_rel_pos;
                void main() {
                    gl_Position = u_mvp * vec4(u_origin + a_rel_pos * u_scale, 0.0, 1.0);
                }
            """.trimIndent()
            val fs = """
                precision mediump float;
                uniform vec4 u_color;
                void main() { gl_FragColor = u_color; }
            """.trimIndent()
            val vsh = GLES20.glCreateShader(GLES20.GL_VERTEX_SHADER).also { GLES20.glShaderSource(it, vs); GLES20.glCompileShader(it) }
            val fsh = GLES20.glCreateShader(GLES20.GL_FRAGMENT_SHADER).also { GLES20.glShaderSource(it, fs); GLES20.glCompileShader(it) }
            val prog = GLES20.glCreateProgram()
            GLES20.glAttachShader(prog, vsh)
            GLES20.glAttachShader(prog, fsh)
            GLES20.glLinkProgram(prog)
            GLES20.glDeleteShader(vsh)
            GLES20.glDeleteShader(fsh)
            program = prog
            uMvp = GLES20.glGetUniformLocation(prog, "u_mvp")
            uOrigin = GLES20.glGetUniformLocation(prog, "u_origin")
            uScale = GLES20.glGetUniformLocation(prog, "u_scale")
            uColor = GLES20.glGetUniformLocation(prog, "u_color")
            aRelPos = GLES20.glGetAttribLocation(prog, "a_rel_pos")
            return true
        }

        override fun update(v: GLViewport) { if (!isReady) setReady(true) }

        private fun setPremultipliedColor(r: Float, g: Float, b: Float, a: Float) {
            GLES20.glUniform4f(uColor, r * a, g * a, b * a, a)
        }

        override fun render(v: GLViewport) {
            val list = synchronized(lock) { batches }
            if (list.isEmpty() || !ensureProgram()) return
            val worldScale = Tile.SIZE.toDouble() * v.pos.scale
            val dark = isDarkTheme()

            GLState.useProgram(program)
            GLState.blend(true)
            GLState.test(false, false)
            GLState.bindVertexBuffer(0)
            GLState.bindElementBuffer(0)
            v.viewproj.setAsUniform(uMvp)
            GLES20.glUniform1f(uScale, worldScale.toFloat())
            GLES20.glEnableVertexAttribArray(aRelPos)

            for (b in list) {
                GLES20.glUniform2f(uOrigin, ((b.anchorX - v.pos.x) * worldScale).toFloat(), ((b.anchorY - v.pos.y) * worldScale).toFloat())
                // VTM blends with (GL_ONE, GL_ONE_MINUS_SRC_ALPHA), so colours must be premultiplied by alpha.
                if (b.isMajor) {
                    if (dark) setPremultipliedColor(0.369f, 0.482f, 0.392f, 0.55f)
                    else setPremultipliedColor(0.431f, 0.533f, 0.357f, 0.58f)
                    GLES20.glLineWidth((1.5f * density).coerceIn(1.5f, 4.5f))
                } else {
                    if (dark) setPremultipliedColor(0.275f, 0.365f, 0.298f, 0.36f)
                    else setPremultipliedColor(0.561f, 0.647f, 0.490f, 0.38f)
                    GLES20.glLineWidth((0.9f * density).coerceIn(1.0f, 2.8f))
                }
                b.buf.position(0)
                GLES20.glVertexAttribPointer(aRelPos, 2, GLES20.GL_FLOAT, false, 8, b.buf)
                GLES20.glDrawArrays(GLES20.GL_LINE_STRIP, 0, b.count)
            }

            GLES20.glDisableVertexAttribArray(aRelPos)
            GLState.enableVertexArrays(-1, -1)
            GLState.useProgram(-1)
        }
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
