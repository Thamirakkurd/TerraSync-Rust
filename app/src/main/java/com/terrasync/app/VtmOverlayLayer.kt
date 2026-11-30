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
import kotlin.math.cos
import kotlin.math.sin

/**
 * Lightweight OpenGL ES 2.0 overlay layer for Mapsforge VTM:
 * renders KML tracks, active/preview route lines, ruler line + waypoints, and the live GPS arrow.
 */
class VtmOverlayLayer(
    vtmMap: VtmMap,
    private val density: Float
) : Layer(vtmMap) {

    private data class LineBatch(
        val anchorX: Double,
        val anchorY: Double,
        val buf: FloatBuffer,
        val count: Int,
        val r: Float,
        val g: Float,
        val b: Float,
        val widthPx: Float
    )

    private val lock = Any()
    private var trackLines: List<LineBatch> = emptyList()
    private var routeLines: List<LineBatch> = emptyList()
    private var rulerLine: LineBatch? = null
    private var rulerPtsBuf: FloatBuffer? = null
    private var rulerPtsCount: Int = 0
    private var rulerAnchorX: Double = 0.0
    private var rulerAnchorY: Double = 0.0

    @Volatile private var gpsLat: Double = Double.NaN
    @Volatile private var gpsLng: Double = Double.NaN
    @Volatile private var gpsBearing: Float = 0f
    @Volatile private var tappedPoint: Pair<Double, Double>? = null

    private val gpsBuf: FloatBuffer = ByteBuffer.allocateDirect(6 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    init {
        mRenderer = OverlayRenderer()
    }

    private fun buildLineBatch(
        pts: List<Pair<Double, Double>>, // (lat, lng)
        colorInt: Int,
        widthDp: Float
    ): LineBatch? {
        if (pts.size < 2) return null
        val ax = MercatorProjection.longitudeToX(pts[0].second)
        val ay = MercatorProjection.latitudeToY(pts[0].first)
        val arr = FloatArray(pts.size * 2)
        var j = 0
        for ((lat, lng) in pts) {
            arr[j++] = (MercatorProjection.longitudeToX(lng) - ax).toFloat()
            arr[j++] = (MercatorProjection.latitudeToY(lat) - ay).toFloat()
        }
        val buf = ByteBuffer.allocateDirect(arr.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buf.put(arr)
        buf.position(0)
        return LineBatch(
            anchorX = ax,
            anchorY = ay,
            buf = buf,
            count = pts.size,
            r = Color.red(colorInt) / 255f,
            g = Color.green(colorInt) / 255f,
            b = Color.blue(colorInt) / 255f,
            widthPx = (widthDp * density).coerceIn(2f, 24f)
        )
    }

    fun setTracks(tracks: List<TrackItem>, hiddenLayerIds: Set<String>) {
        val out = ArrayList<LineBatch>()
        val trackCol = Color.parseColor("#06B6D4")
        for (t in tracks) {
            if (t.layerId in hiddenLayerIds) continue
            val pts = ArrayList<Pair<Double, Double>>()
            val raw = t.coords
            var start = 0
            val len = raw.length
            while (start < len) {
                val semi = raw.indexOf(';', start).let { if (it < 0) len else it }
                val comma = raw.indexOf(',', start)
                if (comma in (start + 1) until semi) {
                    val lng = raw.substring(start, comma).trim().toDoubleOrNull()
                    val comma2 = raw.indexOf(',', comma + 1).let { if (it < 0 || it > semi) semi else it }
                    val lat = raw.substring(comma + 1, comma2).trim().toDoubleOrNull()
                    if (lng != null && lat != null && lat.isFinite() && lng.isFinite()) {
                        pts.add(lat to lng)
                    }
                }
                start = semi + 1
            }
            buildLineBatch(pts, trackCol, 3.6f)?.let { out.add(it) }
        }
        synchronized(lock) { trackLines = out }
        mMap.updateMap(false)
    }

    fun setRoute(geomLngLat: List<Pair<Double, Double>>?, routeColorHex: String) {
        if (geomLngLat == null || geomLngLat.size < 2) {
            synchronized(lock) { routeLines = emptyList() }
            mMap.updateMap(false)
            return
        }
        val latLngs = geomLngLat.map { it.second to it.first }
        val casing = buildLineBatch(latLngs, Color.WHITE, 8.5f)
        val inner = buildLineBatch(latLngs, Color.parseColor(routeColorHex), 5.2f)
        synchronized(lock) {
            routeLines = listOfNotNull(casing, inner)
        }
        mMap.updateMap(false)
    }

    fun setRuler(points: List<GeoPoint>) {
        if (points.isEmpty()) {
            synchronized(lock) {
                rulerLine = null
                rulerPtsBuf = null
                rulerPtsCount = 0
            }
            mMap.updateMap(false)
            return
        }
        val orange = Color.parseColor("#F0651F")
        val line = if (points.size >= 2) {
            buildLineBatch(points.map { it.lat to it.lng }, orange, 3.8f)
        } else null
        val ax = MercatorProjection.longitudeToX(points[0].lng)
        val ay = MercatorProjection.latitudeToY(points[0].lat)
        val arr = FloatArray(points.size * 2)
        var j = 0
        for (pt in points) {
            arr[j++] = (MercatorProjection.longitudeToX(pt.lng) - ax).toFloat()
            arr[j++] = (MercatorProjection.latitudeToY(pt.lat) - ay).toFloat()
        }
        val buf = ByteBuffer.allocateDirect(arr.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buf.put(arr)
        buf.position(0)
        synchronized(lock) {
            rulerLine = line
            rulerAnchorX = ax
            rulerAnchorY = ay
            rulerPtsBuf = buf
            rulerPtsCount = points.size
        }
        mMap.updateMap(false)
    }

    fun setTappedPoint(lat: Double?, lng: Double?) {
        tappedPoint = if (lat != null && lng != null) lat to lng else null
        mMap.updateMap(false)
    }

    fun setGpsPose(lat: Double, lng: Double, bearing: Float) {
        gpsLat = lat
        gpsLng = lng
        gpsBearing = bearing
        mMap.updateMap(false)
    }

    private inner class OverlayRenderer : LayerRenderer() {
        private var program = 0
        private var uMvp = -1
        private var uOrigin = -1
        private var uScale = -1
        private var uColor = -1
        private var uPointSize = -1
        private var uMode = -1
        private var uAngle = -1
        private var aRelPos = -1

        private fun ensureProgram(): Boolean {
            if (program != 0) return true
            val vs = """
                uniform mat4 u_mvp;
                uniform vec2 u_origin;
                uniform float u_scale;
                uniform float u_point_size;
                attribute vec2 a_rel_pos;
                void main() {
                    vec2 worldPos = u_origin + a_rel_pos * u_scale;
                    gl_Position = u_mvp * vec4(worldPos, 0.0, 1.0);
                    gl_PointSize = u_point_size;
                }
            """.trimIndent()

            // u_mode: 0 = solid line, 1 = ruler dot (white fill + orange ring), 2 = GPS navigation arrow
            val fs = """
                precision mediump float;
                uniform vec4 u_color;
                uniform float u_mode;
                uniform float u_angle;
                void main() {
                    if (u_mode < 0.5) {
                        gl_FragColor = u_color;
                        return;
                    }
                    vec2 p = gl_PointCoord * 2.0 - 1.0;
                    if (u_mode > 2.5) {
                        float r = length(p);
                        if (r > 1.0) discard;
                        float a = smoothstep(1.0, 0.72, r) * u_color.a;
                        gl_FragColor = vec4(u_color.rgb * a, a);
                        return;
                    }
                    if (u_mode < 1.5) {
                        float r = length(p);
                        if (r > 1.0) discard;
                        vec3 col = (r > 0.68) ? u_color.rgb : vec3(1.0);
                        gl_FragColor = vec4(col, 1.0);
                        return;
                    }
                    // Rotated GPS arrow (u_angle in radians, 0 = North / up)
                    float c = cos(u_angle);
                    float s = sin(u_angle);
                    vec2 q = vec2(p.x * c + p.y * s, -p.x * s + p.y * c);
                    // Arrow tip at (0, -0.78), wings at (+/-0.56, 0.58), notch at (0, 0.25)
                    float inTri = step(-0.82, q.y) * step(q.y, 0.60);
                    float halfW = mix(0.0, 0.62, clamp((q.y + 0.82) / 1.42, 0.0, 1.0));
                    float inArrow = inTri * step(abs(q.x), halfW);
                    float notchY = 0.24 + abs(q.x) * 0.55;
                    if (inArrow < 0.5 || q.y > notchY) {
                        // Subtle blue halo circle
                        float r = length(p);
                        if (r > 0.92) discard;
                        gl_FragColor = vec4(vec3(0.114, 0.475, 0.945) * 0.18, 0.18);
                        return;
                    }
                    float borderW = mix(0.0, 0.46, clamp((q.y + 0.66) / 1.24, 0.0, 1.0));
                    float inInner = step(-0.66, q.y) * step(abs(q.x), borderW) * step(q.y, notchY - 0.12);
                    vec3 col = mix(vec3(1.0), u_color.rgb, inInner);
                    gl_FragColor = vec4(col, 1.0);
                }
            """.trimIndent()

            val vsh = compile(GLES20.GL_VERTEX_SHADER, vs)
            val fsh = compile(GLES20.GL_FRAGMENT_SHADER, fs)
            if (vsh == 0 || fsh == 0) return false
            val prog = GLES20.glCreateProgram()
            GLES20.glAttachShader(prog, vsh)
            GLES20.glAttachShader(prog, fsh)
            GLES20.glLinkProgram(prog)
            val st = IntArray(1)
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, st, 0)
            GLES20.glDeleteShader(vsh)
            GLES20.glDeleteShader(fsh)
            if (st[0] == 0) {
                GLES20.glDeleteProgram(prog)
                return false
            }
            program = prog
            uMvp = GLES20.glGetUniformLocation(prog, "u_mvp")
            uOrigin = GLES20.glGetUniformLocation(prog, "u_origin")
            uScale = GLES20.glGetUniformLocation(prog, "u_scale")
            uColor = GLES20.glGetUniformLocation(prog, "u_color")
            uPointSize = GLES20.glGetUniformLocation(prog, "u_point_size")
            uMode = GLES20.glGetUniformLocation(prog, "u_mode")
            uAngle = GLES20.glGetUniformLocation(prog, "u_angle")
            aRelPos = GLES20.glGetAttribLocation(prog, "a_rel_pos")
            return true
        }

        private fun compile(type: Int, src: String): Int {
            val sh = GLES20.glCreateShader(type)
            GLES20.glShaderSource(sh, src)
            GLES20.glCompileShader(sh)
            val st = IntArray(1)
            GLES20.glGetShaderiv(sh, GLES20.GL_COMPILE_STATUS, st, 0)
            if (st[0] == 0) {
                GLES20.glDeleteShader(sh)
                return 0
            }
            return sh
        }

        override fun update(v: GLViewport) {
            if (!isReady) setReady(true)
        }

        override fun render(v: GLViewport) {
            val tLines: List<LineBatch>
            val rLines: List<LineBatch>
            val rl: LineBatch?
            val rBuf: FloatBuffer?
            val rCnt: Int
            val rax: Double
            val ray: Double
            synchronized(lock) {
                tLines = trackLines
                rLines = routeLines
                rl = rulerLine
                rBuf = rulerPtsBuf
                rCnt = rulerPtsCount
                rax = rulerAnchorX
                ray = rulerAnchorY
            }
            val hasGps = gpsLat.isFinite() && gpsLng.isFinite()
            // Lines (tracks, route, ruler line) are drawn by VtmLineLayer; this layer only draws points.
            if (rCnt == 0 && !hasGps && tappedPoint == null) return
            if (!ensureProgram()) return

            val worldScale = Tile.SIZE.toDouble() * v.pos.scale

            GLState.useProgram(program)
            GLState.blend(true)
            GLState.test(false, false)
            GLState.bindVertexBuffer(0)
            GLState.bindElementBuffer(0)

            v.viewproj.setAsUniform(uMvp)
            GLES20.glUniform1f(uScale, worldScale.toFloat())
            GLES20.glEnableVertexAttribArray(aRelPos)

            fun drawLine(b: LineBatch) {
                GLES20.glUniform2f(
                    uOrigin,
                    ((b.anchorX - v.pos.x) * worldScale).toFloat(),
                    ((b.anchorY - v.pos.y) * worldScale).toFloat()
                )
                GLES20.glUniform4f(uColor, b.r, b.g, b.b, 1.0f)
                GLES20.glUniform1f(uMode, 0.0f)
                GLES20.glLineWidth(b.widthPx)
                b.buf.position(0)
                GLES20.glVertexAttribPointer(aRelPos, 2, GLES20.GL_FLOAT, false, 8, b.buf)
                GLES20.glDrawArrays(GLES20.GL_LINE_STRIP, 0, b.count)
            }


            if (rBuf != null && rCnt > 0) {
                GLES20.glUniform2f(
                    uOrigin,
                    ((rax - v.pos.x) * worldScale).toFloat(),
                    ((ray - v.pos.y) * worldScale).toFloat()
                )
                GLES20.glUniform4f(uColor, 0.941f, 0.396f, 0.122f, 1.0f) // #F0651F
                GLES20.glUniform1f(uMode, 1.0f)
                GLES20.glUniform1f(uPointSize, (16f * density).coerceIn(14f, 52f))
                rBuf.position(0)
                GLES20.glVertexAttribPointer(aRelPos, 2, GLES20.GL_FLOAT, false, 8, rBuf)
                GLES20.glDrawArrays(GLES20.GL_POINTS, 0, rCnt)
            }

            val tap = tappedPoint
            if (tap != null) {
                val tx = MercatorProjection.longitudeToX(tap.second)
                val ty = MercatorProjection.latitudeToY(tap.first)
                gpsBuf.position(0)
                gpsBuf.put(0f)
                gpsBuf.put(0f)
                gpsBuf.position(0)
                GLES20.glUniform2f(
                    uOrigin,
                    ((tx - v.pos.x) * worldScale).toFloat(),
                    ((ty - v.pos.y) * worldScale).toFloat()
                )
                GLES20.glUniform1f(uMode, 3.0f)
                GLES20.glVertexAttribPointer(aRelPos, 2, GLES20.GL_FLOAT, false, 8, gpsBuf)
                GLES20.glUniform4f(uColor, 0.114f, 0.475f, 0.945f, 0.32f)
                GLES20.glUniform1f(uPointSize, (22f * density).coerceIn(24f, 64f))
                GLES20.glDrawArrays(GLES20.GL_POINTS, 0, 1)
                GLES20.glUniform4f(uColor, 0.114f, 0.475f, 0.945f, 1.0f)
                GLES20.glUniform1f(uPointSize, (10f * density).coerceIn(12f, 28f))
                GLES20.glDrawArrays(GLES20.GL_POINTS, 0, 1)
            }

            if (hasGps) {
                val gx = MercatorProjection.longitudeToX(gpsLng)
                val gy = MercatorProjection.latitudeToY(gpsLat)
                gpsBuf.position(0)
                gpsBuf.put(0f)
                gpsBuf.put(0f)
                gpsBuf.position(0)
                GLES20.glUniform2f(
                    uOrigin,
                    ((gx - v.pos.x) * worldScale).toFloat(),
                    ((gy - v.pos.y) * worldScale).toFloat()
                )
                GLES20.glUniform4f(uColor, 0.114f, 0.475f, 0.945f, 1.0f) // #1D79F1
                GLES20.glUniform1f(uMode, 2.0f)
                // VTM map bearing is the negative of a compass heading, so the arrow's on-screen
                // angle is heading + map bearing (0 when the map is heading-up).
                val relBearing = Math.toRadians((gpsBearing + v.pos.bearing).toDouble()).toFloat()
                GLES20.glUniform1f(uAngle, relBearing)
                // 40 dp, like v3's 38 dp bitmap arrow (the 30 dp version looked too small).
                GLES20.glUniform1f(uPointSize, (40f * density).coerceIn(36f, 160f))
                GLES20.glVertexAttribPointer(aRelPos, 2, GLES20.GL_FLOAT, false, 8, gpsBuf)
                GLES20.glDrawArrays(GLES20.GL_POINTS, 0, 1)
            }

            GLES20.glDisableVertexAttribArray(aRelPos)
            GLState.enableVertexArrays(-1, -1)
            GLState.useProgram(-1)
        }
    }
}
