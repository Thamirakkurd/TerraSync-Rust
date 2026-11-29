package com.terrasync.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.PointF
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import org.maplibre.android.camera.CameraPosition
import java.nio.ByteBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Transparent, touch-passthrough OpenGL ES 3.0 overlay that renders all visible
 * pins from Rust's GPU VBO in a single instanced draw call (<0.4 ms) using the
 * exact MapBitmaps pin designs and colors.
 */
class GlPinsOverlayView(context: Context) : GLSurfaceView(context) {

    @Volatile private var camLat: Double = 36.8669
    @Volatile private var camLng: Double = 42.9885
    @Volatile private var camZoom: Double = 10.0
    @Volatile private var camBearing: Double = 0.0
    @Volatile private var centerX: Float = -1f
    @Volatile private var centerY: Float = -1f
    @Volatile private var vpW: Int = 0
    @Volatile private var vpH: Int = 0
    @Volatile private var glReady: Boolean = false
    @Volatile private var pinWidthPx: Float = 0f
    @Volatile private var pinHeightPx: Float = 0f

    private val density: Float = resources.displayMetrics.density

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setZOrderMediaOverlay(true)
        isClickable = false
        isFocusable = false

        setRenderer(object : Renderer {
            override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
                glReady = RustCoreBridge.glPinsInit()
                if (glReady) {
                    uploadCurrentAtlas()
                }
            }

            override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
                vpW = width
                vpH = height
            }

            override fun onDrawFrame(gl: GL10?) {
                if (!glReady || vpW <= 0 || vpH <= 0 || pinWidthPx <= 0f) return
                val cx = if (centerX >= 0f) centerX else vpW * 0.5f
                val cy = if (centerY >= 0f) centerY else vpH * 0.5f
                RustCoreBridge.glPinsRender(
                    camLat = camLat,
                    camLng = camLng,
                    zoom = camZoom,
                    bearingDeg = camBearing,
                    viewportW = vpW,
                    viewportH = vpH,
                    centerX = cx,
                    centerY = cy,
                    density = density,
                    pinWPx = pinWidthPx,
                    pinHPx = pinHeightPx
                )
            }
        })
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    override fun onTouchEvent(event: MotionEvent?): Boolean = false

    fun updateCamera(cam: CameraPosition?, targetScreenPt: PointF? = null) {
        val t = cam?.target ?: return
        camLat = t.latitude
        camLng = t.longitude
        camZoom = cam.zoom
        camBearing = cam.bearing
        if (targetScreenPt != null) {
            centerX = targetScreenPt.x
            centerY = targetScreenPt.y
        }
        requestRender()
    }

    fun reloadAtlas() {
        queueEvent {
            if (glReady) uploadCurrentAtlas()
        }
        requestRender()
    }

    fun releaseGl() {
        queueEvent {
            glReady = false
            RustCoreBridge.glPinsRelease()
        }
    }

    private fun uploadCurrentAtlas() {
        val style = DevicePrefs.getMapPinStyle(context)
        val hexes = arrayOf(PinStatus.DONE.colorHex, PinStatus.ISSUE.colorHex, PinStatus.PENDING.colorHex)
        val bmps = hexes.map { hex ->
            when (style) {
                MapPinStyle.CONCEPT -> MapBitmaps.createConceptDropletPin(context, hex, 1.0f)
                MapPinStyle.CLASSIC -> MapBitmaps.createBookmarkPin(context, hex, 1.0f)
            }
        }
        val iconW = bmps.maxOf { it.width }.coerceAtLeast(1)
        val iconH = bmps.maxOf { it.height }.coerceAtLeast(1)
        pinWidthPx = iconW.toFloat()
        pinHeightPx = iconH.toFloat()

        val atlasW = iconW * 3
        val atlas = Bitmap.createBitmap(atlasW, iconH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(atlas)
        for (i in bmps.indices) {
            val b = bmps[i]
            val dx = i * iconW + (iconW - b.width) * 0.5f
            val dy = (iconH - b.height).toFloat()
            canvas.drawBitmap(b, dx, dy, null)
            b.recycle()
        }

        val buf = ByteBuffer.allocate(atlasW * iconH * 4)
        atlas.copyPixelsToBuffer(buf)
        atlas.recycle()
        RustCoreBridge.glPinsUploadAtlas(buf.array(), atlasW, iconH)
    }
}
