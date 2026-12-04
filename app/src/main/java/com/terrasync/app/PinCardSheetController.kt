package com.terrasync.app

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.location.Location
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import java.util.Locale

/**
 * Owns the pin card (bottom sheet): stacked-pin cycler, header (name, coordinates, folder),
 * pills (Navigate · Share · Edit · More), status buttons, the description in one box
 * (selectable, one copy icon),
 * the last 3 edits (See all → Edit History), and the 5 s undo bar.
 */
class PinCardSheetController(
    private val activity: AppCompatActivity,
    private val viewModel: MapViewModel,
    private val repository: TerraSyncRepository,
    private val sheetContent: LinearLayout,
    private val undoController: StatusUndoController,
    private val dp: (Int) -> Int,
    private val currentPalette: () -> ThemePalette,
    private val themedDialogBuilder: (String) -> AlertDialog.Builder,
    private val showThemedDialog: (AlertDialog, Boolean) -> AlertDialog,
    private val hideSoftKeyboard: () -> Unit,
    private val clearSheetStickyHeader: () -> Unit,
    private val clearQuickSelectPinId: () -> Unit,
    private val showInScreenSheet: (Int, Boolean, Boolean) -> Unit,
    private val hideInScreenSheet: () -> Unit,
    private val safeStartActivity: (Intent, String) -> Unit,
    private val copyToClipboard: (String, String) -> Unit,
    private val findExactStackedPins: (PinItem) -> List<PinItem>,
    private val renderSelectedMarker: () -> Unit,
    private val renderMapData: () -> Unit,
    private val updateSentToggleUi: () -> Unit,
    private val getCurrentLocation: () -> Location?,
    private val openRoutePreview: (Double, Double, String, TravelMode) -> Unit,
    private val setRouteOrigin: (Double, Double, String) -> Unit,
    private val showFieldQuickSelectSheet: (PinItem, Boolean) -> Unit,
    private val showEditPinDialog: (PinItem) -> Unit,
    private val notifySyncError: (String) -> Unit,
    private val openPinEditHistory: (PinItem) -> Unit = {}
) {

    fun makePinShareMessage(name: String, lat: Double, lng: Double, pinId: String = ""): String {
        val encodedName = Uri.encode(name)
        val idPart = if (pinId.isNotBlank()) "&id=${Uri.encode(pinId)}" else ""
        val link = "https://thamirakkurd.github.io/TerraSync/pin?lat=$lat&lng=$lng&name=$encodedName$idPart"
        return "$name\n${"%.6f".format(Locale.US, lat)}, ${"%.6f".format(Locale.US, lng)}\nOpen in TerraSync: $link"
    }

    fun showStatusUndo(previousPin: PinItem, summaryMsg: String) {
        undoController.show(activity, previousPin, summaryMsg) { snap ->
            repository.restorePinStatusSnapshot(snap, notifySyncError)
            val prevStatusKey = PinStatus.fromRaw(snap.status).key
            renderMapData()
            AppToast.show(activity, AppStrings.undone(activity))
        }
    }

    var onJumpToNearestPending: ((String) -> Unit)? = null

    fun showPinCard(pin: PinItem, animateSwap: Boolean = false, swapForward: Boolean = true) {
        hideSoftKeyboard()
        clearQuickSelectPinId()
        val p = currentPalette()
        val txtPrimary = p.textPrimary
        val txtSub = p.textSecondary

        clearSheetStickyHeader()
        sheetContent.removeAllViews()

        // Keep the order the stack was opened in (the tapped pin first), so the counter reads 1/N, 2/N, ...
        val stackedPins = findExactStackedPins(pin).let { found ->
            val order = viewModel.selectedStackedPinIds
            val byId = found.associateBy { it.id }
            if (found.size > 1 && order.size == found.size && order.all { it in byId }) order.mapNotNull { byId[it] } else found
        }
        if (stackedPins.size > 1) {
            val currentIdx = stackedPins.indexOfFirst { it.id == pin.id }.coerceAtLeast(0)
            val stackRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(8), dp(8), dp(8))
                background = GradientDrawable().apply {
                    setColor(p.cardSurface)
                    cornerRadius = dp(16).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }

            stackRow.addView(TextView(activity).apply {
                text = AppStrings.stackedSummary(activity, stackedPins.size, currentIdx + 1, stackedPins.size)
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(p.textPrimary)
                DesignSystem.applyTabularNumerals(this)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })

            fun jumpStacked(delta: Int, forward: Boolean) {
                val nextIdx = (currentIdx + delta + stackedPins.size) % stackedPins.size
                val nextPin = stackedPins[nextIdx]
                viewModel.selectPin(nextPin.id, stackedPins.map { it.id })
                viewModel.selectedMarkerGeoPoint = GeoPoint(nextPin.lat, nextPin.lng)
                renderSelectedMarker()
                showPinCard(nextPin, animateSwap = true, swapForward = forward)
            }

            if (stackedPins.size > 2) {
                stackRow.addView(MaterialButton(activity).apply {
                    text = if (AppStrings.isRtl(activity)) "›" else "‹"
                    textSize = 17f
                    setTypeface(null, Typeface.BOLD)
                    isAllCaps = false
                    insetTop = 0
                    insetBottom = 0
                    minWidth = 0
                    minimumWidth = 0
                    setPadding(dp(11), 0, dp(11), 0)
                    DesignSystem.applySecondaryTonalButton(this, p)
                    backgroundTintList = ColorStateList.valueOf(p.surfaceCanvas)
                    cornerRadius = dp(10)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)).apply {
                        marginEnd = dp(6)
                    }
                    UiAnimations.attachSnappyPress(this)
                    setOnClickListener { jumpStacked(-1, forward = false) }
                })
            }

            stackRow.addView(MaterialButton(activity).apply {
                text = AppStrings.nextShort(activity)
                textSize = 12.5f
                isAllCaps = false
                insetTop = 0
                insetBottom = 0
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(12), 0, dp(12), 0)
                DesignSystem.applySecondaryTonalButton(this, p)
                backgroundTintList = ColorStateList.valueOf(p.surfaceCanvas)
                cornerRadius = dp(10)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34))
                UiAnimations.attachSnappyPress(this)
                setOnClickListener { jumpStacked(1, forward = true) }
            })
            sheetContent.addView(stackRow)
        }

        val pinStatus = PinStatus.fromRaw(pin.status)
        val pendingSolid = DesignSystem.statusColor(p, PinStatus.PENDING)
        val doneSolid = DesignSystem.statusColor(p, PinStatus.DONE)
        val issueSolid = DesignSystem.statusColor(p, PinStatus.ISSUE)
        val pendingSoft = DesignSystem.statusSoft(p, PinStatus.PENDING)
        val doneSoft = DesignSystem.statusSoft(p, PinStatus.DONE)
        val issueSoft = DesignSystem.statusSoft(p, PinStatus.ISSUE)
        val statusSolid = DesignSystem.statusColor(p, pinStatus)
        val statusSoftBg = DesignSystem.statusSoft(p, pinStatus)

        val layer = viewModel.folderSnapshot.layerById[pin.layerId]
        val layerName = layer?.name ?: "Field Pin"
        val isOwner = repository.isLayerOwner(layer)
        val coordsText = CoordinateText.format(pin.lat, pin.lng)
        val speedUnit = DevicePrefs.getSpeedUnit(activity)
        // Just "3.4 km": "away" made the line wrap.
        val distText = getCurrentLocation()?.let {
            formatDistanceShort(RoutingEngine.haversineMeters(it.latitude, it.longitude, pin.lat, pin.lng), speedUnit)
        }
        var localSent = DevicePrefs.isPinLocalSent(activity, pin.id)

        // 1. Header: status icon circle, name, coordinates (tap to copy), folder · distance, star, close
        val headerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2)
                bottomMargin = dp(12)
            }
        }
        headerRow.addView(CardKit.iconCircle(activity, p, statusSoftBg, statusSolid))
        val titleCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(4)
            }
        }
        // The full name, split like the map labels: first code big, the rest under it.
        val (nameTop, nameRest) = PinText.labelLines(pin.name)
        val copyName = View.OnLongClickListener { v ->
            UiAnimations.hapticLongPress(v)
            copyToClipboard(AppStrings.nameLabel(activity), pin.name)
            true
        }
        titleCol.addView(TextView(activity).apply {
            text = nameTop
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            setOnLongClickListener(copyName)
            textSize = 19.5f
            letterSpacing = -0.01f
            setLineSpacing(0f, 1.12f)
            setTextColor(txtPrimary)
            setTypeface(null, Typeface.BOLD)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
        })
        if (nameRest != null) {
            titleCol.addView(TextView(activity).apply {
                text = nameRest
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                setOnLongClickListener(copyName)
                textSize = 15f
                setTextColor(txtPrimary)
                setTypeface(null, Typeface.BOLD)
                DesignSystem.applyTabularNumerals(this)
                maxLines = 3
                setPadding(0, dp(1), 0, 0)
            })
        }
        titleCol.addView(CardKit.coordinatesLine(activity, p, pin.lat, pin.lng) {
            copyToClipboard(AppStrings.coordinatesWord(activity), coordsText)
        })
        val tvMeta = TextView(activity).apply {
            textSize = 12.5f
            setTextColor(txtSub)
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            DesignSystem.applyTabularNumerals(this)
            setPadding(0, dp(2), 0, 0)
        }
        fun syncMeta() {
            // The team is added only when the folder name doesn't already say it ("ZoneDuhok 5 - Team 1").
            val team = pin.assignedTeam.trim().takeIf { it.isNotEmpty() && !layerName.contains(it, ignoreCase = true) }
            tvMeta.text = listOfNotNull(
                DesignSystem.isolateBidi(layerName),
                team?.let { DesignSystem.isolateBidi(it) },
                distText,
                if (localSent) AppStrings.sentBadge(activity) else null
            ).joinToString(" · ")
        }
        syncMeta()
        titleCol.addView(tvMeta)
        headerRow.addView(titleCol)

        var starred = DevicePrefs.isBookmarked(activity, pin.id)
        headerRow.addView(CardKit.headerIconButton(
            activity, p,
            if (starred) R.drawable.ic_star_filled else R.drawable.ic_star_outline,
            if (starred) null else p.iconMuted,
            AppStrings.starPin(activity)
        ) { btn ->
            starred = DevicePrefs.toggleBookmark(activity, pin.id)
            UiAnimations.animateIconSwap(
                btn,
                if (starred) R.drawable.ic_star_filled else R.drawable.ic_star_outline,
                newTint = if (starred) null else p.iconMuted,
                clearTint = starred
            )
            AppToast.show(activity, if (starred) AppStrings.starred(activity) else AppStrings.unstarredToast(activity))
        })
        headerRow.addView(DesignSystem.createSheetCloseButton(activity, p) { viewModel.clearSelection(); renderSelectedMarker(); hideInScreenSheet() })
        sheetContent.addView(headerRow)

        // 2. Pills: Navigate (dark) · Share · Edit · More
        fun openMoreSheet() {
            val actions = mutableListOf(
                SheetActionItem(
                    title = AppStrings.nextNearestPending(activity),
                    subtitle = AppStrings.nearestPendingSub(activity),
                    iconRes = R.drawable.ic_my_location
                ) { onJumpToNearestPending?.invoke(pin.id) },
                SheetActionItem(
                    title = AppStrings.routeFromHere(activity),
                    iconRes = R.drawable.ic_my_location
                ) { setRouteOrigin(pin.lat, pin.lng, pin.name) },
                SheetActionItem(
                    title = AppStrings.openInOtherMaps(activity),
                    iconRes = R.drawable.ic_map
                ) {
                    val label = Uri.encode(pin.name)
                    val geoUri = Uri.parse("geo:${pin.lat},${pin.lng}?q=${pin.lat},${pin.lng}($label)")
                    safeStartActivity(
                        Intent.createChooser(Intent(Intent.ACTION_VIEW, geoUri), AppStrings.openInChooser(activity)),
                        AppStrings.noExternalMapApp(activity)
                    )
                },
                SheetActionItem(
                    title = if (localSent) AppStrings.markedAsSent(activity) else AppStrings.markAsSent(activity),
                    subtitle = AppStrings.onlyOnThisPhone(activity),
                    iconRes = R.drawable.ic_check,
                    checked = localSent
                ) {
                    localSent = DevicePrefs.toggleLocalSentPin(activity, pin.id)
                    syncMeta()
                    updateSentToggleUi()
                    renderMapData()
                    AppToast.show(
                        activity,
                        if (localSent) AppStrings.markedSentLocalOnly(activity) else AppStrings.removedSentMark(activity)
                    )
                    if (localSent && viewModel.hideSentPins) hideInScreenSheet()
                }
            )
            if (isOwner && pinStatus != PinStatus.PENDING) {
                actions += SheetActionItem(
                    title = AppStrings.resetToPending(activity),
                    subtitle = AppStrings.resetToPendingSub(activity),
                    iconRes = R.drawable.ic_undo
                ) {
                    showThemedDialog(
                        themedDialogBuilder("${AppStrings.resetToPending(activity)}?")
                            .setMessage(AppStrings.resetPinToPendingMsg(activity, pin.name))
                            .setPositiveButton(AppStrings.resetToPending(activity)) { _, _ ->
                                val updated = repository.resetPinStatus(pin, notifySyncError)
                                renderSelectedMarker()
                                showPinCard(updated, animateSwap = true)
                                AppToast.show(activity, AppStrings.statusResetToPending(activity))
                            }
                            .setNegativeButton(AppStrings.cancel(activity), null)
                            .create(),
                        false
                    )
                }
            }
            if (isOwner) {
                actions += SheetActionItem(
                    title = AppStrings.deletePin(activity),
                    iconRes = R.drawable.ic_trash,
                    destructive = true
                ) {
                    val delMsg = if (LocalFolderStore.isLocalLayerId(pin.layerId)) {
                        AppStrings.deletePinLocalMsg(activity)
                    } else {
                        AppStrings.deletePinCloudMsg(activity)
                    }
                    showThemedDialog(
                        themedDialogBuilder(AppStrings.deleteNamedItemTitle(activity, pin.name))
                            .setMessage(delMsg)
                            .setPositiveButton(AppStrings.delete(activity)) { _, _ ->
                                repository.deletePin(pin, notifySyncError)
                                hideInScreenSheet()
                            }
                            .setNegativeButton(AppStrings.cancel(activity), null)
                            .create(),
                        true
                    )
                }
            }
            DesignSystem.showActionBottomSheet(
                ctx = activity,
                palette = p,
                title = pin.name,
                subtitle = CoordinateText.display(pin.lat, pin.lng),
                actions = actions
            )
        }
        sheetContent.addView(CardKit.pillRow(
            activity, p,
            listOf(
                CardKit.Pill(AppStrings.navigate(activity), R.drawable.ic_navigate, main = true) {
                    openRoutePreview(pin.lat, pin.lng, pin.name, viewModel.travelMode)
                },
                CardKit.Pill(AppStrings.share(activity), R.drawable.ic_share) {
                    val msg = makePinShareMessage(pin.name, pin.lat, pin.lng, pin.id)
                    safeStartActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, msg)
                    }, "Share TerraSync Pin"), "No app available to handle this action")
                },
                CardKit.Pill(AppStrings.edit(activity), R.drawable.ic_edit) { showEditPinDialog(pin) }
            ),
            onMore = { openMoreSheet() }
        ))

        // 3. Status: Pending / Done / Issue (in the status colours), then the note
        val statusRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        val stamp = DevicePrefs.getDeviceStamp(activity)
        data class StatusButtonStyle(val key: String, val title: String, val solidColor: Int, val softColor: Int)
        listOf(
            StatusButtonStyle("pending", AppStrings.pending(activity), pendingSolid, pendingSoft),
            StatusButtonStyle("done", AppStrings.done(activity), doneSolid, doneSoft),
            StatusButtonStyle("issue", AppStrings.issue(activity), issueSolid, issueSoft)
        ).forEachIndexed { idx, (key, title, solidColor, softColor) ->
            val active = pinStatus.key == key
            statusRow.addView(MaterialButton(activity).apply {
                text = if (active) "✓ $title" else title
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                isAllCaps = false
                insetTop = 0
                insetBottom = 0
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(6), 0, dp(6), 0)
                if (active) {
                    setTextColor(Color.WHITE)
                    backgroundTintList = ColorStateList.valueOf(solidColor)
                    strokeWidth = 0
                } else {
                    setTextColor(solidColor)
                    backgroundTintList = ColorStateList.valueOf(softColor)
                    strokeWidth = 0
                }
                cornerRadius = dp(22)
                layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                    if (idx < 2) marginEnd = dp(8)
                }
                UiAnimations.attachSnappyPress(this)
                // "✓ ب دوماهیک هات" shrinks to fit instead of ending in "…".
                CardKit.fitButtonText(this, maxSp = 13f, minSp = 9.5f)
                setOnClickListener {
                    if (key == "issue") {
                        showFieldQuickSelectSheet(pin, true)
                    } else if (key == "done") {
                        showFieldQuickSelectSheet(pin, false)
                    } else {
                        UiAnimations.hapticConfirm(sheetContent)
                        repository.savePinStatus(pin, key, stamp, "", notifySyncError)
                        renderMapData()
                        showStatusUndo(pin, AppStrings.markedPending(activity))
                        hideInScreenSheet()
                    }
                }
            })
        }
        sheetContent.addView(statusRow)

        if ((pinStatus == PinStatus.DONE || pinStatus == PinStatus.ISSUE) && onJumpToNearestPending != null) {
            sheetContent.addView(MaterialButton(activity).apply {
                text = AppStrings.nextNearestPending(activity)
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                isAllCaps = false
                setSingleLine(true)
                ellipsize = TextUtils.TruncateAt.END
                insetTop = 0
                insetBottom = 0
                cornerRadius = dp(18)
                DesignSystem.applySecondaryTonalButton(this, p)
                setIconResource(R.drawable.ic_my_location)
                iconSize = dp(16)
                iconPadding = dp(6)
                iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                iconTint = ColorStateList.valueOf(p.textPrimary)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(40)
                ).apply { bottomMargin = dp(10) }
                UiAnimations.attachSnappyPress(this)
                setOnClickListener {
                    UiAnimations.hapticTick(this)
                    onJumpToNearestPending?.invoke(pin.id)
                }
            })
        }

        if (pinStatus == PinStatus.ISSUE && pin.issueReason.isNotBlank()) {
            sheetContent.addView(CardKit.noteBox(
                activity,
                "${AppStrings.issue(activity)}: ${DailyReportGenerator.flattenSingleLine(pin.issueReason)}",
                issueSolid, issueSoft
            ))
        } else if (pinStatus == PinStatus.DONE && pin.issueReason.isNotBlank()) {
            sheetContent.addView(CardKit.noteBox(
                activity,
                "${AppStrings.done(activity)}: ${DailyReportGenerator.flattenSingleLine(pin.issueReason)}",
                doneSolid, doneSoft
            ))
        }

        // 4. Description: one box with the text exactly as written (press and hold to select
        //    part of it; the copy icon copies all of it).
        if (pin.description.isNotBlank()) {
            val descBox = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
                setPadding(dp(14), dp(12), dp(4), dp(12))
                background = GradientDrawable().apply {
                    setColor(p.cardSurface)
                    cornerRadius = dp(18).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
            }
            descBox.addView(TextView(activity).apply {
                text = pin.description.trim()
                textSize = 14.5f
                setLineSpacing(dp(3).toFloat(), 1.0f)
                setTextColor(p.textBody)
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                setTextIsSelectable(true)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    topMargin = dp(2)
                    marginEnd = dp(4)
                }
            })
            descBox.addView(ImageButton(activity).apply {
                setImageResource(R.drawable.ic_copy)
                setColorFilter(p.iconMuted)
                contentDescription = "${AppStrings.copyWord(activity)} ${AppStrings.descriptionLabel(activity)}"
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
                UiAnimations.applyRowRipple(activity, this, p.isDark)
                UiAnimations.attachSnappyPress(this, 0.9f)
                setOnClickListener {
                    UiAnimations.hapticTick(this)
                    copyToClipboard(AppStrings.descriptionLabel(activity), pin.description.trim())
                }
            })
            sheetContent.addView(descBox)
        }

        // 5. Edit log: the last 3 edits; "See all" opens Edit History for this pin (Select & delete there)
        val histLines = pin.editHistory.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (histLines.isNotEmpty()) {
            val workStart = DevicePrefs.getWorkStartMinutes(activity)
            val workEnd = DevicePrefs.getWorkEndMinutes(activity)
            val showLink = layer != null && (histLines.size > 3 || isOwner)
            sheetContent.addView(CardKit.sectionTitle(
                activity, p,
                AppStrings.editLogTitle(activity),
                linkText = if (showLink) "${AppStrings.seeAll(activity)} (${histLines.size})" else null,
                onLink = if (showLink) ({ openPinEditHistory(pin) }) else null
            ))
            val logCard = CardKit.detailsCard(activity, p)
            // Same words as the Edit History page: "time • team • status: note", in the app
            // language and reading direction (no phone model / ID; the raw line stays stored).
            val rtl = AppStrings.isRtl(activity)
            val entries = PinEditHistoryAudit.collectFolderHistory(listOf(pin), workStart, workEnd)
                .sortedBy { it.historyLineIndex }
                .take(3)
            entries.forEachIndexed { idx, entry ->
                if (idx > 0) logCard.addView(DesignSystem.createHairlineDivider(activity, p, 14, 14))
                val afterHours = entry.isOutsideWorkHours
                val time = if (afterHours) "⏰ ${entry.fullTimeLabel}" else entry.fullTimeLabel
                val who = AppStrings.operatorName(activity, entry.operatorShort)
                val action = AppStrings.historyAction(activity, entry.actionStatus, entry.actionSummary)
                logCard.addView(TextView(activity).apply {
                    text = DesignSystem.joinMarked(time, who, action)
                    textDirection = if (rtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
                    textSize = 12.5f
                    setLineSpacing(dp(2).toFloat(), 1.0f)
                    setTextColor(if (afterHours) p.red else txtSub)
                    DesignSystem.applyTabularNumerals(this)
                    setPadding(dp(14), dp(10), dp(14), dp(10))
                })
            }
            sheetContent.addView(logCard)
        }

        if (animateSwap) {
            UiAnimations.animateContentSwap(sheetContent, forward = swapForward)
        } else {
            UiAnimations.animateSheetContentReveal(sheetContent)
        }

        val peekHeight = if (stackedPins.size > 1) 390 else 340
        showInScreenSheet(peekHeight, animateSwap, false)
    }
}
