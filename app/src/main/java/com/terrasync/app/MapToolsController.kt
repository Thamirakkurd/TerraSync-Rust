package com.terrasync.app

import android.content.Intent
import android.graphics.Color
import android.graphics.PointF
import android.graphics.RectF
import android.net.Uri
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Owns interactive map tools and selection workflows: Lasso (local-sent bulk draw),
 * multi-point Distance Ruler, filter pill chrome, map feature hit-testing, coordinate
 * reverse-geocoding, KML auto-zoom bounds, and incoming deep-link dispatch.
 */
class MapToolsController(
    private val activity: AppCompatActivity,
    private val viewModel: MapViewModel,
    private val getBackend: () -> MapBackend?,
    private val gpsController: GpsLocationController,
    private val mapView: View,
    private val lassoOverlay: LassoOverlayView,
    private val lassoCard: LinearLayout,
    private val tvLassoTitle: TextView,
    private val tvLassoSubtitle: TextView,
    private val btnLassoModeToggle: TextView,
    private val btnLassoMarkSent: TextView,
    private val btnLassoDispatch: TextView? = null,
    private val btnLassoStatus: TextView? = null,
    private val btnLassoRedraw: TextView,
    private val btnLassoUndo: TextView,
    private val btnLassoReset: TextView,
    private val rulerCard: LinearLayout,
    private val btnRulerUndo: ImageButton,
    private val tvRulerDistance: TextView,
    private val tvRulerSubtitle: TextView,
    private val btnRulerReset: TextView,
    private val btnRulerArea: TextView,
    private val btnSentToggle: TextView,
    private val bottomDock: LinearLayout,
    private val bottomNavDock: SwipeDockFrameLayout,
    private val pageOverlayContainer: FrameLayout,
    private val undoController: StatusUndoController,
    private val dp: (Int) -> Int,
    private val currentPalette: () -> ThemePalette,
    private val themedDialogBuilder: (String) -> AlertDialog.Builder,
    private val showThemedDialog: (AlertDialog, Boolean) -> AlertDialog,
    private val isActivityAlive: () -> Boolean,
    private val getInsetsTopBottom: () -> Pair<Int, Int>,
    private val getSpeedUnit: () -> SpeedUnit,
    private val updateFilterIconTint: () -> Unit,
    private val applyMapChromeTheme: () -> Unit,
    private val isFullScreenMapMode: () -> Boolean,
    private val setFullScreenMapMode: (Boolean, Boolean) -> Unit,
    private val hideInScreenSheet: () -> Unit,
    private val isSheetHidden: () -> Boolean,
    private val closeFullPage: () -> Unit,
    private val showPinCard: (PinItem, Boolean) -> Unit,
    private val showTappedPlaceCard: (String, String, Double, Double) -> Unit,
    private val onReverseGeocodeResult: (LatLng, String, String, String) -> Unit,
    private val onJoinShareCode: (String) -> Unit,
    private val onImportUri: (Uri) -> Unit
) {

    data class SharedPinTarget(
        val lat: Double,
        val lng: Double,
        val name: String,
        val pinId: String,
        val zoom: Double? = null,
        val sourceHint: String = "Shared via TerraSync",
        val hasExplicitLabel: Boolean = false
    )

    var pendingSharedPin: SharedPinTarget? = null
    var vtmFromScreenPoint: ((Float, Float) -> Pair<Double, Double>?)? = null
    var vtmZoomToBounds: ((Double, Double, Double, Double) -> Unit)? = null
    private var pendingZoomPoints: List<LatLng>? = null
    private var lastSentTogglePillText: String = ""
    private var reverseGeocodeSeq: Int = 0
    private var pendingReverseGeocodeRunnable: Runnable? = null

    fun consumePendingSharedPinOnMapReady() {
        pendingSharedPin?.let { target ->
            pendingSharedPin = null
            openSharedPinTarget(target)
        }
    }

    /**
     * Jumps smoothly to the closest pending pin in currently visible layers relative to the
     * latest GPS fix (falling back to the current map center if GPS is unavailable).
     */
    fun jumpToNearestPendingPin(excludePinId: String? = null) {
        val snap = viewModel.folderSnapshot
        val hiddenLayerIds = DevicePrefs.getHiddenLayerIds(activity)
        val sentIds = if (viewModel.hideSentPins) DevicePrefs.getLocalSentPinIds(activity) else emptySet()
        val teamFilter = viewModel.selectedTeamFilter.trim()
        val folderExcluded = viewModel.folderFilterExcludedIds()

        val anchor: Pair<Double, Double> = gpsController.currentLocation?.let { it.latitude to it.longitude }
            ?: getBackend()?.getCenterLatLng()
            ?: run {
                AppToast.show(activity, AppStrings.noPendingPinsInVisible(activity))
                return
            }

        var bestPin: PinItem? = null
        var bestDistMeters = Double.POSITIVE_INFINITY
        for (pin in snap.pins) {
            if (pin.id == excludePinId) continue
            if (pin.layerId in hiddenLayerIds) continue
            if (PinStatus.fromRaw(pin.status) != PinStatus.PENDING) continue
            if (pin.id in sentIds) continue
            if (pin.id in folderExcluded) continue
            if (teamFilter.isNotEmpty() && !pin.assignedTeam.equals(teamFilter, ignoreCase = true)) continue
            if (!pin.lat.isFinite() || !pin.lng.isFinite()) continue
            val d = RoutingEngine.haversineMeters(anchor.first, anchor.second, pin.lat, pin.lng)
            if (d < bestDistMeters) {
                bestDistMeters = d
                bestPin = pin
            }
        }

        val target = bestPin
        if (target == null) {
            AppToast.show(activity, AppStrings.noPendingPinsInVisible(activity))
            return
        }

        val targetZoom = maxOf(getBackend()?.getZoom() ?: 16.0, 16.5)
        getBackend()?.setCamera(target.lat, target.lng, targetZoom, animate = true)
        selectPinAndOpenCard(target, zoomIfFar = false)
        val distText = formatDistanceShort(bestDistMeters, getSpeedUnit())
        AppToast.show(activity, AppStrings.jumpedToNearestPending(activity, target.name, distText))
    }

    fun handleSyncedSnapshotForDeepLinkAndAutoZoom(snap: FolderIndexSnapshot) {
        val waitingId = viewModel.pendingSharedPinId
        if (waitingId != null) {
            val matched = snap.pinById[waitingId]
            if (matched != null) {
                viewModel.pendingSharedPinId = null
                viewModel.hasAutoZoomedInitial = true
                ensurePinVisibleOnMap(matched)
                selectPinAndOpenCard(matched, zoomIfFar = true)
                return
            }
        }
        if (!viewModel.hasAutoZoomedInitial && (snap.pins.isNotEmpty() || snap.tracks.isNotEmpty())) {
            viewModel.hasAutoZoomedInitial = true
            zoomToKmlBounds(collectLayerLatLngs(snap.pins, snap.tracks))
        }
    }

    fun updateSentToggleUi() {
        val p = currentPalette()
        val hasStatusFilter = !viewModel.visibleStatuses.containsAll(MapViewModel.ALL_STATUSES)
        val folderFilter = viewModel.folderColumnFilter
        val hasTeamFilter = viewModel.selectedTeamFilter.isNotBlank() || folderFilter != null
        val hasAnyFilter = hasStatusFilter || viewModel.hideSentPins || hasTeamFilter
        if (!hasAnyFilter) {
            lastSentTogglePillText = ""
            UiAnimations.animateSpeedBadgeVisibility(btnSentToggle, false)
            updateFilterIconTint()
            return
        }
        val parts = mutableListOf<String>()
        if (hasStatusFilter) {
            if (viewModel.visibleStatuses.isEmpty()) {
                parts.add("Hidden")
            } else {
                if ("pending" in viewModel.visibleStatuses) parts.add(AppStrings.pending(activity))
                if ("done" in viewModel.visibleStatuses) parts.add(AppStrings.done(activity))
                if ("issue" in viewModel.visibleStatuses) parts.add(AppStrings.issue(activity))
            }
        }
        if (viewModel.hideSentPins) parts.add("Unsent")
        if (viewModel.selectedTeamFilter.isNotBlank()) {
            parts.add(if (viewModel.selectedTeamFilter == TEAM_FILTER_UNASSIGNED) "Unassigned" else viewModel.selectedTeamFilter)
        }
        if (folderFilter != null) {
            val first = folderFilter.values.firstOrNull().orEmpty().take(18)
            val more = folderFilter.values.size - 1
            parts.add(if (more > 0) "$first +$more" else first)
        }
        val pillColor = when {
            viewModel.visibleStatuses == setOf("pending") && !viewModel.hideSentPins && !hasTeamFilter -> Color.parseColor(PinStatus.PENDING.colorHex)
            viewModel.visibleStatuses == setOf("done") && !viewModel.hideSentPins && !hasTeamFilter -> Color.parseColor(PinStatus.DONE.colorHex)
            viewModel.visibleStatuses == setOf("issue") && !viewModel.hideSentPins && !hasTeamFilter -> Color.parseColor(PinStatus.ISSUE.colorHex)
            else -> p.accentPrimary
        }
        val nextText = "${parts.joinToString(" • ")} ×"
        val wasVisible = btnSentToggle.visibility == View.VISIBLE
        btnSentToggle.text = nextText
        btnSentToggle.setTextColor(Color.WHITE)
        DesignSystem.applyFloatingControl(activity, btnSentToggle, p, 22f, 6f, activeFillColor = pillColor)
        if (!wasVisible) {
            lastSentTogglePillText = nextText
            UiAnimations.animateSpeedBadgeVisibility(btnSentToggle, true)
        } else if (nextText != lastSentTogglePillText) {
            lastSentTogglePillText = nextText
            UiAnimations.animateScalePop(btnSentToggle, 0.90f, 150L)
        }
        updateFilterIconTint()
    }

    fun activeLocalSentCount(): Int {
        val sentIds = DevicePrefs.getLocalSentPinIds(activity)
        if (sentIds.isEmpty()) return 0
        return viewModel.folderSnapshot.pins.count { it.id in sentIds }
    }

    fun toggleLassoMode(enabled: Boolean) {
        if (enabled && isFullScreenMapMode()) setFullScreenMapMode(false, false)
        if (enabled && viewModel.isRulerMode) toggleRulerMode(false)
        viewModel.applyLassoMode(enabled)
        lastLassoAllInsideIds = emptyList()
        if (enabled) {
            undoController.dismiss(animate = false)
            hideInScreenSheet()
            UiAnimations.fadeShow(bottomDock, 160L)
            UiAnimations.hideSlideBottom(bottomNavDock, 115L)
            UiAnimations.showSlideBottom(lassoCard)
            lassoOverlay.visibility = View.VISIBLE
            lassoOverlay.clearLoop()
            updateLassoUi()
        } else {
            lassoOverlay.clearLoop()
            lassoOverlay.visibility = View.GONE
            UiAnimations.hideSlideBottom(lassoCard)
            if (viewModel.activeNavRoute == null && !viewModel.isRulerMode) UiAnimations.showSlideBottom(bottomNavDock)
        }
        applyMapChromeTheme()
    }

    fun toggleLassoMoveMapMode() {
        if (!viewModel.isLassoMode) return
        viewModel.lassoMoveMapMode = !viewModel.lassoMoveMapMode
        if (viewModel.lassoMoveMapMode) {
            viewModel.clearLassoSelection()
            lassoOverlay.clearLoop()
            lassoOverlay.visibility = View.GONE
        } else {
            lassoOverlay.visibility = View.VISIBLE
        }
        updateLassoUi()
    }

    /** [forgetCircle] also drops the last circled pins (Redraw); a map move keeps them for Teams/Reset. */
    fun clearLassoSelection(forgetCircle: Boolean = false) {
        if (forgetCircle) lastLassoAllInsideIds = emptyList()
        viewModel.clearLassoSelection()
        lassoOverlay.clearLoop()
        updateLassoUi()
    }

    fun handleLassoLoopCompleted(poly: List<PointF>) {
        val backend = getBackend() ?: return
        val snap = viewModel.folderSnapshot
        val hiddenLayerIds = DevicePrefs.getHiddenLayerIds(activity)
        val sentIds = if (viewModel.hideSentPins) DevicePrefs.getLocalSentPinIds(activity) else emptySet()
        val teamFilter = viewModel.selectedTeamFilter
        val folderExcluded = viewModel.folderFilterExcludedIds()
        val excludedIds = if (teamFilter.isBlank() && folderExcluded.isEmpty()) {
            sentIds
        } else {
            val ex = HashSet<String>(sentIds.size + snap.pins.size / 2)
            ex.addAll(sentIds)
            ex.addAll(folderExcluded)
            for (p in snap.pins) {
                if (!p.matchesTeamFilter(teamFilter)) ex.add(p.id)
            }
            ex
        }
        val geoPoly = DoubleArray(poly.size * 2)
        for (i in poly.indices) {
            val ll = backend.fromScreenPoint(poly[i].x, poly[i].y) ?: return
            geoPoly[i * 2] = ll.second
            geoPoly[i * 2 + 1] = ll.first
        }
        val inside = RustCoreBridge.filterPinsInGeoPolygon(
            version = snap.dataVersion,
            pins = snap.pins,
            hiddenLayerIds = hiddenLayerIds,
            sentIds = excludedIds,
            visibleStatuses = viewModel.visibleStatuses,
            geoPolyLngLat = geoPoly
        ) ?: emptyList()
        if (inside.isEmpty()) {
            lastLassoAllInsideIds = emptyList()
            viewModel.clearLassoSelection()
            lassoOverlay.clearLoop()
            updateLassoUi()
            AppToast.show(activity, "No visible pins inside circle")
            return
        }
        lastLassoAllInsideIds = inside.map { it.id }
        val localSentSet = if (viewModel.hideSentPins) sentIds else DevicePrefs.getLocalSentPinIds(activity)
        val unsentInside = inside.filter { it.id !in localSentSet }
        if (unsentInside.isEmpty()) {
            // lastLassoAllInsideIds stays set, so Reset and Teams still act on these pins.
            viewModel.clearLassoSelection()
            lassoOverlay.clearLoop()
            updateLassoUi()
            AppToast.show(activity, "All ${inside.size} pins inside are already marked sent")
            return
        }
        viewModel.lassoPendingPinIds = unsentInside.map { it.id }
        UiAnimations.hapticConfirm(lassoCard)
        updateLassoUi()
    }

    fun confirmLassoMarkSent() {
        val pendingIds = viewModel.lassoPendingPinIds
        if (pendingIds.isEmpty()) {
            AppToast.show(activity, AppStrings.lassoDrawFirst(activity))
            return
        }
        val batch = pendingIds.toList()
        DevicePrefs.addLocalSentPinIds(activity, batch)
        viewModel.sentUndoStack.add(batch)
        viewModel.clearLassoSelection()
        lassoOverlay.clearLoop()
        updateSentToggleUi()
        updateLassoUi()
        getBackend()?.renderMapData()
        AppToast.show(activity, "Marked ${batch.size} pin${if (batch.size == 1) "" else "s"} as sent (local only)")
    }

    fun undoLastLassoMark() {
        if (viewModel.sentUndoStack.isEmpty()) return
        val lastBatch = viewModel.sentUndoStack.removeAt(viewModel.sentUndoStack.lastIndex)
        DevicePrefs.removeLocalSentPinIds(activity, lastBatch)
        updateSentToggleUi()
        updateLassoUi()
        getBackend()?.renderMapData()
        AppToast.show(activity, AppStrings.undidSentPins(activity, lastBatch.size))
    }

    /** Pins inside the last circle that have a sent mark or a team (what Reset would clear). */
    private fun circledResetTargets(): Triple<List<PinItem>, Set<String>, List<PinItem>> {
        val byId = viewModel.folderSnapshot.pinById
        val circled = lastLassoAllInsideIds.mapNotNull { byId[it] }
        val sentIds = DevicePrefs.getLocalSentPinIds(activity)
        val sentInside = circled.asSequence().map { it.id }.filter { it in sentIds }.toHashSet()
        val teamedInside = circled.filter { it.assignedTeam.isNotBlank() }
        return Triple(circled, sentInside, teamedInside)
    }

    /** Reset only the circled pins: clear their sent marks and their team, then clear the circle. */
    fun confirmResetCircledPins() {
        if (lastLassoAllInsideIds.isEmpty()) {
            AppToast.show(activity, AppStrings.lassoDrawFirst(activity))
            return
        }
        val (circled, sentInside, teamedInside) = circledResetTargets()
        val affected = (sentInside + teamedInside.map { it.id }).size
        if (affected == 0) {
            AppToast.show(activity, AppStrings.lassoNothingToReset(activity))
            return
        }
        showThemedDialog(
            themedDialogBuilder(AppStrings.lassoResetTitle(activity, circled.size))
                .setMessage(AppStrings.lassoResetMsg(activity, sentInside.size, teamedInside.size))
                .setPositiveButton(AppStrings.reset(activity)) { _, _ ->
                    if (sentInside.isNotEmpty()) {
                        DevicePrefs.removeLocalSentPinIds(activity, sentInside.toList())
                        val kept = viewModel.sentUndoStack
                            .map { batch -> batch.filterNot { it in sentInside } }
                            .filter { it.isNotEmpty() }
                        viewModel.sentUndoStack.clear()
                        viewModel.sentUndoStack.addAll(kept)
                    }
                    if (teamedInside.isNotEmpty()) onClearLassoTeams?.invoke(teamedInside)
                    lastLassoAllInsideIds = emptyList()
                    viewModel.clearLassoSelection()
                    lassoOverlay.clearLoop()
                    updateSentToggleUi()
                    updateLassoUi()
                    getBackend()?.renderMapData()
                    AppToast.show(activity, AppStrings.lassoResetDone(activity, affected))
                }
                .setNegativeButton(AppStrings.cancel(activity), null)
                .create(),
            true
        )
    }

    fun updateLassoUi() {
        val p = currentPalette()
        val sel = viewModel.lassoPendingPinIds.size
        val totalSent = activeLocalSentCount()
        btnLassoRedraw.text = AppStrings.lassoRedraw(activity)
        btnLassoUndo.text = AppStrings.lassoUndo(activity)
        btnLassoReset.text = AppStrings.lassoReset(activity)
        btnLassoDispatch?.text = AppStrings.lassoTeams(activity)
        btnLassoStatus?.text = AppStrings.statusBtn(activity)
        if (viewModel.lassoMoveMapMode) {
            btnLassoModeToggle.text = AppStrings.lassoDraw(activity)
            btnLassoModeToggle.setTextColor(Color.WHITE)
            UiAnimations.applyRoundedRipple(activity, btnLassoModeToggle, p.green, 10f, isDark = true)
            tvLassoTitle.text = AppStrings.lassoMoveTitle(activity)
            tvLassoSubtitle.text = AppStrings.lassoMoveSub(activity)
            btnLassoMarkSent.text = AppStrings.lassoMarkSent(activity)
            btnLassoMarkSent.alpha = 0.45f
            btnLassoDispatch?.alpha = 0.45f
            btnLassoStatus?.alpha = 0.45f
            btnLassoRedraw.alpha = 0.45f
        } else {
            btnLassoModeToggle.text = AppStrings.lassoMoveMap(activity)
            btnLassoModeToggle.setTextColor(p.accent)
            UiAnimations.applyRoundedRipple(activity, btnLassoModeToggle, p.accentSoft, 10f, p.isDark)
            val hasAnyInside = sel > 0 || lastLassoAllInsideIds.isNotEmpty()
            if (sel > 0) {
                tvLassoTitle.text = AppStrings.lassoSelectedTitle(activity, sel)
                tvLassoSubtitle.text = AppStrings.lassoSelectedSub(activity, totalSent)
                btnLassoMarkSent.text = AppStrings.lassoSentCount(activity, sel)
                btnLassoMarkSent.alpha = 1f
                btnLassoDispatch?.alpha = 1f
                btnLassoStatus?.alpha = 1f
                btnLassoRedraw.alpha = 1f
            } else {
                tvLassoTitle.text = AppStrings.lassoDrawTitle(activity)
                tvLassoSubtitle.text = AppStrings.lassoDrawSub(activity, totalSent)
                btnLassoMarkSent.text = AppStrings.lassoMarkSent(activity)
                btnLassoMarkSent.alpha = 0.45f
                btnLassoDispatch?.alpha = if (hasAnyInside) 1f else 0.45f
                btnLassoStatus?.alpha = if (hasAnyInside) 1f else 0.45f
                btnLassoRedraw.alpha = 0.45f
            }
        }
        btnLassoUndo.alpha = if (viewModel.sentUndoStack.isNotEmpty()) 1f else 0.4f
        val canReset = lastLassoAllInsideIds.isNotEmpty() && circledResetTargets().let { (_, sent, teamed) ->
            sent.isNotEmpty() || teamed.isNotEmpty()
        }
        btnLassoReset.alpha = if (canReset) 1f else 0.4f
    }

    fun toggleRulerMode(enabled: Boolean) {
        if (enabled && isFullScreenMapMode()) setFullScreenMapMode(false, false)
        if (enabled && viewModel.isLassoMode) toggleLassoMode(false)
        viewModel.applyRulerMode(enabled)
        if (enabled) {
            undoController.dismiss(animate = false)
            hideInScreenSheet()
            UiAnimations.fadeShow(bottomDock, 160L)
            UiAnimations.hideSlideBottom(bottomNavDock, 115L)
            UiAnimations.showSlideBottom(rulerCard)
            updateRulerUi()
        } else {
            UiAnimations.hideSlideBottom(rulerCard)
            if (viewModel.activeNavRoute == null && !viewModel.isLassoMode) UiAnimations.showSlideBottom(bottomNavDock)
        }
        applyMapChromeTheme()
        getBackend()?.syncOverlays()
    }

    fun addRulerPoint(latLng: LatLng) {
        viewModel.addRulerPoint(latLng.latitude, latLng.longitude)
        UiAnimations.hapticTick(rulerCard)
        
        updateRulerUi()
        getBackend()?.syncOverlays()
    }

    fun undoRulerPoint() {
        if (viewModel.undoRulerPoint()) {
            updateRulerUi()
            getBackend()?.syncOverlays()
        }
    }

    fun resetRulerPoints() {
        viewModel.clearRulerPoints()
        updateRulerUi()
        getBackend()?.syncOverlays()
    }

    /** Switches the ruler between path length and a closed shape with its area. */
    fun toggleRulerArea() {
        viewModel.isRulerAreaMode = !viewModel.isRulerAreaMode
        UiAnimations.hapticTick(rulerCard)
        updateRulerUi()
        getBackend()?.syncOverlays()
    }

    fun updateRulerUi() {
        val pts = viewModel.rulerPoints
        val areaMode = viewModel.isRulerAreaMode
        val closed = areaMode && pts.size >= 3
        var totalMeters = 0.0
        for (i in 0 until pts.size - 1) {
            val a = pts[i]
            val b = pts[i + 1]
            totalMeters += RoutingEngine.haversineMeters(a.lat, a.lng, b.lat, b.lng)
        }
        if (closed) {
            val a = pts[pts.size - 1]
            val b = pts[0]
            totalMeters += RoutingEngine.haversineMeters(a.lat, a.lng, b.lat, b.lng)
        }
        val unit = getSpeedUnit()
        val lengthText = when {
            pts.size < 2 -> if (unit == SpeedUnit.IMPERIAL) "0 ft" else "0 m"
            unit == SpeedUnit.IMPERIAL -> {
                val ft = totalMeters * 3.28084
                val mi = totalMeters / 1609.344
                when {
                    ft < 1000.0 -> "${ft.roundToInt()} ft"
                    mi < 10.0 -> "${"%.2f".format(Locale.US, mi)} mi"
                    else -> "${"%.1f".format(Locale.US, mi)} mi"
                }
            }
            totalMeters < 1000.0 -> "${totalMeters.roundToInt()} m"
            totalMeters < 10000.0 -> "${"%.2f".format(Locale.US, totalMeters / 1000.0)} km"
            else -> "${"%.1f".format(Locale.US, totalMeters / 1000.0)} km"
        }
        if (closed) {
            tvRulerDistance.text = formatArea(polygonAreaSqMeters(pts), unit)
            tvRulerSubtitle.text = AppStrings.rulerPerimeter(activity, lengthText, pts.size)
        } else {
            tvRulerDistance.text = lengthText
            tvRulerSubtitle.text = when {
                pts.isEmpty() -> AppStrings.rulerTapPoint1(activity)
                areaMode -> AppStrings.rulerAreaNeeds3(activity)
                pts.size == 1 -> AppStrings.rulerTapNext(activity)
                else -> AppStrings.rulerTotalPoints(activity, pts.size)
            }
        }
        btnRulerArea.text = if (areaMode) AppStrings.rulerDistance(activity) else AppStrings.rulerArea(activity)
        btnRulerArea.visibility = if (pts.size >= 3 || areaMode) View.VISIBLE else View.GONE
        btnRulerUndo.alpha = if (pts.isNotEmpty()) 1.0f else 0.35f
        btnRulerReset.visibility = if (pts.isNotEmpty()) View.VISIBLE else View.GONE
    }

    /**
     * Area of the shape in square metres: the points are projected onto a flat plane around
     * their mean latitude and summed with the shoelace formula. Accurate to well under 1 %
     * for field-sized shapes (up to tens of kilometres across).
     */
    private fun polygonAreaSqMeters(pts: List<GeoPoint>): Double {
        if (pts.size < 3) return 0.0
        val r = 6_371_008.8
        val lat0 = Math.toRadians(pts.sumOf { it.lat } / pts.size)
        val lng0 = pts[0].lng
        val kx = r * Math.cos(lat0)
        var sum = 0.0
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            val ax = Math.toRadians(a.lng - lng0) * kx
            val ay = Math.toRadians(a.lat) * r
            val bx = Math.toRadians(b.lng - lng0) * kx
            val by = Math.toRadians(b.lat) * r
            sum += ax * by - bx * ay
        }
        return Math.abs(sum) / 2.0
    }

    private fun formatArea(sqMeters: Double, unit: SpeedUnit): String {
        if (unit == SpeedUnit.IMPERIAL) {
            val sqFt = sqMeters * 10.7639
            val acres = sqMeters / 4046.8564
            return when {
                acres < 1.0 -> "${"%,d".format(Locale.US, sqFt.roundToInt())} ft²"
                acres < 100.0 -> "${"%.2f".format(Locale.US, acres)} ac"
                else -> "${"%,.1f".format(Locale.US, acres)} ac"
            }
        }
        val ha = sqMeters / 10_000.0
        return when {
            ha < 1.0 -> "${"%,d".format(Locale.US, sqMeters.roundToInt())} m²"
            ha < 100.0 -> "${"%.2f".format(Locale.US, ha)} ha"
            else -> "${"%,.1f".format(Locale.US, ha)} ha"
        }
    }

    fun selectPinAndOpenCard(pin: PinItem, zoomIfFar: Boolean = false) {
        // The tapped pin is 1 of N; "Next" then goes through the others.
        val stacked = findExactStackedPins(pin).let { all -> listOf(pin) + all.filter { it.id != pin.id } }
        viewModel.selectPin(pin.id, stacked.map { it.id })
        viewModel.selectedMarkerGeoPoint = GeoPoint(pin.lat, pin.lng)
        getBackend()?.syncOverlays()
        val currentZoom = getBackend()?.getZoom() ?: 15.0
        val targetZoom = if (zoomIfFar) currentZoom.coerceAtLeast(15.8) else currentZoom
        centerUpperHalf(
            LatLng(pin.lat, pin.lng),
            targetZoom,
            bottomPadDp = if (stacked.size > 1) 340 else 285
        )
        showPinCard(pin, false)
    }

    fun findExactStackedPins(pin: PinItem): List<PinItem> {
        val hiddenLayerIds = DevicePrefs.getHiddenLayerIds(activity)
        val sentIds = if (viewModel.hideSentPins) DevicePrefs.getLocalSentPinIds(activity) else emptySet()
        val teamFilter = viewModel.selectedTeamFilter
        val folderExcluded = viewModel.folderFilterExcludedIds()
        val excludedIds = if (teamFilter.isBlank() && folderExcluded.isEmpty()) {
            sentIds
        } else {
            val ex = HashSet<String>(sentIds.size + 64)
            ex.addAll(sentIds)
            ex.addAll(folderExcluded)
            for (p in viewModel.folderSnapshot.pins) {
                if (!p.matchesTeamFilter(teamFilter)) ex.add(p.id)
            }
            ex
        }
        return findExactStackedPinsFromSnapshot(
            snapshot = viewModel.folderSnapshot,
            pin = pin,
            hiddenLayerIds = hiddenLayerIds,
            visibleStatuses = viewModel.visibleStatuses,
            sentIds = excludedIds
        )
    }

    fun clearSelectedMarker() {
        val hadSelection = viewModel.selectedPinId != null || viewModel.selectedMarkerGeoPoint != null
        viewModel.clearSelection()
        viewModel.pendingSharedPinId = null
        getBackend()?.setSelectedCoordinate(null, null)
        if (hadSelection) {
            getBackend()?.syncOverlays()
        }
    }

    fun centerUpperHalf(target: LatLng, zoom: Double, bottomPadDp: Int = 270) {
        getBackend()?.setCameraAboveInset(target.latitude, target.longitude, zoom, dp(bottomPadDp), animate = true)
    }

    fun resetMapPadding() {}

    fun handleDeepLinkIntent(intent: Intent?) {
        val incoming = intent ?: return
        val data = incoming.data ?: incoming.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri ?: return
        incoming.data = null
        incoming.clipData = null

        val scheme = data.scheme?.lowercase() ?: ""
        val host = data.host?.lowercase() ?: ""
        val path = data.path?.lowercase() ?: ""

        if (scheme == "content" || scheme == "file") {
            onImportUri(data)
            return
        }

        if ((scheme == "terrasync" && host == "pin") ||
            (scheme == "https" && host == "thamirakkurd.github.io" && path.startsWith("/terrasync/pin"))
        ) {
            val lat = data.getQueryParameter("lat")?.toDoubleOrNull()
            val lng = data.getQueryParameter("lng")?.toDoubleOrNull()
            val rawName = data.getQueryParameter("name")?.trim().orEmpty()
            val pinId = data.getQueryParameter("id")?.trim().orEmpty()
            if (lat != null && lng != null && lat in -90.0..90.0 && lng in -180.0..180.0) {
                viewModel.hasAutoZoomedInitial = true
                val target = SharedPinTarget(
                    lat = lat,
                    lng = lng,
                    name = rawName.ifBlank { "Selected Location" },
                    pinId = pinId,
                    sourceHint = "Shared via TerraSync",
                    hasExplicitLabel = rawName.isNotBlank()
                )
                if (getBackend() != null) openSharedPinTarget(target) else pendingSharedPin = target
            }
            return
        }

        if (GeoIntentParser.isSupportedLocationUri(data)) {
            viewModel.hasAutoZoomedInitial = true
            val parsed = GeoIntentParser.parse(data)
            if (parsed != null) {
                handleParsedLocationIntent(parsed)
            } else {
                AppToast.show(activity, "Could not read coordinates from link")
            }
            return
        }

        val code = data.getQueryParameter("code")
        if (!code.isNullOrBlank()) {
            onJoinShareCode(code)
        }
    }

    private fun handleParsedLocationIntent(parsed: ParsedLocationIntent) {
        if (parsed.needsRedirectResolution && parsed.originalUrl.isNotBlank()) {
            AppToast.show(activity, "Opening shared location...")
            AppExecutors.batchIoExecutor.execute {
                val resolved = GeoIntentParser.resolveRedirectAndParse(parsed.originalUrl)
                AppExecutors.postMain {
                    if (!isActivityAlive()) return@postMain
                    if (resolved != null && !resolved.needsRedirectResolution) {
                        handleParsedLocationIntent(resolved)
                    } else {
                        AppToast.show(activity, "Unable to resolve shared map link", long = true)
                    }
                }
            }
            return
        }

        if (parsed.hasValidCoordinates) {
            val lat = parsed.lat!!
            val lng = parsed.lng!!
            val hasLabel = parsed.label.isNotBlank()
            val target = SharedPinTarget(
                lat = lat,
                lng = lng,
                name = if (hasLabel) parsed.label else "Selected Location",
                pinId = "",
                zoom = parsed.zoom,
                sourceHint = parsed.sourceHint,
                hasExplicitLabel = hasLabel
            )
            if (getBackend() != null) openSharedPinTarget(target) else pendingSharedPin = target
            return
        }

        if (parsed.searchQuery.isNotBlank()) {
            AppToast.show(activity, "Searching \"${parsed.searchQuery}\"...")
            val center = getBackend()?.getCenterLatLng()?.let { LatLng(it.first, it.second) }
            RoutingEngine.searchPlaces(parsed.searchQuery, center?.latitude, center?.longitude) { places, err ->
                AppExecutors.postMain {
                    if (!isActivityAlive()) return@postMain
                    val top = places.firstOrNull()
                    if (top != null) {
                        val resolvedName = top.title.ifBlank { parsed.searchQuery }
                        val target = SharedPinTarget(
                            lat = top.lat,
                            lng = top.lng,
                            name = resolvedName,
                            pinId = "",
                            zoom = parsed.zoom ?: 16.0,
                            sourceHint = top.subtitle.ifBlank { parsed.sourceHint },
                            hasExplicitLabel = resolvedName.isNotBlank()
                        )
                        if (getBackend() != null) openSharedPinTarget(target) else pendingSharedPin = target
                    } else {
                        AppToast.show(activity, err ?: "No location found for \"${parsed.searchQuery}\"", long = true)
                    }
                }
            }
        }
    }

    fun ensurePinVisibleOnMap(pin: PinItem) {
        var changed = false
        if (!DevicePrefs.isLayerVisible(activity, pin.layerId)) {
            DevicePrefs.setLayerVisible(activity, pin.layerId, true)
            changed = true
        }
        val normStatus = PinStatus.fromRaw(pin.status).key
        if (normStatus !in viewModel.visibleStatuses) {
            viewModel.visibleStatuses.add(normStatus)
            DevicePrefs.setVisibleStatuses(activity, viewModel.visibleStatuses)
            updateFilterIconTint()
            changed = true
            AppToast.show(activity, "Enabled ${statusLabel(normStatus)} filter to show pin")
        }
        if (viewModel.hideSentPins && DevicePrefs.isPinLocalSent(activity, pin.id)) {
            viewModel.hideSentPins = false
            DevicePrefs.setHideSentPins(activity, false)
            updateSentToggleUi()
            changed = true
            AppToast.show(activity, "Showing all pins to display sent pin")
        }
        if (pin.id in viewModel.folderFilterExcludedIds()) {
            viewModel.folderColumnFilter = null
            DevicePrefs.setFolderColumnFilter(activity, null)
            updateSentToggleUi()
            updateFilterIconTint()
            changed = true
            AppToast.show(activity, AppStrings.folderFilterClearedToShowPin(activity))
        }
        if (viewModel.selectedTeamFilter.isNotBlank() && !pin.matchesTeamFilter(viewModel.selectedTeamFilter)) {
            viewModel.selectedTeamFilter = ""
            DevicePrefs.setSelectedTeamFilter(activity, "")
            updateSentToggleUi()
            updateFilterIconTint()
            changed = true
            AppToast.show(activity, "Cleared team filter to show pin")
        }
        if (changed) getBackend()?.renderMapData()
    }

    private fun openSharedPinTarget(target: SharedPinTarget) {
        viewModel.hasAutoZoomedInitial = true
        if (isFullScreenMapMode()) setFullScreenMapMode(false, false)
        if (viewModel.isFollowingGps) {
            viewModel.isFollowingGps = false
            gpsController.updateLocationIconTint()
        }
        if (pageOverlayContainer.visibility == View.VISIBLE) {
            closeFullPage()
        }
        if (viewModel.isRulerMode) toggleRulerMode(false)
        if (viewModel.isLassoMode) toggleLassoMode(false)

        val matched = if (target.pinId.isNotBlank()) viewModel.folderSnapshot.pinById[target.pinId] else null
        if (matched != null) {
            viewModel.pendingSharedPinId = null
            ensurePinVisibleOnMap(matched)
            selectPinAndOpenCard(matched, zoomIfFar = true)
            return
        }
        val destLatLng = LatLng(target.lat, target.lng)
        viewModel.pendingSharedPinId = target.pinId.ifBlank { null }
        val desiredZoom = (target.zoom ?: (getBackend()?.getZoom() ?: 15.0).coerceAtLeast(16.0)).coerceIn(4.0, 20.0)
        selectCoordinateOnMap(
            latLng = destLatLng,
            explicitTitle = if (target.hasExplicitLabel) target.name else null,
            fallbackSub = target.sourceHint,
            zoomTo = desiredZoom
        )
    }

    fun selectCoordinateOnMap(
        latLng: LatLng,
        explicitTitle: String?,
        fallbackSub: String = "",
        zoomTo: Double? = null
    ) {
        val cleanExplicit = explicitTitle?.trim().orEmpty()
        // "Finding address…" until the address arrives; "Selected Location" if none comes.
        val initialTitle = cleanExplicit.ifBlank { AppStrings.findingAddress(activity) }
        viewModel.selectTappedLocation(latLng.latitude, latLng.longitude, initialTitle, fallbackSub)
        getBackend()?.setSelectedCoordinate(latLng.latitude, latLng.longitude)
        getBackend()?.syncOverlays()

        if (zoomTo != null) {
            mapView.post {
                if (isActivityAlive()) {
                    centerUpperHalf(latLng, zoomTo)
                }
            }
        }

        showTappedPlaceCard(initialTitle, fallbackSub, latLng.latitude, latLng.longitude)

        pendingReverseGeocodeRunnable?.let { mapView.removeCallbacks(it) }
        RoutingEngine.cancelPendingReverseGeocode()
        val geoSeq = ++reverseGeocodeSeq
        val r = Runnable {
            if (!isActivityAlive() || geoSeq != reverseGeocodeSeq) return@Runnable
            RoutingEngine.reverseGeocode(latLng.latitude, latLng.longitude) { place ->
                // No address (offline, lookup failed): only replace "Finding address…".
                if (place != null || cleanExplicit.isBlank()) {
                    AppExecutors.postMain {
                        if (!isActivityAlive() || geoSeq != reverseGeocodeSeq) return@postMain
                        val curTapped = viewModel.tappedLocation
                        if (curTapped == null || curTapped.lat != latLng.latitude || curTapped.lng != latLng.longitude || viewModel.selectedPinId != null) {
                            return@postMain
                        }
                        if (isSheetHidden()) return@postMain
                        val bestTitle = when {
                            cleanExplicit.isNotBlank() -> cleanExplicit
                            place != null -> place.title
                            else -> AppStrings.selectedLocation(activity)
                        }
                        val bestSub = place?.subtitle.orEmpty().ifBlank { fallbackSub }
                        viewModel.tappedLocation = TappedLocationState(bestTitle, bestSub, latLng.latitude, latLng.longitude)
                        val unit = getSpeedUnit()
                        val distShort = gpsController.currentLocation?.let {
                            formatDistanceShort(RoutingEngine.haversineMeters(it.latitude, it.longitude, latLng.latitude, latLng.longitude), unit)
                        } ?: ""
                        onReverseGeocodeResult(latLng, bestTitle, bestSub, distShort)
                    }
                }
            }
        }
        pendingReverseGeocodeRunnable = r
        mapView.postDelayed(r, 180L)
    }

    fun collectLayerLatLngs(layerPins: List<PinItem>, layerTracks: List<TrackItem>): List<LatLng> {
        val snap = viewModel.folderSnapshot
        if (RustCoreBridge.isAvailable()) {
            if (layerPins === snap.pins && layerTracks === snap.tracks) {
                RustCoreBridge.computeResidentBounds(snap.dataVersion, snap.pins.size, snap.tracks.size, "")?.let { return it }
            } else if (layerPins.isNotEmpty() || layerTracks.isNotEmpty()) {
                val singleLid = layerPins.firstOrNull()?.layerId ?: layerTracks.firstOrNull()?.layerId
                if (singleLid != null &&
                    layerPins.size == (snap.pinsByLayerId[singleLid]?.size ?: 0) &&
                    layerTracks.size == (snap.tracksByLayerId[singleLid]?.size ?: 0) &&
                    layerPins.all { it.layerId == singleLid } &&
                    layerTracks.all { it.layerId == singleLid }
                ) {
                    RustCoreBridge.computeResidentBounds(snap.dataVersion, snap.pins.size, snap.tracks.size, singleLid)?.let { return it }
                }
            }
        }
        var minLat = Double.POSITIVE_INFINITY
        var maxLat = Double.NEGATIVE_INFINITY
        var minLng = Double.POSITIVE_INFINITY
        var maxLng = Double.NEGATIVE_INFINITY
        var count = 0
        for (p in layerPins) {
            if (p.lat.isFinite() && p.lng.isFinite() && p.lat in -90.0..90.0 && p.lng in -180.0..180.0) {
                if (p.lat < minLat) minLat = p.lat
                if (p.lat > maxLat) maxLat = p.lat
                if (p.lng < minLng) minLng = p.lng
                if (p.lng > maxLng) maxLng = p.lng
                count++
            }
        }
        for (t in layerTracks) {
            val raw = t.coords
            var start = 0
            val len = raw.length
            while (start < len) {
                val semi = raw.indexOf(';', start).let { if (it < 0) len else it }
                val comma = raw.indexOf(',', start)
                if (comma in (start + 1) until semi) {
                    val lng = raw.substring(start, comma).trim().toDoubleOrNull()
                    val lat = raw.substring(comma + 1, semi).trim().toDoubleOrNull()
                    if (lat != null && lng != null && lat.isFinite() && lng.isFinite() &&
                        lat in -90.0..90.0 && lng in -180.0..180.0
                    ) {
                        if (lat < minLat) minLat = lat
                        if (lat > maxLat) maxLat = lat
                        if (lng < minLng) minLng = lng
                        if (lng > maxLng) maxLng = lng
                        count++
                    }
                }
                start = semi + 1
            }
        }
        if (count == 0) return emptyList()
        return if (count == 1 || (maxLat - minLat < 1e-7 && maxLng - minLng < 1e-7)) {
            listOf(LatLng(minLat, minLng))
        } else {
            listOf(LatLng(minLat, minLng), LatLng(maxLat, maxLng))
        }
    }

    fun zoomToKmlBounds(pts: List<LatLng>, layerIdToReveal: String? = null) {
        if (layerIdToReveal != null && !DevicePrefs.isLayerVisible(activity, layerIdToReveal)) {
            DevicePrefs.setLayerVisible(activity, layerIdToReveal, true)
            getBackend()?.renderMapData()
        }
        val valid = pts.filter {
            it.latitude.isFinite() && it.longitude.isFinite() &&
                it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0
        }
        if (valid.isEmpty()) {
            if (layerIdToReveal != null) {
                AppToast.show(activity, "No coordinates found in this KML folder")
            }
            return
        }
        viewModel.hasAutoZoomedInitial = true
        if (viewModel.isFollowingGps) {
            viewModel.isFollowingGps = false
            gpsController.updateLocationIconTint()
        }
        pendingZoomPoints = valid
        flushPendingZoomIfReady()
    }

    fun flushPendingZoomIfReady() {
        val pts = pendingZoomPoints ?: return
        val b = getBackend() ?: return
        pendingZoomPoints = null
        var minLat = Double.POSITIVE_INFINITY; var maxLat = Double.NEGATIVE_INFINITY
        var minLng = Double.POSITIVE_INFINITY; var maxLng = Double.NEGATIVE_INFINITY
        pts.forEach { p ->
            if (p.latitude < minLat) minLat = p.latitude
            if (p.latitude > maxLat) maxLat = p.latitude
            if (p.longitude < minLng) minLng = p.longitude
            if (p.longitude > maxLng) maxLng = p.longitude
        }
        b.zoomToBounds(minLat, maxLat, minLng, maxLng)
    }

    private var lastLassoAllInsideIds: List<String> = emptyList()
    var onOptimizeLassoRoute: ((List<PinItem>) -> Unit)? = null
    var onDispatchLassoTeams: ((List<PinItem>) -> Unit)? = null
    var onClearLassoTeams: ((List<PinItem>) -> Unit)? = null
    var onLassoSetStatus: ((List<PinItem>, String, String) -> Unit)? = null
    var onRestorePinSnapshots: ((List<PinItem>) -> Unit)? = null

    /** Status for every circled pin (sent ones included): Done, Issue (reason asked once) or Pending. */
    fun showLassoStatusActions() {
        val ids = lastLassoAllInsideIds.ifEmpty { viewModel.lassoPendingPinIds }
        if (ids.isEmpty()) {
            AppToast.show(activity, AppStrings.lassoDrawFirst(activity))
            return
        }
        val byId = viewModel.folderSnapshot.pinById
        val selected = ids.mapNotNull { byId[it] }
        if (selected.isEmpty()) return
        val p = currentPalette()
        DesignSystem.showActionBottomSheet(
            ctx = activity,
            palette = p,
            title = AppStrings.updateSelected(activity, selected.size),
            subtitle = AppStrings.setStatusSelected(activity),
            actions = listOf(
                SheetActionItem(AppStrings.markDone(activity), R.drawable.ic_check, tintOverride = p.green) {
                    applyLassoStatus(selected, "done", "")
                },
                SheetActionItem(AppStrings.markIssue(activity), R.drawable.ic_info, tintOverride = DesignSystem.statusColor(p, PinStatus.ISSUE)) {
                    pickLassoIssueReason { reason -> applyLassoStatus(selected, "issue", reason) }
                },
                SheetActionItem(AppStrings.markPending(activity), R.drawable.ic_location_pin_glyph, tintOverride = DesignSystem.statusColor(p, PinStatus.PENDING)) {
                    applyLassoStatus(selected, "pending", "")
                }
            )
        )
    }

    private fun pickLassoIssueReason(onPicked: (String) -> Unit) {
        val presets = PlaceAndPinDialogController.ISSUE_PRESETS
        val labels = (presets.map { AppStrings.presetLabel(activity, it) } + AppStrings.otherNoteOption(activity)).toTypedArray()
        showThemedDialog(
            themedDialogBuilder(AppStrings.reportFieldIssue(activity))
                .setItems(labels) { _, which ->
                    if (which < presets.size) {
                        onPicked(presets[which])
                    } else {
                        askLassoCustomIssue(onPicked)
                    }
                }
                .setNegativeButton(AppStrings.cancel(activity), null)
                .create(),
            false
        )
    }

    private fun askLassoCustomIssue(onPicked: (String) -> Unit) {
        val p = currentPalette()
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(4))
        }
        val et = DesignSystem.createThemedEditText(activity, p, AppStrings.customIssueHint(activity))
        box.addView(et)
        val dlg = showThemedDialog(
            themedDialogBuilder(AppStrings.reportFieldIssue(activity))
                .setView(box)
                .setPositiveButton(AppStrings.saveIssue(activity), null)
                .setNegativeButton(AppStrings.cancel(activity), null)
                .create(),
            false
        )
        dlg.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
            val text = et.text?.toString()?.trim().orEmpty()
            if (text.isBlank()) {
                AppToast.show(activity, AppStrings.enterIssuePrompt(activity))
                return@setOnClickListener
            }
            dlg.dismiss()
            onPicked(text)
        }
    }

    private fun applyLassoStatus(pins: List<PinItem>, status: String, reason: String) {
        val save = onLassoSetStatus ?: return
        // Fresh copies from the snapshot: these are what Undo puts back.
        val byId = viewModel.folderSnapshot.pinById
        val previous = pins.mapNotNull { byId[it.id] }
        if (previous.isEmpty()) return
        UiAnimations.hapticConfirm(lassoCard)
        save(previous, status, reason)
        getBackend()?.renderMapData()
        updateLassoUi()
        val msg = when (status) {
            "done" -> "${AppStrings.markedDone(activity)} • ${AppStrings.updatedPins(activity, previous.size)}"
            "issue" -> "${AppStrings.markedIssue(activity)} • ${AppStrings.updatedPins(activity, previous.size)}"
            else -> AppStrings.updatedPins(activity, previous.size)
        }
        undoController.show(activity, previous.first(), msg) { _ ->
            onRestorePinSnapshots?.invoke(previous)
            getBackend()?.renderMapData()
            updateLassoUi()
            AppToast.show(activity, AppStrings.undone(activity))
        }
    }

    fun showLassoLongPressActions() {
        val ids = if (viewModel.lassoPendingPinIds.isNotEmpty()) viewModel.lassoPendingPinIds else lastLassoAllInsideIds
        if (ids.isEmpty()) {
            AppToast.show(activity, "Draw a lasso around pins first")
            return
        }
        val byId = viewModel.folderSnapshot.pinById
        val selected = ids.mapNotNull { byId[it] }
        if (selected.isEmpty()) return
        DesignSystem.showActionBottomSheet(
            ctx = activity,
            palette = currentPalette(),
            title = AppStrings.lassoZoneTitle(activity, selected.size),
            subtitle = AppStrings.lassoZoneSub(activity),
            actions = listOf(
                SheetActionItem(
                    title = AppStrings.lassoAssignTeams(activity, selected.size),
                    iconRes = R.drawable.ic_download
                ) {
                    toggleLassoMode(false)
                    onDispatchLassoTeams?.invoke(selected)
                },
                SheetActionItem(
                    title = AppStrings.lassoSmartRoute(activity, selected.size),
                    iconRes = R.drawable.ic_my_location
                ) {
                    toggleLassoMode(false)
                    onOptimizeLassoRoute?.invoke(selected)
                }
            )
        )
    }

    fun destroy() {
        reverseGeocodeSeq++
        pendingReverseGeocodeRunnable?.let { mapView.removeCallbacks(it) }
        pendingReverseGeocodeRunnable = null
        pendingSharedPin = null
        pendingZoomPoints = null
    }
}
