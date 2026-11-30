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
import kotlin.math.sqrt

/**
 * Smooth map lines: constant on-screen width, anti-aliased edges, round joins and caps,
 * an optional casing (outline), and optional dashes (walking routes).
 *
 * Each segment is a screen-aligned quad extruded in the vertex shader; each vertex of a solid
 * line also gets a small disc, which gives the round joins and caps. Dashes are cut on the CPU
 * every frame so their length stays constant in pixels at any zoom.
 */
open class VtmLineLayer(
    vtmMap: VtmMap,
    private val density: Float
) : Layer(vtmMap) {

    data class Style(
        val color: Int,
        val widthDp: Float,
        val casingColor: Int = Color.TRANSPARENT,
        val casingWidthDp: Float = 0f,
        val dashDp: Float = 0f,
        val gapDp: Float = 0f
    ) {
        val dashed: Boolean get() = dashDp > 0f && gapDp > 0f
        val hasCasing: Boolean get() = casingWidthDp > widthDp && Color.alpha(casingColor) > 0
    }

    /** Points are (lat, lng). */
    class Line(val points: List<Pair<Double, Double>>, val style: Style)

    private class Prepared(
        val style: Style,
        val anchorX: Double,
        val anchorY: Double,
        val rel: FloatArray,          // x0,y0,x1,y1,... relative to the anchor (world units)
        val segments: FloatBuffer?,   // solid lines only
        val segmentVerts: Int,
        val discs: FloatBuffer?,
        val discVerts: Int
    )

    private val lock = Any()
    private var prepared: List<Prepared> = emptyList()

    init {
        mRenderer = LineRenderer()
    }

    fun setLines(lines: List<Line>) {
        val out = ArrayList<Prepared>(lines.size)
        for (line in lines) {
            val pts = line.points
            if (pts.size < 2) continue
            val ax = MercatorProjection.longitudeToX(pts[0].second)
            val ay = MercatorProjection.latitudeToY(pts[0].first)
            val rel = FloatArray(pts.size * 2)
            var j = 0
            for ((lat, lng) in pts) {
                rel[j++] = (MercatorProjection.longitudeToX(lng) - ax).toFloat()
                rel[j++] = (MercatorProjection.latitudeToY(lat) - ay).toFloat()
            }
            if (line.style.dashed) {
                out.add(Prepared(line.style, ax, ay, rel, null, 0, null, 0))
            } else {
                val n = pts.size
                val seg = FloatArray((n - 1) * SEG_VERTS * SEG_FLOATS)
                var k = 0
                for (i in 0 until n - 1) {
                    k = putSegment(seg, k, rel[i * 2], rel[i * 2 + 1], rel[i * 2 + 2], rel[i * 2 + 3])
                }
                val disc = FloatArray(n * DISC_VERTS * DISC_FLOATS)
                var d = 0
                for (i in 0 until n) d = putDisc(disc, d, rel[i * 2], rel[i * 2 + 1])
                out.add(Prepared(line.style, ax, ay, rel, toBuffer(seg), (n - 1) * SEG_VERTS, toBuffer(disc), n * DISC_VERTS))
            }
        }
        synchronized(lock) { prepared = out }
        mMap.updateMap(false)
    }

    fun clearLines() = setLines(emptyList())

    /**
     * Many solid lines sharing a few styles (contours): all lines of one style go into one
     * buffer drawn with a single call, instead of one call per line.
     */
    fun setBatchedLines(lines: List<Line>) {
        val byStyle = LinkedHashMap<Style, MutableList<List<Pair<Double, Double>>>>()
        for (line in lines) {
            if (line.points.size < 2) continue
            byStyle.getOrPut(line.style) { ArrayList() }.add(line.points)
        }
        val out = ArrayList<Prepared>(byStyle.size)
        for ((style, group) in byStyle) {
            val first = group[0][0]
            val ax = MercatorProjection.longitudeToX(first.second)
            val ay = MercatorProjection.latitudeToY(first.first)
            var segCount = 0
            var ptCount = 0
            for (pts in group) {
                segCount += pts.size - 1
                ptCount += pts.size
            }
            val seg = FloatArray(segCount * SEG_VERTS * SEG_FLOATS)
            val disc = FloatArray(ptCount * DISC_VERTS * DISC_FLOATS)
            var k = 0
            var d = 0
            for (pts in group) {
                var px = 0f
                var py = 0f
                for ((i, p) in pts.withIndex()) {
                    val x = (MercatorProjection.longitudeToX(p.second) - ax).toFloat()
                    val y = (MercatorProjection.latitudeToY(p.first) - ay).toFloat()
                    if (i > 0) k = putSegment(seg, k, px, py, x, y)
                    d = putDisc(disc, d, x, y)
                    px = x
                    py = y
                }
            }
            out.add(
                Prepared(
                    style, ax, ay, FloatArray(0),
                    toBuffer(seg), segCount * SEG_VERTS, toBuffer(disc), ptCount * DISC_VERTS
                )
            )
        }
        synchronized(lock) { prepared = out }
        mMap.updateMap(false)
    }

    private inner class LineRenderer : LayerRenderer() {
        private var segProgram = 0
        private var discProgram = 0
        // Segment program locations
        private var sMvp = -1; private var sOrigin = -1; private var sScale = -1; private var sViewport = -1
        private var sHalf = -1; private var sColor = -1
        private var aStart = -1; private var aEnd = -1; private var aSide = -1; private var aT = -1
        // Disc program locations
        private var dMvp = -1; private var dOrigin = -1; private var dScale = -1; private var dViewport = -1
        private var dHalf = -1; private var dColor = -1
        private var aCenter = -1; private var aCorner = -1

        private var dashBuffer: FloatBuffer = allocate(64 * SEG_VERTS * SEG_FLOATS)

        override fun update(v: GLViewport) {
            if (!isReady) setReady(true)
        }

        private fun ensurePrograms(): Boolean {
            if (segProgram != 0 && discProgram != 0) return true
            // Endpoints are projected to clip space; the quad is pushed sideways by the screen-space
            // normal of the segment, so the width is the same in pixels at any zoom, rotation or tilt.
            val segVs = """
                uniform mat4 u_mvp;
                uniform vec2 u_origin;
                uniform float u_scale;
                uniform vec2 u_viewport;
                uniform mediump float u_half;
                attribute vec2 a_start;
                attribute vec2 a_end;
                attribute float a_side;
                attribute float a_t;
                varying float v_dist;
                void main() {
                    vec4 p0 = u_mvp * vec4(u_origin + a_start * u_scale, 0.0, 1.0);
                    vec4 p1 = u_mvp * vec4(u_origin + a_end * u_scale, 0.0, 1.0);
                    vec2 s0 = p0.xy / p0.w * 0.5 * u_viewport;
                    vec2 s1 = p1.xy / p1.w * 0.5 * u_viewport;
                    vec2 d = s1 - s0;
                    float len = length(d);
                    vec2 dir = len > 0.0001 ? d / len : vec2(1.0, 0.0);
                    vec2 nrm = vec2(-dir.y, dir.x);
                    vec4 p = mix(p0, p1, a_t);
                    float w = u_half + 1.0;
                    p.xy += nrm * a_side * w / (0.5 * u_viewport) * p.w;
                    gl_Position = p;
                    v_dist = a_side * w;
                }
            """.trimIndent()
            val segFs = """
                precision mediump float;
                uniform vec4 u_color;
                uniform float u_half;
                varying float v_dist;
                void main() {
                    float a = clamp(u_half + 0.5 - abs(v_dist), 0.0, 1.0);
                    gl_FragColor = u_color * a;
                }
            """.trimIndent()
            val discVs = """
                uniform mat4 u_mvp;
                uniform vec2 u_origin;
                uniform float u_scale;
                uniform vec2 u_viewport;
                uniform mediump float u_half;
                attribute vec2 a_center;
                attribute vec2 a_corner;
                varying vec2 v_px;
                void main() {
                    vec4 p = u_mvp * vec4(u_origin + a_center * u_scale, 0.0, 1.0);
                    float r = u_half + 1.0;
                    p.xy += a_corner * r / (0.5 * u_viewport) * p.w;
                    gl_Position = p;
                    v_px = a_corner * r;
                }
            """.trimIndent()
            val discFs = """
                precision mediump float;
                uniform vec4 u_color;
                uniform float u_half;
                varying vec2 v_px;
                void main() {
                    float a = clamp(u_half + 0.5 - length(v_px), 0.0, 1.0);
                    if (a <= 0.0) discard;
                    gl_FragColor = u_color * a;
                }
            """.trimIndent()
            val sp = link(segVs, segFs) ?: return false
            val dp = link(discVs, discFs) ?: run { GLES20.glDeleteProgram(sp); return false }
            segProgram = sp
            sMvp = GLES20.glGetUniformLocation(sp, "u_mvp")
            sOrigin = GLES20.glGetUniformLocation(sp, "u_origin")
            sScale = GLES20.glGetUniformLocation(sp, "u_scale")
            sViewport = GLES20.glGetUniformLocation(sp, "u_viewport")
            sHalf = GLES20.glGetUniformLocation(sp, "u_half")
            sColor = GLES20.glGetUniformLocation(sp, "u_color")
            aStart = GLES20.glGetAttribLocation(sp, "a_start")
            aEnd = GLES20.glGetAttribLocation(sp, "a_end")
            aSide = GLES20.glGetAttribLocation(sp, "a_side")
            aT = GLES20.glGetAttribLocation(sp, "a_t")
            discProgram = dp
            dMvp = GLES20.glGetUniformLocation(dp, "u_mvp")
            dOrigin = GLES20.glGetUniformLocation(dp, "u_origin")
            dScale = GLES20.glGetUniformLocation(dp, "u_scale")
            dViewport = GLES20.glGetUniformLocation(dp, "u_viewport")
            dHalf = GLES20.glGetUniformLocation(dp, "u_half")
            dColor = GLES20.glGetUniformLocation(dp, "u_color")
            aCenter = GLES20.glGetAttribLocation(dp, "a_center")
            aCorner = GLES20.glGetAttribLocation(dp, "a_corner")
            return true
        }

        private fun link(vs: String, fs: String): Int? {
            val v = compile(GLES20.GL_VERTEX_SHADER, vs)
            val f = compile(GLES20.GL_FRAGMENT_SHADER, fs)
            if (v == 0 || f == 0) return null
            val prog = GLES20.glCreateProgram()
            GLES20.glAttachShader(prog, v)
            GLES20.glAttachShader(prog, f)
            GLES20.glLinkProgram(prog)
            val st = IntArray(1)
            GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, st, 0)
            GLES20.glDeleteShader(v)
            GLES20.glDeleteShader(f)
            if (st[0] == 0) {
                android.util.Log.w("VtmLineLayer", "Line shader link failed: " + GLES20.glGetProgramInfoLog(prog))
                GLES20.glDeleteProgram(prog)
                return null
            }
            return prog
        }

        private fun compile(type: Int, src: String): Int {
            val sh = GLES20.glCreateShader(type)
            GLES20.glShaderSource(sh, src)
            GLES20.glCompileShader(sh)
            val st = IntArray(1)
            GLES20.glGetShaderiv(sh, GLES20.GL_COMPILE_STATUS, st, 0)
            if (st[0] == 0) {
                android.util.Log.w("VtmLineLayer", "Line shader compile failed: " + GLES20.glGetShaderInfoLog(sh))
                GLES20.glDeleteShader(sh)
                return 0
            }
            return sh
        }

        override fun render(v: GLViewport) {
            val lines = synchronized(lock) { prepared }
            if (lines.isEmpty()) return
            val vw = v.width
            val vh = v.height
            if (vw <= 0f || vh <= 0f) return
            if (!ensurePrograms()) return
            val worldScale = Tile.SIZE.toDouble() * v.pos.scale

            GLState.blend(true)
            GLState.test(false, false)
            GLState.bindVertexBuffer(0)
            GLState.bindElementBuffer(0)

            for (line in lines) {
                val ox = ((line.anchorX - v.pos.x) * worldScale).toFloat()
                val oy = ((line.anchorY - v.pos.y) * worldScale).toFloat()
                val st = line.style
                if (st.dashed) {
                    val count = buildDashes(line.rel, worldScale, st.dashDp * density, st.gapDp * density)
                    if (count == 0) continue
                    if (st.hasCasing) drawSegments(v, dashBuffer, count, ox, oy, worldScale, st.casingWidthDp, st.casingColor)
                    drawSegments(v, dashBuffer, count, ox, oy, worldScale, st.widthDp, st.color)
                } else {
                    val seg = line.segments ?: continue
                    val disc = line.discs ?: continue
                    if (st.hasCasing) {
                        drawSegments(v, seg, line.segmentVerts, ox, oy, worldScale, st.casingWidthDp, st.casingColor)
                        drawDiscs(v, disc, line.discVerts, ox, oy, worldScale, st.casingWidthDp, st.casingColor)
                    }
                    drawSegments(v, seg, line.segmentVerts, ox, oy, worldScale, st.widthDp, st.color)
                    drawDiscs(v, disc, line.discVerts, ox, oy, worldScale, st.widthDp, st.color)
                }
            }
            GLState.enableVertexArrays(-1, -1)
            GLState.useProgram(-1)
        }

        private fun setColor(loc: Int, color: Int) {
            val a = Color.alpha(color) / 255f
            // VTM blends with (GL_ONE, GL_ONE_MINUS_SRC_ALPHA): premultiplied colour.
            GLES20.glUniform4f(loc, Color.red(color) / 255f * a, Color.green(color) / 255f * a, Color.blue(color) / 255f * a, a)
        }

        private fun drawSegments(
            v: GLViewport, buf: FloatBuffer, verts: Int, ox: Float, oy: Float, worldScale: Double, widthDp: Float, color: Int
        ) {
            GLState.useProgram(segProgram)
            v.viewproj.setAsUniform(sMvp)
            GLES20.glUniform2f(sOrigin, ox, oy)
            GLES20.glUniform1f(sScale, worldScale.toFloat())
            GLES20.glUniform2f(sViewport, v.width, v.height)
            GLES20.glUniform1f(sHalf, widthDp * density / 2f)
            setColor(sColor, color)
            GLES20.glEnableVertexAttribArray(aStart)
            GLES20.glEnableVertexAttribArray(aEnd)
            GLES20.glEnableVertexAttribArray(aSide)
            GLES20.glEnableVertexAttribArray(aT)
            val stride = SEG_FLOATS * 4
            buf.position(0); GLES20.glVertexAttribPointer(aStart, 2, GLES20.GL_FLOAT, false, stride, buf)
            buf.position(2); GLES20.glVertexAttribPointer(aEnd, 2, GLES20.GL_FLOAT, false, stride, buf)
            buf.position(4); GLES20.glVertexAttribPointer(aSide, 1, GLES20.GL_FLOAT, false, stride, buf)
            buf.position(5); GLES20.glVertexAttribPointer(aT, 1, GLES20.GL_FLOAT, false, stride, buf)
            buf.position(0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, verts)
            GLES20.glDisableVertexAttribArray(aStart)
            GLES20.glDisableVertexAttribArray(aEnd)
            GLES20.glDisableVertexAttribArray(aSide)
            GLES20.glDisableVertexAttribArray(aT)
        }

        private fun drawDiscs(
            v: GLViewport, buf: FloatBuffer, verts: Int, ox: Float, oy: Float, worldScale: Double, widthDp: Float, color: Int
        ) {
            GLState.useProgram(discProgram)
            v.viewproj.setAsUniform(dMvp)
            GLES20.glUniform2f(dOrigin, ox, oy)
            GLES20.glUniform1f(dScale, worldScale.toFloat())
            GLES20.glUniform2f(dViewport, v.width, v.height)
            GLES20.glUniform1f(dHalf, widthDp * density / 2f)
            setColor(dColor, color)
            GLES20.glEnableVertexAttribArray(aCenter)
            GLES20.glEnableVertexAttribArray(aCorner)
            val stride = DISC_FLOATS * 4
            buf.position(0); GLES20.glVertexAttribPointer(aCenter, 2, GLES20.GL_FLOAT, false, stride, buf)
            buf.position(2); GLES20.glVertexAttribPointer(aCorner, 2, GLES20.GL_FLOAT, false, stride, buf)
            buf.position(0)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, verts)
            GLES20.glDisableVertexAttribArray(aCenter)
            GLES20.glDisableVertexAttribArray(aCorner)
        }

        /**
         * Cuts the polyline into dash segments of [dashPx] separated by [gapPx], measured in
         * screen pixels at the current zoom. Returns the vertex count written to [dashBuffer].
         */
        private fun buildDashes(rel: FloatArray, worldScale: Double, dashPx: Float, gapPx: Float): Int {
            val period = dashPx + gapPx
            if (period <= 0f) return 0
            val n = rel.size / 2
            val scale = worldScale.toFloat()
            var floats = FloatArray(256 * SEG_VERTS * SEG_FLOATS)
            var k = 0
            var phase = 0f // distance into the current period
            var dashes = 0
            for (i in 0 until n - 1) {
                val x0 = rel[i * 2]
                val y0 = rel[i * 2 + 1]
                val dxw = rel[i * 2 + 2] - x0
                val dyw = rel[i * 2 + 3] - y0
                val segPx = sqrt(dxw * dxw + dyw * dyw) * scale
                if (segPx <= 0f) continue
                var t = 0f // pixels along this segment
                while (t < segPx) {
                    val inDash = phase < dashPx
                    val left = if (inDash) dashPx - phase else period - phase
                    val step = minOf(left, segPx - t)
                    if (inDash && step > 0.01f) {
                        if (k + SEG_VERTS * SEG_FLOATS > floats.size) floats = floats.copyOf(floats.size * 2)
                        val a = t / segPx
                        val b = (t + step) / segPx
                        k = putSegment(floats, k, x0 + dxw * a, y0 + dyw * a, x0 + dxw * b, y0 + dyw * b)
                        dashes++
                        if (dashes >= MAX_DASHES) break
                    }
                    t += step
                    phase += step
                    if (phase >= period) phase -= period
                }
                if (dashes >= MAX_DASHES) break
            }
            if (k == 0) return 0
            if (dashBuffer.capacity() < k) dashBuffer = allocate(k)
            dashBuffer.clear()
            dashBuffer.put(floats, 0, k)
            dashBuffer.position(0)
            return k / SEG_FLOATS
        }
    }

    private companion object {
        const val SEG_FLOATS = 6   // start.xy, end.xy, side, t
        const val SEG_VERTS = 6
        const val DISC_FLOATS = 4  // center.xy, corner.xy
        const val DISC_VERTS = 6
        const val MAX_DASHES = 20_000

        fun putSegment(a: FloatArray, start: Int, x0: Float, y0: Float, x1: Float, y1: Float): Int {
            var k = start
            // Two triangles: (start,-1) (end,-1) (end,+1) / (start,-1) (end,+1) (start,+1)
            val corners = floatArrayOf(-1f, 0f, -1f, 1f, 1f, 1f, -1f, 0f, 1f, 1f, 1f, 0f)
            for (c in 0 until SEG_VERTS) {
                a[k++] = x0; a[k++] = y0; a[k++] = x1; a[k++] = y1
                a[k++] = corners[c * 2]
                a[k++] = corners[c * 2 + 1]
            }
            return k
        }

        fun putDisc(a: FloatArray, start: Int, cx: Float, cy: Float): Int {
            var k = start
            val corners = floatArrayOf(-1f, -1f, 1f, -1f, 1f, 1f, -1f, -1f, 1f, 1f, -1f, 1f)
            for (c in 0 until DISC_VERTS) {
                a[k++] = cx; a[k++] = cy
                a[k++] = corners[c * 2]
                a[k++] = corners[c * 2 + 1]
            }
            return k
        }

        fun allocate(floats: Int): FloatBuffer =
            ByteBuffer.allocateDirect(floats * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

        fun toBuffer(a: FloatArray): FloatBuffer = allocate(a.size).apply { put(a); position(0) }
    }
}
