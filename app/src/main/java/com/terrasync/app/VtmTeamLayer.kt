package com.terrasync.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import org.oscim.android.canvas.AndroidBitmap
import org.oscim.core.GeoPoint as VtmGeoPoint
import org.oscim.layers.marker.ItemizedLayer
import org.oscim.layers.marker.MarkerInterface
import org.oscim.layers.marker.MarkerItem
import org.oscim.layers.marker.MarkerSymbol
import org.oscim.map.Map as VtmMap

/**
 * Crew members' live positions on the owner's map: a coloured disc with the team number from
 * the name ("Team 212" shows 212; names without a number show their initials) (green =
 * updated in the last 3 min, amber = up to 15 min, grey = older or stopped) and a
 * "Name · 2m" label under it. Billboard markers, so they stay upright when the map rotates.
 */
class VtmTeamLayer(
    private val context: Context,
    vtmMap: VtmMap,
    private val density: Float,
    private val isDarkTheme: () -> Boolean
) {
    val layer: ItemizedLayer = ItemizedLayer(
        vtmMap,
        MarkerSymbol(AndroidBitmap(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)), MarkerSymbol.HotspotPlace.CENTER)
    )

    /** Main thread only. */
    fun update(positions: List<TeamMemberPosition>) {
        val now = System.currentTimeMillis()
        val dark = isDarkTheme()
        val items = ArrayList<MarkerInterface>(positions.size)
        for (pos in positions) {
            val ageMin = ((now - pos.updatedAtMs).coerceAtLeast(0L) / 60_000L).toInt()
            val bmp = runCatching { markerBitmap(pos.name, ageMin, pos.sharing, dark) }.getOrNull() ?: continue
            val item = MarkerItem("team-${pos.uid}", pos.name, "", VtmGeoPoint(pos.lat, pos.lng))
            item.setMarker(MarkerSymbol(AndroidBitmap(bmp), MarkerSymbol.HotspotPlace.CENTER, true))
            items.add(item)
        }
        layer.removeAllItems(false)
        layer.addItems(items)
        layer.map().updateMap(true)
    }

    fun clear() {
        layer.removeAllItems()
    }

    private fun markerBitmap(name: String, ageMin: Int, sharing: Boolean, dark: Boolean): Bitmap {
        val fill = when {
            !sharing || ageMin > 15 -> Color.parseColor("#6B7280")
            ageMin > 3 -> Color.parseColor("#D97706")
            else -> Color.parseColor("#16A34A")
        }
        val discD = 30f * density
        val ring = 2.5f * density
        val gap = 3f * density

        val initialsPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 12f * density
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val label = "${name.take(22)} · ${ageText(ageMin, sharing)}"
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (dark) Color.parseColor("#F1F3F0") else Color.parseColor("#1C1E1B")
            textSize = 11.5f * context.resources.displayMetrics.scaledDensity
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val haloPaint = Paint(labelPaint).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f * density
            strokeJoin = Paint.Join.ROUND
            color = if (dark) Color.parseColor("#111312") else Color.WHITE
        }
        val fm = labelPaint.fontMetrics
        val pad = haloPaint.strokeWidth
        val labelW = labelPaint.measureText(label) + pad * 2f
        val labelH = (fm.descent - fm.ascent) + pad * 2f

        // The disc sits in the exact centre so the CENTER hotspot is the person's position;
        // the empty band above mirrors the label below.
        val w = maxOf(discD + ring * 2f, labelW).toInt() + 2
        val h = (discD + ring * 2f + (gap + labelH) * 2f).toInt() + 2
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val cx = w / 2f
        val cy = h / 2f

        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(60, 0, 0, 0) }
        c.drawCircle(cx, cy + density, discD / 2f + ring, shadow)
        c.drawCircle(cx, cy, discD / 2f + ring, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        c.drawCircle(cx, cy, discD / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill })
        val text = circleText(name)
        // Three or four digits: smaller text so they fit inside the disc.
        val maxW = discD * 0.78f
        val textW = initialsPaint.measureText(text)
        if (textW > maxW) initialsPaint.textSize *= maxW / textW
        val ifm = initialsPaint.fontMetrics
        c.drawText(text, cx, cy - (ifm.ascent + ifm.descent) / 2f, initialsPaint)

        val baseline = cy + discD / 2f + ring + gap + pad - fm.ascent
        val lx = cx - labelW / 2f + pad
        c.drawText(label, lx, baseline, haloPaint)
        c.drawText(label, lx, baseline, labelPaint)
        return bmp
    }

    private fun ageText(ageMin: Int, sharing: Boolean): String = when {
        !sharing -> "off"
        ageMin < 1 -> "now"
        ageMin < 60 -> "${ageMin}m"
        ageMin < 48 * 60 -> "${ageMin / 60}h"
        else -> "${ageMin / (24 * 60)}d"
    }

    /** The first number in the name (up to 4 digits, as written), else the initials. */
    internal fun circleText(name: String): String {
        var i = 0
        while (i < name.length) {
            if (name[i].isDigit()) {
                var j = i
                while (j < name.length && name[j].isDigit()) j++
                if (j - i <= 4) return name.substring(i, j)
                i = j
            } else {
                i++
            }
        }
        return initials(name)
    }

    private fun initials(name: String): String {
        val words = name.split(' ', '(', '•').map { it.trim() }.filter { it.isNotEmpty() && it[0].isLetterOrDigit() }
        val first = words.getOrNull(0)?.firstOrNull()?.uppercaseChar()
        val second = words.getOrNull(1)?.firstOrNull()?.uppercaseChar()
        return listOfNotNull(first, second).joinToString("").ifBlank { "?" }
    }
}
