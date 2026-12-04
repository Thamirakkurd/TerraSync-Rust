package com.terrasync.app

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton

/**
 * Lightweight BottomSheetDialog showing live/offline sync state, pending local-to-cloud
 * Firestore writes (up to 50 with "+N more"), and a one-tap "Retry Sync Now" trigger.
 */
class SyncQueueSheetController(
    private val activity: AppCompatActivity,
    private val viewModel: MapViewModel,
    private val repository: TerraSyncRepository,
    private val dp: (Int) -> Int,
    private val currentPalette: () -> ThemePalette,
    private val isActivityAlive: () -> Boolean,
    private val refreshJoinedSync: () -> Unit
) {
    fun show() {
        val p = currentPalette()
        val d = activity.resources.displayMetrics.density
        val dialog = BottomSheetDialog(activity)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (AppStrings.isRtl(activity)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            background = DesignSystem.buildOpaqueDrawable(
                ctx = activity,
                fillColor = p.surfaceCanvas,
                radiusDp = 28f,
                topOnly = true
            )
            setPadding(dp(16), dp(10), dp(16), dp(24))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val navBottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            v.setPadding(dp(16), dp(10), dp(16), navBottom + dp(24))
            insets
        }

        // Drag handle
        root.addView(View(activity).apply {
            background = GradientDrawable().apply {
                setColor(p.borderSubtle)
                cornerRadius = dp(2).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(12)
            }
        })

        // Title + folder counts subtitle
        val tvTitle = TextView(activity).apply {
            text = AppStrings.syncStatusTitle(activity)
            textSize = 18.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
        }
        val tvSubtitle = TextView(activity).apply {
            textSize = 12.5f
            setTextColor(p.textSecondary)
            DesignSystem.applyTabularNumerals(this)
            setPadding(0, dp(2), 0, dp(12))
        }
        root.addView(tvTitle)
        root.addView(tvSubtitle)

        // Status summary card
        val statusCard = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = DesignSystem.buildOpaqueDrawable(
                ctx = activity,
                fillColor = p.surfaceTonal,
                radiusDp = 16f,
                strokeColor = p.borderSubtle,
                strokeDp = 1f
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        val statusDot = View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(10) }
        }
        val statusTextCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val tvStatusState = TextView(activity).apply {
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
        }
        val tvStatusDetail = TextView(activity).apply {
            textSize = 12.5f
            setTextColor(p.textSecondary)
            DesignSystem.applyTabularNumerals(this)
            setPadding(0, dp(2), 0, 0)
        }
        statusTextCol.addView(tvStatusState)
        statusTextCol.addView(tvStatusDetail)
        statusCard.addView(statusDot)
        statusCard.addView(statusTextCol)
        root.addView(statusCard)

        // Pending items section
        val tvQueueHeader = TextView(activity).apply {
            textSize = 12f
            letterSpacing = 0.04f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textSecondary)
            DesignSystem.applyTabularNumerals(this)
            setPadding(dp(4), 0, dp(4), dp(6))
            visibility = View.GONE
        }
        root.addView(tvQueueHeader)

        val queueScroll = ScrollView(activity).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        val queueListCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            DesignSystem.applyGroupedCardSurface(activity, this, p, radiusDp = 16f)
        }
        queueScroll.addView(queueListCard)
        root.addView(queueScroll)

        // Retry Sync Now button
        val btnRetry = MaterialButton(activity).apply {
            text = AppStrings.retrySyncNowBtn(activity)
            textSize = 14f
            isAllCaps = false
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            insetTop = 0
            insetBottom = 0
            cornerRadius = dp(14)
            DesignSystem.applyPrimaryCtaButton(this, p)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46))
            UiAnimations.attachSnappyPress(this)
        }
        root.addView(btnRetry)

        fun renderState(syncing: Boolean = false) {
            val snap = viewModel.folderSnapshot
            val localCnt = snap.layers.count { LocalFolderStore.isLocalLayerId(it.id) }
            val cloudCnt = snap.layers.size - localCnt
            tvSubtitle.text = AppStrings.syncFoldersSummary(activity, cloudCnt, localCnt, snap.pins.size)

            val online = repository.syncRepo.isOnlineNow()
            val live = snap.isLiveConnected
            val (totalPending, pendingItems) = repository.syncRepo.pendingWriteItems(limit = 50)

            val dotColor: Int
            val stateLabel: String
            when {
                syncing -> {
                    dotColor = p.amber
                    stateLabel = AppStrings.syncStateSyncing(activity)
                }
                !online -> {
                    dotColor = p.red
                    stateLabel = "${AppStrings.offlineWord(activity)} • ${AppStrings.offlineCache(activity)}"
                }
                totalPending > 0 -> {
                    dotColor = p.amber
                    stateLabel = "${AppStrings.onlineWord(activity)} • ${AppStrings.syncStateSyncing(activity)}"
                }
                live -> {
                    dotColor = p.green
                    stateLabel = "${AppStrings.onlineWord(activity)} • ${AppStrings.cloudSynced(activity)}"
                }
                else -> {
                    dotColor = p.amber
                    stateLabel = "${AppStrings.onlineWord(activity)} • ${AppStrings.offlineCache(activity)}"
                }
            }
            statusDot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(dotColor)
            }
            tvStatusState.text = stateLabel
            tvStatusDetail.text = if (totalPending > 0) {
                AppStrings.pendingUploadCount(activity, totalPending)
            } else {
                AppStrings.allSynced(activity)
            }

            queueListCard.removeAllViews()
            if (totalPending > 0) {
                tvQueueHeader.visibility = View.VISIBLE
                tvQueueHeader.text = AppStrings.pendingQueueHeader(activity, totalPending)
                queueScroll.visibility = View.VISIBLE
                val maxListH = (220f * d).toInt()
                queueScroll.layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    if (pendingItems.size > 4) maxListH else ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }

                pendingItems.forEachIndexed { idx, item ->
                    if (idx > 0) {
                        queueListCard.addView(DesignSystem.createHairlineDivider(activity, p, 14, 14))
                    }
                    val row = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(14), dp(10), dp(14), dp(10))
                    }
                    val stColor = DesignSystem.statusColor(p, PinStatus.fromRaw(item.status))
                    row.addView(View(activity).apply {
                        background = GradientDrawable().apply {
                            shape = GradientDrawable.OVAL
                            setColor(stColor)
                        }
                        layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(10) }
                    })
                    val col = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    col.addView(TextView(activity).apply {
                        text = DesignSystem.isolateBidi(item.pinName)
                        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                        textSize = 13.5f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(p.textPrimary)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    col.addView(TextView(activity).apply {
                        text = DesignSystem.isolateBidi(item.layerName)
                        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                        textSize = 11.5f
                        setTextColor(p.textSecondary)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    })
                    row.addView(col)
                    queueListCard.addView(row)
                }

                val extra = totalPending - pendingItems.size
                if (extra > 0) {
                    queueListCard.addView(DesignSystem.createHairlineDivider(activity, p, 14, 14))
                    queueListCard.addView(TextView(activity).apply {
                        text = AppStrings.plusMoreItems(activity, extra)
                        textSize = 12.5f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(p.textSecondary)
                        DesignSystem.applyTabularNumerals(this)
                        gravity = Gravity.CENTER
                        setPadding(dp(14), dp(10), dp(14), dp(10))
                    })
                }
            } else {
                tvQueueHeader.visibility = View.GONE
                queueScroll.visibility = View.GONE
            }

            btnRetry.isEnabled = !syncing
            btnRetry.text = if (syncing) AppStrings.syncingNow(activity) else AppStrings.retrySyncNowBtn(activity)
            btnRetry.alpha = if (syncing) 0.7f else 1f
        }

        btnRetry.setOnClickListener {
            if (!repository.syncRepo.isOnlineNow()) {
                AppToast.show(activity, AppStrings.noInternetConnection(activity))
                renderState(syncing = false)
                return@setOnClickListener
            }
            UiAnimations.hapticTick(btnRetry)
            renderState(syncing = true)
            refreshJoinedSync()
            repository.syncRepo.retryPendingSync { ok ->
                if (!isActivityAlive() || !dialog.isShowing) return@retryPendingSync
                renderState(syncing = false)
                if (ok) {
                    AppToast.show(activity, AppStrings.syncFlushedToast(activity))
                } else {
                    AppToast.show(activity, AppStrings.noInternetConnection(activity))
                }
            }
        }

        renderState(syncing = false)

        val snapListener: (FolderIndexSnapshot) -> Unit = {
            if (isActivityAlive() && dialog.isShowing) {
                renderState(syncing = false)
            }
        }
        repository.addSnapshotListener(snapListener)
        dialog.setOnDismissListener {
            repository.removeSnapshotListener(snapListener)
        }

        dialog.setContentView(root)
        dialog.setOnShowListener {
            val sheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            if (sheet != null) {
                sheet.setBackgroundColor(Color.TRANSPARENT)
                runCatching {
                    val b = BottomSheetBehavior.from(sheet)
                    b.state = BottomSheetBehavior.STATE_EXPANDED
                    b.skipCollapsed = true
                }
            }
        }
        dialog.show()
    }
}
