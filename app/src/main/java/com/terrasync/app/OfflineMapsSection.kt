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
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.google.android.material.button.MaterialButton

/**
 * "Maps" part of Settings → Offline Maps: one card with a compact row per map. TerraSync's
 * regions are always listed (each with its roads, one download); other maps only once
 * downloaded (offered by the card on the map). Each row: name, one status line, and one
 * action on the right (Download / Pause / Resume / Update) plus a bin for downloaded maps.
 */
class OfflineMapsSection(
    private val context: Context,
    private val store: RegionMapStore,
    private val palette: ThemePalette,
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
        parent.addView(TextView(context).apply {
            text = AppStrings.mapsSectionTitle(context)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(palette.textPrimary)
            setPadding(dp(4f), dp(6f), dp(4f), dp(2f))
        })
        parent.addView(TextView(context).apply {
            text = AppStrings.mapsSectionSub(context)
            textSize = 12.5f
            setTextColor(palette.textSecondary)
            setPadding(dp(4f), 0, dp(4f), dp(10f))
        })
        list = DesignSystem.createGroupedCard(context, palette, radiusDp = 16f, paddingHDp = 14, paddingVDp = 4)
        parent.addView(list)
        store.addListener(listener)
        rebuild()
        store.refreshCatalog()
    }

    fun destroy() {
        store.removeListener(listener)
    }

    private fun rebuild() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        val installed = store.installed
        val updates = store.updates().associateBy { it.id }
        val catalog = store.catalog
        val shownIds = HashSet<String>()

        // TerraSync's own regions, downloaded or not.
        for (e in catalog.filter { it.isRegion }) {
            addRow(row(e, installed.firstOrNull { it.id == e.id }, updates[e.id]))
            shownIds += e.id
        }
        // Other downloaded maps (country files, the older Iraq map).
        for (inst in installed) {
            if (inst.id in shownIds) continue
            addRow(row(catalog.firstOrNull { it.id == inst.id }, inst, updates[inst.id]))
            shownIds += inst.id
        }
        // Old separate road packs, until a region's own roads replace them.
        for ((packId, file) in store.oldRoadPacks()) {
            addRow(oldRoadsRow(packId, file.length()))
        }
        if (list.childCount == 0) {
            list.addView(TextView(context).apply {
                text = AppStrings.mapNoListSub(context)
                textSize = 12.5f
                setTextColor(palette.textSecondary)
                setPadding(0, dp(12f), 0, dp(12f))
            })
        }
    }

    private fun addRow(v: View) {
        if (list.childCount > 0) list.addView(DesignSystem.createHairlineDivider(context, palette))
        list.addView(v)
    }

    /** One map: [entry] what can be downloaded (null for an old map), [inst] what is on the phone. */
    private fun row(entry: RegionMapStore.Entry?, inst: RegionMapStore.Installed?, update: RegionMapStore.Entry?): View {
        val p = palette
        val id = entry?.id ?: inst?.id ?: ""
        val name = AppStrings.regionName(context, id, entry?.name ?: inst?.name ?: id)
        val (rowView, title, status, bar, actions) = rowShell()
        title.text = name

        val target = update ?: entry
        val downloading = target != null && store.isDownloading(target.id)
        val pr = target?.let { store.progressOf(it) }
        status.setTextColor(p.textSecondary)
        when {
            downloading -> {
                val pct = pr?.percent ?: 0
                status.text = if (pct >= 100) AppStrings.mapChecking(context)
                else AppStrings.mapDownloadingPct(
                    context, pct, store.formatSize(pr?.doneBytes ?: 0),
                    store.formatSize(pr?.totalBytes ?: store.downloadBytes(target!!))
                )
                status.setTextColor(p.accentPrimary)
                bar.visibility = View.VISIBLE
                bar.isIndeterminate = pct <= 0
                if (pct > 0) bar.progress = pct
            }
            pr?.error != null -> {
                status.text = pr?.error
                status.setTextColor(p.red)
            }
            inst != null && inst.isLegacy -> status.text = AppStrings.mapLegacyNote(context)
            inst != null && update != null -> {
                status.text = AppStrings.mapUpdateAvailable(context, MapDates.display(update.date), store.formatSize(store.downloadBytes(update)))
                status.setTextColor(p.accentPrimary)
            }
            inst != null -> {
                status.text = AppStrings.mapInstalledOn(context, MapDates.display(inst.date), store.formatSize(inst.totalBytes))
                status.setTextColor(p.green)
            }
            pr != null && pr.percent > 0 -> {
                status.text = AppStrings.mapPausedPct(context, pr.percent)
                bar.visibility = View.VISIBLE
                bar.isIndeterminate = false
                bar.progress = pr.percent
            }
            entry != null -> {
                val size = store.formatSize(entry.totalBytes)
                status.text = when {
                    !entry.isRegion -> AppStrings.mapWholeCountry(context) + " · " + size
                    entry.roads != null -> AppStrings.mapWithRoads(context, size)
                    else -> size
                }
            }
        }

        // Download / Pause / Resume / Try again / Update
        if (target != null && (inst == null || update != null || downloading)) {
            val label = when {
                downloading -> AppStrings.pause(context)
                pr?.error != null -> AppStrings.mapTryAgainBtn(context)
                pr != null && pr.percent > 0 -> AppStrings.mapResumeBtn(context)
                inst != null -> AppStrings.mapUpdateBtn(context)
                else -> AppStrings.mapDownloadBtn(context)
            }
            actions.addView(button(label, filled = !downloading) {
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
            actions.addView(binButton {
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
        return rowView
    }

    /** An old separate road pack (from before roads came with the maps). */
    private fun oldRoadsRow(packId: String, bytes: Long): View {
        val (rowView, title, status, _, actions) = rowShell()
        val area = if (packId.startsWith("kurdistan")) AppStrings.regionName(context, "kurdistan", "Kurdistan")
        else AppStrings.regionName(context, "iraq", "Iraq")
        title.text = AppStrings.oldRoadsName(context, area)
        status.text = store.formatSize(bytes)
        status.setTextColor(palette.textSecondary)
        actions.addView(binButton {
            showThemedDialog(
                themedDialogBuilder(AppStrings.oldRoadsDeleteTitle(context))
                    .setPositiveButton(AppStrings.delete(context)) { _, _ -> store.deleteOldRoadPack(packId) {} }
                    .setNegativeButton(AppStrings.cancel(context), null)
                    .create(),
                true
            )
        })
        return rowView
    }

    private data class RowShell(
        val row: LinearLayout,
        val title: TextView,
        val status: TextView,
        val bar: ProgressBar,
        val actions: LinearLayout
    )

    private fun rowShell(): RowShell {
        val p = palette
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(64f)
            setPadding(0, dp(10f), 0, dp(10f))
        }
        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10f)
            }
        }
        val title = TextView(context).apply {
            textSize = 15.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val status = TextView(context).apply {
            textSize = 12.5f
            DesignSystem.applyTabularNumerals(this)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2f), 0, 0)
        }
        val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(p.accentPrimary)
            indeterminateTintList = ColorStateList.valueOf(p.accentPrimary)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6f)
            }
        }
        textCol.addView(title)
        textCol.addView(status)
        textCol.addView(bar)
        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(textCol)
        row.addView(actions)
        return RowShell(row, title, status, bar, actions)
    }

    private fun button(label: String, filled: Boolean, onClick: () -> Unit) = MaterialButton(context).apply {
        text = label
        textSize = 13f
        setTypeface(null, Typeface.BOLD)
        isAllCaps = false
        maxLines = 1
        insetTop = 0
        insetBottom = 0
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(16f), 0, dp(16f), 0)
        cornerRadius = dp(18f)
        if (filled) {
            setTextColor(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(palette.accentPrimary)
        } else {
            setTextColor(palette.accentPrimary)
            backgroundTintList = ColorStateList.valueOf(palette.accentPrimarySoft)
        }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36f))
        UiAnimations.attachSnappyPress(this)
        setOnClickListener { onClick() }
    }

    private fun binButton(onClick: () -> Unit) = FrameLayout(context).apply {
        contentDescription = AppStrings.delete(context)
        layoutParams = LinearLayout.LayoutParams(dp(40f), dp(40f)).apply { marginStart = dp(6f) }
        background = DesignSystem.buildOpaqueDrawable(
            ctx = context,
            fillColor = palette.surfaceFloating,
            radiusDp = 20f,
            strokeColor = palette.borderSubtle,
            strokeDp = 1f
        )
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_trash)
            setColorFilter(palette.red)
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = FrameLayout.LayoutParams(dp(18f), dp(18f), Gravity.CENTER)
        })
        isClickable = true
        isFocusable = true
        UiAnimations.attachSnappyPress(this)
        setOnClickListener { onClick() }
    }
}
