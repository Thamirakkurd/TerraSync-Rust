package com.terrasync.app

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton

private sealed interface HistoryRowItem {
    val stableId: String
    data class EmptyState(val msg: String) : HistoryRowItem {
        override val stableId: String = "empty:$msg"
    }
    data class DateHeader(val title: String) : HistoryRowItem {
        override val stableId: String = "hdr:$title"
    }
    data class EntryRow(
        val entry: PinEditEntry,
        val isFirstInDay: Boolean,
        val isLastInDay: Boolean
    ) : HistoryRowItem {
        override val stableId: String = "entry:${entry.pin.id}:${entry.historyLineIndex}:${entry.sortEpochMs}"
    }
}

internal fun MainActivity.showWorkingHoursDialog(onSaved: () -> Unit) {
    val p = currentPalette()
    val curStart = DevicePrefs.getWorkStartMinutes(this)
    val curEnd = DevicePrefs.getWorkEndMinutes(this)

    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(22), dp(8), dp(22), dp(4))
    }
    box.addView(TextView(this).apply {
        text = AppStrings.workHoursExplain(this@showWorkingHoursDialog)
        textSize = 13f
        setLineSpacing(dp(2).toFloat(), 1.05f)
        setTextColor(p.textSecondary)
        setPadding(0, 0, 0, dp(12))
    })

    var chosenStartMin = curStart
    var chosenEndMin = curEnd

    fun makeTimePickerRow(label: String, isStart: Boolean, initialMin: Int, onPicked: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        row.addView(TextView(this).apply {
            text = label
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val btnPick = MaterialButton(this).apply {
            text = PinEditHistoryAudit.formatMinutes(initialMin)
            textSize = 14f
            isAllCaps = false
            insetTop = 0
            insetBottom = 0
            DesignSystem.applySecondaryTonalButton(this, p)
            cornerRadius = dp(10)
            DesignSystem.applyTabularNumerals(this)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40))
            UiAnimations.attachSnappyPress(this)
            setOnClickListener {
                val cur = if (isStart) chosenStartMin else chosenEndMin
                val pickerTheme = if (p.isDark) {
                    android.R.style.Theme_Material_Dialog_Alert
                } else {
                    android.R.style.Theme_Material_Light_Dialog_Alert
                }
                android.app.TimePickerDialog(
                    this@showWorkingHoursDialog,
                    pickerTheme,
                    { _, h, m ->
                        val total = h * 60 + m
                        onPicked(total)
                        text = PinEditHistoryAudit.formatMinutes(total)
                    },
                    cur / 60,
                    cur % 60,
                    true
                ).show()
            }
        }
        row.addView(btnPick)
        return row
    }

    box.addView(makeTimePickerRow(AppStrings.startTime(this), true, curStart) { chosenStartMin = it })
    box.addView(makeTimePickerRow(AppStrings.endTime(this), false, curEnd) { chosenEndMin = it })

    var dialogRef: AlertDialog? = null
    val presetsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    lateinit var renderPresets: () -> Unit

    val presetHeader = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(10), 0, dp(6))
    }
    presetHeader.addView(TextView(this).apply {
        text = AppStrings.quickPresets(this@showWorkingHoursDialog)
        textSize = 11.5f
        setTypeface(null, Typeface.BOLD)
        setTextColor(p.textSecondary)
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) }
    })
    presetHeader.addView(TextView(this).apply {
        text = "+ Save Current"
        textSize = 12f
        setTypeface(null, Typeface.BOLD)
        setTextColor(p.accentPrimary)
        setPadding(dp(6), dp(4), dp(2), dp(4))
        UiAnimations.applyRowRipple(this@showWorkingHoursDialog, this, p.isDark)
        setOnClickListener {
            if (chosenStartMin == chosenEndMin) {
                AppToast.show(this@showWorkingHoursDialog, AppStrings.startEndSame(this@showWorkingHoursDialog))
            } else {
                DevicePrefs.addWorkHourPreset(this@showWorkingHoursDialog, chosenStartMin, chosenEndMin)
                renderPresets()
                val lbl = PinEditHistoryAudit.formatWindow(chosenStartMin, chosenEndMin)
                AppToast.show(this@showWorkingHoursDialog, AppStrings.savedPreset(this@showWorkingHoursDialog, lbl))
            }
        }
    })
    box.addView(presetHeader)

    renderPresets = {
        presetsBox.removeAllViews()
        val nightNow = currentPalette().isDark
        val presets = DevicePrefs.getWorkHourPresets(this)
        presets.chunked(3).forEachIndexed { rowIdx, rowItems ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                if (rowIdx > 0) setPadding(0, dp(6), 0, 0)
            }
            rowItems.forEachIndexed { colIdx, (sMin, eMin) ->
                val lbl = PinEditHistoryAudit.formatWindow(sMin, eMin)
                row.addView(MaterialButton(this).apply {
                    text = lbl
                    textSize = 11.5f
                    isAllCaps = false
                    insetTop = 0
                    insetBottom = 0
                    minWidth = 0
                    minimumWidth = 0
                    setPadding(dp(4), 0, dp(4), 0)
                    setTextColor(p.textPrimary)
                    setBackgroundColor(p.chipSurface)
                    cornerRadius = dp(8)
                    DesignSystem.applyTabularNumerals(this)
                    layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply {
                        if (colIdx < 2) marginEnd = dp(6)
                    }
                    UiAnimations.attachSnappyPress(this)
                    setOnClickListener {
                        chosenStartMin = sMin
                        chosenEndMin = eMin
                        DevicePrefs.setWorkStartMinutes(this@showWorkingHoursDialog, sMin)
                        DevicePrefs.setWorkEndMinutes(this@showWorkingHoursDialog, eMin)
                        AppToast.show(this@showWorkingHoursDialog, AppStrings.workHoursSet(this@showWorkingHoursDialog, lbl))
                        onSaved()
                        dialogRef?.dismiss()
                    }
                    setOnLongClickListener { UiAnimations.hapticLongPress(it);
                        if (presets.size <= 1) {
                            AppToast.show(this@showWorkingHoursDialog, AppStrings.keepOnePreset(this@showWorkingHoursDialog))
                        } else {
                            DevicePrefs.removeWorkHourPreset(this@showWorkingHoursDialog, sMin, eMin)
                            renderPresets()
                            AppToast.show(this@showWorkingHoursDialog, AppStrings.removedPreset(this@showWorkingHoursDialog, lbl))
                        }
                        true
                    }
                })
            }
            repeat(3 - rowItems.size) { remIdx ->
                row.addView(android.widget.Space(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, dp(36), 1f).apply {
                        if (rowItems.size + remIdx < 2) marginEnd = dp(6)
                    }
                })
            }
            presetsBox.addView(row)
        }
        if (presets != DevicePrefs.DEFAULT_WORK_HOUR_PRESETS) {
            presetsBox.addView(TextView(this).apply {
                text = AppStrings.resetPresets(this@showWorkingHoursDialog)
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(p.red)
                setPadding(dp(2), dp(8), dp(6), dp(2))
                UiAnimations.applyRowRipple(this@showWorkingHoursDialog, this, nightNow)
                setOnClickListener {
                    DevicePrefs.resetWorkHourPresets(this@showWorkingHoursDialog)
                    renderPresets()
                    AppToast.show(this@showWorkingHoursDialog, AppStrings.presetsRestored(this@showWorkingHoursDialog))
                }
            })
        }
    }
    renderPresets()
    box.addView(presetsBox)

    dialogRef = showThemedDialog(
        themedDialogBuilder(AppStrings.workHoursTitle(this))
            .setView(box)
            .setPositiveButton(AppStrings.saveShort(this)) { _, _ ->
                DevicePrefs.setWorkStartMinutes(this, chosenStartMin)
                DevicePrefs.setWorkEndMinutes(this, chosenEndMin)
                val win = PinEditHistoryAudit.formatWindow(chosenStartMin, chosenEndMin)
                AppToast.show(this, AppStrings.workHoursSet(this, win))
                onSaved()
            }
            .setNegativeButton(AppStrings.cancel(this), null)
            .create()
    )
}

/** Edit History of a folder; with [onlyPinId] it shows only that pin's edits (pin card "See all"). */
internal fun MainActivity.buildEditHistoryPage(layer: LayerItem, onlyPinId: String? = null): View {
    val p = currentPalette()
    val night = p.isDark
    val txtPrimary = p.textPrimary
    val txtSub = p.textSecondary
    // Day headers and "who • action" lines read in the app language's direction (see DesignSystem.markBidi).
    val lineDirection = if (AppStrings.isRtl(this)) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
    val isOwner = isLayerOwner(layer)
    val isLocal = LocalFolderStore.isLocalLayerId(layer.id)

    var currentEntries: List<PinEditEntry> = emptyList()

    // Select mode: tick edits, then delete them together (replaces the red ✕ on every row).
    var selectMode = false
    val selectedKeys = linkedSetOf<String>()
    var visibleEntriesByKey: Map<String, PinEditEntry> = emptyMap()
    lateinit var syncSelectionChrome: () -> Unit
    lateinit var deleteSelectedEdits: () -> Unit

    val headerActions = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    val btnSelect = MaterialButton(this).apply {
        text = AppStrings.selectBtn(this@buildEditHistoryPage)
        textSize = 12.5f
        isAllCaps = false
        insetTop = 0
        insetBottom = 0
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(12), 0, dp(12), 0)
        DesignSystem.applySecondaryTonalButton(this, p)
        cornerRadius = dp(19)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)).apply { marginEnd = dp(6) }
        visibility = if (isOwner) View.VISIBLE else View.GONE
        UiAnimations.attachSnappyPress(this)
        setOnClickListener {
            selectMode = !selectMode
            selectedKeys.clear()
            syncSelectionChrome()
        }
    }
    headerActions.addView(btnSelect)

    val btnShareAudit = MaterialButton(this).apply {
        text = AppStrings.share(this@buildEditHistoryPage)
        textSize = 12.5f
        isAllCaps = false
        insetTop = 0
        insetBottom = 0
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(12), 0, dp(12), 0)
        DesignSystem.applySecondaryTonalButton(this, p)
        cornerRadius = dp(19)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38))
        UiAnimations.attachSnappyPress(this)
        setOnClickListener {
            val txt = PinEditHistoryAudit.buildAuditShareText(
                layer.name,
                currentEntries,
                DevicePrefs.getWorkStartMinutes(this@buildEditHistoryPage),
                DevicePrefs.getWorkEndMinutes(this@buildEditHistoryPage)
            )
            safeStartActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, txt)
            }, AppStrings.shareEditHistory(this@buildEditHistoryPage)))
        }
    }
    headerActions.addView(btnShareAudit)

    val (outer, body) = makePageFrame(pageTitle(
        AppStrings.editHistory(this),
        onlyPinId?.let { id -> pinsByLayerId[layer.id]?.firstOrNull { it.id == id }?.name } ?: layer.name
    ), {
        if (pageBackStack.isNotEmpty()) pageBackStack.removeAt(pageBackStack.lastIndex).invoke() else closeFullPage()
    }, headerActions, scrollable = false)

    var timeFilter = "all" // "all", "after_hours", "in_hours"
    var operatorFilter: String? = null
    var auditSeq = 0

    val headerHost = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
    body.addView(headerHost)

    val recycler = RecyclerView(this).apply {
        layoutManager = LinearLayoutManager(this@buildEditHistoryPage)
        itemAnimator = null
        clipToPadding = false
        setPadding(0, 0, 0, dp(16))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
    }
    body.addView(recycler)

    val selectionBar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        setPadding(dp(14), dp(10), dp(10), dp(10))
        background = DesignSystem.buildOpaqueDrawable(
            ctx = this@buildEditHistoryPage,
            fillColor = p.cardSurface,
            radiusDp = 22f,
            strokeColor = p.borderSubtle,
            strokeDp = 1f
        )
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
            bottomMargin = dp(6)
        }
    }
    val tvSelCount = TextView(this).apply {
        textSize = 14f
        setTypeface(null, Typeface.BOLD)
        setTextColor(txtPrimary)
        DesignSystem.applyTabularNumerals(this)
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
    }
    val btnDeleteSelected = MaterialButton(this).apply {
        text = AppStrings.delete(this@buildEditHistoryPage)
        textSize = 13f
        setTypeface(null, Typeface.BOLD)
        isAllCaps = false
        insetTop = 0
        insetBottom = 0
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(18), 0, dp(18), 0)
        DesignSystem.applyDeleteButton(this, p)
        cornerRadius = dp(21)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(42))
        UiAnimations.attachSnappyPress(this)
        setOnClickListener { deleteSelectedEdits() }
    }
    selectionBar.addView(tvSelCount)
    selectionBar.addView(btnDeleteSelected)
    body.addView(selectionBar)

    lateinit var renderAuditRef: (Boolean) -> Unit

    val timelineAdapter = object : ListAdapter<HistoryRowItem, RecyclerView.ViewHolder>(
        object : DiffUtil.ItemCallback<HistoryRowItem>() {
            override fun areItemsTheSame(o: HistoryRowItem, n: HistoryRowItem) = o.stableId == n.stableId
            override fun areContentsTheSame(o: HistoryRowItem, n: HistoryRowItem) = o == n
        }
    ) {
        inner class SimpleVH(val view: View) : RecyclerView.ViewHolder(view)
        inner class EntryVH(
            val cardWrap: LinearLayout,
            val divider: View,
            val clickRow: LinearLayout,
            val tvClock: TextView,
            val railTop: View,
            val railDot: View,
            val railBot: View,
            val tvPinTitle: TextView,
            val tvAfterBadge: TextView,
            val tvAction: TextView,
            val selCircle: android.widget.FrameLayout,
            val selIcon: android.widget.ImageView,
            val cardBg: GradientDrawable,
            val dotBg: GradientDrawable,
            val selBg: GradientDrawable,
            val defaultRowBg: android.graphics.drawable.Drawable?
        ) : RecyclerView.ViewHolder(cardWrap)

        override fun getItemViewType(position: Int): Int = when (getItem(position)) {
            is HistoryRowItem.EmptyState -> 0
            is HistoryRowItem.DateHeader -> 1
            is HistoryRowItem.EntryRow -> 2
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val ctx = this@buildEditHistoryPage
            return when (viewType) {
                0 -> {
                    val emptyCard = DesignSystem.createGroupedCard(ctx, p, radiusDp = 16f, paddingHDp = 16, paddingVDp = 18)
                    emptyCard.addView(TextView(ctx).apply {
                        tag = "msg"
                        textSize = 13.5f
                        setLineSpacing(dp(2).toFloat(), 1.05f)
                        setTextColor(txtSub)
                    })
                    SimpleVH(emptyCard)
                }
                1 -> {
                    val hdr = DesignSystem.createSectionHeader(ctx, "", p)
                    hdr.textDirection = lineDirection
                    hdr.layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    SimpleVH(hdr)
                }
                else -> {
                    val cardWrap = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                        clipToOutline = true
                        // History rows keep the English layout in every language (time on the left,
                        // text left-aligned); the page header, stats and day headers stay mirrored.
                        layoutDirection = View.LAYOUT_DIRECTION_LTR
                    }
                    val divider = DesignSystem.createHairlineDivider(ctx, p, 84, 14)
                    val row = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        minimumHeight = dp(58)
                        setPadding(dp(12), 0, dp(10), 0)
                    }
                    val timeCol = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        setPadding(0, dp(12), 0, dp(12))
                        layoutParams = LinearLayout.LayoutParams(dp(46), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            marginEnd = dp(6)
                        }
                    }
                    val tvClock = TextView(ctx).apply {
                        textSize = 13.5f
                        setTypeface(null, Typeface.BOLD)
                        DesignSystem.applyTabularNumerals(this)
                    }
                    timeCol.addView(tvClock)
                    row.addView(timeCol)

                    val railCol = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(dp(16), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                            marginEnd = dp(8)
                        }
                    }
                    val railTop = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(dp(2), 0, 1f) }
                    val railDot = View(ctx).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(9), dp(9)).apply {
                            topMargin = dp(3)
                            bottomMargin = dp(3)
                        }
                    }
                    val railBot = View(ctx).apply { layoutParams = LinearLayout.LayoutParams(dp(2), 0, 1f) }
                    railCol.addView(railTop)
                    railCol.addView(railDot)
                    railCol.addView(railBot)
                    row.addView(railCol)

                    val infoCol = LinearLayout(ctx).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(0, dp(10), 0, dp(10))
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginEnd = dp(6)
                        }
                    }
                    val titleRow = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    val tvPinTitle = TextView(ctx).apply {
                        textSize = 14.5f
                        textDirection = View.TEXT_DIRECTION_LTR
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(txtPrimary)
                        setLineSpacing(dp(1).toFloat(), 1.05f)
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    val tvAfterBadge = TextView(ctx).apply {
                        text = AppStrings.afterHoursBadge(ctx)
                        textSize = 9.5f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(Color.WHITE)
                        setPadding(dp(6), dp(2), dp(6), dp(2))
                        background = GradientDrawable().apply {
                            setColor(p.red)
                            cornerRadius = dp(6).toFloat()
                        }
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { marginStart = dp(6) }
                    }
                    titleRow.addView(tvPinTitle)
                    titleRow.addView(tvAfterBadge)
                    val tvAction = TextView(ctx).apply {
                        textSize = 12.5f
                        textDirection = View.TEXT_DIRECTION_LTR
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                        setPadding(0, dp(2), 0, 0)
                    }
                    infoCol.addView(titleRow)
                    infoCol.addView(tvAction)
                    row.addView(infoCol)

                    val selBg = GradientDrawable().apply { shape = GradientDrawable.OVAL }
                    val selCircle = android.widget.FrameLayout(ctx).apply {
                        layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginStart = dp(8) }
                        background = selBg
                        visibility = View.GONE
                    }
                    val selIcon = android.widget.ImageView(ctx).apply {
                        setImageResource(R.drawable.ic_check)
                        setColorFilter(Color.WHITE)
                        layoutParams = android.widget.FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER)
                    }
                    selCircle.addView(selIcon)
                    row.addView(selCircle)
                    val cardBg = GradientDrawable().apply { setColor(p.cardSurface) }
                    cardWrap.background = cardBg
                    val dotBg = GradientDrawable().apply { shape = GradientDrawable.OVAL }
                    railDot.background = dotBg
                    UiAnimations.applyRowRipple(ctx, row, night)
                    val defaultRowBg = row.background
                    cardWrap.addView(divider)
                    cardWrap.addView(row)
                    EntryVH(cardWrap, divider, row, tvClock, railTop, railDot, railBot, tvPinTitle, tvAfterBadge, tvAction, selCircle, selIcon, cardBg, dotBg, selBg, defaultRowBg)
                }
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val ctx = this@buildEditHistoryPage
            when (val item = getItem(position)) {
                is HistoryRowItem.EmptyState -> {
                    (holder as SimpleVH).view.findViewWithTag<TextView>("msg")?.text = item.msg
                }
                is HistoryRowItem.DateHeader -> {
                    ((holder as SimpleVH).view as TextView).text = item.title
                }
                is HistoryRowItem.EntryRow -> {
                    val vh = holder as EntryVH
                    val entry = item.entry
                    vh.divider.visibility = if (item.isFirstInDay) View.GONE else View.VISIBLE
                    val rPx = dp(16).toFloat()
                    val topR = if (item.isFirstInDay) rPx else 0f
                    val botR = if (item.isLastInDay) rPx else 0f
                    vh.cardBg.cornerRadii = floatArrayOf(topR, topR, topR, topR, botR, botR, botR, botR)
                    if (entry.isOutsideWorkHours) {
                        vh.clickRow.setBackgroundColor(p.redSoft)
                    } else {
                        vh.clickRow.background = vh.defaultRowBg
                    }
                    val canSelect = isOwner && entry.historyLineIndex >= 0
                    val key = item.stableId
                    vh.clickRow.setOnClickListener {
                        if (selectMode) {
                            if (!canSelect) return@setOnClickListener
                            UiAnimations.hapticTick(vh.clickRow)
                            if (!selectedKeys.remove(key)) selectedKeys.add(key)
                            val pos = vh.bindingAdapterPosition
                            if (pos != RecyclerView.NO_POSITION) notifyItemChanged(pos)
                            syncSelectionChrome()
                        } else {
                            ensurePinVisibleOnMap(entry.pin)
                            closeFullPage()
                            selectPinAndOpenCard(entry.pin, zoomIfFar = true)
                        }
                    }
                    // Long-press starts Select mode with this edit ticked.
                    vh.clickRow.setOnLongClickListener {
                        if (!canSelect || selectMode) return@setOnLongClickListener false
                        UiAnimations.hapticLongPress(vh.clickRow)
                        selectMode = true
                        selectedKeys.clear()
                        selectedKeys.add(key)
                        syncSelectionChrome()
                        true
                    }
                    vh.tvClock.text = entry.clockTime
                    vh.tvClock.setTextColor(if (entry.isOutsideWorkHours) p.red else txtPrimary)
                    val dotColor = when (entry.actionStatus) {
                        "done" -> p.green
                        "issue" -> DesignSystem.statusColor(p, PinStatus.ISSUE)
                        "pending" -> DesignSystem.statusColor(p, PinStatus.PENDING)
                        else -> p.accent
                    }
                    vh.railTop.setBackgroundColor(if (!item.isFirstInDay) p.borderSubtle else Color.TRANSPARENT)
                    vh.railBot.setBackgroundColor(if (!item.isLastInDay) p.borderSubtle else Color.TRANSPARENT)
                    vh.dotBg.setColor(dotColor)
                    val action = AppStrings.historyAction(ctx, entry.actionStatus, entry.actionSummary)
                    val who = AppStrings.operatorName(ctx, entry.operatorShort)
                    vh.tvAfterBadge.visibility = if (entry.isOutsideWorkHours) View.VISIBLE else View.GONE
                    if (onlyPinId != null) {
                        // One pin's history: its name is already in the page title.
                        vh.tvPinTitle.text = DesignSystem.markBidi(action)
                        vh.tvAction.text = DesignSystem.markBidi(who)
                    } else {
                        vh.tvPinTitle.text = DesignSystem.markBidi(entry.pin.name)
                        vh.tvAction.text = DesignSystem.joinMarked(who, action)
                    }
                    vh.tvAction.setTextColor(
                        when {
                            entry.actionStatus == "issue" -> DesignSystem.statusColor(p, PinStatus.ISSUE)
                            entry.actionStatus == "done" -> p.green
                            else -> txtSub
                        }
                    )
                    if (selectMode && canSelect) {
                        val ticked = key in selectedKeys
                        vh.selCircle.visibility = View.VISIBLE
                        vh.selBg.setColor(if (ticked) p.accentPrimary else Color.TRANSPARENT)
                        vh.selBg.setStroke(dp(2), if (ticked) p.accentPrimary else p.iconMuted)
                        vh.selIcon.visibility = if (ticked) View.VISIBLE else View.INVISIBLE
                    } else {
                        vh.selCircle.visibility = View.GONE
                    }
                }
            }
        }
    }
    recycler.adapter = timelineAdapter

    syncSelectionChrome = {
        btnSelect.text = if (selectMode) AppStrings.cancel(this) else AppStrings.selectBtn(this)
        btnShareAudit.visibility = if (selectMode) View.GONE else View.VISIBLE
        selectionBar.visibility = if (selectMode) View.VISIBLE else View.GONE
        val n = selectedKeys.size
        tvSelCount.text = if (n == 0) AppStrings.tapEditsToSelect(this) else AppStrings.selectedCount(this, n)
        tvSelCount.setTextColor(if (n == 0) txtSub else txtPrimary)
        btnDeleteSelected.isEnabled = n > 0
        btnDeleteSelected.alpha = if (n > 0) 1f else 0.4f
        timelineAdapter.notifyDataSetChanged()
    }

    deleteSelectedEdits = deleteSelected@{
        val chosen = selectedKeys.mapNotNull { visibleEntriesByKey[it] }.filter { it.historyLineIndex >= 0 }
        if (chosen.isEmpty()) return@deleteSelected
        showThemedDialog(
            themedDialogBuilder(AppStrings.removeEditsTitle(this, chosen.size))
                .setMessage(AppStrings.removeEditsMsg(this))
                .setPositiveButton(AppStrings.delete(this)) { _, _ ->
                    // Several edits of one pin: remove them one by one, finding each line by its
                    // text, because the line numbers move after each removal.
                    fun historyLines(pin: PinItem) =
                        pin.editHistory.lines().map { it.trim() }.filter { it.isNotBlank() }
                    var removed = 0
                    chosen.groupBy { it.pin.id }.forEach { (_, entries) ->
                        val original = historyLines(entries.first().pin)
                        val targets = entries.mapNotNull { original.getOrNull(it.historyLineIndex) }
                        var cur = entries.first().pin
                        for (line in targets) {
                            val idx = historyLines(cur).indexOf(line)
                            if (idx >= 0) {
                                cur = deletePinHistoryEntryUnified(cur, idx)
                                removed++
                            }
                        }
                    }
                    AppToast.show(this, AppStrings.editsRemoved(this, removed))
                    selectMode = false
                    selectedKeys.clear()
                    syncSelectionChrome()
                    renderAuditRef(false)
                }
                .setNegativeButton(AppStrings.cancel(this), null)
                .create(),
            destructivePositive = true
        )
    }

    fun renderAudit(animateReload: Boolean = false) {
        val mySeq = ++auditSeq
        val workStart = DevicePrefs.getWorkStartMinutes(this)
        val workEnd = DevicePrefs.getWorkEndMinutes(this)
        val windowStr = PinEditHistoryAudit.formatWindow(workStart, workEnd)
        val layerPinsSnap = pinsByLayerId[layer.id].orEmpty().filter { onlyPinId == null || it.id == onlyPinId }
        val allPinsSnap = pins.toList()
        val aliasesSnap = buildLocalDeviceAliasMap()
        val curTimeFilter = timeFilter
        val curOpFilter = operatorFilter

        if (headerHost.childCount == 0) {
            timelineAdapter.submitList(listOf(HistoryRowItem.EmptyState(AppStrings.loadingEditHistory(this))))
        }

        RoutingEngine.uiQueryExecutor.execute {
            val deviceMap = DailyReportGenerator.buildDeviceToTeamMap(allPinsSnap, aliasesSnap)
            val allEntries = PinEditHistoryAudit.collectFolderHistory(layerPinsSnap, workStart, workEnd, deviceMap)
            val afterHoursCnt = allEntries.count { it.isOutsideWorkHours }
            val inHoursCnt = allEntries.size - afterHoursCnt
            val operatorCounts = allEntries.groupingBy { it.operatorShort }.eachCount()
                .entries.sortedByDescending { it.value }
            val filtered = allEntries.filter { e ->
                val timeOk = when (curTimeFilter) {
                    "after_hours" -> e.isOutsideWorkHours
                    "in_hours" -> !e.isOutsideWorkHours
                    else -> true
                }
                val opOk = curOpFilter == null || e.operatorShort == curOpFilter
                timeOk && opOk
            }
            val groupedByDate = filtered.groupBy { it.dateGroup }

            val rows = ArrayList<HistoryRowItem>(filtered.size + groupedByDate.size + 1)
            if (filtered.isEmpty()) {
                val emptyMsg = when {
                    allEntries.isEmpty() -> AppStrings.noEditsYet(this@buildEditHistoryPage)
                    curTimeFilter == "after_hours" -> AppStrings.noAfterHoursEdits(this@buildEditHistoryPage, windowStr)
                    else -> AppStrings.noEditsMatch(this@buildEditHistoryPage)
                }
                rows.add(HistoryRowItem.EmptyState(emptyMsg))
            } else {
                groupedByDate.forEach { (dateLabel, dayEntries) ->
                    val dayLate = dayEntries.count { it.isOutsideWorkHours }
                    val headerTxt = DesignSystem.joinMarked(
                        dateLabel,
                        if (dayLate > 0) AppStrings.afterHoursCount(this@buildEditHistoryPage, dayLate)
                        else AppStrings.editsCount(this@buildEditHistoryPage, dayEntries.size),
                        sep = "  •  "
                    )
                    rows.add(HistoryRowItem.DateHeader(headerTxt))
                    dayEntries.forEachIndexed { idx, entry ->
                        rows.add(HistoryRowItem.EntryRow(entry, isFirstInDay = idx == 0, isLastInDay = idx == dayEntries.lastIndex))
                    }
                }
            }

            runOnUiThread {
                if (isFinishing || isDestroyed || mySeq != auditSeq) return@runOnUiThread
                currentEntries = allEntries
                visibleEntriesByKey = rows.filterIsInstance<HistoryRowItem.EntryRow>().associate { it.stableId to it.entry }
                if (selectedKeys.retainAll(visibleEntriesByKey.keys) && selectMode) syncSelectionChrome()
                headerHost.removeAllViews()

                // 1. Summary & Working-Hours Control Card
                val summaryCard = DesignSystem.createGroupedCard(this, p, radiusDp = 16f, paddingHDp = 14, paddingVDp = 12, bottomMarginDp = 10)

                val folderRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, 0, 0, dp(8))
                }
                folderRow.addView(TextView(this).apply {
                    text = DesignSystem.isolateBidi(layer.name)
                    textSize = 15.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(txtPrimary)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(8)
                    }
                })
                folderRow.addView(TextView(this).apply {
                    text = if (isLocal) AppStrings.localBadge(this@buildEditHistoryPage) else if (isOwner) AppStrings.cloudOwnerBadge(this@buildEditHistoryPage) else AppStrings.cloudBadge(this@buildEditHistoryPage)
                    textSize = 10f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(if (isLocal) p.accentPrimary else p.green)
                    setPadding(dp(8), dp(3), dp(8), dp(3))
                    background = GradientDrawable().apply {
                        setColor(if (isLocal) p.accentPrimarySoft else p.greenSoft)
                        cornerRadius = dp(8).toFloat()
                    }
                })
                summaryCard.addView(folderRow)

                val hoursRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(4), 0, dp(10))
                }
                val hoursCol = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                hoursCol.addView(TextView(this).apply {
                    text = AppStrings.workingHours(this@buildEditHistoryPage)
                    textSize = 11.5f
                    setTextColor(txtSub)
                })
                hoursCol.addView(TextView(this).apply {
                    text = windowStr
                    textSize = 15f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(txtPrimary)
                    DesignSystem.applyTabularNumerals(this)
                })
                hoursRow.addView(hoursCol)
                hoursRow.addView(MaterialButton(this).apply {
                    text = AppStrings.change(this@buildEditHistoryPage)
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    isAllCaps = false
                    insetTop = 0
                    insetBottom = 0
                    minWidth = 0
                    minimumWidth = 0
                    setPadding(dp(14), 0, dp(14), 0)
                    cornerRadius = dp(18)
                    setTextColor(p.textPrimary)
                    backgroundTintList = ColorStateList.valueOf(p.surfaceTonal)
                    strokeWidth = 0
                    elevation = 0f
                    stateListAnimator = null
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36))
                    UiAnimations.attachSnappyPress(this)
                    setOnClickListener {
                        showWorkingHoursDialog { renderAudit(false) }
                    }
                })
                summaryCard.addView(hoursRow)

                summaryCard.addView(DesignSystem.createHairlineDivider(this, p))

                // 3 Tabular Stat Counters
                val statsRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(10), 0, dp(2))
                }
                fun addStat(label: String, count: Int, color: Int) {
                    val col = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    col.addView(TextView(this).apply {
                        text = "$count"
                        textSize = 20f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(color)
                        DesignSystem.applyTabularNumerals(this)
                    })
                    col.addView(TextView(this).apply {
                        text = label
                        textSize = 11.5f
                        setTextColor(txtSub)
                    })
                    statsRow.addView(col)
                }
                addStat(AppStrings.totalEdits(this), allEntries.size, txtPrimary)
                addStat(AppStrings.inHours(this), inHoursCnt, p.green)
                addStat(AppStrings.afterHours(this), afterHoursCnt, if (afterHoursCnt > 0) p.red else txtSub)
                summaryCard.addView(statsRow)
                headerHost.addView(summaryCard)

                // 2. Time Filter Pills (All / After Hours / In Hours)
                val filterScroll = android.widget.HorizontalScrollView(this).apply {
                    isHorizontalScrollBarEnabled = false
                    overScrollMode = View.OVER_SCROLL_NEVER
                }
                val filterRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(2), 0, dp(8))
                }
                listOf(
                    listOf("all", "${AppStrings.all(this)} (${allEntries.size})", p.accent, 0),
                    listOf("after_hours", "${AppStrings.afterHours(this)} ($afterHoursCnt)", p.red, R.drawable.ic_history),
                    listOf("in_hours", "${AppStrings.inHours(this)} ($inHoursCnt)", p.green, R.drawable.ic_check)
                ).forEachIndexed { idx, spec ->
                    val key = spec[0] as String
                    val lbl = spec[1] as String
                    val activeCol = spec[2] as Int
                    val iconRes = spec[3] as Int
                    val selected = curTimeFilter == key
                    filterRow.addView(MaterialButton(this).apply {
                        text = lbl
                        textSize = 12f
                        isAllCaps = false
                        insetTop = 0
                        insetBottom = 0
                        minWidth = 0
                        minimumWidth = 0
                        setPadding(dp(12), 0, dp(12), 0)
                        cornerRadius = dp(12)
                        DesignSystem.applyTabularNumerals(this)
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)).apply {
                            if (idx < 2) marginEnd = dp(6)
                        }
                        DesignSystem.styleSegmentedButton(this, selected, p, activeCol)
                        if (iconRes != 0) {
                            icon = ContextCompat.getDrawable(this@buildEditHistoryPage, iconRes)
                            iconSize = dp(14)
                            iconPadding = dp(5)
                            iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                            iconTint = ColorStateList.valueOf(if (selected) Color.WHITE else activeCol)
                        }
                        UiAnimations.attachSnappyPress(this)
                        setOnClickListener {
                            if (timeFilter != key) {
                                timeFilter = key
                                renderAudit(animateReload = true)
                            }
                        }
                    })
                }
                filterScroll.addView(filterRow)
                headerHost.addView(filterScroll)

                // 3. Operator Filter Pills
                if (operatorCounts.size > 1) {
                    val opScroll = android.widget.HorizontalScrollView(this).apply {
                        isHorizontalScrollBarEnabled = false
                        overScrollMode = View.OVER_SCROLL_NEVER
                    }
                    val opRow = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        setPadding(0, 0, 0, dp(10))
                    }
                    fun addOpChip(label: String, opKey: String?) {
                        opRow.addView(MaterialButton(this).apply {
                            text = label
                            textSize = 11.5f
                            isAllCaps = false
                            insetTop = 0
                            insetBottom = 0
                            minWidth = 0
                            minimumWidth = 0
                            setPadding(dp(10), 0, dp(10), 0)
                            cornerRadius = dp(9)
                            DesignSystem.applyTabularNumerals(this)
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)).apply {
                                marginEnd = dp(6)
                            }
                            DesignSystem.styleSegmentedButton(this, curOpFilter == opKey, p)
                            UiAnimations.attachSnappyPress(this)
                            setOnClickListener {
                                if (operatorFilter != opKey) {
                                    operatorFilter = opKey
                                    renderAudit(animateReload = true)
                                }
                            }
                        })
                    }
                    addOpChip(AppStrings.allTeams(this), null)
                    operatorCounts.forEach { (opName, cnt) ->
                        addOpChip("$opName ($cnt)", opName)
                    }
                    opScroll.addView(opRow)
                    headerHost.addView(opScroll)
                }

                timelineAdapter.submitList(rows)
                if (animateReload) {
                    UiAnimations.animateResultReveal(recycler)
                }
            }
        }
    }
    renderAuditRef = ::renderAudit

    liveEditHistoryRefresh = { renderAudit(false) }
    renderAudit(false)
    return outer
}
