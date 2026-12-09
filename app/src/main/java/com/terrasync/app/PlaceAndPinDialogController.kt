package com.terrasync.app

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.NestedScrollView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.button.MaterialButton
import java.util.Locale

/**
 * Owns tap-anywhere coordinate cards, reverse-geocode label updates, Field Issue / Done
 * preset quick-select sheets, Edit Pin dialogs, and manual bookmark creation dialogs.
 */
class PlaceAndPinDialogController(
    private val activity: AppCompatActivity,
    private val viewModel: MapViewModel,
    private val repository: TerraSyncRepository,
    private val sheetStickyHeader: LinearLayout,
    private val sheetScrollView: NestedScrollView,
    private val sheetContent: LinearLayout,
    private val sheetBehavior: BottomSheetBehavior<LinearLayout>,
    private val dp: (Int) -> Int,
    private val currentPalette: () -> ThemePalette,
    private val themedDialogBuilder: (String) -> AlertDialog.Builder,
    private val showThemedDialog: (AlertDialog, Boolean) -> AlertDialog,
    private val isActivityAlive: () -> Boolean,
    private val hideSoftKeyboard: () -> Unit,
    private val clearSheetStickyHeader: () -> Unit,
    private val setQuickSelectPinId: (String?) -> Unit,
    private val showInScreenSheet: (Int, Boolean, Boolean) -> Unit,
    private val hideInScreenSheet: () -> Unit,
    private val safeStartActivity: (Intent, String) -> Unit,
    private val copyToClipboard: (String, String) -> Unit,
    private val makePinShareMessage: (String, Double, Double, String) -> String,
    private val getCurrentLocation: () -> Location?,
    private val openRoutePreview: (Double, Double, String, TravelMode) -> Unit,
    private val setRouteOrigin: (Double, Double, String) -> Unit,
    private val ensurePinVisibleOnMap: (PinItem) -> Unit,
    private val renderMapData: () -> Unit,
    private val showStatusUndo: (PinItem, String) -> Unit,
    private val showPinCard: (PinItem, Boolean, Boolean) -> Unit,
    private val notifySyncError: (String) -> Unit
) {

    companion object {
        internal val ISSUE_PRESETS = listOf(
            "Customer Refused / No Access",
            "Need Electricity",
            "Wrong Location / Coordinates",
            "Closed / Nobody Home",
            "Safety Hazard / Network Fault"
        )

        private val DONE_PRESETS = listOf(
            "Meter Linked",
            "Inaccessible",
            "No Bill"
        )
    }

    private var tappedTitleView: TextView? = null
    private var tappedSubView: TextView? = null
    private var tappedDistView: TextView? = null

    fun clearTappedViews() {
        tappedTitleView = null
        tappedSubView = null
        tappedDistView = null
    }

    fun updateReverseGeocodeViews(bestTitle: String, bestSub: String, distShort: String) {
        tappedTitleView?.text = bestTitle
        val isolatedSub = isolateAddressParts(bestSub)
        tappedSubView?.text = isolatedSub
        tappedSubView?.visibility = if (bestSub.isNotBlank()) View.VISIBLE else View.GONE
        tappedDistView?.text = if (distShort.isNotBlank()) {
            if (bestSub.isNotBlank()) " • $distShort" else distShort
        } else ""
        tappedDistView?.visibility = if (distShort.isNotBlank()) View.VISIBLE else View.GONE
    }

    /**
     * "محلة 217, Hewlêr": each part keeps its own direction, so Kurdish/Arabic and Latin parts of
     * an address don't swap places or move the commas.
     */
    private fun isolateAddressParts(raw: String): String =
        raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ") { DesignSystem.isolateBidi(it) }

    private fun fitCleanSubtitle(raw: String, tv: TextView, maxWidthPx: Int): String {
        val clean = raw.trim()
        if (clean.isEmpty() || maxWidthPx <= 0) return clean
        if (tv.paint.measureText(clean) <= maxWidthPx) return clean
        val parts = clean.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size > 1) {
            val sb = StringBuilder()
            for (part in parts) {
                val candidate = if (sb.isEmpty()) part else "$sb, $part"
                if (tv.paint.measureText(candidate) <= maxWidthPx) {
                    sb.clear()
                    sb.append(candidate)
                } else {
                    break
                }
            }
            if (sb.isNotEmpty()) return sb.toString()
        }
        return clean
    }

    /** Fills in the ground height under a tapped place once the DEM tile is read. */
    private fun loadTappedElevation(view: TextView, lat: Double, lng: Double) {
        val appCtx = activity.applicationContext
        AppExecutors.uiQueryExecutor.execute {
            val metres = runCatching { VtmTerrariumCache.elevationAt(appCtx, lat, lng) }.getOrNull() ?: return@execute
            AppExecutors.postMain {
                val shown = viewModel.tappedLocation ?: return@postMain
                if (shown.lat != lat || shown.lng != lng || !view.isAttachedToWindow) return@postMain
                val imperial = DevicePrefs.getSpeedUnit(activity) == SpeedUnit.IMPERIAL
                val value = if (imperial) metres * 3.28084 else metres
                val number = String.format(Locale.getDefault(), "%,d", Math.round(value))
                view.text = AppStrings.elevationValue(activity, "\u2068$number ${if (imperial) "ft" else "m"}\u2069")
                view.visibility = View.VISIBLE
            }
        }
    }

    fun showTappedPlaceCard(title: String, subtitle: String, lat: Double, lng: Double) {
        hideSoftKeyboard()
        setQuickSelectPinId(null)
        val p = currentPalette()
        val txtPrimary = p.textPrimary
        val txtSub = p.textSecondary

        viewModel.tappedLocation = TappedLocationState(title, subtitle, lat, lng)
        val tappedResolvedTitle = title
        val tappedResolvedSub = subtitle
        clearSheetStickyHeader()
        sheetContent.removeAllViews()

        // Header: icon circle, place name, address · distance, coordinates (tap to copy), elevation
        val header = LinearLayout(activity).apply {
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
        header.addView(CardKit.iconCircle(activity, p, p.surfaceTonal, p.textPrimary))
        val unit = DevicePrefs.getSpeedUnit(activity)
        val distText = getCurrentLocation()?.let {
            formatDistanceShort(RoutingEngine.haversineMeters(it.latitude, it.longitude, lat, lng), unit)
        } ?: ""
        val coordsText = CoordinateText.format(lat, lng)

        val titleCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }
        tappedTitleView = TextView(activity).apply {
            text = title
            textSize = 19.5f
            letterSpacing = -0.01f
            setLineSpacing(0f, 1.12f)
            setTextColor(txtPrimary)
            setTypeface(null, Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        titleCol.addView(tappedTitleView)
        val tappedSubRow = object : LinearLayout(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                if (childCount == 2 && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
                    val avail = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
                    val subTv = getChildAt(0) as? TextView
                    val distChild = getChildAt(1)
                    val subMaxW = if (distChild.visibility == View.VISIBLE) {
                        distChild.measure(MeasureSpec.makeMeasureSpec(avail, MeasureSpec.AT_MOST), heightMeasureSpec)
                        (avail - distChild.measuredWidth).coerceAtLeast(dp(56))
                    } else {
                        avail
                    }
                    if (subTv != null) {
                        subTv.maxWidth = subMaxW
                        val latestSub = viewModel.tappedLocation?.subtitle ?: tappedResolvedSub
                        val fitted = isolateAddressParts(fitCleanSubtitle(latestSub, subTv, subMaxW))
                        if (subTv.text.toString() != fitted) subTv.text = fitted
                    }
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        tappedSubView = TextView(activity).apply {
            text = DesignSystem.isolateBidi(subtitle)
            textSize = 12.5f
            setTextColor(txtSub)
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = if (subtitle.isNotBlank()) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        tappedDistView = TextView(activity).apply {
            text = if (distText.isNotBlank()) {
                if (subtitle.isNotBlank()) " • $distText" else distText
            } else ""
            textSize = 12.5f
            setTextColor(txtSub)
            maxLines = 1
            DesignSystem.applyTabularNumerals(this)
            visibility = if (distText.isNotBlank()) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        tappedSubRow.addView(tappedSubView)
        tappedSubRow.addView(tappedDistView)
        titleCol.addView(tappedSubRow)
        titleCol.addView(CardKit.coordinatesLine(activity, p, lat, lng) {
            copyToClipboard(AppStrings.coordinatesWord(activity), coordsText)
        })
        val elevationView = TextView(activity).apply {
            textSize = 12.5f
            setTextColor(txtSub)
            maxLines = 1
            DesignSystem.applyTabularNumerals(this)
            visibility = View.GONE
            setPadding(0, dp(2), 0, 0)
        }
        titleCol.addView(elevationView)
        loadTappedElevation(elevationView, lat, lng)
        header.addView(titleCol)
        header.addView(DesignSystem.createSheetCloseButton(activity, p) { hideInScreenSheet() })
        sheetContent.addView(header)

        // Pills: Navigate (dark) · Share · Save pin · More (route from here, other maps app)
        fun titleNow() = (viewModel.tappedLocation?.title ?: tappedResolvedTitle)
            .let { if (it == AppStrings.findingAddress(activity)) AppStrings.selectedLocation(activity) else it }
        sheetContent.addView(CardKit.pillRow(
            activity, p,
            listOf(
                CardKit.Pill(AppStrings.navigate(activity), R.drawable.ic_navigate, main = true) {
                    openRoutePreview(lat, lng, titleNow(), viewModel.travelMode)
                },
                CardKit.Pill(AppStrings.share(activity), R.drawable.ic_share) {
                    val msg = makePinShareMessage(titleNow(), lat, lng, "")
                    safeStartActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, msg)
                    }, "Share TerraSync Place"), "No app available to handle this action")
                },
                CardKit.Pill(AppStrings.saveShort(activity), R.drawable.ic_plus) {
                    val curTitle = titleNow()
                    val curSub = viewModel.tappedLocation?.subtitle ?: tappedResolvedSub
                    val preName = if (curTitle == "Selected Location" || curTitle == "Shared Location" ||
                        curTitle == AppStrings.selectedLocation(activity) ||
                        curTitle == AppStrings.coordinatesWord(activity)
                    ) "" else curTitle
                    showAddPinDialog(LatLng(lat, lng), prefillName = preName, prefillDesc = curSub)
                }
            ),
            onMore = {
                DesignSystem.showActionBottomSheet(
                    ctx = activity,
                    palette = p,
                    title = titleNow(),
                    subtitle = CoordinateText.display(lat, lng),
                    actions = listOf(
                        SheetActionItem(
                            title = AppStrings.routeFromHere(activity),
                            iconRes = R.drawable.ic_my_location
                        ) { setRouteOrigin(lat, lng, titleNow()) },
                        SheetActionItem(
                            title = AppStrings.openInOtherMaps(activity),
                            iconRes = R.drawable.ic_map
                        ) {
                            val label = android.net.Uri.encode(titleNow())
                            val geoUri = android.net.Uri.parse("geo:$lat,$lng?q=$lat,$lng($label)")
                            safeStartActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW, geoUri), "Open in"), "No external map app installed")
                        },
                        SheetActionItem(
                            title = "${AppStrings.copyWord(activity)} · ${AppStrings.coordinatesWord(activity)}",
                            iconRes = R.drawable.ic_copy
                        ) { copyToClipboard(AppStrings.coordinatesWord(activity), coordsText) }
                    )
                )
            }
        ))

        UiAnimations.animateSheetContentReveal(sheetContent)
        showInScreenSheet(250, false, true)
    }

    fun showFieldQuickSelectSheet(pin: PinItem, isIssue: Boolean) {
        setQuickSelectPinId(pin.id)
        val p = currentPalette()
        val night = p.isDark
        val accentColor = DesignSystem.statusColor(p, if (isIssue) PinStatus.ISSUE else PinStatus.DONE)
        val presets = if (isIssue) ISSUE_PRESETS else DONE_PRESETS
        val statusKey = if (isIssue) "issue" else "done"

        clearSheetStickyHeader()
        sheetContent.removeAllViews()
        val layoutDir = if (AppStrings.isRtl(activity)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        sheetContent.layoutDirection = layoutDir
        sheetStickyHeader.layoutDirection = layoutDir

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        header.addView(ImageButton(activity).apply {
            setImageResource(R.drawable.ic_back)
            setColorFilter(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setPadding(dp(10), dp(10), dp(10), dp(10))
            UiAnimations.applyRowRipple(activity, this, night)
            setOnClickListener {
                val fresh = viewModel.folderSnapshot.pinById[pin.id] ?: pin
                showPinCard(fresh, true, false)
            }
        })
        val titleCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(4)
            }
        }
        titleCol.addView(TextView(activity).apply {
            text = if (isIssue) AppStrings.reportFieldIssue(activity) else AppStrings.markAsDone(activity)
            textSize = 19f
            letterSpacing = -0.01f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
        })
        titleCol.addView(TextView(activity).apply {
            text = pin.name
            textSize = 12.5f
            setTextColor(p.textSecondary)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        header.addView(titleCol)
        header.addView(DesignSystem.createSheetCloseButton(activity, p) { hideInScreenSheet() })
        sheetStickyHeader.addView(header)
        sheetStickyHeader.visibility = View.VISIBLE

        val etReason = EditText(activity).apply {
            hint = if (isIssue) AppStrings.customIssueHint(activity) else AppStrings.optionalNoteHint(activity)
            textSize = 14f
            setTextColor(p.textPrimary)
            setHintTextColor(p.textSecondary)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            minLines = 1
            imeOptions = EditorInfo.IME_ACTION_DONE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            background = GradientDrawable().apply {
                setColor(p.cardSurface)
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), p.borderSubtle)
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        fun keepReasonVisibleAboveKeyboard() {
            if (sheetBehavior.state != BottomSheetBehavior.STATE_EXPANDED) {
                sheetBehavior.state = BottomSheetBehavior.STATE_EXPANDED
            }
            sheetScrollView.postDelayed({
                if (isActivityAlive()) {
                    sheetScrollView.fullScroll(View.FOCUS_DOWN)
                }
            }, 140L)
        }
        etReason.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) keepReasonVisibleAboveKeyboard()
        }
        etReason.setOnClickListener { keepReasonVisibleAboveKeyboard() }

        var committed = false
        fun commitSelection(noteText: String) {
            if (committed) return
            val clean = noteText.trim()
            if (isIssue && clean.isBlank()) {
                AppToast.show(activity, AppStrings.enterIssuePrompt(activity))
                return
            }
            committed = true
            UiAnimations.hapticConfirm(sheetContent)
            val stamp = DevicePrefs.getDeviceStamp(activity)
            repository.savePinStatus(pin, statusKey, stamp, clean, notifySyncError)
            renderMapData()
            val undoMsg = if (isIssue) {
                "${AppStrings.markedIssue(activity)}: ${AppStrings.presetLabel(activity, clean)}"
            } else if (clean.isNotBlank()) {
                "${AppStrings.markedDone(activity)}: ${AppStrings.presetLabel(activity, clean)}"
            } else {
                AppStrings.markedDone(activity)
            }
            showStatusUndo(pin, undoMsg)
            hideInScreenSheet()
        }

        // Radio rows: pick one answer, then Save. "Other" opens a note field.
        val noneKey = "\u0000none"
        val otherKey = "\u0000other"
        val options = buildList {
            if (!isIssue) add(noneKey)
            addAll(presets)
            add(otherKey)
        }
        val currentReason = if (PinStatus.fromRaw(pin.status).key == statusKey) pin.issueReason.trim() else ""
        var selected: String? = when {
            currentReason.isNotBlank() && currentReason in presets -> currentReason
            currentReason.isNotBlank() -> otherKey
            !isIssue -> noneKey
            else -> null
        }
        if (selected == otherKey) etReason.setText(currentReason)

        lateinit var btnSave: MaterialButton
        val radioViews = mutableListOf<Pair<String, View>>()
        fun syncRadios() {
            radioViews.forEach { (key, dot) ->
                val on = key == selected
                dot.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (on) accentColor else Color.TRANSPARENT)
                    setStroke(dp(2), if (on) accentColor else p.iconMuted)
                }
                (dot as? android.widget.FrameLayout)?.getChildAt(0)?.visibility = if (on) View.VISIBLE else View.INVISIBLE
            }
            etReason.visibility = if (selected == otherKey) View.VISIBLE else View.GONE
            val canSave = when (selected) {
                null -> false
                otherKey -> !isIssue || etReason.text.isNotBlank()
                else -> true
            }
            btnSave.isEnabled = canSave
            btnSave.alpha = if (canSave) 1f else 0.4f
        }

        val presetsCard = DesignSystem.createGroupedCard(activity, p, radiusDp = 18f, paddingHDp = 0, paddingVDp = 2, bottomMarginDp = 10)
        options.forEachIndexed { idx, key ->
            if (idx > 0) {
                presetsCard.addView(DesignSystem.createHairlineDivider(activity, p, 48, 14))
            }
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(52)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                UiAnimations.applyRowRipple(activity, this, night)
            }
            val dot = android.widget.FrameLayout(activity).apply {
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(12) }
            }
            dot.addView(View(activity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.WHITE)
                }
                layoutParams = android.widget.FrameLayout.LayoutParams(dp(8), dp(8), Gravity.CENTER)
            })
            row.addView(dot)
            row.addView(TextView(activity).apply {
                text = when (key) {
                    noneKey -> AppStrings.noNoteOption(activity)
                    otherKey -> AppStrings.otherNoteOption(activity)
                    else -> AppStrings.presetLabel(activity, key)
                }
                textSize = 15f
                setTextColor(p.textPrimary)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.setOnClickListener {
                UiAnimations.hapticTick(row)
                selected = key
                syncRadios()
                if (key == otherKey) {
                    etReason.requestFocus()
                    val imm = activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
                    imm?.showSoftInput(etReason, 0)
                    keepReasonVisibleAboveKeyboard()
                } else {
                    hideSoftKeyboard()
                }
            }
            radioViews += key to dot
            presetsCard.addView(row)
        }
        sheetContent.addView(presetsCard)
        sheetContent.addView(etReason)
        etReason.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { syncRadios() }
        })

        fun chosenReason(): String = when (selected) {
            null, noneKey -> ""
            otherKey -> etReason.text.toString()
            else -> selected.orEmpty()
        }

        val btnRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, 0)
        }
        btnRow.addView(MaterialButton(activity).apply {
            text = AppStrings.cancel(activity)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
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
            cornerRadius = dp(23)
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 0.8f).apply { marginEnd = dp(8) }
            DesignSystem.applySecondaryTonalButton(this, p)
            UiAnimations.attachSnappyPress(this)
            setOnClickListener {
                val fresh = viewModel.folderSnapshot.pinById[pin.id] ?: pin
                showPinCard(fresh, true, false)
            }
        })
        btnSave = MaterialButton(activity).apply {
            text = if (isIssue) AppStrings.saveIssue(activity) else AppStrings.saveDone(activity)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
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
            cornerRadius = dp(23)
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1.3f)
            UiAnimations.attachSnappyPress(this)
            setOnClickListener { commitSelection(chosenReason()) }
        }
        btnRow.addView(btnSave)
        sheetContent.addView(btnRow)
        etReason.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE && btnSave.isEnabled) {
                commitSelection(chosenReason())
                true
            } else false
        }
        syncRadios()

        UiAnimations.animateContentSwap(sheetContent, forward = true)
        showInScreenSheet(420, true, true)
    }

    fun showEditPinDialog(pin: PinItem) {
        val p = currentPalette()
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(10), dp(22), dp(4))
        }
        val etName = DesignSystem.createThemedEditText(activity, p, AppStrings.pinNameHint(activity), initialText = pin.name).apply {
            (layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(10)
            // Long names wrap (up to 3 lines) instead of running off the box; Enter still can't add a line.
            setHorizontallyScrolling(false)
            maxLines = 3
        }
        val etDesc = DesignSystem.createThemedEditText(activity, p, AppStrings.descriptionNotesHint(activity), initialText = pin.description, singleLine = false, minLines = 2)
        box.addView(etName)
        box.addView(etDesc)

        showThemedDialog(
            themedDialogBuilder(AppStrings.editPinTitle(activity))
                .setView(box)
                .setPositiveButton(AppStrings.saveShort(activity)) { _, _ ->
                    val stamp = DevicePrefs.getDeviceStamp(activity)
                    repository.savePinText(pin, etName.text.toString().trim(), etDesc.text.toString().trim(), stamp, notifySyncError)
                    AppToast.show(activity, AppStrings.savedStamped(activity))
                    hideInScreenSheet()
                }
                .setNegativeButton(AppStrings.cancel(activity), null)
                .create(),
            false
        )
    }

    fun showAddPinDialog(latLng: LatLng, prefillName: String = "", prefillDesc: String = "") {
        val p = currentPalette()
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(4))
        }
        box.addView(TextView(activity).apply {
            text = CoordinateText.display(latLng.latitude, latLng.longitude)
            textSize = 12.5f
            setTextColor(p.textSecondary)
            DesignSystem.applyTabularNumerals(this)
            setPadding(dp(2), 0, 0, dp(10))
        })
        val etName = DesignSystem.createThemedEditText(activity, p, AppStrings.pinNameHint(activity), initialText = prefillName).apply {
            (layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(10)
            setHorizontallyScrolling(false)
            maxLines = 3
        }
        val etDesc = DesignSystem.createThemedEditText(activity, p, AppStrings.descriptionOptionalHint(activity), initialText = prefillDesc, singleLine = false, minLines = 2)
        box.addView(etName)
        box.addView(etDesc)

        showThemedDialog(
            themedDialogBuilder(AppStrings.savePin(activity))
                .setView(box)
                .setPositiveButton(AppStrings.saveShort(activity)) { _, _ ->
                    val stamp = DevicePrefs.getDeviceStamp(activity)
                    val devId = DevicePrefs.getDeviceId(activity)
                    val savedPin = repository.addManualPin(
                        etName.text.toString().trim(),
                        etDesc.text.toString().trim(),
                        latLng.latitude,
                        latLng.longitude,
                        stamp,
                        devId
                    )
                    DevicePrefs.setLayerVisible(activity, savedPin.layerId, true)
                    ensurePinVisibleOnMap(savedPin)
                    AppToast.show(activity, AppStrings.savedLocally(activity, savedPin.name))
                    hideInScreenSheet()
                }
                .setNegativeButton(AppStrings.cancel(activity), null)
                .create(),
            false
        )
    }
}
