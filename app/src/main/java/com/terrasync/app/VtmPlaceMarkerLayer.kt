package com.terrasync.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.appcompat.content.res.AppCompatResources
import org.oscim.android.canvas.AndroidBitmap
import org.oscim.core.GeoPoint as VtmGeoPoint
import org.oscim.core.Point
import org.oscim.layers.marker.ItemizedLayer
import org.oscim.layers.marker.MarkerInterface
import org.oscim.layers.marker.MarkerItem
import org.oscim.layers.marker.MarkerSymbol
import org.oscim.map.Map as VtmMap
import kotlin.math.max

/**
 * Category search results on the map (Search page chips: Restaurants, Fuel, ...): a dark round
 * marker with the white category icon, and the place's name beside it. Dark so they are never
 * mistaken for the red / green / purple pins. Names that would overlap a nearer place's name
 * are left out until the map is zoomed in ([update] runs when the camera settles).
 */
class VtmPlaceMarkerLayer(
    private val context: Context,
    private val vtmMap: VtmMap,
    private val density: Float,
    private val isDarkTheme: () -> Boolean
) {
    private companion object {
        const val CIRCLE_DP = 30f
        const val RING_DP = 2f
        const val ICON_DP = 16f
        const val GAP_DP = 5f
        const val TEXT_SP = 12f
        const val HALO_DP = 2.6f
        const val MAX_TEXT_DP = 150f
        const val HIT_DP = 24f
    }

    val layer: ItemizedLayer = ItemizedLayer(
        vtmMap,
        MarkerSymbol(AndroidBitmap(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)), MarkerSymbol.HotspotPlace.CENTER)
    )

    /** Shown places, nearest first (the list order), with the name each one shows. */
    private var places: List<Pair<PlacesIndex.Place, String>> = emptyList()
    private var lastKey = ""
    /** Which places got a marker in the last [update] (a marker covered by a nearer one is left out). */
    private var shown = BooleanArray(0)
    private val point = Point()
    private val bitmaps = HashMap<String, Bitmap>()

    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TEXT_SP * context.resources.displayMetrics.scaledDensity
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val haloPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = textPaint.textSize
        typeface = textPaint.typeface
        style = Paint.Style.STROKE
        strokeWidth = HALO_DP * density
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    val isShowing: Boolean get() = places.isNotEmpty()

    /** Shows these places (null or empty: none). Main thread. */
    fun setPlaces(found: List<PlacesIndex.Place>?, names: List<String>?) {
        places = if (found.isNullOrEmpty() || names == null) emptyList() else found.zip(names)
        bitmaps.clear()
        lastKey = ""
        update()
    }

    /** Picks which names show (no overlaps, nearest first) and redraws. Main thread. */
    fun update() {
        if (places.isEmpty()) {
            if (lastKey.isNotEmpty() || layer.size() > 0) {
                lastKey = ""
                layer.removeAllItems()
                vtmMap.updateMap(true)
            }
            return
        }
        val vp = vtmMap.viewport()
        val dark = isDarkTheme()
        val placed = ArrayList<FloatArray>()
        val withName = BooleanArray(places.size)
        val circleR = CIRCLE_DP * density / 2f
        val circles = places.map { (p, _) ->
            vp.toScreenPoint(VtmGeoPoint(p.lat, p.lng), false, point)
            floatArrayOf(point.x.toFloat(), point.y.toFloat())
        }
        // Places come nearest first: a marker that would mostly cover a nearer one is left out
        // (zoom in to see it). The kept circles are kept clear, then names go where they fit.
        val showCircle = BooleanArray(places.size)
        val ownRect = IntArray(places.size) { -1 }
        val minGap = circleR * 1.5f
        circles.forEachIndexed { i, (x, y) ->
            val covered = (0 until i).any { k ->
                showCircle[k] && (circles[k][0] - x).let { it * it } + (circles[k][1] - y).let { it * it } < minGap * minGap
            }
            if (!covered) {
                showCircle[i] = true
                ownRect[i] = placed.size
                placed.add(floatArrayOf(x - circleR, y - circleR, x + circleR, y + circleR))
            }
        }
        shown = showCircle
        places.forEachIndexed { i, (_, name) ->
            if (name.isBlank() || !showCircle[i]) return@forEachIndexed
            val (x, y) = circles[i]
            val w = textPaint.measureText(name).coerceAtMost(MAX_TEXT_DP * density) + HALO_DP * 2 * density
            val h = textPaint.fontMetrics.let { it.descent - it.ascent }
            val rect = floatArrayOf(x + circleR + GAP_DP * density, y - h / 2f, x + circleR + GAP_DP * density + w, y + h / 2f)
            val hits = placed.withIndex().any { (k, r) ->
                // A place's own circle sits next to its name, so it does not count.
                k != ownRect[i] && r[0] < rect[2] && rect[0] < r[2] && r[1] < rect[3] && rect[1] < r[3]
            }
            if (!hits) {
                placed.add(rect)
                withName[i] = true
            }
        }
        val key = buildString {
            append(dark)
            places.forEachIndexed { i, (p, name) ->
                if (showCircle[i]) append('|').append(p.key).append(':').append(if (withName[i]) name else "")
            }
        }
        if (key == lastKey) return
        lastKey = key
        val items = ArrayList<MarkerInterface>(places.size)
        // Farthest first, so the nearest places are drawn on top.
        for (i in places.indices.reversed()) {
            if (!showCircle[i]) continue
            val (p, name) = places[i]
            val shown = if (withName[i]) name else ""
            val bmp = bitmaps.getOrPut("${p.key}|$shown|$dark") { markerBitmap(p.category, shown, dark) }
            val circleCx = (HALO_DP + CIRCLE_DP / 2f) * density
            val item = MarkerItem(p.key, shown, "", VtmGeoPoint(p.lat, p.lng))
            item.setMarker(MarkerSymbol(AndroidBitmap(bmp), circleCx / bmp.width, 0.5f, true))
            items.add(item)
        }
        layer.removeAllItems(false)
        layer.addItems(items)
        vtmMap.updateMap(true)
    }

    /** The shown place under a screen point, or null. */
    fun hitTest(x: Float, y: Float): PlacesIndex.Place? {
        if (places.isEmpty()) return null
        val vp = vtmMap.viewport()
        val reach = HIT_DP * density
        var best: PlacesIndex.Place? = null
        var bestD = Float.MAX_VALUE
        for ((i, pair) in places.withIndex()) {
            if (i < shown.size && !shown[i]) continue
            val p = pair.first
            vp.toScreenPoint(VtmGeoPoint(p.lat, p.lng), false, point)
            val dx = point.x.toFloat() - x
            val dy = point.y.toFloat() - y
            val d = dx * dx + dy * dy
            if (d <= reach * reach && d < bestD) {
                bestD = d
                best = p
            }
        }
        return best
    }

    /** Round dark marker with the white icon; the name (if any) to its right with a halo. */
    private fun markerBitmap(category: PlacesIndex.Category, name: String, dark: Boolean): Bitmap {
        val halo = HALO_DP * density
        val circle = CIRCLE_DP * density
        val text = if (name.isBlank()) "" else TextUtils.ellipsize(
            DesignSystem.isolateBidi(name), textPaint, MAX_TEXT_DP * density, TextUtils.TruncateAt.END
        ).toString()
        val fm = textPaint.fontMetrics
        val textW = if (text.isEmpty()) 0f else textPaint.measureText(text)
        val textH = fm.descent - fm.ascent
        val w = (halo + circle + (if (text.isEmpty()) halo else GAP_DP * density + textW + halo * 2f)).toInt() + 2
        val h = (max(circle, textH) + halo * 2f).toInt() + 2
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cx = halo + circle / 2f
        val cy = h / 2f
        // White ring, dark disc.
        fillPaint.style = Paint.Style.FILL
        fillPaint.color = Color.WHITE
        c.drawCircle(cx, cy, circle / 2f, fillPaint)
        fillPaint.color = Color.parseColor("#2E292B")
        c.drawCircle(cx, cy, circle / 2f - RING_DP * density, fillPaint)
        AppCompatResources.getDrawable(context, PlaceCategoryUi.iconRes(category))?.mutate()?.let { d ->
            d.setTint(Color.WHITE)
            val s = ICON_DP * density / 2f
            d.setBounds((cx - s).toInt(), (cy - s).toInt(), (cx + s).toInt(), (cy + s).toInt())
            d.draw(c)
        }
        if (text.isNotEmpty()) {
            textPaint.color = if (dark) Color.parseColor("#E8EAED") else Color.parseColor("#1C1E1B")
            haloPaint.color = if (dark) Color.parseColor("#1A1C1E") else Color.WHITE
            val x = halo + circle + GAP_DP * density
            val baseline = cy - (fm.ascent + fm.descent) / 2f
            c.drawText(text, x, baseline, haloPaint)
            c.drawText(text, x, baseline, textPaint)
        }
        return bmp
    }
}
