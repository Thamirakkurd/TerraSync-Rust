package com.terrasync.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.LruCache
import org.oscim.android.canvas.AndroidBitmap
import org.oscim.core.GeoPoint as VtmGeoPoint
import org.oscim.core.Point
import org.oscim.layers.marker.ItemizedLayer
import org.oscim.layers.marker.MarkerInterface
import org.oscim.layers.marker.MarkerItem
import org.oscim.layers.marker.MarkerSymbol
import org.oscim.map.Map as VtmMap
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Pin names under the pins ("Show pin names"), from zoom 15 up.
 *
 * Labels are chosen when the camera settles: pins inside the view, nearest to the screen
 * centre first, skipping any label that would overlap one already placed, up to [MAX_LABELS].
 * Rust (pin_render.rs, through [VtmGpuPinLayer.namedPinsNearestFirst]) lists the named pins
 * in view in that order. They are drawn by VTM as billboard markers, so they move with the
 * map without lag.
 */
class VtmPinLabelLayer(
    private val context: Context,
    private val vtmMap: VtmMap,
    private val density: Float,
    private val isDarkTheme: () -> Boolean
) {
    private companion object {
        const val MIN_ZOOM = 15.0
        const val MAX_LABELS = 120
        const val MAX_WIDTH_DP = 130f
        /** The second line (rest of the name) may be a bit wider, so long codes show in full. */
        const val MAX_WIDTH_LINE2_DP = 180f
        const val TEXT_SP = 11.5f
        const val TEXT2_SP = 10.5f
        const val LINE_GAP_DP = 0.5f
        const val TOP_GAP_DP = 4f
        const val HALO_DP = 2.6f
    }

    val layer: ItemizedLayer = ItemizedLayer(
        vtmMap,
        MarkerSymbol(AndroidBitmap(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)), MarkerSymbol.HotspotPlace.CENTER)
    )

    private val labelCache = object : LruCache<String, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
    private val sizeCache = LruCache<String, Long>(2048)
    private var lastKey = ""
    /** Zoom the shown labels were placed for. */
    private var placedZoom = 0.0
    private val point = Point()

    private val fillPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TEXT_SP * context.resources.displayMetrics.scaledDensity
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val haloPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = fillPaint.textSize
        typeface = fillPaint.typeface
        style = Paint.Style.STROKE
        strokeWidth = HALO_DP * density
        strokeJoin = Paint.Join.ROUND
    }
    private val fill2Paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TEXT2_SP * context.resources.displayMetrics.scaledDensity
        typeface = Typeface.DEFAULT
    }
    private val halo2Paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = fill2Paint.textSize
        typeface = fill2Paint.typeface
        style = Paint.Style.STROKE
        strokeWidth = HALO_DP * density
        strokeJoin = Paint.Join.ROUND
    }

    /**
     * Camera moving (main thread). Labels stay the same size on screen while the pins come
     * together, so zooming out quickly would pile them into a block of text: below their zoom,
     * or half a zoom step out from where they were placed, they go at once. [update] places
     * them again when the camera settles.
     */
    fun onCameraMoved(scale: Double) {
        if (lastKey.isEmpty() || scale <= 0.0) return
        val zoom = ln(scale) / ln(2.0)
        if (zoom < MIN_ZOOM || zoom < placedZoom - 0.5) clear()
    }

    fun clear() {
        if (lastKey.isEmpty()) return
        lastKey = ""
        layer.removeAllItems()
        vtmMap.updateMap(true)
    }

    /** Call on the main thread when the camera settles or the pins change. */
    fun update(pinLayer: VtmGpuPinLayer?, enabled: Boolean, selectedId: String?) {
        val pins = pinLayer?.pins.orEmpty()
        if (!enabled || pins.isEmpty()) {
            clear()
            return
        }
        val pos = vtmMap.mapPosition
        val zoom = if (pos.scale > 0.0) ln(pos.scale) / ln(2.0) else 0.0
        val w = vtmMap.width.toFloat()
        val h = vtmMap.height.toFloat()
        if (zoom < MIN_ZOOM || w <= 0f || h <= 0f) {
            clear()
            return
        }

        // Rough lat/lng box of the screen (corners also cover rotation), then exact screen tests.
        val vp = vtmMap.viewport()
        var minLat = Double.POSITIVE_INFINITY
        var maxLat = Double.NEGATIVE_INFINITY
        var minLng = Double.POSITIVE_INFINITY
        var maxLng = Double.NEGATIVE_INFINITY
        for ((cx, cy) in arrayOf(0f to 0f, w to 0f, 0f to h, w to h)) {
            val g = vp.fromScreenPoint(cx, cy) ?: continue
            minLat = min(minLat, g.latitude); maxLat = max(maxLat, g.latitude)
            minLng = min(minLng, g.longitude); maxLng = max(maxLng, g.longitude)
        }
        if (!minLat.isFinite() || !minLng.isFinite()) return

        val cxScreen = w / 2f
        val cyScreen = h / 2f
        val dark = isDarkTheme()
        val placed = ArrayList<FloatArray>(MAX_LABELS)
        val chosen = ArrayList<Pair<PinItem, Bitmap>>(MAX_LABELS)

        fun place(p: PinItem, sx: Float, sy: Float) {
            val packed = measureLabelSize(p.name)
            val bw = (packed ushr 32).toInt()
            val bh = packed.toInt()
            val left = sx - bw / 2f
            val top = sy
            val rect = floatArrayOf(left, top, left + bw, top + bh)
            if (placed.any { r -> r[0] < rect[2] && rect[0] < r[2] && r[1] < rect[3] && rect[1] < r[3] }) return
            val bmp = labelBitmap(p, dark)
            placed.add(rect)
            chosen.add(p to bmp)
        }

        // Named pins in the box, nearest to the screen centre first (Rust), or null.
        val centre = vp.fromScreenPoint(cxScreen, cyScreen)
        val nearest = if (centre == null) null else pinLayer?.namedPinsNearestFirst(
            minLat, maxLat, minLng, maxLng, centre.latitude, centre.longitude
        )
        if (nearest != null && pos.tilt == 0f) {
            // Flat map: nearest on the ground is nearest on screen, so this order is final and
            // pins are put on screen only until the labels are full.
            fun placeIfOnScreen(p: PinItem) {
                vp.toScreenPoint(VtmGeoPoint(p.lat, p.lng), false, point)
                val sx = point.x.toFloat()
                val sy = point.y.toFloat()
                if (sx < 0f || sx > w || sy < 0f || sy > h) return
                place(p, sx, sy)
            }
            if (selectedId != null) {
                for (p in nearest) if (p.id == selectedId) placeIfOnScreen(p)
            }
            for (p in nearest) {
                if (chosen.size >= MAX_LABELS) break
                if (p.id == selectedId) continue
                placeIfOnScreen(p)
            }
        } else {
            // Tilted map (navigation) or no Rust list: order by the actual screen distance.
            val candidates = ArrayList<Triple<PinItem, Float, Float>>()
            for (p in nearest ?: pins) {
                if (p.lat < minLat || p.lat > maxLat || p.lng < minLng || p.lng > maxLng) continue
                if (p.name.isBlank()) continue
                vp.toScreenPoint(VtmGeoPoint(p.lat, p.lng), false, point)
                val sx = point.x.toFloat()
                val sy = point.y.toFloat()
                if (sx < 0f || sx > w || sy < 0f || sy > h) continue
                candidates.add(Triple(p, sx, sy))
            }
            candidates.sortBy { (p, sx, sy) ->
                if (p.id == selectedId) -1f else (sx - cxScreen) * (sx - cxScreen) + (sy - cyScreen) * (sy - cyScreen)
            }
            for ((p, sx, sy) in candidates) {
                if (chosen.size >= MAX_LABELS) break
                place(p, sx, sy)
            }
        }

        placedZoom = zoom
        val key = buildString {
            append(dark)
            for ((p, _) in chosen) append('|').append(p.id).append(':').append(p.name)
        }
        if (key == lastKey) return
        lastKey = key

        val items = ArrayList<MarkerInterface>(chosen.size)
        for ((p, bmp) in chosen) {
            val item = MarkerItem(p.id, p.name, "", VtmGeoPoint(p.lat, p.lng))
            item.setMarker(MarkerSymbol(AndroidBitmap(bmp), MarkerSymbol.HotspotPlace.TOP_CENTER, true))
            items.add(item)
        }
        layer.removeAllItems(false)
        layer.addItems(items)
        vtmMap.updateMap(true)
    }

    private fun measureLabelSize(name: String): Long {
        sizeCache.get(name)?.let { return it }
        val (first, rest) = PinText.labelLines(name)
        val text1 = TextUtils.ellipsize(
            DesignSystem.isolateBidi(first), fillPaint, MAX_WIDTH_DP * density, TextUtils.TruncateAt.END
        ).toString()
        val text2 = rest?.let {
            TextUtils.ellipsize(
                DesignSystem.isolateBidi(it), fill2Paint, MAX_WIDTH_LINE2_DP * density, TextUtils.TruncateAt.END
            ).toString()
        }
        val halo = haloPaint.strokeWidth
        val topPad = TOP_GAP_DP * density
        val fm1 = fillPaint.fontMetrics
        val fm2 = fill2Paint.fontMetrics
        val w1 = fillPaint.measureText(text1)
        val w2 = text2?.let { fill2Paint.measureText(it) } ?: 0f
        val line1H = fm1.descent - fm1.ascent
        val line2H = if (text2 != null) (fm2.descent - fm2.ascent) + LINE_GAP_DP * density else 0f
        val bw = (max(w1, w2) + halo * 2f + 2f).toInt().coerceAtLeast(1)
        val bh = (topPad + line1H + line2H + halo * 2f + 2f).toInt().coerceAtLeast(1)
        val packed = (bw.toLong() shl 32) or (bh.toLong() and 0xFFFFFFFFL)
        sizeCache.put(name, packed)
        return packed
    }

    /**
     * Two lines with a halo: the first code bold, the rest of the name smaller under it
     * ("EA1495613" / "E118306 - 43038280954"). Names without " - " stay on one line.
     * Transparent top padding keeps the label clear of the pin tip.
     */
    private fun labelBitmap(p: PinItem, dark: Boolean): Bitmap {
        val key = "${p.id}|${p.name}|$dark"
        labelCache.get(key)?.let { return it }
        val (first, rest) = PinText.labelLines(p.name)
        val text1 = TextUtils.ellipsize(
            DesignSystem.isolateBidi(first), fillPaint, MAX_WIDTH_DP * density, TextUtils.TruncateAt.END
        ).toString()
        val text2 = rest?.let {
            TextUtils.ellipsize(
                DesignSystem.isolateBidi(it), fill2Paint, MAX_WIDTH_LINE2_DP * density, TextUtils.TruncateAt.END
            ).toString()
        }
        fillPaint.color = if (dark) Color.parseColor("#E8EAED") else Color.parseColor("#1C1E1B")
        fill2Paint.color = if (dark) Color.parseColor("#C4C6C0") else Color.parseColor("#4A4D48")
        val haloColor = if (dark) Color.parseColor("#1A1C1E") else Color.WHITE
        haloPaint.color = haloColor
        halo2Paint.color = haloColor
        val halo = haloPaint.strokeWidth
        val topPad = TOP_GAP_DP * density
        val fm1 = fillPaint.fontMetrics
        val fm2 = fill2Paint.fontMetrics
        val w1 = fillPaint.measureText(text1)
        val w2 = text2?.let { fill2Paint.measureText(it) } ?: 0f
        val line1H = fm1.descent - fm1.ascent
        val line2H = if (text2 != null) (fm2.descent - fm2.ascent) + LINE_GAP_DP * density else 0f
        val bw = (max(w1, w2) + halo * 2f + 2f).toInt().coerceAtLeast(1)
        val bh = (topPad + line1H + line2H + halo * 2f + 2f).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        // Both lines centred on the pin.
        val baseline1 = topPad + halo + 1f - fm1.ascent
        val x1 = (bw - w1) / 2f
        c.drawText(text1, x1, baseline1, haloPaint)
        c.drawText(text1, x1, baseline1, fillPaint)
        if (text2 != null) {
            val baseline2 = baseline1 + fm1.descent + LINE_GAP_DP * density - fm2.ascent
            val x2 = (bw - w2) / 2f
            c.drawText(text2, x2, baseline2, halo2Paint)
            c.drawText(text2, x2, baseline2, fill2Paint)
        }
        labelCache.put(key, bmp)
        return bmp
    }
}
