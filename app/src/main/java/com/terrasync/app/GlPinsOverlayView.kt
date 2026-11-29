package com.terrasync.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import org.maplibre.android.camera.CameraPosition
import java.nio.ByteBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Transparent, touch-passthrough OpenGL ES 3.0 overlay that renders all visible
 * pins from Rust's GPU VBO in a single instanced draw call (<0.4 ms).
 */
class GlPinsOverlayView(context: Context) : GLSurfaceView(context) {

    @Volatile private var camLat: Double = 36.8669
    @Volatile private var camLng: Double = 42.9885
    @Volatile private var camZoom: Double = 10.0
    @Volatile private var camBearing: Double = 0.0
    @Volatile private var vpW: Int = 0
    @Volatile private var vpH: Int = 0
    @Volatile private var glReady: Boolean = false

    private val density: Float = resources.displayMetrics.density
    private val pinWidthPx: Float = 26f * density
    private val pinHeightPx: Float = 34f * density

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        // Above MapView's SurfaceView, below Android UI buttons/sheets
        setZOrderMediaOverlay(true)
        isClickable = false
        isFocusable = false

        setRenderer(object : Renderer {
            override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
                glReady = RustCoreBridge.glPinsInit()
                if (glReady) {
                    val (rgba, w, h) = buildPinAtlasRgba()
                    RustCoreBridge.glPinsUploadAtlas(rgba, w, h)
                }
            }

            override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
                vpW = width
                vpH = height
            }

            override fun onDrawFrame(gl: GL10?) {
                if (!glReady || vpW <= 0 || vpH <= 0) return
                RustCoreBridge.glPinsRender(
                    camLat = camLat,
                    camLng = camLng,
                    zoom = camZoom,
                    bearingDeg = camBearing,
                    viewportW = vpW,
                    viewportH = vpH,
                    density = density,
                    pinWPx = pinWidthPx,
                    pinHPx = pinHeightPx
                )
            }
        })
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean = false

    fun updateCamera(cam: CameraPosition?) {
        val t = cam?.target ?: return
        camLat = t.latitude
        camLng = t.longitude
        camZoom = cam.zoom
        camBearing = cam.bearing
        requestRender()
    }

    fun releaseGl() {
        queueEvent {
            glReady = false
            RustCoreBridge.glPinsRelease()
        }
    }

    private fun buildPinAtlasRgba(): Triple<ByteArray, Int, Int> {
        val iconW = 96
        val iconH = 128
        val atlasW = iconW * 3
        val bmp = Bitmap.createBitmap(atlasW, iconH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        // [0 = Done (Green), 1 = Issue (Orange), 2 = Pending (Blue)]
        val fills = intArrayOf(
            Color.parseColor("#2E8B57"),
            Color.parseColor("#EF6C00"),
            Color.parseColor("#1E6CEB")
        )
        for (i in 0 until 3) {
            drawTeardrop(canvas, i * iconW.toFloat(), iconW.toFloat(), iconH.toFloat(), fills[i])
        }

        val buf = ByteBuffer.allocate(atlasW * iconH * 4)
        bmp.copyPixelsToBuffer(buf)
        bmp.recycle()
        return Triple(buf.array(), atlasW, iconH)
    }

    private fun drawTeardrop(canvas: Canvas, x0: Float, w: Float, h: Float, fillColor: Int) {
        val cx = x0 + w * 0.5f
        val r = w * 0.36f
        val cy = h * 0.38f
        val tipY = h * 0.94f

        val path = Path().apply {
            moveTo(cx, tipY)
            cubicTo(cx - r * 0.35f, h * 0.72f, cx - r, cy + r * 0.70f, cx - r, cy)
            arcTo(cx - r, cy - r, cx + r, cy + r, 180f, 180f, false)
            cubicTo(cx + r, cy + r * 0.70f, cx + r * 0.35f, h * 0.72f, cx, tipY)
            close()
        }

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = fillColor
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color.WHITE
            strokeWidth = 5.5f
            strokeJoin = Paint.Join.ROUND
        }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.WHITE
        }

        canvas.drawPath(path, fillPaint)
        canvas.drawPath(path, strokePaint)
        canvas.drawCircle(cx, cy, r * 0.34f, dotPaint)
    }
}
