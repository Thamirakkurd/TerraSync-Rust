package com.terrasync.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/**
 * A small strip under the top bar while a map downloads in the background (an update, or a
 * download started in Settings): "Updating Kurdistan · 40%" with Pause. When it is done it
 * says "Kurdistan map updated · 1 Dec 2026" for a few seconds. Hidden while the card in the
 * middle of the map shows the same download.
 */
class MapUpdateStrip(
    private val context: Context,
    private val topCluster: ViewGroup,
    private val store: RegionMapStore,
    private val isDark: () -> Boolean,
    /** Map id the download card in the middle of the map is showing (it has its own progress). */
    private val cardShowingId: () -> String?
) {
    private val handler = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density
    private var strip: LinearLayout? = null
    private lateinit var tvText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var btnPause: TextView
    private var builtDark: Boolean? = null
    private var destroyed = false
    /** Maps downloading at the last look: one that stops and is installed is "updated". */
    private var active: Set<String> = emptySet()
    /** Were they installed already when they started (update) or new (download)? */
    private val wasInstalled = HashMap<String, Boolean>()
    private var doneUntil = 0L
    private var pausingId: String? = null

    private val storeListener: () -> Unit = { refresh() }
    private val hideDone = Runnable { refresh() }

    init {
        store.addListener(storeListener)
    }

    private fun dp(v: Float): Int = (v * density + 0.5f).toInt()

    fun destroy() {
        destroyed = true
        handler.removeCallbacksAndMessages(null)
        store.removeListener(storeListener)
        strip?.let { topCluster.removeView(it) }
        strip = null
    }

    fun refresh() {
        if (destroyed) return
        val now = System.currentTimeMillis()
        val downloading = store.catalog.filter { store.isDownloading(it.id) }
        val ids = downloading.map { it.id }.toSet()

        // Finished since the last look: say so for a few seconds.
        for (id in active - ids) {
            if (!store.takeJustFinished(id)) continue
            val inst = store.installed.firstOrNull { it.id == id } ?: continue
            val name = AppStrings.regionName(context, id, inst.name)
            ensureStrip()
            tvText.text = if (wasInstalled[id] == true) {
                AppStrings.mapUpdatedStrip(context, name, MapDates.display(inst.date))
            } else {
                AppStrings.mapReadyStrip(context, name)
            }
            progressBar.visibility = View.GONE
            btnPause.visibility = View.GONE
            strip?.visibility = View.VISIBLE
            doneUntil = now + 4_000L
            handler.removeCallbacks(hideDone)
            handler.postDelayed(hideDone, 4_100L)
        }
        for (id in ids - active) wasInstalled[id] = store.installed.any { it.id == id && !it.isLegacy }
        active = ids
        if (now < doneUntil) return

        val e = downloading.firstOrNull()
        if (e == null || cardShowingId() == e.id) {
            strip?.visibility = View.GONE
            return
        }
        ensureStrip()
        val pr = store.progressOf(e)
        val pct = pr?.percent ?: 0
        val name = AppStrings.regionName(context, e.id, e.name)
        tvText.text = if (wasInstalled[e.id] == true) AppStrings.mapUpdatingStrip(context, name, pct)
        else AppStrings.mapDownloadingStrip(context, name, pct)
        progressBar.visibility = View.VISIBLE
        progressBar.isIndeterminate = pct <= 0
        if (pct > 0) progressBar.progress = pct
        btnPause.visibility = View.VISIBLE
        pausingId = e.id
        strip?.visibility = View.VISIBLE
    }

    private fun ensureStrip() {
        val dark = isDark()
        if (strip != null && builtDark == dark) return
        strip?.let { topCluster.removeView(it) }
        builtDark = dark
        val p = DesignSystem.palette(dark)
        val s = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(10f), dp(10f), dp(10f))
            DesignSystem.applyFloatingSurface(context, this, p, radiusDp = 16f, elevationDp = 4f)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8f)
            }
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tvText = TextView(context).apply {
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            DesignSystem.applyTabularNumerals(this)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        btnPause = TextView(context).apply {
            text = AppStrings.pause(context)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.accentPrimary)
            setPadding(dp(12f), dp(6f), dp(6f), dp(6f))
            setOnClickListener { pausingId?.let { store.pause(it) } }
        }
        row.addView(tvText)
        row.addView(btnPause)
        progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(p.accentPrimary)
            indeterminateTintList = ColorStateList.valueOf(p.accentPrimary)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4f)
                marginEnd = dp(4f)
            }
        }
        s.addView(row)
        s.addView(progressBar)
        // Under the top bar (the first child of the top cluster).
        topCluster.addView(s, minOf(1, topCluster.childCount))
        strip = s
    }
}
