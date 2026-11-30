package com.terrasync.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.opengl.GLES20
import android.opengl.GLUtils
import org.oscim.core.MercatorProjection
import org.oscim.core.Tile
import org.oscim.layers.Layer
import org.oscim.map.Map as VtmMap
import org.oscim.renderer.GLState
import org.oscim.renderer.GLViewport
import org.oscim.renderer.LayerRenderer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs

/**
 * Draws every visible pin in one GPU call, from a copy kept in graphics memory.
 *
 * Each pin is a screen-aligned quad (two triangles) sized in pixels and anchored on its
 * coordinate. Quads replace the earlier GL_POINTS sprites: OpenGL ES drops a whole point
 * as soon as its centre leaves the view, so pins vanished at the screen edge while their
 * heads were still visible.
 */
class VtmGpuPinLayer(
    private val context: Context,
    vtmMap: VtmMap,
    private val density: Float
) : Layer(vtmMap) {

    private companion object {
        // Floats per vertex: relX, relY, cornerX, cornerY, atlasSlot.
        const val FLOATS_PER_VERTEX = 5
        const val VERTICES_PER_PIN = 6
        const val STRIDE_BYTES = FLOATS_PER_VERTEX * 4

        // On-screen pin size relative to the bitmap's native dp size (matches the previous look).
        const val DRAW_SCALE = 0.93f

        // The tapped pin is drawn again on top of all others at this size.
        const val SELECTED_SCALE = 1.35f

        // Pin size by zoom, measured like the scale bar (distance across 110 dp).
        const val SCALE_BAR_DP = 110.0
        const val DOTS_FROM_METERS = 20_000.0
        const val SMALL_PINS_FROM_METERS = 5_000.0
        const val SMALL_PIN_SCALE = 0.8f
        const val DOT_DP = 10f

        // Two triangles covering the unit square; corner (0,0) is bottom-left.
        val QUAD_CORNERS = floatArrayOf(
            0f, 0f, 1f, 0f, 1f, 1f,
            0f, 0f, 1f, 1f, 0f, 1f
        )
    }

    // Fraction of the pin's height that lies below its coordinate: the droplet centre
    // (grid y = 26.80 of 31) marks the spot, as designed in MapBitmaps.
    private val anchorFromBottom: Float =
        MapBitmaps.BOOKMARK_PIN_TIP_BOTTOM_PAD_DP / MapBitmaps.BOOKMARK_PIN_CANVAS_H_DP

    // The atlas keeps only the pins' drawn pixels (plus a 1 px gutter): about a third of the
    // full pin square is see-through, and the graphics chip shaded it for every pin anyway.
    // Set on the GL thread when the atlas is built: quad size as a fraction of the full pin
    // square, and where the coordinate sits inside the trimmed quad.
    private var quadFracW = 1f
    private var quadFracH = 1f
    private var quadAnchorX = 0.5f
    private var quadAnchorY = anchorFromBottom

    @Volatile private var currentPins: List<PinItem> = emptyList()

    /** Pins currently drawn (used by the name labels). */
    val pins: List<PinItem> get() = currentPins
    @Volatile private var selectedPin: PinItem? = null
    @Volatile private var atlasDirty: Boolean = true

    private val dataLock = Any()
    private var vertexBuffer: FloatBuffer? = null
    private var pinCount: Int = 0
    /** Bumped under [dataLock] whenever [vertexBuffer] or [pinCount] change. */
    private var dataVersion: Int = 0
    private var anchorX: Double = 0.0
    private var anchorY: Double = 0.0
    private val haloBuffer: FloatBuffer = ByteBuffer.allocateDirect(VERTICES_PER_PIN * STRIDE_BYTES)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            for (k in 0 until VERTICES_PER_PIN) {
                put(0f); put(0f)
                put(QUAD_CORNERS[k * 2]); put(QUAD_CORNERS[k * 2 + 1])
                put(0f)
            }
            position(0)
        }

    init {
        mRenderer = PinBatchRenderer()
    }

    override fun onDetach() {
        orderExecutor.shutdownNow()
        if (useRust) RustCoreBridge.clearRenderPins()
        super.onDetach()
    }

    fun invalidatePinStyle() {
        atlasDirty = true
        mMap.updateMap(false)
    }

    /** Bearing (degrees, in 15° steps) the current draw order was sorted for. */
    @Volatile private var orderBucket: Int = 0
    private val buildSeq = java.util.concurrent.atomic.AtomicInteger(0)
    private val orderExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "terrasync-pin-order").apply { priority = Thread.MIN_PRIORITY; isDaemon = true }
    }

    // --- Rust path: rust-core/src/pin_render.rs sorts and writes the quads into two reusable
    // direct buffers (front is drawn, back is written), so turning the map allocates nothing. ---
    private val useRust = RustCoreBridge.isAvailable()
    private val pinsSeq = java.util.concurrent.atomic.AtomicInteger(0)

    /** A pin list and its number; Rust answers taps and label picks only for that number. */
    private class RustPinSet(val seq: Int, val pins: List<PinItem>)

    /** Last list handed to Rust (set on the main thread together with [currentPins]). */
    @Volatile private var rustSet: RustPinSet? = null
    private val bearingBuildQueued = java.util.concurrent.atomic.AtomicBoolean(false)
    private val rustBytes = arrayOfNulls<ByteBuffer>(2)
    private val rustFloats = arrayOfNulls<FloatBuffer>(2)
    private var rustFront = 0
    /** Anchor of the pins stored in Rust; only touched on [orderExecutor]. */
    private var rustAnchor: DoubleArray? = null

    fun setPins(pins: List<PinItem>) {
        if (useRust) {
            setPinsRust(pins)
            return
        }
        currentPins = pins
        val seq = buildSeq.incrementAndGet()
        if (pins.isEmpty()) {
            synchronized(dataLock) {
                vertexBuffer = null
                pinCount = 0
                dataVersion++
            }
            mMap.updateMap(false)
            return
        }
        applyBuild(seq, buildBuffer(pins, orderBucket))
    }

    /**
     * Called when the map turns: once the bearing moves to another 15° step, the draw order is
     * sorted again off the main thread so pins lower on the screen stay on top.
     */
    /** Test setting: skip dots completely hidden under another dot when zoomed far out (Rust only). */
    @Volatile private var skipHiddenDots = false
    /** Web-Mercator size of one screen pixel at the current quarter zoom step, when skipping; else 0. */
    @Volatile private var cullCell = 0.0

    fun setSkipHiddenDots(on: Boolean) {
        if (skipHiddenDots == on) return
        skipHiddenDots = on
        if (!on) updateCullCell(0.0)
    }

    /**
     * Camera zoom changed (main thread). With the test setting on and dots showing, the pins are
     * rebuilt for every quarter zoom step so the hidden ones match what is on screen.
     */
    fun onZoomChanged(scale: Double, latitude: Double) {
        if (!skipHiddenDots || !useRust) return
        val worldScale = Tile.SIZE.toDouble() * scale
        val metersPerPx = 40075016.686 * kotlin.math.cos(Math.toRadians(latitude)) / worldScale
        val dots = metersPerPx * density * SCALE_BAR_DP >= DOTS_FROM_METERS
        val cell = if (dots) {
            val step = Math.round(kotlin.math.ln(scale) / kotlin.math.ln(2.0) * 4.0) / 4.0
            1.0 / (Tile.SIZE.toDouble() * Math.pow(2.0, step))
        } else 0.0
        updateCullCell(cell)
    }

    private fun updateCullCell(cell: Double) {
        if (cell == cullCell) return
        cullCell = cell
        if (!useRust || currentPins.size < 2 || !bearingBuildQueued.compareAndSet(false, true)) return
        runCatching {
            orderExecutor.execute {
                bearingBuildQueued.set(false)
                rustBuild()
            }
        }.onFailure { bearingBuildQueued.set(false) }
    }

    fun onBearingChanged(bearingDeg: Float) {
        val bucket = bucketFor(bearingDeg)
        if (bucket == orderBucket) return
        orderBucket = bucket
        if (useRust) {
            // One queued rebuild at a time; it uses the latest bearing when it runs.
            if (currentPins.size < 2 || !bearingBuildQueued.compareAndSet(false, true)) return
            runCatching {
                orderExecutor.execute {
                    bearingBuildQueued.set(false)
                    rustBuild()
                }
            }.onFailure { bearingBuildQueued.set(false) }
            return
        }
        val pins = currentPins
        if (pins.size < 2) return
        val seq = buildSeq.incrementAndGet()
        runCatching {
            orderExecutor.execute {
                if (buildSeq.get() != seq) return@execute
                val built = buildBuffer(pins, bucket)
                if (buildSeq.get() == seq) applyBuild(seq, built)
            }
        }
    }

    private fun setPinsRust(pins: List<PinItem>) {
        currentPins = pins
        val seq = pinsSeq.incrementAndGet()
        rustSet = RustPinSet(seq, pins)
        val n = pins.size
        val lat = DoubleArray(n)
        val lng = DoubleArray(n)
        val slots = ByteArray(n)
        val named = ByteArray(n)
        for (i in 0 until n) {
            val p = pins[i]
            lat[i] = p.lat
            lng[i] = p.lng
            slots[i] = when (PinStatus.fromRaw(p.status)) {
                PinStatus.DONE -> 0
                PinStatus.ISSUE -> 1
                PinStatus.PENDING -> 2
            }
            named[i] = if (p.name.isBlank()) 0 else 1
        }
        runCatching {
            orderExecutor.execute {
                // A newer list is queued: it replaces this one anyway.
                if (pinsSeq.get() != seq) return@execute
                rustAnchor = if (n == 0) {
                    RustCoreBridge.clearRenderPins()
                    null
                } else {
                    RustCoreBridge.setRenderPins(seq, lat, lng, slots, named)
                }
                rustBuild()
            }
        }
    }

    /** On [orderExecutor]: writes the stored pins into the back buffer, then swaps it in. */
    private fun rustBuild() {
        val anchor = rustAnchor
        if (anchor == null || anchor.size < 2) {
            synchronized(dataLock) {
                vertexBuffer = null
                pinCount = 0
                dataVersion++
            }
            mMap.updateMap(false)
            return
        }
        val back = 1 - rustFront
        val needed = currentPins.size.coerceAtLeast(1) * VERTICES_PER_PIN * STRIDE_BYTES
        var bytes = rustBytes[back]
        if (bytes == null || bytes.capacity() < needed) {
            bytes = ByteBuffer.allocateDirect(needed + needed / 4).order(ByteOrder.nativeOrder())
            rustBytes[back] = bytes
            rustFloats[back] = bytes.asFloatBuffer()
        }
        val count = RustCoreBridge.buildPinVertices(orderBucket.toFloat(), cullCell, bytes!!)
        if (count < 0) return
        synchronized(dataLock) {
            anchorX = anchor[0]
            anchorY = anchor[1]
            vertexBuffer = rustFloats[back]
            pinCount = count
            rustFront = back
            dataVersion++
        }
        mMap.updateMap(false)
    }

    private fun bucketFor(bearingDeg: Float): Int {
        val b = Math.round(bearingDeg / 15f) * 15
        return ((b % 360) + 360) % 360
    }

    private class Built(val buf: FloatBuffer, val ax: Double, val ay: Double, val count: Int)

    private fun applyBuild(seq: Int, built: Built) {
        synchronized(dataLock) {
            if (buildSeq.get() != seq) return
            anchorX = built.ax
            anchorY = built.ay
            vertexBuffer = built.buf
            pinCount = built.count
            dataVersion++
        }
        mMap.updateMap(false)
    }

    /**
     * Vertex data for all pins, ordered from the top of the screen to the bottom for the given
     * map bearing. Overlapping pins then stack like the old map: each pin's head covers the tip
     * of the pin above it, so every status colour stays visible in crowded areas.
     */
    private fun buildBuffer(pins: List<PinItem>, bearingDeg: Int): Built {
        val n = pins.size
        val ax = MercatorProjection.longitudeToX(pins[0].lng)
        val ay = MercatorProjection.latitudeToY(pins[0].lat)
        val rad = Math.toRadians(bearingDeg.toDouble())
        val sinB = kotlin.math.sin(rad)
        val cosB = kotlin.math.cos(rad)
        // Screen-down distance of each pin (Mercator y grows southwards), packed with its index
        // into one Long so a primitive sort orders 40,000+ pins in a few milliseconds.
        val keys = LongArray(n)
        for (i in 0 until n) {
            val p = pins[i]
            val x = MercatorProjection.longitudeToX(p.lng) - ax
            val y = MercatorProjection.latitudeToY(p.lat) - ay
            val down = y * cosB + x * sinB // within about +-1.5
            val q = ((down + 2.0) / 4.0 * Int.MAX_VALUE.toDouble()).toLong().coerceIn(0L, Int.MAX_VALUE.toLong())
            keys[i] = (q shl 32) or i.toLong()
        }
        java.util.Arrays.sort(keys)

        val floats = FloatArray(n * VERTICES_PER_PIN * FLOATS_PER_VERTEX)
        var j = 0
        for (k in keys) {
            val p = pins[(k and 0xFFFFFFFFL).toInt()]
            val rx = (MercatorProjection.longitudeToX(p.lng) - ax).toFloat()
            val ry = (MercatorProjection.latitudeToY(p.lat) - ay).toFloat()
            val slot = when (PinStatus.fromRaw(p.status)) {
                PinStatus.DONE -> 0f
                PinStatus.ISSUE -> 1f
                PinStatus.PENDING -> 2f
            }
            for (c in 0 until VERTICES_PER_PIN) {
                floats[j++] = rx
                floats[j++] = ry
                floats[j++] = QUAD_CORNERS[c * 2]
                floats[j++] = QUAD_CORNERS[c * 2 + 1]
                floats[j++] = slot
            }
        }
        val buf = ByteBuffer.allocateDirect(floats.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buf.put(floats)
        buf.position(0)
        return Built(buf, ax, ay, n)
    }

    // Quad for the enlarged selected pin, with its status slot; position comes from the uniform.
    private val selectedBuffer: FloatBuffer = ByteBuffer.allocateDirect(VERTICES_PER_PIN * STRIDE_BYTES)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    fun setSelectedPin(pin: PinItem?) {
        selectedPin = pin
        if (pin != null) {
            val slot = when (PinStatus.fromRaw(pin.status)) {
                PinStatus.DONE -> 0f
                PinStatus.ISSUE -> 1f
                PinStatus.PENDING -> 2f
            }
            synchronized(dataLock) {
                selectedBuffer.position(0)
                for (k in 0 until VERTICES_PER_PIN) {
                    selectedBuffer.put(0f); selectedBuffer.put(0f)
                    selectedBuffer.put(QUAD_CORNERS[k * 2]); selectedBuffer.put(QUAD_CORNERS[k * 2 + 1])
                    selectedBuffer.put(slot)
                }
                selectedBuffer.position(0)
            }
        }
        mMap.updateMap(false)
    }

    fun hitTest(screenX: Float, screenY: Float, mpp: Double): PinItem? {
        val pins = currentPins
        if (pins.isEmpty()) return null
        // Offset tap slightly downward because pin body rises above its bottom tip
        val tapGeo = mMap.viewport().fromScreenPoint(screenX, screenY + 10f * density) ?: return null
        val radiusM = (26f * density * mpp).coerceAtLeast(12.0)
        // Rust (pin_render.rs) looks only near the tap, through a latitude index. While it is
        // still storing a newer list, the scan below answers instead (same rules).
        val set = rustSet
        if (useRust && set != null && set.pins === pins) {
            val idx = RustCoreBridge.pinHitTest(set.seq, tapGeo.latitude, tapGeo.longitude, radiusM)
            if (idx == -1) return null
            if (idx >= 0) pins.getOrNull(idx)?.let { return it }
        }
        val latTol = radiusM / 110_540.0
        val lngTol = radiusM / (111_320.0 * kotlin.math.cos(Math.toRadians(tapGeo.latitude)).coerceAtLeast(0.2))

        var bestPin: PinItem? = null
        var bestDist = radiusM
        for (p in pins) {
            if (abs(p.lat - tapGeo.latitude) > latTol || abs(p.lng - tapGeo.longitude) > lngTol) continue
            val d = RoutingEngine.haversineMeters(p.lat, p.lng, tapGeo.latitude, tapGeo.longitude)
            if (d <= bestDist) {
                bestDist = d
                bestPin = p
            }
        }
        return bestPin
    }

    /**
     * Named pins inside the lat/lng box, nearest to the centre point first, picked by Rust
     * (pin_render.rs) for the name labels; null when Rust is not ready (the labels then scan
     * [pins] themselves).
     */
    fun namedPinsNearestFirst(
        minLat: Double, maxLat: Double, minLng: Double, maxLng: Double, centerLat: Double, centerLng: Double
    ): List<PinItem>? {
        if (!useRust) return null
        val set = rustSet ?: return null
        if (set.pins !== currentPins) return null
        val idx = RustCoreBridge.pinLabelCandidates(set.seq, minLat, maxLat, minLng, maxLng, centerLat, centerLng)
            ?: return null
        val out = ArrayList<PinItem>(idx.size)
        for (i in idx) out.add(set.pins.getOrNull(i) ?: return null)
        return out
    }

    /**
     * Three equal cells (Done, Issue, Pending), each holding the pin bitmap at its native size,
     * so the texture is drawn close to 1:1 on screen, trimmed to the drawn pixels (see
     * [quadFracW]). Runs on the GL thread.
     */
    private fun buildPinAtlas(): Bitmap {
        val style = DevicePrefs.getMapPinStyle(context)
        val hexes = arrayOf(PinStatus.DONE.colorHex, PinStatus.ISSUE.colorHex, PinStatus.PENDING.colorHex)
        val bitmaps = hexes.map { hex ->
            if (style == MapPinStyle.CONCEPT) {
                MapBitmaps.createConceptDropletPin(context, hex, scale = 1.0f)
            } else {
                MapBitmaps.createBookmarkPin(context, hex, scale = 1.0f)
            }
        }
        val cellW = bitmaps.maxOf { it.width }.coerceAtLeast(1)
        val cellH = bitmaps.maxOf { it.height }.coerceAtLeast(1)
        val full = Bitmap.createBitmap(cellW * 3, cellH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(full)
        for ((i, bmp) in bitmaps.withIndex()) {
            // Bottom-aligned and centred, so every cell shares the same anchor row.
            val left = i * cellW + (cellW - bmp.width) / 2f
            val top = (cellH - bmp.height).toFloat()
            canvas.drawBitmap(bmp, left, top, null)
            if (!bmp.isRecycled) bmp.recycle()
        }

        // Box around every drawn pixel of all three cells (same box for each cell).
        val px = IntArray(cellW * 3 * cellH)
        full.getPixels(px, 0, cellW * 3, 0, 0, cellW * 3, cellH)
        var minX = cellW
        var minY = cellH
        var maxX = -1
        var maxY = -1
        for (y in 0 until cellH) {
            val row = y * cellW * 3
            for (x in 0 until cellW * 3) {
                if ((px[row + x] ushr 24) == 0) continue
                val cx = x % cellW
                if (cx < minX) minX = cx
                if (cx > maxX) maxX = cx
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
        }
        if (maxX < minX || maxY < minY) {
            quadFracW = 1f
            quadFracH = 1f
            quadAnchorX = 0.5f
            quadAnchorY = anchorFromBottom
            return full
        }
        // 1 px transparent gutter so filtering never picks up the neighbouring cell.
        minX = (minX - 1).coerceAtLeast(0)
        minY = (minY - 1).coerceAtLeast(0)
        maxX = (maxX + 1).coerceAtMost(cellW - 1)
        maxY = (maxY + 1).coerceAtMost(cellH - 1)
        val cropW = maxX - minX + 1
        val cropH = maxY - minY + 1
        val atlas = Bitmap.createBitmap(cropW * 3, cropH, Bitmap.Config.ARGB_8888)
        val out = Canvas(atlas)
        for (i in 0 until 3) {
            val src = android.graphics.Rect(i * cellW + minX, minY, i * cellW + maxX + 1, maxY + 1)
            val dst = android.graphics.Rect(i * cropW, 0, (i + 1) * cropW, cropH)
            out.drawBitmap(full, src, dst, null)
        }
        full.recycle()
        quadFracW = cropW.toFloat() / cellW
        quadFracH = cropH.toFloat() / cellH
        quadAnchorX = (cellW * 0.5f - minX) / cropW
        val anchorUpFromCropBottom = anchorFromBottom * cellH - (cellH - (maxY + 1))
        quadAnchorY = anchorUpFromCropBottom / cropH
        return atlas
    }

    private inner class PinBatchRenderer : LayerRenderer() {
        private var program = 0
        private var textureId = 0
        private var uMvp = -1
        private var uOrigin = -1
        private var uScale = -1
        private var uPxToNdc = -1
        private var uSizePx = -1
        private var uAnchorY = -1
        private var uAnchorX = -1
        private var uMode = -1
        private var uAtlas = -1
        private var aRelPos = -1
        private var aCorner = -1
        private var aSlot = -1

        // Graphics-memory copy of the pins' vertices: see bindPinVbo().
        private var vboId = 0
        private var vboVersion = -1
        private var vboFailed = false

        private fun ensureAtlasTexture() {
            if (textureId != 0 && !atlasDirty) return
            atlasDirty = false
            if (textureId == 0) {
                val ids = IntArray(1)
                GLES20.glGenTextures(1, ids, 0)
                textureId = ids[0]
            }
            val bmp = buildPinAtlas()
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0)
            bmp.recycle()
        }

        private fun ensureProgram(): Boolean {
            if (program != 0) return true
            // The quad is offset in clip space (scaled by w) so it keeps a constant pixel size,
            // including when the map is tilted during navigation.
            val vs = """
                uniform mat4 u_mvp;
                uniform vec2 u_origin;
                uniform float u_scale;
                uniform vec2 u_px_to_ndc;
                uniform vec2 u_size_px;
                uniform float u_anchor_y;
                uniform float u_anchor_x;
                // Shared with the fragment shader: same precision in both, or strict GPUs refuse to link.
                uniform mediump float u_mode;
                attribute vec2 a_rel_pos;
                attribute vec2 a_corner;
                attribute float a_slot;
                varying vec2 v_uv;
                varying vec2 v_corner;
                varying mediump vec3 v_color;
                void main() {
                    vec2 worldPos = u_origin + a_rel_pos * u_scale;
                    vec4 p = u_mvp * vec4(worldPos, 0.0, 1.0);
                    vec2 offPx = vec2((a_corner.x - u_anchor_x) * u_size_px.x, (a_corner.y - u_anchor_y) * u_size_px.y);
                    p.xy += offPx * u_px_to_ndc * p.w;
                    gl_Position = p;
                    v_uv = vec2((a_slot + a_corner.x) / 3.0, 1.0 - a_corner.y);
                    v_corner = a_corner;
                    // Status colours for the zoomed-out dots: Done, Issue, Pending.
                    v_color = a_slot < 0.5 ? vec3(0.180, 0.545, 0.278)
                        : (a_slot < 1.5 ? vec3(0.494, 0.133, 0.808) : vec3(0.863, 0.149, 0.149));
                }
            """.trimIndent()

            val fs = """
                precision mediump float;
                uniform mediump float u_mode;
                uniform sampler2D u_atlas;
                varying vec2 v_uv;
                varying vec2 v_corner;
                varying mediump vec3 v_color;
                void main() {
                    if (u_mode > 1.5) {
                        // Zoomed-out dot: status colour, white ring, faint dark edge (premultiplied).
                        vec2 d = v_corner * 2.0 - 1.0;
                        float r = length(d);
                        if (r > 1.0) discard;
                        float a = smoothstep(1.0, 0.9, r);
                        vec3 ringed = mix(vec3(1.0), v_color, smoothstep(0.68, 0.58, r));
                        vec3 c = mix(vec3(0.15), ringed, smoothstep(0.94, 0.86, r));
                        float alpha = a * mix(0.45, 1.0, smoothstep(0.94, 0.86, r));
                        gl_FragColor = vec4(c * alpha, alpha);
                        return;
                    }
                    if (u_mode > 0.5) {
                        vec2 p = v_corner * 2.0 - 1.0;
                        float r = length(p);
                        if (r > 1.0) discard;
                        float alpha = smoothstep(1.0, 0.72, r) * 0.45;
                        gl_FragColor = vec4(vec3(0.353, 0.659, 0.910) * alpha, alpha);
                        return;
                    }
                    vec4 tex = texture2D(u_atlas, v_uv);
                    if (tex.a < 0.05) discard;
                    gl_FragColor = tex;
                }
            """.trimIndent()

            val vsh = compileShader(GLES20.GL_VERTEX_SHADER, vs)
            val fsh = compileShader(GLES20.GL_FRAGMENT_SHADER, fs)
            if (vsh == 0 || fsh == 0) return false
            val prog = GLES20.glCreateProgram()
            GLES20.glAttachShader(prog, vsh)
            GLES20.glAttachShader(prog, fsh)
            GLES20.glLinkProgram(prog)
            val status = IntArray(1)
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, status, 0)
            GLES20.glDeleteShader(vsh)
            GLES20.glDeleteShader(fsh)
            if (status[0] == 0) {
                GLES20.glDeleteProgram(prog)
                return false
            }
            program = prog
            uMvp = GLES20.glGetUniformLocation(prog, "u_mvp")
            uOrigin = GLES20.glGetUniformLocation(prog, "u_origin")
            uScale = GLES20.glGetUniformLocation(prog, "u_scale")
            uPxToNdc = GLES20.glGetUniformLocation(prog, "u_px_to_ndc")
            uSizePx = GLES20.glGetUniformLocation(prog, "u_size_px")
            uAnchorY = GLES20.glGetUniformLocation(prog, "u_anchor_y")
            uAnchorX = GLES20.glGetUniformLocation(prog, "u_anchor_x")
            uMode = GLES20.glGetUniformLocation(prog, "u_mode")
            uAtlas = GLES20.glGetUniformLocation(prog, "u_atlas")
            aRelPos = GLES20.glGetAttribLocation(prog, "a_rel_pos")
            aCorner = GLES20.glGetAttribLocation(prog, "a_corner")
            aSlot = GLES20.glGetAttribLocation(prog, "a_slot")
            return true
        }

        private fun compileShader(type: Int, src: String): Int {
            val sh = GLES20.glCreateShader(type)
            GLES20.glShaderSource(sh, src)
            GLES20.glCompileShader(sh)
            val status = IntArray(1)
            GLES20.glGetShaderiv(sh, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                GLES20.glDeleteShader(sh)
                return 0
            }
            return sh
        }

        private fun bindVertices(buf: FloatBuffer) {
            buf.position(0)
            GLES20.glVertexAttribPointer(aRelPos, 2, GLES20.GL_FLOAT, false, STRIDE_BYTES, buf)
            buf.position(2)
            GLES20.glVertexAttribPointer(aCorner, 2, GLES20.GL_FLOAT, false, STRIDE_BYTES, buf)
            buf.position(4)
            GLES20.glVertexAttribPointer(aSlot, 1, GLES20.GL_FLOAT, false, STRIDE_BYTES, buf)
            buf.position(0)
        }

        /**
         * Draws the pins from a copy in graphics memory, sent again only when the pins or their
         * 15° draw order change. Drawn straight from the app's memory, the driver copied every
         * pin's vertices (120 bytes each), on screen or not, on every frame.
         * Call under [dataLock]. False when the copy can't be used: then draw the old way.
         */
        private fun bindPinVbo(buf: FloatBuffer, count: Int, version: Int): Boolean {
            if (vboFailed) return false
            if (vboId == 0) {
                val ids = IntArray(1)
                GLES20.glGenBuffers(1, ids, 0)
                if (ids[0] == 0) {
                    vboFailed = true
                    return false
                }
                vboId = ids[0]
            }
            GLState.bindVertexBuffer(vboId)
            if (vboVersion != version) {
                // Clear errors left by earlier drawing, so the check below is about this upload.
                for (k in 0 until 8) if (GLES20.glGetError() == GLES20.GL_NO_ERROR) break
                buf.position(0)
                // A whole new store each time, so frames still being drawn keep the old one.
                GLES20.glBufferData(
                    GLES20.GL_ARRAY_BUFFER, count * VERTICES_PER_PIN * STRIDE_BYTES, buf, GLES20.GL_STATIC_DRAW
                )
                if (GLES20.glGetError() != GLES20.GL_NO_ERROR) {
                    // Out of graphics memory or refused: keep drawing the old way from now on.
                    GLState.bindVertexBuffer(0)
                    GLES20.glDeleteBuffers(1, intArrayOf(vboId), 0)
                    vboId = 0
                    vboVersion = -1
                    vboFailed = true
                    return false
                }
                vboVersion = version
            }
            GLES20.glVertexAttribPointer(aRelPos, 2, GLES20.GL_FLOAT, false, STRIDE_BYTES, 0)
            GLES20.glVertexAttribPointer(aCorner, 2, GLES20.GL_FLOAT, false, STRIDE_BYTES, 8)
            GLES20.glVertexAttribPointer(aSlot, 1, GLES20.GL_FLOAT, false, STRIDE_BYTES, 16)
            return true
        }

        override fun update(v: GLViewport) {
            if (!isReady) setReady(true)
        }

        override fun render(v: GLViewport) {
            val count: Int
            synchronized(dataLock) {
                if (vertexBuffer == null) return
                count = pinCount
            }
            if (count <= 0) return
            val viewW = v.width
            val viewH = v.height
            if (viewW <= 0f || viewH <= 0f) return
            if (!ensureProgram()) return
            ensureAtlasTexture()

            val worldScale = Tile.SIZE.toDouble() * v.pos.scale
            // Size by the distance the scale bar shows (110 dp): dots from 20 km, pins at 0.8
            // from 5 km, full size closer in. Far fewer pixels to paint when thousands overlap.
            val metersPerPx = 40075016.686 * kotlin.math.cos(Math.toRadians(v.pos.latitude)) / worldScale
            val scaleBarMeters = metersPerPx * density * SCALE_BAR_DP
            val dots = scaleBarMeters >= DOTS_FROM_METERS
            val sizeMult = if (scaleBarMeters >= SMALL_PINS_FROM_METERS) SMALL_PIN_SCALE else 1.0f
            val pinW = MapBitmaps.BOOKMARK_PIN_CANVAS_W_DP * density * DRAW_SCALE * sizeMult * quadFracW
            val pinH = MapBitmaps.BOOKMARK_PIN_CANVAS_H_DP * density * DRAW_SCALE * sizeMult * quadFracH
            val dotPx = DOT_DP * density

            GLState.useProgram(program)
            GLState.blend(true)
            GLState.test(false, false)
            GLState.bindVertexBuffer(0)
            GLState.bindElementBuffer(0)

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            GLES20.glUniform1i(uAtlas, 0)

            v.viewproj.setAsUniform(uMvp)
            GLES20.glUniform1f(uScale, worldScale.toFloat())
            GLES20.glUniform2f(uPxToNdc, 2f / viewW, 2f / viewH)
            GLES20.glEnableVertexAttribArray(aRelPos)
            GLES20.glEnableVertexAttribArray(aCorner)
            GLES20.glEnableVertexAttribArray(aSlot)

            val sel = selectedPin
            if (sel != null) {
                val sx = MercatorProjection.longitudeToX(sel.lng)
                val sy = MercatorProjection.latitudeToY(sel.lat)
                val haloPx = (36f * density).coerceIn(28f, 112f)
                GLES20.glUniform2f(
                    uOrigin,
                    ((sx - v.pos.x) * worldScale).toFloat(),
                    ((sy - v.pos.y) * worldScale).toFloat()
                )
                GLES20.glUniform2f(uSizePx, haloPx, haloPx)
                GLES20.glUniform1f(uAnchorY, 0.5f)
                GLES20.glUniform1f(uAnchorX, 0.5f)
                GLES20.glUniform1f(uMode, 1.0f)
                bindVertices(haloBuffer)
                GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, VERTICES_PER_PIN)
            }

            if (dots) {
                GLES20.glUniform2f(uSizePx, dotPx, dotPx)
                GLES20.glUniform1f(uAnchorY, 0.5f)
                GLES20.glUniform1f(uAnchorX, 0.5f)
                GLES20.glUniform1f(uMode, 2.0f)
            } else {
                GLES20.glUniform2f(uSizePx, pinW, pinH)
                GLES20.glUniform1f(uAnchorY, quadAnchorY)
                GLES20.glUniform1f(uAnchorX, quadAnchorX)
                GLES20.glUniform1f(uMode, 0.0f)
            }
            // Buffer, count and anchor are read and drawn under the lock: the builder writes only
            // the buffer that is not being drawn and swaps under this lock.
            synchronized(dataLock) {
                val drawBuf = vertexBuffer
                val drawCount = pinCount
                if (drawBuf != null && drawCount > 0) {
                    GLES20.glUniform2f(
                        uOrigin,
                        ((anchorX - v.pos.x) * worldScale).toFloat(),
                        ((anchorY - v.pos.y) * worldScale).toFloat()
                    )
                    if (!bindPinVbo(drawBuf, drawCount, dataVersion)) {
                        GLState.bindVertexBuffer(0)
                        bindVertices(drawBuf)
                    }
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, drawCount * VERTICES_PER_PIN)
                    // The halo and the selected pin are drawn from the app's memory.
                    GLState.bindVertexBuffer(0)
                }
            }

            // Selected pin again, larger and on top of its neighbours.
            if (sel != null) {
                val sx = MercatorProjection.longitudeToX(sel.lng)
                val sy = MercatorProjection.latitudeToY(sel.lat)
                GLES20.glUniform2f(
                    uOrigin,
                    ((sx - v.pos.x) * worldScale).toFloat(),
                    ((sy - v.pos.y) * worldScale).toFloat()
                )
                GLES20.glUniform2f(uSizePx, pinW * SELECTED_SCALE, pinH * SELECTED_SCALE)
                // Always a full pin, also when the others are dots.
                GLES20.glUniform1f(uAnchorY, quadAnchorY)
                GLES20.glUniform1f(uAnchorX, quadAnchorX)
                GLES20.glUniform1f(uMode, 0.0f)
                synchronized(dataLock) {
                    bindVertices(selectedBuffer)
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, VERTICES_PER_PIN)
                }
            }

            GLES20.glDisableVertexAttribArray(aRelPos)
            GLES20.glDisableVertexAttribArray(aCorner)
            GLES20.glDisableVertexAttribArray(aSlot)
            GLState.enableVertexArrays(-1, -1)
            GLState.useProgram(-1)
        }
    }
}
