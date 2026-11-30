package com.terrasync.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.util.DisplayMetrics
import kotlin.math.ceil

object MapBitmaps {

    // Exact Organic Maps pinched-waist + round bottom droplet bookmark pin (32 x 31 grid -> 34 x 32.9375 dp)
    private const val BOOKMARK_PIN_GRID_W = 32.0f
    private const val BOOKMARK_PIN_GRID_H = 31.0f
    private const val BOOKMARK_PIN_DROPLET_CENTER_Y = 26.80f
    const val BOOKMARK_PIN_CANVAS_W_DP = 34.0f
    const val BOOKMARK_PIN_CANVAS_H_DP = BOOKMARK_PIN_CANVAS_W_DP * (BOOKMARK_PIN_GRID_H / BOOKMARK_PIN_GRID_W) // 32.9375 dp (~33.0 dp)
    const val BOOKMARK_PIN_TIP_BOTTOM_PAD_DP =
        (BOOKMARK_PIN_GRID_H - BOOKMARK_PIN_DROPLET_CENTER_Y) *
            (BOOKMARK_PIN_CANVAS_W_DP / BOOKMARK_PIN_GRID_W) // 4.4625 dp -> droplet center (16.0, 26.80) lands dead-center on GPS

    /**
     * Exact Organic Maps-style pinched-waist + round bottom droplet bookmark pin:
     * - Normalized 32.0 x 31.0 grid scaled uniformly into 34.0 x 32.9375 dp (~34 x 33 dp) at native density
     * - Completely flat & crisp 3-layer stack (zero shadows, zero dark contact dot):
     *   1. Uniform white outer outline (strokeWidth = 2.6 * unit -> ~1.38 dp visible white border)
     *   2. Solid dynamic color fill (Pending / Done / Issue / Target)
     *   3. Centered solid white inner dot at (16.0, 12.0), radius 4.2 * unit (~46.7% of head diameter)
     */
    fun createBookmarkPin(
        ctx: Context,
        colorHex: String,
        scale: Float = 1f,
        drawCenterGlyph: ((Canvas, Float, Float, Float) -> Unit)? = null
    ): Bitmap {
        val baseDpi = ctx.resources.displayMetrics.densityDpi
            .takeIf { it > 0 } ?: DisplayMetrics.DENSITY_DEFAULT
        val d = (baseDpi.toFloat() / DisplayMetrics.DENSITY_DEFAULT) * scale
        val unit = (BOOKMARK_PIN_CANVAS_W_DP / BOOKMARK_PIN_GRID_W) * d

        val w = ceil(BOOKMARK_PIN_CANVAS_W_DP * d).toInt().coerceAtLeast(34)
        val h = ceil(BOOKMARK_PIN_CANVAS_H_DP * d).toInt().coerceAtLeast(33)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.density = baseDpi
        val c = Canvas(bmp)

        // Center horizontally and align normalized y = 31.0 flush with bitmap bottom edge h
        // so droplet center (16.0, 26.80) sits strictly 4.4625 dp above bottom edge on every DPI.
        val ox = (w - BOOKMARK_PIN_GRID_W * unit) / 2f
        val oy = h - BOOKMARK_PIN_GRID_H * unit

        c.save()
        c.translate(ox, oy)

        val path = Path().apply {
            // Step A: Upper circular head (center (16.0, 12.0), r = 9.0, 155° clockwise by 230° to 25°)
            arcTo(RectF(7.0f * unit, 3.0f * unit, 25.0f * unit, 21.0f * unit), 155f, 230f, true)
            // Step B: Smooth right shoulder curving inward into narrow pinched waist (17.25, 23.40)
            cubicTo(22.26f * unit, 19.88f * unit, 17.25f * unit, 20.80f * unit, 17.25f * unit, 23.40f * unit)
            // Step C: Flare smoothly outward into right edge of round bottom droplet (18.45, 26.80)
            cubicTo(17.25f * unit, 24.70f * unit, 18.45f * unit, 25.40f * unit, 18.45f * unit, 26.80f * unit)
            // Step D: Round bottom droplet semicircle centered at (16.0, 26.80), r = 2.45 (bottom y = 29.25)
            arcTo(RectF(13.55f * unit, 24.35f * unit, 18.45f * unit, 29.25f * unit), 0f, 180f, false)
            // Step E: Narrow smoothly back inward to left waist (14.75, 23.40)
            cubicTo(13.55f * unit, 25.40f * unit, 14.75f * unit, 24.70f * unit, 14.75f * unit, 23.40f * unit)
            // Step F: Sweep smoothly back outward to left shoulder (7.843, 15.804) and close
            cubicTo(14.75f * unit, 20.80f * unit, 9.74f * unit, 19.88f * unit, 7.843f * unit, 15.804f * unit)
            close()
        }

        // Layer 1: Crisp uniform white outer outline (~1.14 dp visible white border outside fill)
        val whiteOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2.6f * unit
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        c.drawPath(path, whiteOutlinePaint)

        // Layer 2: Solid dynamic colored fill
        val fillColor = runCatching { Color.parseColor(colorHex) }.getOrDefault(Color.parseColor("#DC2626"))
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = fillColor
            style = Paint.Style.FILL
        }
        c.drawPath(path, fillPaint)

        // Layer 3: Balanced inner white center dot at (16.0, 12.0), r = 4.2 * unit (~46.7% of head dia)
        val headCx = 16.0f * unit
        val headCy = 12.0f * unit
        if (drawCenterGlyph != null) {
            drawCenterGlyph(c, headCx, headCy, d)
        } else {
            val innerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.FILL
            }
            c.drawCircle(headCx, headCy, 4.2f * unit, innerDotPaint)
        }

        c.restore()
        return bmp
    }

    /**
     * Concept Droplet map pin matching the warm minimalist concept screenshot:
     * crisp white droplet body with soft downward shadow and a clear colored status ring
     * reflecting Done (green), Issue (red), and Pending (orange).
     * Shares the exact canvas size & tip anchor as [createBookmarkPin] so coordinates,
     * hit targets, and label offsets remain 100% identical across both pin styles.
     */
    fun createConceptDropletPin(
        ctx: Context,
        colorHex: String,
        scale: Float = 1f
    ): Bitmap {
        val baseDpi = ctx.resources.displayMetrics.densityDpi
            .takeIf { it > 0 } ?: DisplayMetrics.DENSITY_DEFAULT
        val d = (baseDpi.toFloat() / DisplayMetrics.DENSITY_DEFAULT) * scale
        val unit = (BOOKMARK_PIN_CANVAS_W_DP / BOOKMARK_PIN_GRID_W) * d

        val w = ceil(BOOKMARK_PIN_CANVAS_W_DP * d).toInt().coerceAtLeast(34)
        val h = ceil(BOOKMARK_PIN_CANVAS_H_DP * d).toInt().coerceAtLeast(33)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.density = baseDpi
        val c = Canvas(bmp)

        val ox = (w - BOOKMARK_PIN_GRID_W * unit) / 2f
        val oy = h - BOOKMARK_PIN_GRID_H * unit

        c.save()
        c.translate(ox, oy)

        // Smooth white droplet silhouette anchored so its bottom tip aligns dead-center on (16.0, 26.80)
        val cx = 16.0f * unit
        val headCy = 13.0f * unit
        val headR = 9.4f * unit
        val tipY = 26.80f * unit

        val droplet = Path().apply {
            // Smooth classic inverted-teardrop curve from upper bulb to crisp rounded bottom tip
            moveTo(cx, tipY)
            cubicTo(
                cx - 3.6f * unit, tipY - 3.2f * unit,
                cx - headR, headCy + 5.2f * unit,
                cx - headR, headCy
            )
            arcTo(
                RectF(cx - headR, headCy - headR, cx + headR, headCy + headR),
                180f,
                180f,
                false
            )
            cubicTo(
                cx + headR, headCy + 5.2f * unit,
                cx + 3.6f * unit, tipY - 3.2f * unit,
                cx, tipY
            )
            close()
        }

        // Layer 1: Subtle directional downward drop shadow for legibility on pale map terrain
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2B1C1E1B")
            style = Paint.Style.FILL
        }
        c.save()
        c.translate(0f, 1.35f * unit)
        c.drawPath(droplet, shadowPaint)
        c.restore()

        // Layer 2: Crisp pure-white droplet body + delicate hairline edge
        val whiteFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val edgeStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#241C1E1B")
            style = Paint.Style.STROKE
            strokeWidth = 0.85f * unit
            strokeJoin = Paint.Join.ROUND
        }
        c.drawPath(droplet, whiteFill)
        c.drawPath(droplet, edgeStroke)

        // Layer 3: Crisp colored status ring enclosing a clean white center
        val ringColor = runCatching { Color.parseColor(colorHex) }.getOrDefault(Color.parseColor("#DC2626"))
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ringColor
            style = Paint.Style.STROKE
            strokeWidth = 2.45f * unit
        }
        c.drawCircle(cx, headCy, 5.25f * unit, ringPaint)

        c.restore()
        return bmp
    }

    /** Compact Organic Maps-style on-route ETA pill (e.g. "12 min") */
    fun createRoutePill(ctx: Context, label: String, bgHex: String): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 11.5f * d
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val padH = 9f * d
        val padV = 5f * d
        val textW = textPaint.measureText(label)
        val fm = textPaint.fontMetrics
        val textH = fm.descent - fm.ascent
        val strokeW = 1.6f * d
        val w = (textW + padH * 2f + strokeW * 2f).toInt().coerceAtLeast((38 * d).toInt())
        val h = (textH + padV * 2f + strokeW * 2f).toInt().coerceAtLeast((22 * d).toInt())

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val rect = RectF(strokeW, strokeW, w - strokeW, h - strokeW)
        val r = rect.height() / 2f

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor(bgHex)
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = strokeW
        }
        c.drawRoundRect(rect, r, r, fillPaint)
        c.drawRoundRect(rect, r, r, borderPaint)

        val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
        c.drawText(label, rect.centerX(), baseline, textPaint)
        return bmp
    }
}
