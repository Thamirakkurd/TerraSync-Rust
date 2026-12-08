package com.terrasync.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Owns folder-level workflows: KML/CSV export dialogs, visible-folders WhatsApp Daily Reports,
 * rename/delete cloud & local folders, share-code join dialogs, Combine Folders, KML/KMZ import,
 * and Local -> Cloud upload conversion.
 */
/** Above this many pins, uploading a folder to the cloud warns that the paid Firebase plan is needed. */
private const val LARGE_CLOUD_FOLDER_PINS = 3_000
private const val CLOUD_UPLOAD_PASSWORD_SHA256 = "38e4560a01d034d65a8f88de2b1ce9c62bb9101fbab71061f3745af1db98ea27"

class FolderActionsController(
    private val activity: AppCompatActivity,
    private val viewModel: MapViewModel,
    private val repository: TerraSyncRepository,
    private val dp: (Int) -> Int,
    private val currentPalette: () -> ThemePalette,
    private val themedDialogBuilder: (String) -> AlertDialog.Builder,
    private val showThemedDialog: (AlertDialog, Boolean) -> AlertDialog,
    private val isActivityAlive: () -> Boolean,
    private val safeStartActivity: (Intent, String) -> Unit,
    private val showDailyReport: (LayerItem, List<PinItem>, List<TrackItem>, String?) -> Unit,
    private val refreshJoinedSync: () -> Unit,
    private val collectLayerLatLngs: (List<PinItem>, List<TrackItem>) -> List<LatLng>,
    private val zoomToKmlBounds: (List<LatLng>, String?) -> Unit,
    private val notifySyncError: (String) -> Unit
) {

    private val uploadingLayerIds = mutableSetOf<String>()

    var onSplitIntoTeams: ((LayerItem, List<PinItem>) -> Unit)? = null

    fun showExportKmlDialog(layer: LayerItem, layerPins: List<PinItem>, layerTracks: List<TrackItem>) {
        val sentIds = DevicePrefs.getLocalSentPinIds(activity)
        var sentInLayer = 0
        val unsentPins = ArrayList<PinItem>(layerPins.size)
        val pendingPins = ArrayList<PinItem>()
        val pendingUnsentPins = ArrayList<PinItem>()
        val issuePins = ArrayList<PinItem>()
        val donePins = ArrayList<PinItem>()
        for (p in layerPins) {
            val isSent = p.id in sentIds
            if (isSent) sentInLayer++ else unsentPins.add(p)
            when (PinStatus.fromRaw(p.status)) {
                PinStatus.PENDING -> {
                    pendingPins.add(p)
                    if (!isSent) pendingUnsentPins.add(p)
                }
                PinStatus.ISSUE -> issuePins.add(p)
                PinStatus.DONE -> donePins.add(p)
            }
        }

        val entries = mutableListOf(
            Triple("All Pins (${layerPins.size})", layerPins, ""),
            Triple("Done Only (${donePins.size})", donePins, "Done"),
            Triple("Pending Only (${pendingPins.size})", pendingPins, "Pending"),
            Triple("Issues Only (${issuePins.size})", issuePins, "Issues")
        )
        if (sentInLayer > 0) {
            entries.add(Triple("Unsent Only (${unsentPins.size})", unsentPins, "Unsent"))
            entries.add(Triple("Pending & Unsent (${pendingUnsentPins.size})", pendingUnsentPins, "Pending_Unsent"))
        }

        val p = currentPalette()
        val sheetActions = entries.map { (label, subset, suffix) ->
            SheetActionItem(
                title = label,
                iconRes = R.drawable.ic_download
            ) {
                val tracksToExport = if (suffix.isEmpty()) layerTracks else emptyList()
                if (subset.isEmpty() && tracksToExport.isEmpty()) {
                    AppToast.show(activity, "No matching pins to export")
                } else {
                    KmlCsvExporter.exportAndShareKml(activity, layer, subset, tracksToExport, suffix)
                }
            }
        }.toMutableList()
        val splitCb = onSplitIntoTeams
        if (splitCb != null && layerPins.size >= 2) {
            sheetActions.add(
                SheetActionItem(
                    title = "Split Into N Teams (${layerPins.size} pins)",
                    iconRes = R.drawable.ic_download
                ) {
                    splitCb.invoke(layer, layerPins)
                }
            )
        }
        DesignSystem.showActionBottomSheet(
            ctx = activity,
            palette = p,
            title = "Export KML",
            subtitle = layer.name,
            actions = sheetActions
        )
    }

    fun showVisibleFoldersDailyReportDialog() {
        val snap = viewModel.folderSnapshot
        val hiddenIds = DevicePrefs.getHiddenLayerIds(activity)
        val visibleLayers = snap.layers.filter { it.id !in hiddenIds }
        if (visibleLayers.isEmpty()) {
            AppToast.show(activity, "No visible folders on the map")
            return
        }
        if (visibleLayers.size == 1) {
            val only = visibleLayers.first()
            showDailyReport(
                only,
                snap.pinsByLayerId[only.id].orEmpty(),
                snap.tracksByLayerId[only.id].orEmpty(),
                null
            )
            return
        }
        val visibleLayerIds = visibleLayers.mapTo(HashSet(visibleLayers.size)) { it.id }
        val scopedPins = ArrayList<PinItem>()
        val scopedTracks = ArrayList<TrackItem>()
        for (layer in visibleLayers) {
            snap.pinsByLayerId[layer.id]?.let { scopedPins.addAll(it) }
            snap.tracksByLayerId[layer.id]?.let { scopedTracks.addAll(it) }
        }
        val hasLocal = visibleLayers.any { LocalFolderStore.isLocalLayerId(it.id) }
        val cloudLayersVisible = visibleLayers.filterNot { LocalFolderStore.isLocalLayerId(it.id) }
        val allCloudLive = cloudLayersVisible.isNotEmpty() && cloudLayersVisible.all { repository.syncRepo.isLayerLive(it.id) }
        val syncBadge = when {
            cloudLayersVisible.isEmpty() -> "Local"
            !hasLocal && allCloudLive -> "Live Cloud"
            !hasLocal -> "Offline Cache"
            allCloudLive -> "Live Cloud + Local"
            else -> "Offline Cache + Local"
        }
        val syntheticLayer = LayerItem(
            id = "visible_scope",
            name = "Visible Folders (${visibleLayers.size})"
        )
        showDailyReport(syntheticLayer, scopedPins, scopedTracks, syncBadge)
    }

    /**
     * Builds a compact WhatsApp-ready daily progress summary from precomputed
     * [FolderIndexSnapshot.statusCountsByLayerId] counts for a single folder or all visible folders.
     */
    fun showDailyProgressSummaryDialog(singleLayer: LayerItem? = null) {
        val snap = viewModel.folderSnapshot
        val targetLayers = if (singleLayer != null) {
            listOf(singleLayer)
        } else {
            val hiddenIds = DevicePrefs.getHiddenLayerIds(activity)
            snap.layers.filter { it.id !in hiddenIds }
        }
        if (targetLayers.isEmpty()) {
            AppToast.show(activity, AppStrings.noVisibleFoldersForSummary(activity))
            return
        }

        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        var totalDone = 0
        var totalIssue = 0
        var totalPending = 0
        val breakdownLines = ArrayList<String>(targetLayers.size)
        for (layer in targetLayers) {
            val c = snap.statusCountsByLayerId[layer.id] ?: LayerStatusCounts()
            val layerTotal = c.done + c.issue + c.pending
            val pct = if (layerTotal > 0) (c.done * 100) / layerTotal else 0
            totalDone += c.done
            totalIssue += c.issue
            totalPending += c.pending
            breakdownLines.add("• ${layer.name}: ✓${c.done} | !${c.issue} | •${c.pending} ($pct%)")
        }
        val grandTotal = totalDone + totalIssue + totalPending
        val grandPct = if (grandTotal > 0) (totalDone * 100) / grandTotal else 0

        val reportText = buildString {
            append("📅 TerraSync Daily Summary — ").append(dateStr).append('\n')
            append("Total: ").append(grandTotal).append(" pins | ")
            append("✓ ").append(totalDone).append(" Done | ")
            append("! ").append(totalIssue).append(" Issue | ")
            append("• ").append(totalPending).append(" Pending (").append(grandPct).append("%)")
            if (breakdownLines.isNotEmpty()) {
                append("\n\n")
                breakdownLines.forEachIndexed { idx, line ->
                    if (idx > 0) append('\n')
                    append(line)
                }
            }
        }

        val p = currentPalette()
        val scroll = ScrollView(activity).apply {
            setPadding(dp(20), dp(10), dp(20), dp(6))
        }
        val tvReport = TextView(activity).apply {
            text = reportText
            textSize = 13f
            setTextColor(p.textPrimary)
            setLineSpacing(dp(2).toFloat(), 1.1f)
            DesignSystem.applyTabularNumerals(this)
            setTextIsSelectable(true)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = DesignSystem.buildOpaqueDrawable(
                ctx = activity,
                fillColor = p.surfaceTonal,
                radiusDp = 12f,
                strokeColor = p.borderSubtle,
                strokeDp = 1f
            )
        }
        scroll.addView(tvReport)

        showThemedDialog(
            themedDialogBuilder(AppStrings.dailySummaryTitle(activity))
                .setView(scroll)
                .setPositiveButton(AppStrings.copyReportBtn(activity)) { _, _ ->
                    val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText(AppStrings.dailySummaryTitle(activity), reportText))
                    AppToast.show(activity, AppStrings.reportCopied(activity))
                }
                .setNeutralButton(AppStrings.share(activity)) { _, _ ->
                    safeStartActivity(
                        Intent.createChooser(
                            Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, reportText)
                            },
                            AppStrings.dailySummaryTitle(activity)
                        ),
                        AppStrings.noAppAvailable(activity)
                    )
                }
                .setNegativeButton(AppStrings.closeWord(activity), null)
                .create(),
            false
        )
    }

    fun showRenameFolderDialog(layer: LayerItem) {
        val p = currentPalette()
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(10), dp(22), dp(4))
        }
        val etName = DesignSystem.createThemedEditText(activity, p, AppStrings.folderNameHint(activity), initialText = layer.name)
        box.addView(etName)

        showThemedDialog(
            themedDialogBuilder(AppStrings.renameFolder(activity))
                .setView(box)
                .setPositiveButton(AppStrings.saveBtn(activity)) { _, _ ->
                    val next = etName.text.toString().trim()
                    if (next.isBlank()) {
                        AppToast.show(activity, AppStrings.folderNameEmpty(activity))
                    } else {
                        repository.renameLayer(layer, next, notifySyncError)
                        AppToast.show(activity, AppStrings.renamedTo(activity, next))
                    }
                }
                .setNegativeButton(AppStrings.cancel(activity), null)
                .create(),
            false
        )
    }

    fun showDeleteCloudDialog(layer: LayerItem, layerPins: List<PinItem>, layerTracks: List<TrackItem>) {
        showThemedDialog(
            themedDialogBuilder(AppStrings.deleteCloudFolderTitle(activity, layer.name))
                .setMessage(AppStrings.deleteCloudFolderMsg(activity, layerPins.size))
                .setPositiveButton(AppStrings.deleteCloudBtn(activity)) { _, _ ->
                    val deletedPinIds = layerPins.map { it.id }
                    DevicePrefs.removeJoinedLayerId(activity, layer.id)
                    DevicePrefs.removePinReferences(activity, deletedPinIds)
                    repository.syncRepo.deleteLayer(layer.id, deletedPinIds, layerTracks.map { it.id }, notifySyncError)
                    refreshJoinedSync()
                    AppToast.show(activity, AppStrings.deletedFromCloud(activity, layer.name))
                }
                .setNegativeButton(AppStrings.cancel(activity), null)
                .create(),
            true
        )
    }

    fun showDeleteLocalDialog(layer: LayerItem, pinCount: Int) {
        showThemedDialog(
            themedDialogBuilder(AppStrings.deleteLocalFolderTitle(activity, layer.name))
                .setMessage(AppStrings.deleteLocalFolderMsg(activity, pinCount))
                .setPositiveButton(AppStrings.delete(activity)) { _, _ ->
                    repository.deleteLocalLayer(layer.id)
                    AppToast.show(activity, AppStrings.deletedLocalFolder(activity, layer.name))
                }
                .setNegativeButton(AppStrings.cancel(activity), null)
                .create(),
            true
        )
    }

    fun shareLayerLink(layer: LayerItem) {
        val code = layer.shareCode
        val link = "https://thamirakkurd.github.io/TerraSync/join/?code=$code"
        val msg = "TerraSync Folder: ${layer.name}\nShare Code: $code\nOpen link: $link"
        safeStartActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, msg)
        }, AppStrings.shareFolderTitle(activity)), AppStrings.noAppAvailable(activity))
    }

    fun joinShareCode(rawCode: String) {
        repository.joinShareCode(rawCode) { ok, msg, layerId ->
            AppExecutors.postMain {
                if (!isActivityAlive()) return@postMain
                AppToast.show(activity, msg)
                if (ok && layerId != null) {
                    DevicePrefs.addJoinedLayerId(activity, layerId)
                    viewModel.hasAutoZoomedInitial = false
                    refreshJoinedSync()
                }
            }
        }
    }

    fun showJoinCodeDialog() {
        val p = currentPalette()
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(10), dp(22), dp(4))
        }
        val input = DesignSystem.createThemedEditText(activity, p, AppStrings.joinCodeHint(activity)).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        box.addView(input)
        showThemedDialog(
            themedDialogBuilder(AppStrings.joinSharedFolderTitle(activity))
                .setView(box)
                .setPositiveButton(AppStrings.joinBtn(activity)) { _, _ -> joinShareCode(input.text.toString()) }
                .setNegativeButton(AppStrings.cancel(activity), null)
                .create(),
            false
        )
    }

    fun showBulkDeleteFoldersDialog(layersToDelete: List<LayerItem>, onDeleted: (() -> Unit)? = null) {
        if (layersToDelete.isEmpty()) return
        val pinnedIds = DevicePrefs.getPinnedLayerIds(activity)
        val pinnedCount = layersToDelete.count { it.id in pinnedIds }
        val unpinned = layersToDelete.filterNot { it.id in pinnedIds }
        if (unpinned.isEmpty()) {
            AppToast.show(activity, "Selected folder(s) are pinned. Unpin them first to delete.", long = true)
            return
        }
        val snap = viewModel.folderSnapshot
        val localTargets = unpinned.filter { LocalFolderStore.isLocalLayerId(it.id) }
        val ownedCloudTargets = unpinned.filter { !LocalFolderStore.isLocalLayerId(it.id) && repository.isLayerOwner(it) }
        val joinedCloudTargets = unpinned.filter { !LocalFolderStore.isLocalLayerId(it.id) && !repository.isLayerOwner(it) }
        val totalPins = unpinned.sumOf { snap.pinsByLayerId[it.id]?.size ?: 0 }

        val details = buildList {
            if (localTargets.isNotEmpty()) add("${localTargets.size} local folder(s) will be removed from this phone.")
            if (ownedCloudTargets.isNotEmpty()) add("${ownedCloudTargets.size} cloud folder(s) you own will be permanently deleted for everyone.")
            if (joinedCloudTargets.isNotEmpty()) add("${joinedCloudTargets.size} shared folder(s) will be left on this phone.")
            if (pinnedCount > 0) add("$pinnedCount pinned folder(s) will be kept safely.")
        }.joinToString("\n")

        val title = "Delete ${unpinned.size} Folder${if (unpinned.size == 1) "" else "s"}?"
        val msg = "Affects $totalPins pin${if (totalPins == 1) "" else "s"}.\n\n$details"

        showThemedDialog(
            themedDialogBuilder(title)
                .setMessage(msg)
                .setPositiveButton("Delete") { _, _ ->
                    val freshSnap = viewModel.folderSnapshot
                    for (layer in localTargets) {
                        repository.deleteLocalLayer(layer.id)
                    }
                    var touchedCloud = false
                    for (layer in ownedCloudTargets) {
                        val pinIds = freshSnap.pinsByLayerId[layer.id]?.map { it.id }.orEmpty()
                        val trackIds = freshSnap.tracksByLayerId[layer.id]?.map { it.id }.orEmpty()
                        DevicePrefs.removeJoinedLayerId(activity, layer.id)
                        DevicePrefs.removePinReferences(activity, pinIds)
                        repository.syncRepo.deleteLayer(layer.id, pinIds, trackIds, notifySyncError)
                        touchedCloud = true
                    }
                    for (layer in joinedCloudTargets) {
                        val pinIds = freshSnap.pinsByLayerId[layer.id]?.map { it.id }.orEmpty()
                        DevicePrefs.removeJoinedLayerId(activity, layer.id)
                        DevicePrefs.removePinReferences(activity, pinIds)
                        touchedCloud = true
                    }
                    if (touchedCloud) refreshJoinedSync()
                    onDeleted?.invoke()
                    val skipNote = if (pinnedCount > 0) " ($pinnedCount pinned kept)" else ""
                    AppToast.show(activity, "Removed ${unpinned.size} folder${if (unpinned.size == 1) "" else "s"}$skipNote", long = true)
                }
                .setNegativeButton("Cancel", null)
                .create(),
            true
        )
    }

    fun showCombineFoldersDialog(preselectedIds: Set<String> = emptySet(), onCombined: (() -> Unit)? = null) {
        val snap = viewModel.folderSnapshot
        if (snap.layers.size < 2) {
            AppToast.show(activity, "Need at least 2 folders to combine")
            return
        }
        val p = currentPalette()
        val scroll = ScrollView(activity)
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(10), dp(22), dp(8))
        }

        val etName = DesignSystem.createThemedEditText(activity, p, "New combined folder name")
        box.addView(etName)

        box.addView(TextView(activity).apply {
            text = "Select folders to combine:"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textSecondary)
            setPadding(0, dp(14), 0, dp(6))
        })

        val selectedIds = preselectedIds.filter { id -> snap.layers.any { it.id == id } }.toMutableSet()
        val cbTint = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf(-android.R.attr.state_checked)),
            intArrayOf(p.accent, p.iconMuted)
        )
        snap.layers.forEach { layer ->
            val count = snap.pinsByLayerId[layer.id]?.size ?: 0
            val cb = CheckBox(activity).apply {
                text = "${layer.name} ($count pins)"
                textSize = 14f
                setTextColor(p.textPrimary)
                buttonTintList = cbTint
                setPadding(dp(4), dp(6), dp(4), dp(6))
                isChecked = layer.id in selectedIds
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selectedIds.add(layer.id) else selectedIds.remove(layer.id)
                }
            }
            box.addView(cb)
        }

        box.addView(View(activity).apply {
            setBackgroundColor(p.divider)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                topMargin = dp(8)
                bottomMargin = dp(8)
            }
        })

        val cbDedup = CheckBox(activity).apply {
            text = "Deduplicate matching pins (same name & GPS, keep latest)"
            textSize = 13f
            setTextColor(p.textSecondary)
            buttonTintList = cbTint
            isChecked = true
        }
        box.addView(cbDedup)

        val cbHideOriginals = CheckBox(activity).apply {
            text = "Hide original folders on map"
            textSize = 13f
            setTextColor(p.textSecondary)
            buttonTintList = cbTint
            isChecked = true
        }
        box.addView(cbHideOriginals)

        scroll.addView(box)

        val dlg = themedDialogBuilder("Combine Folders")
            .setView(scroll)
            .setPositiveButton("Combine", null)
            .setNegativeButton("Cancel", null)
            .create()

        dlg.setOnShowListener {
            DesignSystem.styleAlertDialog(activity, dlg, p)
            val btnPos = dlg.getButton(AlertDialog.BUTTON_POSITIVE)
            btnPos.setOnClickListener {
                if (selectedIds.size < 2) {
                    AppToast.show(activity, "Select at least 2 folders")
                    return@setOnClickListener
                }
                val selIdsSnap = selectedIds.toSet()
                val combinedName = etName.text.toString().trim().ifBlank {
                    "Combined (${selIdsSnap.size} folders)"
                }
                val doDedup = cbDedup.isChecked
                val doHideOriginals = cbHideOriginals.isChecked
                val pinsSnap = snap.pins.toList()
                val tracksSnap = snap.tracks.toList()
                val newLayerId = LocalFolderStore.newLocalLayerId()
                val stamp = DevicePrefs.getDeviceStamp(activity)
                val devId = DevicePrefs.getDeviceId(activity)
                val uniqueName = repository.makeUniqueLayerName(combinedName)
                val appCtx = activity.applicationContext
                btnPos.isEnabled = false
                btnPos.text = "Combining..."

                AppExecutors.batchIoExecutor.execute {
                    val rawPins = pinsSnap.filter { it.layerId in selIdsSnap }
                    val rawTracks = tracksSnap.filter { it.layerId in selIdsSnap }
                    val finalPins = if (doDedup) {
                        DailyReportGenerator.deduplicatePins(rawPins)
                    } else {
                        rawPins
                    }

                    if (finalPins.isEmpty() && rawTracks.isEmpty()) {
                        AppExecutors.postMain {
                            if (!isActivityAlive()) return@postMain
                            btnPos.isEnabled = true
                            btnPos.text = "Combine"
                            AppToast.show(activity, "Selected folders have no pins or tracks")
                        }
                        return@execute
                    }

                    val skippedCount = rawPins.size - finalPins.size
                    val parsedCombined = ParsedKml(
                        pins = finalPins.map { it.copy(id = UUID.randomUUID().toString(), layerId = newLayerId) },
                        tracks = rawTracks.map { it.copy(id = UUID.randomUUID().toString(), layerId = newLayerId) },
                        documentName = uniqueName
                    )
                    LocalFolderStore.saveNewLayer(appCtx, newLayerId, uniqueName, stamp, devId, parsedCombined)

                    AppExecutors.postMain {
                        if (!isActivityAlive()) return@postMain
                        DevicePrefs.addCachedLayerName(activity, uniqueName)
                        DevicePrefs.setLayerVisible(activity, newLayerId, true)
                        if (doHideOriginals) {
                            selIdsSnap.forEach { oldId ->
                                DevicePrefs.setLayerVisible(activity, oldId, false)
                            }
                        }
                        repository.applyMergedFolders()
                        val skipNote = if (skippedCount > 0) " ($skippedCount duplicates skipped)" else ""
                        AppToast.show(activity, "Combined ${finalPins.size} pins locally into \"$uniqueName\"$skipNote", long = true)
                        onCombined?.invoke()
                        dlg.dismiss()
                    }
                }
            }
        }
        dlg.show()
    }

    private val sheetImportController by lazy {
        SheetImportController(
            activity = activity,
            dp = dp,
            currentPalette = currentPalette,
            themedDialogBuilder = themedDialogBuilder,
            showThemedDialog = showThemedDialog,
            onImportParsedKml = { batches ->
                saveImportedParsedKmlBatches(batches)
            },
            safeStartActivity = { intent, msg ->
                runCatching { activity.startActivity(intent) }
                    .onFailure { AppToast.show(activity, msg) }
            }
        )
    }

    private fun saveImportedParsedKmlBatches(batches: List<Pair<ParsedKml, String>>) {
        val stamp = DevicePrefs.getDeviceStamp(activity)
        val devId = DevicePrefs.getDeviceId(activity)
        val usedKeys = HashSet<String>().apply {
            viewModel.folderSnapshot.layers.forEach { add(repository.normalizeLayerNameKey(it.name)) }
            DevicePrefs.getCachedLayerNames(activity).forEach { add(repository.normalizeLayerNameKey(it)) }
        }
        val appCtx = activity.applicationContext
        val resolved = ArrayList<Triple<String, String, ParsedKml>>(batches.size)
        for ((parsed, preferredBase) in batches) {
            val localId = parsed.pins.firstOrNull()?.layerId?.takeIf { LocalFolderStore.isLocalLayerId(it) }
                ?: LocalFolderStore.newLocalLayerId()
            val chosenName = if (repository.normalizeLayerNameKey(preferredBase) !in usedKeys) {
                preferredBase
            } else {
                val stem = preferredBase.replace(Regex("\\s*\\(\\d+\\)$"), "").trim().ifBlank { preferredBase }
                var n = 2
                while (repository.normalizeLayerNameKey("$stem ($n)") in usedKeys) n++
                "$stem ($n)"
            }
            usedKeys.add(repository.normalizeLayerNameKey(chosenName))
            resolved.add(Triple(localId, chosenName, parsed))
        }

        AppExecutors.batchIoExecutor.execute {
            for ((localId, chosenName, parsed) in resolved) {
                LocalFolderStore.saveNewLayer(appCtx, localId, chosenName, stamp, devId, parsed)
            }
            AppExecutors.postMain {
                if (!isActivityAlive()) return@postMain
                var totalPins = 0
                for ((localId, chosenName, parsed) in resolved) {
                    DevicePrefs.addCachedLayerName(activity, chosenName)
                    DevicePrefs.setLayerVisible(activity, localId, true)
                    totalPins += parsed.pins.size
                }
                repository.applyMergedFolders()
                val allCoords = resolved.flatMap { (_, _, parsed) -> collectLayerLatLngs(parsed.pins, parsed.tracks) }
                if (allCoords.isNotEmpty()) zoomToKmlBounds(allCoords, resolved.first().first)
                val msg = if (resolved.size == 1) {
                    "Imported $totalPins pins into \"${resolved.first().second}\""
                } else {
                    "Imported $totalPins pins across ${resolved.size} folders"
                }
                AppToast.show(activity, msg, long = true)
            }
        }
    }

    fun handleImportUri(uri: Uri) {
        val displayName = getDisplayName(uri)
        val mime = runCatching { activity.contentResolver.getType(uri) }.getOrNull()
        if (SheetImportController.isSpreadsheetFile(displayName, mime)) {
            sheetImportController.openImportWizard(uri, displayName)
            return
        }
        val fileName = getDisplayName(uri).substringBeforeLast('.')
        val localId = LocalFolderStore.newLocalLayerId()
        val stamp = DevicePrefs.getDeviceStamp(activity)
        val devId = DevicePrefs.getDeviceId(activity)
        val existingNameKeys = buildSet {
            viewModel.folderSnapshot.layers.forEach { add(repository.normalizeLayerNameKey(it.name)) }
            DevicePrefs.getCachedLayerNames(activity).forEach { add(repository.normalizeLayerNameKey(it)) }
        }
        val appCtx = activity.applicationContext

        AppExecutors.batchIoExecutor.execute {
            val parsed = runCatching {
                appCtx.contentResolver.openInputStream(uri)?.use { KmlParser.parse(it, localId) }
            }.getOrNull()

            if (parsed == null || (parsed.pins.isEmpty() && parsed.tracks.isEmpty())) {
                AppExecutors.postMain {
                    if (isActivityAlive()) {
                        AppToast.show(activity, "No pins or tracks found in file")
                    }
                }
                return@execute
            }

            val rawDocName = parsed.documentName.trim()
            val preferredBase = when {
                rawDocName.isNotBlank() && !rawDocName.equals("Document", true) && !rawDocName.equals("KML", true) -> rawDocName
                fileName.isNotBlank() -> fileName.replace('_', ' ').trim()
                else -> "Imported Folder"
            }.ifBlank { "Imported Folder" }

            val chosenName = if (repository.normalizeLayerNameKey(preferredBase) !in existingNameKeys) {
                preferredBase
            } else {
                val stem = preferredBase.replace(Regex("\\s*\\(\\d+\\)$"), "").trim().ifBlank { preferredBase }
                var n = 2
                while (repository.normalizeLayerNameKey("$stem ($n)") in existingNameKeys) {
                    n++
                }
                "$stem ($n)"
            }

            LocalFolderStore.saveNewLayer(appCtx, localId, chosenName, stamp, devId, parsed)

            AppExecutors.postMain {
                if (!isActivityAlive()) return@postMain
                DevicePrefs.addCachedLayerName(activity, chosenName)
                DevicePrefs.setLayerVisible(activity, localId, true)
                repository.applyMergedFolders()

                val allCoords = collectLayerLatLngs(parsed.pins, parsed.tracks)
                if (allCoords.isNotEmpty()) {
                    zoomToKmlBounds(allCoords, localId)
                }

                val summary = buildString {
                    append("Imported ")
                    if (parsed.pins.isNotEmpty()) append("${parsed.pins.size} pin${if (parsed.pins.size == 1) "" else "s"}")
                    if (parsed.tracks.isNotEmpty()) {
                        if (parsed.pins.isNotEmpty()) append(" & ")
                        append("${parsed.tracks.size} track${if (parsed.tracks.size == 1) "" else "s"}")
                    }
                    append(" into \"$chosenName\"")
                }
                AppToast.show(activity, summary)
            }
        }
    }

    private fun verifyCloudUploadPassword(rawPassword: String): Boolean {
        val digest = MessageDigest.getInstance("SHA-256").digest(rawPassword.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(Locale.US, it) }
        return hex == CLOUD_UPLOAD_PASSWORD_SHA256
    }

    fun confirmUploadLocalToCloud(layer: LayerItem, layerPins: List<PinItem>, layerTracks: List<TrackItem>) {
        if (layer.id in uploadingLayerIds) {
            AppToast.show(activity, AppStrings.alreadyUploadingFolder(activity, layer.name))
            return
        }
        val large = layerPins.size > LARGE_CLOUD_FOLDER_PINS
        val title = if (large) {
            AppStrings.largeFolderPlanTitle(activity)
        } else {
            AppStrings.uploadFolderToCloudTitle(activity, layer.name)
        }
        val message = if (large) {
            AppStrings.largeFolderPlanMsg(activity, layer.name, String.format(Locale.US, "%,d", layerPins.size))
        } else {
            AppStrings.uploadFolderToCloudMsg(activity)
        }
        val p = currentPalette()
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(4))
        }
        val etPassword = DesignSystem.createThemedEditText(activity, p, AppStrings.cloudUploadPasswordHint(activity)).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        box.addView(etPassword)

        val dialog = showThemedDialog(
            themedDialogBuilder(title)
                .setMessage(message)
                .setView(box)
                .setPositiveButton(if (large) AppStrings.uploadAnywayBtn(activity) else AppStrings.uploadBtn(activity), null)
                .setNegativeButton(if (large) AppStrings.keepLocalBtn(activity) else AppStrings.cancel(activity), null)
                .create(),
            false
        )

        fun attemptUpload() {
            val entered = etPassword.text?.toString().orEmpty()
            if (entered.isEmpty()) {
                etPassword.error = AppStrings.cloudUploadPasswordRequired(activity)
                etPassword.requestFocus()
                return
            }
            if (!verifyCloudUploadPassword(entered)) {
                etPassword.error = AppStrings.cloudUploadPasswordWrong(activity)
                etPassword.requestFocus()
                return
            }
            etPassword.error = null
            dialog.dismiss()
            if (!uploadingLayerIds.add(layer.id)) return
            AppToast.show(activity, AppStrings.uploadingToCloud(activity, layer.name))
            val newCloudId = UUID.randomUUID().toString()
            val stamp = DevicePrefs.getDeviceStamp(activity)
            val devId = DevicePrefs.getDeviceId(activity)
            val parsed = ParsedKml(
                pins = layerPins.map { it.copy(id = it.id.ifBlank { UUID.randomUUID().toString() }, layerId = newCloudId) },
                tracks = layerTracks.map { it.copy(id = it.id.ifBlank { UUID.randomUUID().toString() }, layerId = newCloudId) },
                documentName = layer.name
            )
            repository.syncRepo.importLayer(newCloudId, layer.name, stamp, devId, parsed, requireServerCommit = true) { ok, msg, _ ->
                AppExecutors.postMain {
                    uploadingLayerIds.remove(layer.id)
                    if (!isActivityAlive()) return@postMain
                    AppToast.show(activity, msg, long = true)
                    if (ok) {
                        val wasPinned = DevicePrefs.isLayerPinned(activity, layer.id)
                        LocalFolderStore.deleteLayer(activity, layer.id)
                        DevicePrefs.removeJoinedLayerId(activity, layer.id)
                        DevicePrefs.addJoinedLayerId(activity, newCloudId)
                        if (wasPinned) DevicePrefs.toggleLayerPinned(activity, newCloudId)
                        refreshJoinedSync()
                    }
                }
            }
        }

        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener { attemptUpload() }
        etPassword.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                attemptUpload()
                true
            } else false
        }
    }

    private fun getDisplayName(uri: Uri): String {
        activity.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) return c.getString(idx) ?: "Folder"
        }
        return uri.lastPathSegment ?: "Folder"
    }
}
