package com.terrasync.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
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
import kotlin.math.ln

/**
 * Single-batch OpenGL ES 2.0 pin renderer for Mapsforge VTM.
 * Uses TerraSync's exact MapBitmaps pin artwork packed into a 3-slot GPU texture atlas
 * (Done / Issue / Pending) for pixel-perfect pins at 120 FPS.
 */
class VtmGpuPinLayer(
    private val context: Context,
    vtmMap: VtmMap,
    private val density: Float
) : Layer(vtmMap) {

    @Volatile private var currentPins: List<PinItem> = emptyList()
    @Volatile private var selectedPin: PinItem? = null
    @Volatile private var atlasDirty: Boolean = true

    private val dataLock = Any()
    private var vertexBuffer: FloatBuffer? = null
    private var vertexCount: Int = 0
    private var anchorX: Double = 0.0
    private var anchorY: Double = 0.0
    private var haloBuffer: FloatBuffer = ByteBuffer.allocateDirect(3 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    init {
        mRenderer = PinBatchRenderer()
    }

    fun invalidatePinStyle() {
        atlasDirty = true
        mMap.updateMap(false)
    }

    fun setPins(pins: List<PinItem>) {
        currentPins = pins
        if (pins.isEmpty()) {
            synchronized(dataLock) {
                vertexBuffer = null
                vertexCount = 0
            }
            mMap.updateMap(false)
            return
        }

        val ordered = ArrayList<PinItem>(pins.size)
        for (p in pins) if (PinStatus.fromRaw(p.status) == PinStatus.DONE) ordered.add(p)
        for (p in pins) if (PinStatus.fromRaw(p.status) == PinStatus.ISSUE) ordered.add(p)
        for (p in pins) if (PinStatus.fromRaw(p.status) == PinStatus.PENDING) ordered.add(p)

        val ax = MercatorProjection.longitudeToX(ordered[0].lng)
        val ay = MercatorProjection.latitudeToY(ordered[0].lat)

        // 3 floats per pin: relX, relY, slotIndex (0=Done, 1=Issue, 2=Pending)
        val floats = FloatArray(ordered.size * 3)
        var j = 0
        for (p in ordered) {
            val mx = MercatorProjection.longitudeToX(p.lng)
            val my = MercatorProjection.latitudeToY(p.lat)
            floats[j++] = (mx - ax).toFloat()
            floats[j++] = (my - ay).toFloat()
            floats[j++] = when (PinStatus.fromRaw(p.status)) {
                PinStatus.DONE -> 0f
                PinStatus.ISSUE -> 1f
                PinStatus.PENDING -> 2f
            }
        }

        val buf = ByteBuffer.allocateDirect(floats.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buf.put(floats)
        buf.position(0)

        synchronized(dataLock) {
            anchorX = ax
            anchorY = ay
            vertexBuffer = buf
            vertexCount = ordered.size
        }
        mMap.updateMap(false)
    }

    fun setSelectedPin(pin: PinItem?) {
        selectedPin = pin
        mMap.updateMap(false)
    }

    fun hitTest(screenX: Float, screenY: Float, mpp: Double): PinItem? {
        val pins = currentPins
        if (pins.isEmpty()) return null
        val tapGeo = mMap.viewport().fromScreenPoint(screenX, screenY) ?: return null
        val radiusM = (28f * density * mpp).coerceAtLeast(12.0)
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

    private fun buildPinAtlas(): Bitmap {
        val cell = 128
        val atlas = Bitmap.createBitmap(cell * 3, cell, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(atlas)
        val style = DevicePrefs.getMapPinStyle(context)
        val hexes = arrayOf(PinStatus.DONE.colorHex, PinStatus.ISSUE.colorHex, PinStatus.PENDING.colorHex)
        for (i in hexes.indices) {
            val bmp = if (style == MapPinStyle.CONCEPT) {
                MapBitmaps.createConceptDropletPin(context, hexes[i], scale = 1.0f)
            } else {
                MapBitmaps.createBookmarkPin(context, hexes[i], scale = 1.0f)
            }
            // Fit inside upper-center of cell so bottom tip sits near center
            val scale = (cell * 0.88f) / maxOf(bmp.width, bmp.height).coerceAtLeast(1)
            val dw = (bmp.width * scale).toInt()
            val dh = (bmp.height * scale).toInt()
            val left = i * cell + (cell - dw) / 2
            val top = (cell - dh) / 2
            canvas.drawBitmap(bmp, null, Rect(left, top, left + dw, top + dh), null)
        }
        return atlas
    }

    private inner class PinBatchRenderer : LayerRenderer() {
        private var program = 0
        private var textureId = 0
        private var uMvp = -1
        private var uOrigin = -1
        private var uScale = -1
        private var uPointSize = -1
        private var uMode = -1
        private var uAtlas = -1
        private var aRelPos = -1
        private var aSlot = -1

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
            val vs = """
                uniform mat4 u_mvp;
                uniform vec2 u_origin;
                uniform float u_scale;
                uniform float u_point_size;
                attribute vec2 a_rel_pos;
                attribute float a_slot;
                varying float v_slot;
                void main() {
                    vec2 worldPos = u_origin + a_rel_pos * u_scale;
                    gl_Position = u_mvp * vec4(worldPos, 0.0, 1.0);
                    gl_PointSize = u_point_size;
                    v_slot = a_slot;
                }
            """.trimIndent()

            val fs = """
                precision mediump float;
                uniform float u_mode;
                uniform sampler2D u_atlas;
                varying float v_slot;
                void main() {
                    if (u_mode > 0.5) {
                        vec2 p = gl_PointCoord * 2.0 - 1.0;
                        float r = length(p);
                        if (r > 1.0) discard;
                        float alpha = smoothstep(1.0, 0.78, r) * 0.42;
                        gl_FragColor = vec4(0.353, 0.659, 0.910, alpha);
                        return;
                    }
                    float u = (v_slot + gl_PointCoord.x) / 3.0;
                    vec4 tex = texture2D(u_atlas, vec2(u, gl_PointCoord.y));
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
            uPointSize = GLES20.glGetUniformLocation(prog, "u_point_size")
            uMode = GLES20.glGetUniformLocation(prog, "u_mode")
            uAtlas = GLES20.glGetUniformLocation(prog, "u_atlas")
            aRelPos = GLES20.glGetAttribLocation(prog, "a_rel_pos")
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

        override fun update(v: GLViewport) {
            if (!isReady) setReady(true)
        }

        override fun render(v: GLViewport) {
            val buf: FloatBuffer
            val count: Int
            val ax: Double
            val ay: Double
            synchronized(dataLock) {
                buf = vertexBuffer ?: return
                count = vertexCount
                ax = anchorX
                ay = anchorY
            }
            if (count <= 0) return
            if (!ensureProgram()) return
            ensureAtlasTexture()

            val zoom = if (v.pos.scale > 0.0) ln(v.pos.scale) / ln(2.0) else 11.0
            val sizeMult = when {
                zoom < 8.0 -> 0.56f
                zoom < 11.5 -> 0.78f
                else -> 1.0f
            }
            val pointPx = (36f * density * sizeMult).coerceIn(18f, 116f)
            val worldScale = Tile.SIZE.toDouble() * v.pos.scale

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
            GLES20.glEnableVertexAttribArray(aRelPos)
            GLES20.glEnableVertexAttribArray(aSlot)

            val sel = selectedPin
            if (sel != null) {
                val sx = MercatorProjection.longitudeToX(sel.lng)
                val sy = MercatorProjection.latitudeToY(sel.lat)
                haloBuffer.position(0)
                haloBuffer.put(0f)
                haloBuffer.put(0f)
                haloBuffer.put(0f)
                haloBuffer.position(0)

                GLES20.glUniform2f(
                    uOrigin,
                    ((sx - v.pos.x) * worldScale).toFloat(),
                    ((sy - v.pos.y) * worldScale).toFloat()
                )
                GLES20.glUniform1f(uPointSize, (44f * density).coerceIn(32f, 136f))
                GLES20.glUniform1f(uMode, 1.0f)
                GLES20.glVertexAttribPointer(aRelPos, 2, GLES20.GL_FLOAT, false, 12, haloBuffer)
                haloBuffer.position(2)
                GLES20.glVertexAttribPointer(aSlot, 1, GLES20.GL_FLOAT, false, 12, haloBuffer)
                GLES20.glDrawArrays(GLES20.GL_POINTS, 0, 1)
            }

            GLES20.glUniform2f(
                uOrigin,
                ((ax - v.pos.x) * worldScale).toFloat(),
                ((ay - v.pos.y) * worldScale).toFloat()
            )
            GLES20.glUniform1f(uPointSize, pointPx)
            GLES20.glUniform1f(uMode, 0.0f)
            buf.position(0)
            GLES20.glVertexAttribPointer(aRelPos, 2, GLES20.GL_FLOAT, false, 12, buf)
            buf.position(2)
            GLES20.glVertexAttribPointer(aSlot, 1, GLES20.GL_FLOAT, false, 12, buf)
            GLES20.glDrawArrays(GLES20.GL_POINTS, 0, count)

            GLES20.glDisableVertexAttribArray(aRelPos)
            GLES20.glDisableVertexAttribArray(aSlot)
            GLState.enableVertexArrays(-1, -1)
            GLState.useProgram(-1)
        }
    }
}
