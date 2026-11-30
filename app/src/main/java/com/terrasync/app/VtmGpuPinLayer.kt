package com.terrasync.app

import android.graphics.Color
import android.opengl.GLES20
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
 * Single-batch OpenGL ES 2.0 teardrop pin renderer for Mapsforge VTM.
 * Draws 20,000+ pins in 1 draw call using anchor-relative Mercator offsets
 * for millimeter precision at z20 with zero per-frame CPU buffer rebuilds.
 */
class VtmGpuPinLayer(
    vtmMap: VtmMap,
    private val density: Float
) : Layer(vtmMap) {

    @Volatile private var currentPins: List<PinItem> = emptyList()
    @Volatile private var selectedPin: PinItem? = null

    private val dataLock = Any()
    private var vertexBuffer: FloatBuffer? = null
    private var vertexCount: Int = 0
    private var anchorX: Double = 0.0
    private var anchorY: Double = 0.0
    private var haloBuffer: FloatBuffer = ByteBuffer.allocateDirect(5 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    init {
        mRenderer = PinBatchRenderer()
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

        // Order: Done -> Issue -> Pending (Pending drawn on top for field visibility)
        val ordered = ArrayList<PinItem>(pins.size)
        for (p in pins) if (PinStatus.fromRaw(p.status) == PinStatus.DONE) ordered.add(p)
        for (p in pins) if (PinStatus.fromRaw(p.status) == PinStatus.ISSUE) ordered.add(p)
        for (p in pins) if (PinStatus.fromRaw(p.status) == PinStatus.PENDING) ordered.add(p)

        val ax = MercatorProjection.longitudeToX(ordered[0].lng)
        val ay = MercatorProjection.latitudeToY(ordered[0].lat)

        val doneCol = Color.parseColor(PinStatus.DONE.colorHex)
        val issueCol = Color.parseColor(PinStatus.ISSUE.colorHex)
        val pendCol = Color.parseColor(PinStatus.PENDING.colorHex)

        val dr = Color.red(doneCol) / 255f
        val dg = Color.green(doneCol) / 255f
        val db = Color.blue(doneCol) / 255f
        val ir = Color.red(issueCol) / 255f
        val ig = Color.green(issueCol) / 255f
        val ib = Color.blue(issueCol) / 255f
        val pr = Color.red(pendCol) / 255f
        val pg = Color.green(pendCol) / 255f
        val pb = Color.blue(pendCol) / 255f

        val floats = FloatArray(ordered.size * 5)
        var j = 0
        for (p in ordered) {
            val mx = MercatorProjection.longitudeToX(p.lng)
            val my = MercatorProjection.latitudeToY(p.lat)
            floats[j++] = (mx - ax).toFloat()
            floats[j++] = (my - ay).toFloat()
            when (PinStatus.fromRaw(p.status)) {
                PinStatus.DONE -> { floats[j++] = dr; floats[j++] = dg; floats[j++] = db }
                PinStatus.ISSUE -> { floats[j++] = ir; floats[j++] = ig; floats[j++] = ib }
                PinStatus.PENDING -> { floats[j++] = pr; floats[j++] = pg; floats[j++] = pb }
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

    private inner class PinBatchRenderer : LayerRenderer() {
        private var program = 0
        private var uMvp = -1
        private var uOrigin = -1
        private var uScale = -1
        private var uPointSize = -1
        private var uMode = -1
        private var aRelPos = -1
        private var aColor = -1

        private fun ensureProgram(): Boolean {
            if (program != 0) return true
            val vs = """
                uniform mat4 u_mvp;
                uniform vec2 u_origin;
                uniform float u_scale;
                uniform float u_point_size;
                attribute vec2 a_rel_pos;
                attribute vec3 a_color;
                varying vec3 v_color;
                void main() {
                    vec2 worldPos = u_origin + a_rel_pos * u_scale;
                    gl_Position = u_mvp * vec4(worldPos, 0.0, 1.0);
                    gl_PointSize = u_point_size;
                    v_color = a_color;
                }
            """.trimIndent()

            val fs = """
                precision mediump float;
                uniform float u_mode;
                varying vec3 v_color;
                void main() {
                    vec2 p = gl_PointCoord * 2.0 - 1.0;
                    if (u_mode > 0.5) {
                        float r = length(p);
                        if (r > 1.0) discard;
                        float alpha = smoothstep(1.0, 0.82, r) * 0.88;
                        gl_FragColor = vec4(v_color, alpha);
                        return;
                    }
                    // Teardrop pin shifted so bottom tip sits near center
                    vec2 c = vec2(p.x, p.y + 0.24);
                    float headR = length(c);
                    float inHead = step(headR, 0.54);
                    float tailY = (p.y - 0.12) / 0.80;
                    float tailHalfW = mix(0.46, 0.0, clamp(tailY, 0.0, 1.0));
                    float inTail = step(0.0, tailY) * step(tailY, 1.0) * step(abs(p.x), tailHalfW);
                    float inside = max(inHead, inTail);
                    if (inside < 0.5) discard;

                    // White outer rim + white center hole
                    float outerHead = step(headR, 0.45);
                    float innerTailW = mix(0.36, 0.0, clamp(tailY, 0.0, 1.0));
                    float innerTail = step(0.0, tailY) * step(tailY, 0.92) * step(abs(p.x), innerTailW);
                    float inFill = max(outerHead, innerTail);
                    float inHole = step(headR, 0.18);

                    vec3 col = mix(vec3(1.0), v_color, inFill);
                    col = mix(col, vec3(1.0), inHole);
                    gl_FragColor = vec4(col, 1.0);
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
            aRelPos = GLES20.glGetAttribLocation(prog, "a_rel_pos")
            aColor = GLES20.glGetAttribLocation(prog, "a_color")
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

            val zoom = if (v.pos.scale > 0.0) ln(v.pos.scale) / ln(2.0) else 11.0
            val sizeMult = when {
                zoom < 8.0 -> 0.52f
                zoom < 11.5 -> 0.74f
                else -> 1.0f
            }
            val pointPx = (30f * density * sizeMult).coerceIn(14f, 96f)
            val worldScale = Tile.SIZE.toDouble() * v.pos.scale

            GLState.useProgram(program)
            GLState.blend(true)
            GLState.test(false, false)
            GLState.bindVertexBuffer(0)
            GLState.bindElementBuffer(0)

            v.viewproj.setAsUniform(uMvp)
            GLES20.glUniform1f(uScale, worldScale.toFloat())
            GLES20.glEnableVertexAttribArray(aRelPos)
            GLES20.glEnableVertexAttribArray(aColor)

            // 1. Optional selected pin blue halo
            val sel = selectedPin
            if (sel != null) {
                val sx = MercatorProjection.longitudeToX(sel.lng)
                val sy = MercatorProjection.latitudeToY(sel.lat)
                haloBuffer.position(0)
                haloBuffer.put(0f)
                haloBuffer.put(0f)
                haloBuffer.put(0.353f) // #5AA8E8
                haloBuffer.put(0.659f)
                haloBuffer.put(0.910f)
                haloBuffer.position(0)

                GLES20.glUniform2f(
                    uOrigin,
                    ((sx - v.pos.x) * worldScale).toFloat(),
                    ((sy - v.pos.y) * worldScale).toFloat()
                )
                GLES20.glUniform1f(uPointSize, (32f * density).coerceIn(24f, 110f))
                GLES20.glUniform1f(uMode, 1.0f)
                GLES20.glVertexAttribPointer(aRelPos, 2, GLES20.GL_FLOAT, false, 20, haloBuffer)
                haloBuffer.position(2)
                GLES20.glVertexAttribPointer(aColor, 3, GLES20.GL_FLOAT, false, 20, haloBuffer)
                GLES20.glDrawArrays(GLES20.GL_POINTS, 0, 1)
            }

            // 2. All pins in 1 batch
            GLES20.glUniform2f(
                uOrigin,
                ((ax - v.pos.x) * worldScale).toFloat(),
                ((ay - v.pos.y) * worldScale).toFloat()
            )
            GLES20.glUniform1f(uPointSize, pointPx)
            GLES20.glUniform1f(uMode, 0.0f)
            buf.position(0)
            GLES20.glVertexAttribPointer(aRelPos, 2, GLES20.GL_FLOAT, false, 20, buf)
            buf.position(2)
            GLES20.glVertexAttribPointer(aColor, 3, GLES20.GL_FLOAT, false, 20, buf)
            GLES20.glDrawArrays(GLES20.GL_POINTS, 0, count)

            GLES20.glDisableVertexAttribArray(aRelPos)
            GLES20.glDisableVertexAttribArray(aColor)
            GLState.enableVertexArrays(-1, -1)
            GLState.useProgram(-1)
        }
    }
}
