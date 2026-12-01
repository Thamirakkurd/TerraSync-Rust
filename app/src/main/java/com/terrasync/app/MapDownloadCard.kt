package com.terrasync.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.coordinatorlayout.widget.CoordinatorLayout
import com.google.android.material.button.MaterialButton

/**
 * The card in the middle of the map, as in Organic Maps: where no downloaded map covers the
 * centre of the screen, it names the map for that place, its size and a Download button, and
 * shows the download's progress. With no list of maps yet (never online), it says so.
 * Not shown when zoomed out further than about a country (the world overview), so a map is
 * only offered for the place the user is looking at.
 *
 * Once any map is downloaded, a neighbouring map is offered quietly instead: a small bar at
 * the bottom of the map ("Iraq · 75 MB · Download", ✕ hides that offer for a week).
 */
class MapDownloadCard(
    private val context: Context,
    private val root: ViewGroup,
    /** Bottom controls column; the small offer bar goes in above the bottom bar. */
    private val bottomDock: LinearLayout,
    private val store: RegionMapStore,
    private val getCenter: () -> Pair<Double, Double>?,
    private val getZoom: () -> Double?,
    /** Satellite view, navigation or a full page open: no card. */
    private val shouldHide: () -> Boolean,
    private val isDark: () -> Boolean,
    private val ensureNotificationPermission: () -> Unit,
    private val themedDialogBuilder: (String) -> AlertDialog.Builder,
    private val showThemedDialog: (AlertDialog, Boolean) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val density = context.resources.displayMetrics.density
    private var card: LinearLayout? = null
    private lateinit var tvKicker: TextView
    private lateinit var tvTitle: TextView
    private lateinit var tvSize: TextView
    private lateinit var tvStatus: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var btnMain: MaterialButton
    private lateinit var btnOther: TextView
    private var bar: LinearLayout? = null
    private lateinit var barTitle: TextView
    private lateinit var barSub: TextView
    private lateinit var barProgress: ProgressBar
    private lateinit var barButton: MaterialButton
    private var barDark: Boolean? = null
    private var shown: RegionMapStore.Entry? = null
    private var other: RegionMapStore.Entry? = null
    private var builtDark: Boolean? = null
    private var destroyed = false

    private val refreshRunnable = Runnable { refresh() }
    private val storeListener: () -> Unit = { refresh() }

    init {
        store.addListener(storeListener)
    }

    private fun dp(v: Float): Int = (v * density + 0.5f).toInt()

    /** Camera moved: look again once it settles. */
    fun onCameraChanged() {
        handler.removeCallbacks(refreshRunnable)
        handler.postDelayed(refreshRunnable, 250L)
    }

    /** Id of the map the card is showing, or null when hidden. */
    fun shownId(): String? =
        if (card?.visibility == View.VISIBLE || bar?.visibility == View.VISIBLE) shown?.id else null

    fun destroy() {
        destroyed = true
        handler.removeCallbacks(refreshRunnable)
        store.removeListener(storeListener)
        card?.let { root.removeView(it) }
        card = null
        bar?.let { bottomDock.removeView(it) }
        bar = null
    }

    fun refresh() {
        if (destroyed) return
        val center = getCenter()
        val zoom = getZoom()
        if (center == null || shouldHide() || zoom == null || zoom < RegionMapStore.CARD_MIN_ZOOM) {
            hide()
            return
        }
        val (lat, lng) = center
        if (store.isCovered(lat, lng)) {
            hide()
            return
        }
        val candidates = store.candidatesAt(lat, lng)
        val noList = store.catalog.isEmpty()
        // With a map already downloaded: the small bar, for a map not closed lately.
        if (store.installed.isNotEmpty()) {
            card?.visibility = View.GONE
            val e = candidates.firstOrNull { it.id == shown?.id && store.isDownloading(it.id) }
                ?: candidates.firstOrNull { !store.isOfferDismissed(it.id) }
            if (e == null) {
                bar?.visibility = View.GONE
                return
            }
            shown = e
            other = null
            ensureBar()
            bindBar(e)
            bar?.visibility = View.VISIBLE
            return
        }
        bar?.visibility = View.GONE
        if (candidates.isEmpty() && !noList) {
            hide()
            return
        }
        ensureCard()
        shown = candidates.firstOrNull()
        other = candidates.getOrNull(1)
        bind(noList)
        card?.visibility = View.VISIBLE
    }

    private fun hide() {
        card?.visibility = View.GONE
        bar?.visibility = View.GONE
    }

    private fun ensureBar() {
        val dark = isDark()
        if (bar != null && barDark == dark) return
        bar?.let { bottomDock.removeView(it) }
        barDark = dark
        val p = DesignSystem.palette(dark)
        val b = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(10f), dp(8f), dp(10f))
            isClickable = true
            DesignSystem.applyFloatingSurface(context, this, p, radiusDp = 20f, elevationDp = 4f)
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        barTitle = TextView(context).apply {
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        barSub = TextView(context).apply {
            textSize = 12.5f
            setTextColor(p.textSecondary)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            DesignSystem.applyTabularNumerals(this)
        }
        texts.addView(barTitle)
        texts.addView(barSub)
        barButton = MaterialButton(context).apply {
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            isAllCaps = false
            insetTop = 0
            insetBottom = 0
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(16f), 0, dp(16f), 0)
            cornerRadius = dp(18f)
            setTextColor(p.onActionDark)
            backgroundTintList = ColorStateList.valueOf(p.actionDark)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36f))
            UiAnimations.attachSnappyPress(this)
            setOnClickListener {
                val e = shown ?: return@setOnClickListener
                if (store.isDownloading(e.id)) store.pause(e.id) else startDownload(e)
            }
        }
        val close = ImageView(context).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(p.textSecondary)
            contentDescription = AppStrings.cancel(context)
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f)).apply { marginStart = dp(2f) }
            setOnClickListener {
                shown?.let { store.dismissOffer(it.id) }
                bar?.visibility = View.GONE
            }
        }
        row.addView(texts)
        row.addView(barButton)
        row.addView(close)
        barProgress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(p.accentPrimary)
            indeterminateTintList = ColorStateList.valueOf(p.accentPrimary)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6f)
                marginEnd = dp(8f)
            }
        }
        b.addView(row)
        b.addView(barProgress)
        // Above the undo pill and the bottom bar, like the other bars of the map.
        val anchor = bottomDock.findViewById<View>(R.id.undoBanner)
        val at = if (anchor != null && anchor.parent === bottomDock) bottomDock.indexOfChild(anchor) else 1
        bottomDock.addView(b, at.coerceIn(0, bottomDock.childCount), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10f) })
        bar = b
    }

    private fun bindBar(e: RegionMapStore.Entry) {
        barTitle.text = AppStrings.regionName(context, e.id, e.name)
        val size = store.formatSize(e.totalBytes)
        val pr = store.progressOf(e)
        val downloading = store.isDownloading(e.id)
        when {
            downloading -> {
                val pct = pr?.percent ?: 0
                barSub.text = if (pct >= 100) AppStrings.mapChecking(context)
                else AppStrings.mapDownloadingPct(context, pct, store.formatSize(pr?.doneBytes ?: 0), store.formatSize(pr?.totalBytes ?: e.totalBytes))
                barProgress.visibility = View.VISIBLE
                barProgress.isIndeterminate = pct <= 0
                if (pct > 0) barProgress.progress = pct
                barButton.text = AppStrings.pause(context)
            }
            pr?.error != null -> {
                barSub.text = pr?.error
                barProgress.visibility = View.GONE
                barButton.text = AppStrings.mapTryAgainBtn(context)
            }
            pr != null && pr.percent > 0 -> {
                barSub.text = AppStrings.mapPausedPct(context, pr.percent)
                barProgress.visibility = View.VISIBLE
                barProgress.isIndeterminate = false
                barProgress.progress = pr.percent
                barButton.text = AppStrings.mapResumeBtn(context)
            }
            else -> {
                barSub.text = if (e.isRegion) size else AppStrings.mapWholeCountry(context) + " · " + size
                barProgress.visibility = View.GONE
                barButton.text = AppStrings.mapDownloadBtn(context)
            }
        }
    }

    private fun ensureCard() {
        val dark = isDark()
        if (card != null && builtDark == dark) return
        card?.let { root.removeView(it) }
        builtDark = dark
        val p = DesignSystem.palette(dark)
        val c = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(22f), dp(18f), dp(22f), dp(18f))
            isClickable = true // taps on the card don't reach the map
            DesignSystem.applyFloatingSurface(context, this, p, radiusDp = 22f, elevationDp = 6f)
        }
        tvKicker = TextView(context).apply {
            textSize = 15f
            setTextColor(p.textSecondary)
            gravity = Gravity.CENTER
        }
        tvTitle = TextView(context).apply {
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
            gravity = Gravity.CENTER
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2f), 0, dp(2f))
        }
        tvSize = TextView(context).apply {
            textSize = 18f
            setTextColor(p.textSecondary)
            gravity = Gravity.CENTER
            DesignSystem.applyTabularNumerals(this)
        }
        tvStatus = TextView(context).apply {
            textSize = 13f
            setTextColor(p.textSecondary)
            gravity = Gravity.CENTER
            DesignSystem.applyTabularNumerals(this)
            setPadding(0, dp(6f), 0, 0)
            visibility = View.GONE
        }
        progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(p.accentPrimary)
            indeterminateTintList = ColorStateList.valueOf(p.accentPrimary)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8f)
            }
        }
        btnMain = MaterialButton(context).apply {
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            isAllCaps = true
            insetTop = 0
            insetBottom = 0
            cornerRadius = dp(14f)
            setTextColor(p.onActionDark)
            backgroundTintList = ColorStateList.valueOf(p.actionDark)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52f)).apply {
                topMargin = dp(16f)
            }
            UiAnimations.attachSnappyPress(this)
            setOnClickListener { onMainClicked() }
        }
        btnOther = TextView(context).apply {
            textSize = 13f
            setTextColor(p.accentPrimary)
            gravity = Gravity.CENTER
            setPadding(dp(8f), dp(12f), dp(8f), 0)
            visibility = View.GONE
            setOnClickListener {
                val o = other ?: return@setOnClickListener
                startDownload(o)
            }
        }
        c.addView(tvKicker)
        c.addView(tvTitle)
        c.addView(tvSize)
        c.addView(tvStatus)
        c.addView(progressBar)
        c.addView(btnMain)
        c.addView(btnOther)
        val width = minOf(dp(320f), context.resources.displayMetrics.widthPixels - dp(56f))
        val lp = CoordinatorLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER
        }
        // Above the map and the lasso overlay, under the map buttons and pages.
        val at = (root.indexOfChild(root.findViewById(R.id.lassoOverlay)) + 1).coerceIn(0, root.childCount)
        root.addView(c, at, lp)
        card = c
    }

    private fun bind(noList: Boolean) {
        val e = shown
        if (noList || e == null) {
            tvKicker.visibility = View.GONE
            tvTitle.text = AppStrings.mapNoListTitle(context)
            tvSize.text = AppStrings.mapNoListSub(context)
            tvSize.textSize = 14f
            tvStatus.visibility = View.GONE
            progressBar.visibility = View.GONE
            btnMain.text = AppStrings.mapTryAgainBtn(context)
            btnMain.isEnabled = true
            btnOther.visibility = View.GONE
            return
        }
        tvSize.textSize = 18f
        val title = AppStrings.regionName(context, e.id, e.name)
        val kicker = if (e.isRegion) AppStrings.regionName(context, (e.country ?: "").lowercase(), e.country ?: "")
        else AppStrings.mapWholeCountry(context)
        // "Iraq" over "Iraq" says nothing: the country line only when it differs.
        tvKicker.visibility = if (kicker.isBlank() || kicker.equals(title, ignoreCase = true)) View.GONE else View.VISIBLE
        tvKicker.text = kicker
        tvTitle.text = title
        tvSize.text = store.formatSize(e.totalBytes)

        val pr = store.progressOf(e)
        val downloading = store.isDownloading(e.id)
        when {
            downloading -> {
                val pct = pr?.percent ?: 0
                progressBar.visibility = View.VISIBLE
                progressBar.isIndeterminate = pct <= 0
                if (pct > 0) progressBar.progress = pct
                tvStatus.visibility = View.VISIBLE
                tvStatus.setTextColor(DesignSystem.palette(isDark()).textSecondary)
                tvStatus.text = if (pct >= 100) AppStrings.mapChecking(context)
                else AppStrings.mapDownloadingPct(context, pct, store.formatSize(pr?.doneBytes ?: 0), store.formatSize(pr?.totalBytes ?: e.totalBytes))
                btnMain.text = AppStrings.pause(context)
            }
            pr?.error != null -> {
                progressBar.visibility = View.GONE
                tvStatus.visibility = View.VISIBLE
                tvStatus.setTextColor(DesignSystem.palette(isDark()).red)
                tvStatus.text = pr?.error
                btnMain.text = AppStrings.mapTryAgainBtn(context)
            }
            pr != null && pr.percent > 0 -> {
                progressBar.visibility = View.VISIBLE
                progressBar.isIndeterminate = false
                val pct = pr?.percent ?: 0
                progressBar.progress = pct
                tvStatus.visibility = View.VISIBLE
                tvStatus.setTextColor(DesignSystem.palette(isDark()).textSecondary)
                tvStatus.text = AppStrings.mapPausedPct(context, pct)
                btnMain.text = AppStrings.mapResumeBtn(context)
            }
            else -> {
                progressBar.visibility = View.GONE
                tvStatus.visibility = View.GONE
                btnMain.text = AppStrings.mapDownloadBtn(context)
            }
        }
        val o = other
        if (o != null && !downloading) {
            btnOther.visibility = View.VISIBLE
            btnOther.text = AppStrings.mapAlsoHere(context, AppStrings.regionName(context, o.id, o.name), store.formatSize(o.totalBytes))
        } else {
            btnOther.visibility = View.GONE
        }
    }

    private fun onMainClicked() {
        val e = shown
        if (e == null || store.catalog.isEmpty()) {
            btnMain.isEnabled = false
            store.refreshCatalog(force = true) { if (!destroyed) { btnMain.isEnabled = true; refresh() } }
            return
        }
        if (store.isDownloading(e.id)) {
            store.pause(e.id)
        } else {
            startDownload(e)
        }
    }

    private fun startDownload(e: RegionMapStore.Entry) {
        MapDownloadConfirm.run(context, store, e, themedDialogBuilder, showThemedDialog) {
            if (destroyed) return@run
            ensureNotificationPermission()
            store.clearError(e)
            store.download(e)
            refresh()
        }
    }
}
