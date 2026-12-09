package com.terrasync.app

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import java.util.Locale

private sealed interface FolderListRow {
    val stableId: String

    data class Header(val title: String) : FolderListRow {
        override val stableId: String = "header"
    }

    data object EmptyState : FolderListRow {
        override val stableId: String = "empty"
    }

    data class StarredRow(
        val pinCount: Int,
        val isFirst: Boolean,
        val isLast: Boolean
    ) : FolderListRow {
        override val stableId: String = "starred"
    }

    data class FolderRow(
        val layer: LayerItem,
        val pinCount: Int,
        val trackCount: Int,
        val doneCnt: Int,
        val issueCnt: Int,
        val pendingCnt: Int,
        val visible: Boolean,
        val isPinned: Boolean,
        val isLocal: Boolean,
        val isCreator: Boolean,
        val isSelectionMode: Boolean,
        val isSelected: Boolean,
        val isFirst: Boolean,
        val isLast: Boolean
    ) : FolderListRow {
        override val stableId: String = "folder:${layer.id}"
    }
}

/**
 * Owns the full-screen Bookmarks & Folders page (master visibility switches,
 * cross-folder RecyclerView search, pinned protection badges, progress bars, and action sheets).
 */
class BookmarksPageController(
    private val activity: AppCompatActivity,
    private val viewModel: MapViewModel,
    private val repository: TerraSyncRepository,
    private val folderActions: FolderActionsController,
    private val searchController: SearchController,
    private val gpsController: GpsLocationController,
    private val dp: (Int) -> Int,
    private val currentPalette: () -> ThemePalette,
    private val getCachedSpeedUnit: () -> SpeedUnit,
    private val getInsetsLTRB: () -> IntArray,
    private val isActivityAlive: () -> Boolean,
    private val hideSoftKeyboard: () -> Unit,
    private val pushSubPage: (() -> Unit, () -> View) -> Unit,
    private val popSubPage: (() -> View) -> Unit,
    private val closeFullPage: () -> Unit,
    private val setLiveBookmarksRefresh: ((() -> Unit)?) -> Unit,
    private val setPageBackHandler: ((() -> Boolean)?) -> Unit,
    private val setActivePageCleanup: ((() -> Unit)?) -> Unit,
    private val launchKmlPicker: () -> Unit,
    private val openPinsListPage: (String, List<PinItem>, LayerItem?) -> View,
    private val openEditHistoryPage: (LayerItem) -> View,
    private val showDailyReport: (LayerItem, List<PinItem>, List<TrackItem>) -> Unit,
    private val renderMapData: () -> Unit,
    private val collectLayerLatLngs: (List<PinItem>, List<TrackItem>) -> List<LatLng>,
    private val zoomToKmlBounds: (List<LatLng>, String?) -> Unit,
    private val refreshJoinedSync: () -> Unit
) {

    fun buildBookmarksAndTracksPage(): View {
        val p = currentPalette()
        val night = p.isDark
        val bg = p.pageBackdrop
        val txtPrimary = p.textPrimary
        val txtSub = p.textSecondary
        val dividerColor = p.divider
        val insets = getInsetsLTRB()

        val outer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (AppStrings.isRtl(activity)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setBackgroundColor(bg)
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setPadding(insets[0], insets[1], insets[2], insets[3])
        }

        val selectedFolderIds = LinkedHashSet<String>()
        var isSelectionMode = false
        var syncSelectionChrome: () -> Unit = {}
        var renderFoldersRef: (String) -> Unit = {}
        var currentSearchQuery: () -> String = { "" }
        /** Leaves select mode (back arrow or back gesture); false when not selecting. */
        fun exitSelectionMode(): Boolean {
            if (!isSelectionMode) return false
            isSelectionMode = false
            selectedFolderIds.clear()
            syncSelectionChrome()
            renderFoldersRef(currentSearchQuery())
            return true
        }
        setPageBackHandler { exitSelectionMode() }

        val appBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(8), dp(10), dp(6))
        }
        appBar.addView(ImageButton(activity).apply {
            setImageResource(R.drawable.ic_back)
            setColorFilter(txtPrimary)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            UiAnimations.applyRowRipple(activity, this, night)
            UiAnimations.attachSnappyPress(this)
            setOnClickListener {
                if (!exitSelectionMode()) closeFullPage()
            }
        })
        appBar.addView(TextView(activity).apply {
            text = AppStrings.foldersTitle(activity)
            textSize = 20f
            setTextColor(txtPrimary)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
            }
        })
        appBar.addView(ImageButton(activity).apply {
            setImageResource(R.drawable.ic_plus)
            setColorFilter(p.accent)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            UiAnimations.applyRowRipple(activity, this, night)
            UiAnimations.attachSnappyPress(this)
            setOnClickListener {
                val snapNow = viewModel.folderSnapshot
                DesignSystem.showActionBottomSheet(
                    ctx = activity,
                    palette = p,
                    title = AppStrings.foldersTitle(activity),
                    subtitle = "${AppStrings.foldersCount(activity, snapNow.layers.size)} • ${AppStrings.pinsCount(activity, snapNow.pins.size)}",
                    actions = listOf(
                        SheetActionItem(
                            title = AppStrings.importSheetOrKmlTitle(activity),
                            subtitle = AppStrings.importSheetOrKmlSub(activity),
                            iconRes = R.drawable.ic_import_file
                        ) { closeFullPage(); launchKmlPicker() },
                        SheetActionItem(
                            title = AppStrings.joinByCodeTitle(activity),
                            subtitle = AppStrings.joinByCodeSub(activity),
                            iconRes = R.drawable.ic_cloud_sync
                        ) { folderActions.showJoinCodeDialog() },
                        SheetActionItem(
                            title = AppStrings.combineFoldersTitle(activity),
                            subtitle = AppStrings.combineFoldersSub(activity),
                            iconRes = R.drawable.ic_layers
                        ) { folderActions.showCombineFoldersDialog() },
                        SheetActionItem(
                            title = AppStrings.dailyReportTitle(activity),
                            subtitle = AppStrings.dailyReportSub(activity),
                            iconRes = R.drawable.ic_report
                        ) { folderActions.showVisibleFoldersDailyReportDialog() },
                        SheetActionItem(
                            title = AppStrings.dailySummaryTitle(activity),
                            subtitle = AppStrings.dailySummarySub(activity),
                            iconRes = R.drawable.ic_copy
                        ) { folderActions.showDailyProgressSummaryDialog(null) }
                        // "Nearest Pending" is on the Search page (one place).
                    )
                )
            }
        })
        outer.addView(appBar)

        val selectionContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(12), dp(8), dp(12), dp(10))
            background = DesignSystem.buildOpaqueDrawable(
                ctx = activity,
                fillColor = p.accentPrimarySoft,
                radiusDp = 16f,
                strokeColor = p.borderSubtle,
                strokeDp = 1f
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(16)
                marginEnd = dp(16)
                bottomMargin = dp(8)
            }
        }
        val selectionTopRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val btnCancelSelection = ImageButton(activity).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(txtPrimary)
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(6) }
            setPadding(dp(8), dp(8), dp(8), dp(8))
            UiAnimations.applyRowRipple(activity, this, night)
            setOnClickListener {
                isSelectionMode = false
                selectedFolderIds.clear()
                syncSelectionChrome()
                renderFoldersRef(currentSearchQuery())
            }
        }
        val tvSelectionCount = TextView(activity).apply {
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(txtPrimary)
            DesignSystem.applyTabularNumerals(this)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnSelectAllFolders = TextView(activity).apply {
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.accentPrimary)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            UiAnimations.applyRowRipple(activity, this, night)
            setOnClickListener {
                val allIds = viewModel.folderSnapshot.layers.map { it.id }
                if (allIds.isNotEmpty() && selectedFolderIds.size == allIds.size) {
                    selectedFolderIds.clear()
                    isSelectionMode = false
                } else {
                    isSelectionMode = true
                    selectedFolderIds.clear()
                    selectedFolderIds.addAll(allIds)
                }
                syncSelectionChrome()
                renderFoldersRef(currentSearchQuery())
            }
        }
        selectionTopRow.addView(btnCancelSelection)
        selectionTopRow.addView(tvSelectionCount)
        selectionTopRow.addView(btnSelectAllFolders)
        selectionContainer.addView(selectionTopRow)

        val bulkActionRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            gravity = Gravity.CENTER_VERTICAL
        }
        val btnCombineSelected = MaterialButton(activity).apply {
            text = AppStrings.combineSelected(activity)
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            isAllCaps = false
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            insetTop = 0
            insetBottom = 0
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(10), 0, dp(10), 0)
            setTextColor(p.onActionDark)
            backgroundTintList = ColorStateList.valueOf(p.actionDark)
            cornerRadius = dp(12)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(8) }
            UiAnimations.attachSnappyPress(this)
            setOnClickListener {
                if (selectedFolderIds.size < 2) {
                    AppToast.show(activity, AppStrings.selectTwoFolders(activity))
                    return@setOnClickListener
                }
                folderActions.showCombineFoldersDialog(selectedFolderIds.toSet()) {
                    isSelectionMode = false
                    selectedFolderIds.clear()
                    syncSelectionChrome()
                    renderFoldersRef(currentSearchQuery())
                }
            }
        }
        val btnDeleteSelected = MaterialButton(activity).apply {
            text = AppStrings.deleteSelected(activity)
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            isAllCaps = false
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            insetTop = 0
            insetBottom = 0
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(10), 0, dp(10), 0)
            setTextColor(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(p.red)
            cornerRadius = dp(12)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f)
            UiAnimations.attachSnappyPress(this)
            setOnClickListener {
                val chosen = viewModel.folderSnapshot.layers.filter { it.id in selectedFolderIds }
                if (chosen.isEmpty()) return@setOnClickListener
                folderActions.showBulkDeleteFoldersDialog(chosen) {
                    isSelectionMode = false
                    selectedFolderIds.clear()
                    syncSelectionChrome()
                    renderFoldersRef(currentSearchQuery())
                }
            }
        }
        val btnShareSelected = MaterialButton(activity).apply {
            text = AppStrings.shareKmlCount(activity, 0)
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            isAllCaps = false
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            insetTop = 0
            insetBottom = 0
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(10), 0, dp(10), 0)
            setTextColor(p.accent)
            backgroundTintList = ColorStateList.valueOf(p.accentSoft)
            cornerRadius = dp(12)
            layoutParams = LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(8) }
            CardKit.fitButtonText(this, maxSp = 12.5f, minSp = 9.5f)
            UiAnimations.attachSnappyPress(this)
            setOnClickListener { shareSelectedFoldersKml(selectedFolderIds.toList()) }
        }
        bulkActionRow.addView(btnCombineSelected)
        bulkActionRow.addView(btnShareSelected)
        bulkActionRow.addView(btnDeleteSelected)
        selectionContainer.addView(bulkActionRow)
        outer.addView(selectionContainer)

        syncSelectionChrome = {
            val count = selectedFolderIds.size
            val totalFolders = viewModel.folderSnapshot.layers.size
            val showBar = isSelectionMode && count > 0 && currentSearchQuery().trim().isEmpty()
            selectionContainer.visibility = if (showBar) View.VISIBLE else View.GONE
            if (showBar) {
                tvSelectionCount.text = "$count selected"
                btnSelectAllFolders.text = if (totalFolders > 0 && count >= totalFolders) AppStrings.clearBtn(activity) else AppStrings.selectAll(activity)
                btnCombineSelected.text = AppStrings.combineCount(activity, count)
                btnCombineSelected.alpha = if (count >= 2) 1f else 0.5f
                btnDeleteSelected.text = AppStrings.deleteCount(activity, count)
                btnShareSelected.text = AppStrings.shareKmlCount(activity, count)
            }
        }

        val searchWrap = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(2), dp(8), dp(2))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply {
                marginStart = dp(16)
                marginEnd = dp(16)
                topMargin = dp(4)
                bottomMargin = dp(10)
            }
            background = DesignSystem.buildOpaqueDrawable(
                ctx = activity,
                fillColor = p.surfaceTonal,
                radiusDp = 24f,
                strokeColor = p.borderSubtle,
                strokeDp = 1f
            )
            clipToOutline = true
        }
        searchWrap.addView(ImageView(activity).apply {
            setImageResource(R.drawable.ic_search)
            setColorFilter(txtSub)
            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) }
        })
        val etFolderSearch = EditText(activity).apply {
            hint = AppStrings.searchAllFoldersHint(activity)
            textSize = 14f
            setTextColor(txtPrimary)
            setHintTextColor(txtSub)
            setBackgroundColor(Color.TRANSPARENT)
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                    hideSoftKeyboard()
                    true
                } else false
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        val btnClearSearch = ImageButton(activity).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(txtSub)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            setPadding(dp(7), dp(7), dp(7), dp(7))
            UiAnimations.applyRowRipple(activity, this, night)
            setOnClickListener { etFolderSearch.setText("") }
        }
        searchWrap.addView(etFolderSearch)
        searchWrap.addView(btnClearSearch)
        outer.addView(searchWrap)

        val selCbTint = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf(-android.R.attr.state_checked)),
            intArrayOf(p.accentPrimary, p.iconMuted)
        )

        var syncMasterVisibilitySwitchRef: () -> Unit = {}

        fun toggleFolderSelection(layerId: String) {
            if (!isSelectionMode) isSelectionMode = true
            if (!selectedFolderIds.add(layerId)) {
                selectedFolderIds.remove(layerId)
            }
            if (selectedFolderIds.isEmpty()) isSelectionMode = false
            syncSelectionChrome()
            renderFoldersRef(currentSearchQuery())
        }

        fun showFolderActionsSheet(item: FolderListRow.FolderRow) {
            val layer = item.layer
            val doneCnt = item.doneCnt
            val pendingCnt = item.pendingCnt
            val issueCnt = item.issueCnt
            val isLocal = item.isLocal
            val isCreator = item.isCreator
            val isPinned = item.isPinned
            DesignSystem.showActionBottomSheet(
                ctx = activity,
                palette = p,
                title = layer.name,
                subtitle = AppStrings.pinsCount(activity, item.pinCount),
                actions = emptyList(),
                headerContent = { listCol, dismissSheet ->
                    fun tileRippleBg(fill: Int, stroke: Int, radiusDp: Float): RippleDrawable {
                        val content = DesignSystem.buildOpaqueDrawable(
                            ctx = activity,
                            fillColor = fill,
                            radiusDp = radiusDp,
                            strokeColor = stroke,
                            strokeDp = if (stroke == Color.TRANSPARENT) 0f else 1f
                        )
                        val ripple = Color.parseColor(if (night) "#2AFFFFFF" else "#1A1C1E1B")
                        val mask = GradientDrawable().apply {
                            setColor(Color.WHITE)
                            cornerRadius = dp(radiusDp.toInt()).toFloat()
                        }
                        return RippleDrawable(ColorStateList.valueOf(ripple), content, mask)
                    }

                    fun makeStatusPill(label: String, hexColor: String): TextView {
                        val c = Color.parseColor(hexColor)
                        val softBg = Color.argb(if (night) 46 else 28, Color.red(c), Color.green(c), Color.blue(c))
                        return TextView(activity).apply {
                            text = label
                            textSize = 11.5f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(c)
                            DesignSystem.applyTabularNumerals(this)
                            setPadding(dp(9), dp(4), dp(9), dp(4))
                            background = GradientDrawable().apply {
                                setColor(softBg)
                                cornerRadius = dp(10).toFloat()
                            }
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { marginEnd = dp(6) }
                        }
                    }

                    fun addSectionLabel(label: String, topDp: Int = 10) {
                        listCol.addView(TextView(activity).apply {
                            text = label
                            textSize = 11f
                            letterSpacing = 0.06f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(txtSub)
                            setPadding(dp(2), dp(topDp), dp(2), dp(6))
                        })
                    }

                    fun buildGridTile(
                        label: String,
                        iconRes: Int,
                        heightDp: Int = 50,
                        highlight: Boolean = false,
                        addEndGap: Boolean = true,
                        onTap: () -> Unit
                    ): LinearLayout = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        isClickable = true
                        isFocusable = true
                        setPadding(dp(8), dp(5), dp(8), dp(5))
                        background = tileRippleBg(
                            fill = if (highlight) p.accentPrimarySoft else p.surfaceTonal,
                            stroke = if (highlight) Color.TRANSPARENT else p.borderSubtle,
                            radiusDp = 15f
                        )
                        layoutParams = LinearLayout.LayoutParams(0, dp(heightDp), 1f).apply {
                            if (addEndGap) marginEnd = dp(8)
                        }
                        val fg = if (highlight) p.accentPrimary else txtPrimary
                        addView(ImageView(activity).apply {
                            setImageResource(iconRes)
                            setColorFilter(fg)
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            layoutParams = LinearLayout.LayoutParams(dp(19), dp(19)).apply { bottomMargin = dp(3) }
                        })
                        addView(TextView(activity).apply {
                            text = label
                            textSize = 12f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(fg)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                            gravity = Gravity.CENTER
                        })
                        UiAnimations.attachSnappyPress(this, 0.97f)
                        setOnClickListener {
                            dismissSheet()
                            onTap()
                        }
                    }

                    fun buildExportPill(
                        label: String,
                        iconRes: Int,
                        addEndGap: Boolean = true,
                        onTap: () -> Unit
                    ): LinearLayout = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER
                        isClickable = true
                        isFocusable = true
                        setPadding(dp(10), 0, dp(10), 0)
                        background = tileRippleBg(p.surfaceTonal, p.borderSubtle, 14f)
                        layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply {
                            if (addEndGap) marginEnd = dp(8)
                        }
                        addView(ImageView(activity).apply {
                            setImageResource(iconRes)
                            setColorFilter(txtPrimary)
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            layoutParams = LinearLayout.LayoutParams(dp(17), dp(17)).apply { marginEnd = dp(7) }
                        })
                        addView(TextView(activity).apply {
                            text = label
                            textSize = 12.5f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(txtPrimary)
                            maxLines = 1
                            ellipsize = TextUtils.TruncateAt.END
                        })
                        UiAnimations.attachSnappyPress(this, 0.97f)
                        setOnClickListener {
                            dismissSheet()
                            onTap()
                        }
                    }

                    fun buildGroupedRow(
                        titleText: String,
                        subText: String?,
                        iconRes: Int,
                        checkedBadge: Boolean = false,
                        onTap: () -> Unit
                    ): LinearLayout = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        isClickable = true
                        isFocusable = true
                        minimumHeight = dp(48)
                        setPadding(dp(14), dp(10), dp(12), dp(10))
                        UiAnimations.applyRowRipple(activity, this, night)
                        addView(ImageView(activity).apply {
                            setImageResource(iconRes)
                            setColorFilter(if (checkedBadge) p.accentPrimary else txtPrimary)
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            layoutParams = LinearLayout.LayoutParams(dp(19), dp(19)).apply { marginEnd = dp(12) }
                        })
                        val textCol = LinearLayout(activity).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        }
                        textCol.addView(TextView(activity).apply {
                            text = titleText
                            textSize = 14f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(txtPrimary)
                        })
                        if (!subText.isNullOrBlank()) {
                            textCol.addView(TextView(activity).apply {
                                text = subText
                                textSize = 11.5f
                                setTextColor(txtSub)
                                setPadding(0, dp(1), 0, 0)
                            })
                        }
                        addView(textCol)
                        addView(ImageView(activity).apply {
                            setImageResource(R.drawable.ic_ts_chevron_right)
                            setColorFilter(p.iconMuted)
                            layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
                        })
                        setOnClickListener {
                            dismissSheet()
                            onTap()
                        }
                    }

                    // 1. Color-coded status mini-pills (Green Done, Red Pending, Purple Issue)
                    val statusPillRow = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = dp(10) }
                    }
                    statusPillRow.addView(makeStatusPill("✓ $doneCnt Done", PinStatus.DONE.colorHex))
                    statusPillRow.addView(makeStatusPill("● $pendingCnt Pending", PinStatus.PENDING.colorHex))
                    statusPillRow.addView(makeStatusPill("! $issueCnt Issue", PinStatus.ISSUE.colorHex))
                    listCol.addView(statusPillRow)

                    // 2. Primary row
                    val row1 = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                    if (isLocal) {
                        row1.addView(buildGridTile(AppStrings.uploadCloud(activity), R.drawable.ic_upload_cloud, heightDp = 54, highlight = true) {
                            val freshSnap = viewModel.folderSnapshot
                            folderActions.confirmUploadLocalToCloud(
                                layer,
                                freshSnap.pinsByLayerId[layer.id].orEmpty(),
                                freshSnap.tracksByLayerId[layer.id].orEmpty()
                            )
                        })
                    } else {
                        row1.addView(buildGridTile(AppStrings.shareCodeBtn(activity, layer.shareCode), R.drawable.ic_share, heightDp = 54, highlight = true) {
                            folderActions.shareLayerLink(layer)
                        })
                    }
                    row1.addView(buildGridTile(AppStrings.zoomMap(activity), R.drawable.ic_my_location, heightDp = 54, addEndGap = false) {
                        val freshSnap = viewModel.folderSnapshot
                        val freshPins = freshSnap.pinsByLayerId[layer.id].orEmpty()
                        val freshTracks = freshSnap.tracksByLayerId[layer.id].orEmpty()
                        closeFullPage()
                        zoomToKmlBounds(collectLayerLatLngs(freshPins, freshTracks), layer.id)
                    })
                    listCol.addView(row1)
                    val mapFilterNow = viewModel.folderColumnFilter?.takeIf { it.layerId == layer.id }
                    listCol.addView(LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(8) }
                        val label = if (mapFilterNow != null) {
                            AppStrings.filterOnMapActive(activity, mapFilterNow.column, mapFilterNow.values.size)
                        } else AppStrings.filterOnMap(activity)
                        addView(buildExportPill(label, R.drawable.ic_filter, addEndGap = false) {
                            onOpenFolderMapFilter?.invoke(layer)
                        })
                    })

                    // 3. Supervisor Tools section (distinct icons, compact 50dp tiles)
                    addSectionLabel(AppStrings.supervisorToolsLabel(activity), topDp = 12)
                    val rowSup1 = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = dp(7) }
                    }
                    rowSup1.addView(buildGridTile(AppStrings.teamReport(activity), R.drawable.ic_report) {
                        val freshSnap = viewModel.folderSnapshot
                        showDailyReport(
                            layer,
                            freshSnap.pinsByLayerId[layer.id].orEmpty(),
                            freshSnap.tracksByLayerId[layer.id].orEmpty()
                        )
                    })
                    rowSup1.addView(buildGridTile(AppStrings.shiftPace(activity), R.drawable.ic_ts_shift_pace, addEndGap = false) {
                        val freshSnap = viewModel.folderSnapshot
                        val freshPins = freshSnap.pinsByLayerId[layer.id].orEmpty()
                        val pCnt = freshSnap.statusCountsByLayerId[layer.id]?.pending
                            ?: freshPins.count { PinStatus.fromRaw(it.status) == PinStatus.PENDING }
                        val builder = onOpenShiftDashboard ?: return@buildGridTile
                        pushSubPage({ popSubPage(::buildBookmarksAndTracksPage) }) {
                            builder(layer.name, freshPins, pCnt) {
                                popSubPage(::buildBookmarksAndTracksPage)
                            }
                        }
                    })
                    listCol.addView(rowSup1)

                    val rowSup2 = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { bottomMargin = dp(7) }
                    }
                    rowSup2.addView(buildGridTile(AppStrings.smartRouteBtn(activity), R.drawable.ic_ts_smart_route) {
                        val freshPins = viewModel.folderSnapshot.pinsByLayerId[layer.id].orEmpty()
                        onOptimizeFolderRoute?.invoke(layer, freshPins)
                    })
                    rowSup2.addView(buildGridTile(AppStrings.splitTeamsBtn(activity), R.drawable.ic_ts_split_teams, addEndGap = false) {
                        val freshPins = viewModel.folderSnapshot.pinsByLayerId[layer.id].orEmpty()
                        onSplitFolderTeams?.invoke(layer, freshPins)
                    })
                    listCol.addView(rowSup2)

                    val rowSup3 = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                    rowSup3.addView(buildGridTile(AppStrings.editHistory(activity), R.drawable.ic_history) {
                        pushSubPage({ popSubPage(::buildBookmarksAndTracksPage) }) {
                            openEditHistoryPage(layer)
                        }
                    })
                    rowSup3.addView(buildGridTile(AppStrings.auditBtn(activity), R.drawable.ic_ts_audit_shield, addEndGap = false) {
                        val freshPins = viewModel.folderSnapshot.pinsByLayerId[layer.id].orEmpty()
                        val builder = onOpenAuditAnomalies ?: return@buildGridTile
                        pushSubPage({ popSubPage(::buildBookmarksAndTracksPage) }) {
                            builder(layer.name, freshPins) {
                                popSubPage(::buildBookmarksAndTracksPage)
                            }
                        }
                    })
                    listCol.addView(rowSup3)

                    // 4. Export section
                    addSectionLabel(AppStrings.exportLabel(activity), topDp = 12)
                    val exportRow = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                    exportRow.addView(buildExportPill(AppStrings.exportKmlBtn(activity), R.drawable.ic_download) {
                        val freshSnap = viewModel.folderSnapshot
                        folderActions.showExportKmlDialog(
                            layer,
                            freshSnap.pinsByLayerId[layer.id].orEmpty(),
                            freshSnap.tracksByLayerId[layer.id].orEmpty()
                        )
                    })
                    exportRow.addView(buildExportPill(AppStrings.exportCsvBtn(activity), R.drawable.ic_import_file, addEndGap = false) {
                        val freshPins = viewModel.folderSnapshot.pinsByLayerId[layer.id].orEmpty()
                        KmlCsvExporter.exportAndShareCsv(activity, layer, freshPins)
                    })
                    listCol.addView(exportRow)
                    listCol.addView(LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { topMargin = dp(8) }
                        addView(buildExportPill(AppStrings.dailySummaryTitle(activity), R.drawable.ic_copy, addEndGap = false) {
                            folderActions.showDailyProgressSummaryDialog(layer)
                        })
                    })

                    // 5. Folder Management grouped card (Pin/Protect + Rename + Leave)
                    addSectionLabel(AppStrings.folderLabel(activity), topDp = 12)
                    val manageCard = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        background = DesignSystem.buildOpaqueDrawable(
                            ctx = activity,
                            fillColor = p.surfaceTonal,
                            radiusDp = 16f,
                            strokeColor = p.borderSubtle,
                            strokeDp = 1f
                        )
                        clipToOutline = true
                    }
                    var mgmtCount = 0
                    fun addMgmtDivider() {
                        if (mgmtCount > 0) {
                            manageCard.addView(View(activity).apply {
                                setBackgroundColor(dividerColor)
                                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                                    marginStart = dp(44)
                                    marginEnd = dp(12)
                                }
                            })
                        }
                        mgmtCount++
                    }

                    addMgmtDivider()
                    manageCard.addView(buildGroupedRow(
                        titleText = if (isPinned) AppStrings.unpinFolder(activity) else AppStrings.pinProtectFolder(activity),
                        subText = if (isPinned) AppStrings.protectedSub(activity) else null,
                        iconRes = R.drawable.ic_pin_lock,
                        checkedBadge = isPinned
                    ) {
                        val nowPinned = DevicePrefs.toggleLayerPinned(activity, layer.id)
                        AppToast.show(activity, if (nowPinned) "Pinned & protected \"${layer.name}\"" else "Unpinned \"${layer.name}\"")
                        renderFoldersRef(currentSearchQuery())
                    })

                    val team = teamLive
                    if (!isLocal && team != null && repository.canViewTeam(layer)) {
                        addMgmtDivider()
                        manageCard.addView(buildGroupedRow(
                            titleText = AppStrings.teamLiveLocations(activity),
                            subText = AppStrings.teamLiveLocationsSub(activity),
                            iconRes = R.drawable.ic_ts_split_teams
                        ) {
                            pushSubPage({ popSubPage(::buildBookmarksAndTracksPage) }) {
                                team.buildTeamPage(layer) { popSubPage(::buildBookmarksAndTracksPage) }
                            }
                        })
                    }
                    if (!isLocal && team != null && !isCreator) {
                        val sharing = team.isSharing(layer.id)
                        addMgmtDivider()
                        manageCard.addView(buildGroupedRow(
                            titleText = if (sharing) AppStrings.stopSharingMyLiveLocation(activity) else AppStrings.shareMyLiveLocation(activity),
                            subText = (if (sharing) AppStrings.liveShareOnPrefix(activity) + " · " else "") + AppStrings.shareMyLiveLocationSub(
                                activity,
                                PinEditHistoryAudit.formatMinutes(DevicePrefs.getWorkStartMinutes(activity)),
                                PinEditHistoryAudit.formatMinutes(DevicePrefs.getWorkEndMinutes(activity))
                            ),
                            iconRes = R.drawable.ic_my_location,
                            checkedBadge = sharing
                        ) {
                            team.toggleSharing(layer) {
                                val on = team.isSharing(layer.id)
                                AppToast.show(activity, if (on) "Sharing your live location with \"${layer.name}\"" else "Stopped sharing with \"${layer.name}\"")
                            }
                        })
                    }

                    if (isCreator) {
                        addMgmtDivider()
                        manageCard.addView(buildGroupedRow(
                            titleText = AppStrings.renameFolder(activity),
                            subText = null,
                            iconRes = R.drawable.ic_edit
                        ) {
                            folderActions.showRenameFolderDialog(layer)
                        })
                    }

                    if (!isLocal) {
                        addMgmtDivider()
                        manageCard.addView(buildGroupedRow(
                            titleText = AppStrings.leaveFolderPhone(activity),
                            subText = if (isPinned) AppStrings.unpinFirstLeaveSub(activity) else null,
                            iconRes = R.drawable.ic_close
                        ) {
                            if (isPinned) {
                                AppToast.show(activity, "Folder is pinned. Unpin it first to leave.", long = true)
                            } else {
                                val leftPinIds = viewModel.folderSnapshot.pinsByLayerId[layer.id]?.map { it.id }.orEmpty()
                                val wasSharing = DevicePrefs.getLiveShareLayerIds(activity).contains(layer.id)
                                DevicePrefs.removeJoinedLayerId(activity, layer.id)
                                DevicePrefs.removePinReferences(activity, leftPinIds)
                                if (wasSharing) {
                                    LiveTeam.markStopped(listOf(layer.id))
                                    LiveLocationService.sync(activity)
                                }
                                refreshJoinedSync()
                                AppToast.show(activity, "Left \"${layer.name}\"")
                            }
                        })
                    }
                    listCol.addView(manageCard)

                    // 6. Separated destructive action card
                    if (isLocal || isCreator) {
                        val delTitle = if (isLocal) AppStrings.deleteLocalFolder(activity) else AppStrings.deleteFromCloudAll(activity)
                        val delSub = if (isPinned) {
                            AppStrings.unpinFirstDeleteSub(activity)
                        } else if (isLocal) {
                            AppStrings.removesFromPhoneSub(activity)
                        } else {
                            AppStrings.permDeleteAllSub(activity)
                        }
                        val delCard = LinearLayout(activity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            isClickable = true
                            isFocusable = true
                            setPadding(dp(14), dp(12), dp(14), dp(12))
                            background = tileRippleBg(p.redSoft, Color.TRANSPARENT, 16f)
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { topMargin = dp(12) }
                            UiAnimations.attachSnappyPress(this, 0.98f)
                            setOnClickListener {
                                dismissSheet()
                                if (isPinned) {
                                    AppToast.show(activity, "Folder is pinned. Unpin it first to delete.", long = true)
                                } else if (isLocal) {
                                    val freshCount = viewModel.folderSnapshot.pinsByLayerId[layer.id]?.size ?: 0
                                    folderActions.showDeleteLocalDialog(layer, freshCount)
                                } else {
                                    val freshSnap = viewModel.folderSnapshot
                                    val freshPins = freshSnap.pinsByLayerId[layer.id].orEmpty()
                                    val freshTracks = freshSnap.tracksByLayerId[layer.id].orEmpty()
                                    folderActions.showDeleteCloudDialog(layer, freshPins, freshTracks)
                                }
                            }
                        }
                        val iconWrap = FrameLayout(activity).apply {
                            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(12) }
                            background = GradientDrawable().apply {
                                setColor(Color.argb(if (night) 55 else 34, Color.red(p.red), Color.green(p.red), Color.blue(p.red)))
                                cornerRadius = dp(17).toFloat()
                            }
                        }
                        iconWrap.addView(ImageView(activity).apply {
                            setImageResource(R.drawable.ic_trash)
                            setColorFilter(p.red)
                            layoutParams = FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER)
                        })
                        delCard.addView(iconWrap)
                        val delTextCol = LinearLayout(activity).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        }
                        delTextCol.addView(TextView(activity).apply {
                            text = delTitle
                            textSize = 14f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(p.red)
                        })
                        delTextCol.addView(TextView(activity).apply {
                            text = delSub
                            textSize = 11.5f
                            setTextColor(p.red)
                            alpha = 0.82f
                            setPadding(0, dp(1), 0, 0)
                        })
                        delCard.addView(delTextCol)
                        listCol.addView(delCard)
                    }
                }
            )
        }

        class SimpleVH(val view: View) : RecyclerView.ViewHolder(view)
        class StarredVH(
            val cardWrap: LinearLayout,
            val topDivider: View,
            val starRow: LinearLayout,
            val tvCount: TextView
        ) : RecyclerView.ViewHolder(cardWrap)
        class FolderVH(
            val cardWrap: LinearLayout,
            val topDivider: View,
            val row: LinearLayout,
            val cbSelect: CheckBox,
            val btnEye: ImageButton,
            val infoCol: LinearLayout,
            val tvName: TextView,
            val badgeLocal: TextView,
            val badgePinned: TextView,
            val tvStats: TextView,
            val bar: LinearLayout,
            val barDone: View,
            val barPending: View,
            val barIssue: View,
            val btnMore: ImageButton
        ) : RecyclerView.ViewHolder(cardWrap)

        val folderAdapter = object : ListAdapter<FolderListRow, RecyclerView.ViewHolder>(
            object : DiffUtil.ItemCallback<FolderListRow>() {
                override fun areItemsTheSame(oldItem: FolderListRow, newItem: FolderListRow): Boolean =
                    oldItem.stableId == newItem.stableId
                override fun areContentsTheSame(oldItem: FolderListRow, newItem: FolderListRow): Boolean =
                    oldItem == newItem
            }
        ) {
            override fun getItemViewType(position: Int): Int = when (getItem(position)) {
                is FolderListRow.Header -> 0
                is FolderListRow.EmptyState -> 1
                is FolderListRow.StarredRow -> 2
                is FolderListRow.FolderRow -> 3
            }

            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                return when (viewType) {
                    0 -> SimpleVH(TextView(activity).apply {
                        textSize = 12.5f
                        letterSpacing = 0.04f
                        setTextColor(txtSub)
                        setTypeface(null, Typeface.BOLD)
                        DesignSystem.applyTabularNumerals(this)
                        setPadding(dp(4), dp(4), dp(4), dp(8))
                        layoutParams = RecyclerView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    })
                    1 -> {
                        val emptyCard = DesignSystem.createGroupedCard(activity, p, radiusDp = 16f, paddingHDp = 16, paddingVDp = 18)
                        emptyCard.layoutParams = RecyclerView.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                        emptyCard.addView(TextView(activity).apply {
                            text = AppStrings.noFoldersYet(activity)
                            textSize = 16f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(txtPrimary)
                        })
                        emptyCard.addView(TextView(activity).apply {
                            text = AppStrings.noFoldersHelp(activity)
                            textSize = 13.5f
                            setLineSpacing(dp(2).toFloat(), 1.08f)
                            setTextColor(txtSub)
                            setPadding(0, dp(6), 0, dp(14))
                        })
                        val emptyBtnRow = LinearLayout(activity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            isBaselineAligned = false
                            gravity = Gravity.CENTER_VERTICAL
                        }
                        emptyBtnRow.addView(MaterialButton(activity).apply {
                            text = AppStrings.importKmlKmz(activity)
                            textSize = 13f
                            isAllCaps = false
                            setSingleLine(true)
                            ellipsize = TextUtils.TruncateAt.END
                            gravity = Gravity.CENTER
                            insetTop = 0
                            insetBottom = 0
                            minWidth = 0
                            minimumWidth = 0
                            minHeight = 0
                            minimumHeight = 0
                            setPadding(dp(10), 0, dp(10), 0)
                            DesignSystem.applyPrimaryCtaButton(this, p)
                            cornerRadius = dp(12)
                            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(8) }
                            UiAnimations.attachSnappyPress(this)
                            setOnClickListener {
                                closeFullPage()
                                launchKmlPicker()
                            }
                        })
                        emptyBtnRow.addView(MaterialButton(activity).apply {
                            text = AppStrings.joinByCode(activity)
                            textSize = 13f
                            isAllCaps = false
                            setSingleLine(true)
                            ellipsize = TextUtils.TruncateAt.END
                            gravity = Gravity.CENTER
                            insetTop = 0
                            insetBottom = 0
                            minWidth = 0
                            minimumWidth = 0
                            minHeight = 0
                            minimumHeight = 0
                            setPadding(dp(10), 0, dp(10), 0)
                            DesignSystem.applySecondaryTonalButton(this, p)
                            cornerRadius = dp(12)
                            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
                            UiAnimations.attachSnappyPress(this)
                            setOnClickListener { folderActions.showJoinCodeDialog() }
                        })
                        emptyCard.addView(emptyBtnRow)
                        SimpleVH(emptyCard)
                    }
                    2 -> {
                        val cardWrap = LinearLayout(activity).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = RecyclerView.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                            clipToOutline = true
                        }
                        val topDivider = DesignSystem.createHairlineDivider(activity, p, 18, 18)
                        val starRow = LinearLayout(activity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            setPadding(dp(14), dp(14), dp(10), dp(14))
                            UiAnimations.applyRowRipple(activity, this, night)
                        }
                        starRow.addView(ImageView(activity).apply {
                            setImageResource(R.drawable.ic_star_filled)
                            layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(14) }
                        })
                        val col = LinearLayout(activity).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        }
                        col.addView(TextView(activity).apply {
                            text = AppStrings.starred(activity)
                            textSize = 15.5f
                            setTextColor(txtPrimary)
                            setTypeface(null, Typeface.BOLD)
                        })
                        val tvCount = TextView(activity).apply {
                            textSize = 12.5f
                            setTextColor(txtSub)
                        }
                        col.addView(tvCount)
                        starRow.addView(col)
                        cardWrap.addView(topDivider)
                        cardWrap.addView(starRow)
                        StarredVH(cardWrap, topDivider, starRow, tvCount)
                    }
                    else -> {
                        val cardWrap = LinearLayout(activity).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = RecyclerView.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                            clipToOutline = true
                        }
                        val topDivider = DesignSystem.createHairlineDivider(activity, p, 18, 18)
                        val row = LinearLayout(activity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            // Folder rows keep the English layout in every language (eye on the left, menu on
                            // the right, bar filling from the left); the rest of the page stays mirrored.
                            layoutDirection = View.LAYOUT_DIRECTION_LTR
                            setPadding(dp(8), dp(12), dp(6), dp(12))
                        }
                        val cbSelect = CheckBox(activity).apply {
                            isClickable = false
                            isFocusable = false
                            buttonTintList = selCbTint
                            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply {
                                marginStart = dp(4)
                            }
                        }
                        val btnEye = ImageButton(activity).apply {
                            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
                            setPadding(dp(12), dp(12), dp(12), dp(12))
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            UiAnimations.applyRowRipple(activity, this, night)
                            UiAnimations.attachSnappyPress(this)
                        }
                        val infoCol = LinearLayout(activity).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                                marginStart = dp(6)
                                marginEnd = dp(4)
                            }
                        }
                        val titleRow = LinearLayout(activity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                        }
                        val tvName = TextView(activity).apply {
                            textSize = 15.5f
                            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(txtPrimary)
                            // Two lines: folders often differ only at the end ("… - Team 1", "… - Team 2").
                            maxLines = 2
                            ellipsize = TextUtils.TruncateAt.END
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                        }
                        val badgeLocal = TextView(activity).apply {
                            text = AppStrings.localBadge(activity)
                            textSize = 10f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(p.accentPrimary)
                            setPadding(dp(7), dp(2), dp(7), dp(2))
                            background = GradientDrawable().apply {
                                setColor(p.accentPrimarySoft)
                                cornerRadius = dp(8).toFloat()
                            }
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { marginStart = dp(6) }
                        }
                        val badgePinned = TextView(activity).apply {
                            text = AppStrings.pinnedBadge(activity)
                            textSize = 10f
                            setTypeface(null, Typeface.BOLD)
                            setTextColor(p.amber)
                            setPadding(dp(6), dp(2), dp(6), dp(2))
                            background = GradientDrawable().apply {
                                setColor(p.amberSoft)
                                cornerRadius = dp(6).toFloat()
                            }
                            layoutParams = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            ).apply { marginStart = dp(6) }
                        }
                        titleRow.addView(tvName)
                        titleRow.addView(badgeLocal)
                        titleRow.addView(badgePinned)
                        val tvStats = TextView(activity).apply {
                            textDirection = View.TEXT_DIRECTION_LTR
                            textSize = 12.5f
                            setTextColor(txtSub)
                            DesignSystem.applyTabularNumerals(this)
                            setPadding(0, dp(2), 0, dp(5))
                        }
                        val bar = LinearLayout(activity).apply {
                            orientation = LinearLayout.HORIZONTAL
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4))
                            background = GradientDrawable().apply {
                                setColor(dividerColor)
                                cornerRadius = dp(2).toFloat()
                            }
                            clipToOutline = true
                        }
                        val barDone = View(activity).apply {
                            setBackgroundColor(p.green)
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0f)
                        }
                        val barPending = View(activity).apply {
                            setBackgroundColor(DesignSystem.statusColor(p, PinStatus.PENDING))
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0f)
                        }
                        val barIssue = View(activity).apply {
                            setBackgroundColor(DesignSystem.statusColor(p, PinStatus.ISSUE))
                            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0f)
                        }
                        bar.addView(barDone)
                        bar.addView(barPending)
                        bar.addView(barIssue)
                        infoCol.addView(titleRow)
                        infoCol.addView(tvStats)
                        infoCol.addView(bar)
                        val btnMore = ImageButton(activity).apply {
                            setImageResource(R.drawable.ic_more_vert)
                            setColorFilter(p.iconMuted)
                            layoutParams = LinearLayout.LayoutParams(dp(44), dp(48))
                            setPadding(dp(10), dp(12), dp(10), dp(12))
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            UiAnimations.applyRowRipple(activity, this, night)
                        }
                        row.addView(cbSelect)
                        row.addView(btnEye)
                        row.addView(infoCol)
                        row.addView(btnMore)
                        cardWrap.addView(topDivider)
                        cardWrap.addView(row)
                        FolderVH(
                            cardWrap, topDivider, row, cbSelect, btnEye, infoCol,
                            tvName, badgeLocal, badgePinned, tvStats,
                            bar, barDone, barPending, barIssue, btnMore
                        )
                    }
                }
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                when (val item = getItem(position)) {
                    is FolderListRow.Header -> {
                        ((holder as SimpleVH).view as TextView).text = item.title
                    }
                    is FolderListRow.EmptyState -> Unit
                    is FolderListRow.StarredRow -> {
                        val vh = holder as StarredVH
                        vh.topDivider.visibility = if (item.isFirst) View.GONE else View.VISIBLE
                        vh.cardWrap.background = DesignSystem.createGroupedRowBackground(activity, p, item.isFirst, item.isLast, 16f)
                        vh.tvCount.text = AppStrings.pinsCount(activity, item.pinCount)
                        vh.starRow.setOnClickListener {
                            val ids = DevicePrefs.getBookmarks(activity)
                            val starredPins = viewModel.folderSnapshot.pins.filter { it.id in ids }
                            pushSubPage({ popSubPage(::buildBookmarksAndTracksPage) }) {
                                openPinsListPage(AppStrings.starred(activity), starredPins, null)
                            }
                        }
                    }
                    is FolderListRow.FolderRow -> {
                        val vh = holder as FolderVH
                        val layer = item.layer
                        vh.topDivider.visibility = if (item.isFirst) View.GONE else View.VISIBLE
                        vh.cardWrap.background = DesignSystem.createGroupedRowBackground(activity, p, item.isFirst, item.isLast, 16f)
                        if (item.isSelected) {
                            vh.row.setBackgroundColor(p.accentPrimarySoft)
                        } else {
                            UiAnimations.applyRowRipple(activity, vh.row, night)
                        }
                        vh.row.setOnClickListener {
                            if (isSelectionMode) toggleFolderSelection(layer.id)
                        }
                        vh.row.setOnLongClickListener { v ->
                            UiAnimations.hapticLongPress(v)
                            UiAnimations.hapticTick(v)
                            toggleFolderSelection(layer.id)
                            true
                        }

                        if (item.isSelectionMode) {
                            vh.cbSelect.visibility = View.VISIBLE
                            vh.cbSelect.isChecked = item.isSelected
                            vh.btnEye.visibility = View.GONE
                        } else {
                            vh.cbSelect.visibility = View.GONE
                            vh.btnEye.visibility = View.VISIBLE
                            val visibleNow = DevicePrefs.isLayerVisible(activity, layer.id)
                            vh.btnEye.setImageResource(if (visibleNow) R.drawable.ic_eye_on else R.drawable.ic_eye_off)
                            vh.btnEye.setColorFilter(if (visibleNow) p.accent else p.iconMuted)
                            vh.btnEye.setOnClickListener {
                                val next = !DevicePrefs.isLayerVisible(activity, layer.id)
                                DevicePrefs.setLayerVisible(activity, layer.id, next)
                                UiAnimations.animateIconSwap(
                                    vh.btnEye,
                                    if (next) R.drawable.ic_eye_on else R.drawable.ic_eye_off,
                                    newTint = if (next) p.accent else p.iconMuted
                                )
                                syncMasterVisibilitySwitchRef()
                                renderMapData()
                            }
                        }

                        vh.infoCol.setOnClickListener {
                            if (isSelectionMode) {
                                toggleFolderSelection(layer.id)
                            } else {
                                val freshPins = viewModel.folderSnapshot.pinsByLayerId[layer.id].orEmpty()
                                pushSubPage({ popSubPage(::buildBookmarksAndTracksPage) }) {
                                    openPinsListPage(layer.name, freshPins, layer)
                                }
                            }
                        }
                        vh.infoCol.setOnLongClickListener { v ->
                            UiAnimations.hapticLongPress(v)
                            UiAnimations.hapticTick(v)
                            toggleFolderSelection(layer.id)
                            true
                        }

                        vh.tvName.text = layer.name
                        vh.badgeLocal.visibility = if (item.isLocal) View.VISIBLE else View.GONE
                        vh.badgePinned.visibility = if (item.isPinned) View.VISIBLE else View.GONE

                        val trackStr = if (item.trackCount > 0) " • ${AppStrings.tracksCount(activity, item.trackCount)}" else ""
                        // "21 نیشان" keeps its own order; the mark after it keeps "✓0 •21 !0" left to right.
                        val head = DesignSystem.markBidi("${AppStrings.pinsCount(activity, item.pinCount)}$trackStr")
                        val sb = SpannableStringBuilder("$head\u200E   ")
                        fun appendColoredStat(token: String, color: Int) {
                            val start = sb.length
                            sb.append(token)
                            sb.setSpan(ForegroundColorSpan(color), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                        appendColoredStat("✓${item.doneCnt}", p.green)
                        sb.append("  ")
                        appendColoredStat("•${item.pendingCnt}", DesignSystem.statusColor(p, PinStatus.PENDING))
                        sb.append("  ")
                        appendColoredStat("!${item.issueCnt}", DesignSystem.statusColor(p, PinStatus.ISSUE))
                        vh.tvStats.text = sb

                        if (item.pinCount > 0) {
                            vh.bar.visibility = View.VISIBLE
                            vh.barDone.visibility = if (item.doneCnt > 0) View.VISIBLE else View.GONE
                            (vh.barDone.layoutParams as LinearLayout.LayoutParams).weight = item.doneCnt.toFloat()
                            vh.barPending.visibility = if (item.pendingCnt > 0) View.VISIBLE else View.GONE
                            (vh.barPending.layoutParams as LinearLayout.LayoutParams).weight = item.pendingCnt.toFloat()
                            vh.barIssue.visibility = if (item.issueCnt > 0) View.VISIBLE else View.GONE
                            (vh.barIssue.layoutParams as LinearLayout.LayoutParams).weight = item.issueCnt.toFloat()
                            vh.bar.requestLayout()
                        } else {
                            vh.bar.visibility = View.GONE
                        }

                        vh.btnMore.visibility = if (item.isSelectionMode) View.GONE else View.VISIBLE
                        vh.btnMore.setOnClickListener { showFolderActionsSheet(item) }
                    }
                }
            }
        }

        val folderRecycler = RecyclerView(activity).apply {
            layoutManager = LinearLayoutManager(activity)
            adapter = folderAdapter
            itemAnimator = null
            clipToPadding = false
            setPadding(dp(16), dp(4), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        outer.addView(folderRecycler)

        val bmSearchAdapter = searchController.createSearchAdapter(p)
        val searchRecycler = RecyclerView(activity).apply {
            layoutManager = LinearLayoutManager(activity)
            adapter = bmSearchAdapter
            itemAnimator = null
            clipToPadding = false
            setPadding(dp(16), dp(4), dp(16), dp(16))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        outer.addView(searchRecycler)

        outer.addView(View(activity).apply {
            setBackgroundColor(dividerColor)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        })
        val footer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(18), dp(10), dp(18), dp(16))
        }

        var suppressAllSwitch = false
        val swShowAll = MaterialSwitch(activity).apply {
            DesignSystem.styleMaterialSwitch(this, p)
        }

        val rowShowAll = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(50)
            setPadding(dp(2), dp(4), dp(2), dp(4))
            UiAnimations.applyRowRipple(activity, this, night)
            setOnClickListener { swShowAll.toggle() }
        }
        val showAllCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        showAllCol.addView(TextView(activity).apply {
            text = AppStrings.showAllBookmarks(activity)
            textSize = 14.5f
            setTextColor(txtPrimary)
            setTypeface(null, Typeface.BOLD)
        })
        val tvTotalBookmarksCount = TextView(activity).apply {
            text = AppStrings.pinsCount(activity, viewModel.folderSnapshot.pins.size)
            textSize = 12.5f
            setTextColor(txtSub)
            DesignSystem.applyTabularNumerals(this)
        }
        showAllCol.addView(tvTotalBookmarksCount)
        rowShowAll.addView(showAllCol)
        rowShowAll.addView(swShowAll)
        footer.addView(rowShowAll)

        val swShowTitles = MaterialSwitch(activity).apply {
            isChecked = DevicePrefs.isShowBookmarkTitles(activity)
            DesignSystem.styleMaterialSwitch(this, p)
            setOnCheckedChangeListener { _, checked ->
                DevicePrefs.setShowBookmarkTitles(activity, checked)
                renderMapData()
            }
        }
        val rowShowTitles = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(50)
            setPadding(dp(2), dp(2), dp(2), dp(2))
            UiAnimations.applyRowRipple(activity, this, night)
            setOnClickListener { swShowTitles.toggle() }
        }
        rowShowTitles.addView(TextView(activity).apply {
            text = AppStrings.showBookmarkTitles(activity)
            textSize = 14.5f
            setTextColor(txtPrimary)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        rowShowTitles.addView(swShowTitles)
        footer.addView(rowShowTitles)
        outer.addView(footer)

        fun syncMasterVisibilitySwitch() {
            val layers = viewModel.folderSnapshot.layers
            val hiddenIds = DevicePrefs.getHiddenLayerIds(activity)
            val allVisible = layers.isNotEmpty() && layers.all { it.id !in hiddenIds }
            suppressAllSwitch = true
            swShowAll.isChecked = allVisible
            suppressAllSwitch = false
        }
        syncMasterVisibilitySwitchRef = ::syncMasterVisibilitySwitch

        var bookmarkSearchSeq = 0

        fun renderFoldersOrSearch(query: String) {
            val mySeq = ++bookmarkSearchSeq
            val snap = viewModel.folderSnapshot
            val ver = snap.dataVersion
            val layersSnap = snap.layers
            val pinsSnap = snap.pins
            val pinsByLayerSnap = snap.pinsByLayerId
            val tracksByLayerSnap = snap.tracksByLayerId
            val statusCountsSnap = snap.statusCountsByLayerId
            val folderNameById = layersSnap.associate { it.id to it.name }
            tvTotalBookmarksCount.text = AppStrings.pinsCount(activity, pinsSnap.size)
            val trimmed = query.trim()
            selectedFolderIds.retainAll(snap.layerById.keys)
            if (selectedFolderIds.isEmpty()) isSelectionMode = false
            syncSelectionChrome()

            if (trimmed.isNotEmpty()) {
                selectionContainer.visibility = View.GONE
                val tokens = trimmed.lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
                val hasDigits = trimmed.any { it.isDigit() }
                val loc = gpsController.currentLocation
                val unit = getCachedSpeedUnit()
                AppExecutors.uiQueryExecutor.execute {
                    val matches = searchController.searchPinsUnified(ver, pinsSnap, folderNameById, tokens, hasDigits, loc, unit)
                    val rows = ArrayList<SearchRowItem>(matches.size + 2).apply {
                        add(SearchRowItem.Header(AppStrings.matchesAcrossFolders(activity, matches.size)))
                        if (matches.isEmpty()) {
                            add(SearchRowItem.WebStatus(AppStrings.noPinsMatched(activity, trimmed), showRetry = false))
                        } else {
                            matches.forEachIndexed { idx, (entry, dist) ->
                                add(
                                    SearchRowItem.BookmarkMatch(
                                        entry = entry,
                                        distText = dist,
                                        showFolderInSub = true,
                                        isFirst = idx == 0,
                                        isLast = idx == matches.lastIndex
                                    )
                                )
                            }
                        }
                    }
                    AppExecutors.postMain {
                        if (!isActivityAlive() || mySeq != bookmarkSearchSeq) return@postMain
                        folderRecycler.visibility = View.GONE
                        searchRecycler.visibility = View.VISIBLE
                        bmSearchAdapter.submitList(rows)
                    }
                }
                return
            }

            searchRecycler.visibility = View.GONE
            folderRecycler.visibility = View.VISIBLE

            val bookmarkedIds = DevicePrefs.getBookmarks(activity)
            val bookmarkedCount = pinsSnap.count { it.id in bookmarkedIds }

            val rows = ArrayList<FolderListRow>(layersSnap.size + 2)
            rows.add(FolderListRow.Header(AppStrings.foldersCount(activity, layersSnap.size)))

            if (layersSnap.isEmpty() && bookmarkedCount == 0) {
                rows.add(FolderListRow.EmptyState)
                folderAdapter.submitList(rows)
                return
            }

            val hiddenLayerIds = DevicePrefs.getHiddenLayerIds(activity)
            val pinnedLayerIds = DevicePrefs.getPinnedLayerIds(activity)
            val orderedLayers = layersSnap.sortedByDescending { it.id in pinnedLayerIds }
            val hasStarred = bookmarkedCount > 0

            if (hasStarred) {
                rows.add(
                    FolderListRow.StarredRow(
                        pinCount = bookmarkedCount,
                        isFirst = true,
                        isLast = orderedLayers.isEmpty()
                    )
                )
            }

            orderedLayers.forEachIndexed { idx, layer ->
                val pinCount = pinsByLayerSnap[layer.id]?.size ?: 0
                val trackCount = tracksByLayerSnap[layer.id]?.size ?: 0
                val counts = statusCountsSnap[layer.id] ?: LayerStatusCounts()
                rows.add(
                    FolderListRow.FolderRow(
                        layer = layer,
                        pinCount = pinCount,
                        trackCount = trackCount,
                        doneCnt = counts.done,
                        issueCnt = counts.issue,
                        pendingCnt = counts.pending,
                        visible = layer.id !in hiddenLayerIds,
                        isPinned = layer.id in pinnedLayerIds,
                        isLocal = LocalFolderStore.isLocalLayerId(layer.id),
                        isCreator = repository.isLayerOwner(layer),
                        isSelectionMode = isSelectionMode,
                        isSelected = isSelectionMode && layer.id in selectedFolderIds,
                        isFirst = !hasStarred && idx == 0,
                        isLast = idx == orderedLayers.lastIndex
                    )
                )
            }

            folderAdapter.submitList(rows)
        }

        currentSearchQuery = { etFolderSearch.text?.toString() ?: "" }
        renderFoldersRef = { q -> renderFoldersOrSearch(q) }
        syncMasterVisibilitySwitch()
        swShowAll.setOnCheckedChangeListener { _, checked ->
            if (suppressAllSwitch) return@setOnCheckedChangeListener
            DevicePrefs.setAllLayersVisible(activity, viewModel.folderSnapshot.layers.map { it.id }, checked)
            renderMapData()
            renderFoldersOrSearch(etFolderSearch.text?.toString() ?: "")
        }

        var searchRunnable: Runnable? = null
        etFolderSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val q = s?.toString() ?: ""
                btnClearSearch.visibility = if (q.isNotEmpty()) View.VISIBLE else View.GONE
                searchRunnable?.let { etFolderSearch.removeCallbacks(it) }
                val r = Runnable { renderFoldersOrSearch(q) }
                searchRunnable = r
                etFolderSearch.postDelayed(r, if (q.isEmpty()) 0L else 120L)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        setLiveBookmarksRefresh {
            syncMasterVisibilitySwitch()
            renderFoldersOrSearch(etFolderSearch.text?.toString() ?: "")
        }
        setActivePageCleanup {
            bookmarkSearchSeq++
            searchRunnable?.let { etFolderSearch.removeCallbacks(it) }
        }
        renderFoldersOrSearch("")
        return outer
    }

    var onOpenShiftDashboard: ((String, List<PinItem>, Int, () -> Unit) -> View)? = null
    var onOpenAuditAnomalies: ((String, List<PinItem>, () -> Unit) -> View)? = null
    /** Shares one .kml per selected folder, all in one share (no ZIP). */
    private fun shareSelectedFoldersKml(folderIds: List<String>) {
        val snap = viewModel.folderSnapshot
        val chosen = folderIds.mapNotNull { snap.layerById[it] }
        if (chosen.isEmpty()) return
        val entries = chosen.map { layer ->
            KmlCsvExporter.KmlEntry(
                layer.name,
                snap.pinsByLayerId[layer.id].orEmpty(),
                snap.tracksByLayerId[layer.id].orEmpty()
            )
        }
        AppExecutors.batchIoExecutor.execute {
            val files = runCatching { KmlCsvExporter.writeKmlFiles(activity, entries) }.getOrDefault(emptyList())
            AppExecutors.postMain {
                if (!isActivityAlive()) return@postMain
                if (files.isEmpty()) {
                    AppToast.show(activity, AppStrings.couldNotBuildKmlFiles(activity))
                } else {
                    KmlCsvExporter.shareKmlFiles(activity, files, AppStrings.shareFoldersKmlTitle(activity))
                }
            }
        }
    }

    var onOptimizeFolderRoute: ((LayerItem, List<PinItem>) -> Unit)? = null
    var onSplitFolderTeams: ((LayerItem, List<PinItem>) -> Unit)? = null
    var onOpenFolderMapFilter: ((LayerItem) -> Unit)? = null
    /** Live team positions (crew sharing switch and the owner's team page). */
    var teamLive: TeamLiveController? = null
}
