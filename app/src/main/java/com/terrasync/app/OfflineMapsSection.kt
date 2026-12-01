package com.terrasync.app

import androidx.appcompat.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.google.android.material.button.MaterialButton

/**
 * "Maps" part of Settings → Offline Maps: TerraSync's regions, the maps downloaded on this
 * phone (with their updates) and the country maps for the area on screen.
 */
class OfflineMapsSection(
    private val context: Context,
    private val store: RegionMapStore,
    private val palette: ThemePalette,
    private val getCenter: () -> Pair<Double, Double>?,
    private val themedDialogBuilder: (String) -> AlertDialog.Builder,
    private val showThemedDialog: (AlertDialog, Boolean) -> Unit,
    private val ensureNotificationPermission: () -> Unit
) {
    private val density = context.resources.displayMetrics.density
    private lateinit var list: LinearLayout
    private val listener: () -> Unit = { rebuild() }

    private fun dp(v: Float): Int = (v * density + 0.5f).toInt()

    /** Adds the section to [parent]; call [destroy] when the page closes. */
    fun attach(parent: LinearLayout) {
        parent.addView(header(AppStrings.mapsSectionTitle(context)))
        parent.addView(TextView(context).apply {
            text = AppStrings.mapsSectionSub(context)
            textSize = 12.5f
            setTextColor(palette.textSecondary)
            setPadding(dp(4f), 0, dp(4f), dp(10f))
        })
        list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        parent.addView(list)
        store.addListener(listener)
        rebuild()
        store.refreshCatalog()
    }

    fun destroy() {
        store.removeListener(listener)
    }

    private fun header(text: String) = TextView(context).apply {
        this.text = text
        textSize = 13f
        setTypeface(null, Typeface.BOLD)
        setTextColor(palette.textPrimary)
        setPadding(dp(4f), dp(6f), dp(4f), dp(4f))
    }

    private fun rebuild() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        val installed = store.installed
        val updates = store.updates().associateBy { it.id }
        val catalog = store.catalog
        val shownIds = HashSet<String>()

        // TerraSync's own regions first, installed or not.
        for (e in catalog.filter { it.isRegion }) {
            val inst = installed.firstOrNull { it.id == e.id }
            list.addView(row(e, inst, updates[e.id]))
            shownIds += e.id
        }
        // Other downloaded maps (country files, the older Iraq map).
        for (inst in installed) {
            if (inst.id in shownIds) continue
            val e = catalog.firstOrNull { it.id == inst.id }
            list.addView(row(e, inst, updates[inst.id]))
            shownIds += inst.id
        }
        // Country maps for the area on screen.
        val here = getCenter()?.let { (lat, lng) -> store.candidatesAt(lat, lng) }.orEmpty()
            .filter { !it.isRegion && it.id !in shownIds }
        if (here.isNotEmpty()) {
            list.addView(header(AppStrings.mapsHereTitle(context)))
            here.take(3).forEach { list.addView(row(it, null, null)) }
        }
        if (catalog.isEmpty() && installed.isEmpty()) {
            list.addView(TextView(context).apply {
                text = AppStrings.mapNoListSub(context)
                textSize = 12.5f
                setTextColor(palette.textSecondary)
                setPadding(dp(4f), dp(4f), dp(4f), dp(10f))
            })
        }
    }

    /** One map: [entry] what can be downloaded (null for an old map), [inst] what is on the phone. */
    private fun row(entry: RegionMapStore.Entry?, inst: RegionMapStore.Installed?, update: RegionMapStore.Entry?): View {
        val p = palette
        val card = DesignSystem.createGroupedCard(context, p, radiusDp = 16f, paddingHDp = 14, paddingVDp = 12)
        val id = entry?.id ?: inst?.id ?: ""
        val name = AppStrings.regionName(context, id, entry?.name ?: inst?.name ?: id)
        val title = TextView(context).apply {
            text = name
            textSize = 15.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        card.addView(title)
        val status = TextView(context).apply {
            textSize = 12.5f
            setTextColor(p.textSecondary)
            DesignSystem.applyTabularNumerals(this)
            setPadding(0, dp(4f), 0, 0)
        }
        card.addView(status)
        val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(p.accentPrimary)
            indeterminateTintList = ColorStateList.valueOf(p.accentPrimary)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6f)
            }
        }
        card.addView(bar)
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10f), 0, 0)
        }
        card.addView(buttons)

        val target = update ?: entry
        val downloading = target != null && store.isDownloading(target.id)
        val pr = target?.let { store.progressOf(it) }
        when {
            downloading -> {
                val pct = pr?.percent ?: 0
                status.text = if (pct >= 100) AppStrings.mapChecking(context)
                else AppStrings.mapDownloadingPct(context, pct, store.formatSize(pr?.doneBytes ?: 0), store.formatSize(target!!.bytes))
                status.setTextColor(p.accentPrimary)
                bar.visibility = View.VISIBLE
                bar.isIndeterminate = pct <= 0
                if (pct > 0) bar.progress = pct
            }
            pr?.error != null -> {
                status.text = pr?.error
                status.setTextColor(p.red)
            }
            inst != null && inst.isLegacy -> {
                status.text = AppStrings.mapLegacyNote(context)
            }
            inst != null && update != null -> {
                status.text = AppStrings.mapUpdateAvailable(context, MapDates.display(update.date), store.formatSize(update.bytes))
                status.setTextColor(p.accentPrimary)
            }
            inst != null -> {
                status.text = AppStrings.mapInstalledOn(context, MapDates.display(inst.date), store.formatSize(inst.bytes))
                status.setTextColor(p.green)
            }
            pr != null && pr.percent > 0 -> {
                val pct = pr?.percent ?: 0
                status.text = AppStrings.mapPausedPct(context, pct)
                bar.visibility = View.VISIBLE
                bar.progress = pct
            }
            entry != null -> {
                status.text = (if (entry.isRegion) "" else AppStrings.mapWholeCountry(context) + " · ") + store.formatSize(entry.bytes)
            }
        }

        // Download / Pause / Resume / Update
        if (target != null && (inst == null || update != null || downloading)) {
            val label = when {
                downloading -> AppStrings.pause(context)
                pr?.error != null -> AppStrings.mapTryAgainBtn(context)
                pr != null && pr.percent > 0 -> AppStrings.mapResumeBtn(context)
                inst != null -> AppStrings.mapUpdateBtn(context)
                else -> AppStrings.mapDownloadBtn(context)
            }
            buttons.addView(button(label, primary = true) {
                if (store.isDownloading(target.id)) {
                    store.pause(target.id)
                } else {
                    MapDownloadConfirm.run(context, store, target, themedDialogBuilder, showThemedDialog) {
                        ensureNotificationPermission()
                        store.clearError(target)
                        store.download(target)
                    }
                }
            })
        }
        if (inst != null && !downloading) {
            buttons.addView(button(AppStrings.delete(context), primary = false) {
                showThemedDialog(
                    themedDialogBuilder(AppStrings.mapDeleteTitle(context, name))
                        .setMessage(AppStrings.mapDeleteMsg(context))
                        .setPositiveButton(AppStrings.delete(context)) { _, _ -> store.delete(inst.id) {} }
                        .setNegativeButton(AppStrings.cancel(context), null)
                        .create(),
                    true
                )
            })
        }
        if (buttons.childCount == 0) buttons.visibility = View.GONE
        return card
    }

    private fun button(label: String, primary: Boolean, onClick: () -> Unit) = MaterialButton(context).apply {
        text = label
        textSize = 12.5f
        setTypeface(null, Typeface.BOLD)
        isAllCaps = false
        maxLines = 1
        insetTop = 0
        insetBottom = 0
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(14f), 0, dp(14f), 0)
        cornerRadius = dp(12f)
        if (primary) {
            setTextColor(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(palette.accentPrimary)
        } else {
            setTextColor(palette.red)
            backgroundTintList = ColorStateList.valueOf(palette.redSoft)
        }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40f)).apply {
            marginEnd = dp(8f)
            gravity = Gravity.CENTER_VERTICAL
        }
        UiAnimations.attachSnappyPress(this)
        setOnClickListener { onClick() }
    }
}
