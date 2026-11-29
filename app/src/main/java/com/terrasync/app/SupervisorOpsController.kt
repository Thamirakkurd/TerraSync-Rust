package com.terrasync.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.android.material.button.MaterialButton
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

/**
 * Supervisor power tools for v3.17.0 (backed by rust-core ops):
 *  1. Multi-stop route optimizer (2-Opt order + auto-advance on Done/Issue)
 *  2. Balanced "Split Into N Teams" spatial dispatcher + multi-KML ZIP export
 *  3. Bulk-tap / impossible-speed anomaly detector + KoboToolbox CSV/KML GPS drift audit
 *  4. Live shift pace & team health dashboard with 1-tap WhatsApp summary copy
 */
class SupervisorOpsController(
    private val activity: AppCompatActivity,
    private val viewModel: MapViewModel,
    private val repository: TerraSyncRepository,
    private val notifySyncError: (String) -> Unit,
    private val getCurrentLocation: () -> android.location.Location?,
    private val openRoutePreview: (Double, Double, String, TravelMode) -> Unit,
    private val selectPinAndOpenCard: (PinItem, Boolean) -> Unit,
    private val dp: (Int) -> Int,
    private val currentPalette: () -> ThemePalette,
    private val themedDialogBuilder: (String) -> AlertDialog.Builder,
    private val showThemedDialog: (AlertDialog, Boolean) -> AlertDialog,
    private val closeFullPage: () -> Unit,
    private val makePageFrame: (String, () -> Unit, View?, Boolean) -> Pair<View, LinearLayout>,
    private val safeStartActivity: (Intent, String) -> Unit
) {
    private data class MultiStopQueue(
        val stops: List<PinItem>,
        val startedAtMs: Long,
        var nextIdx: Int = 0
    )

    private var activeQueue: MultiStopQueue? = null
    private var pendingAuditPins: List<PinItem> = emptyList()

    private val koboAuditPicker = activity.registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) runKoboAuditWithUri(uri)
    }

    /**
     * Auto-advances an active Multi-Stop Route when the current stop is updated to Done or Issue.
     */
    fun onSnapshotUpdated(snap: FolderIndexSnapshot) {
        val q = activeQueue ?: return
        val cur = q.stops.getOrNull(q.nextIdx) ?: run {
            activeQueue = null
            return
        }
        val latest = snap.pinById[cur.id] ?: return
        val st = PinStatus.fromRaw(latest.status)
        val touchedAfterStart = latest.updatedAt > q.startedAtMs || latest.editedAt > q.startedAtMs
        if (!touchedAfterStart || (st != PinStatus.DONE && st != PinStatus.ISSUE)) return

        val completedNum = q.nextIdx + 1
        var nextIdx = q.nextIdx + 1
        while (nextIdx < q.stops.size) {
            val cand = snap.pinById[q.stops[nextIdx].id] ?: q.stops[nextIdx]
            val candTouched = cand.updatedAt > q.startedAtMs || cand.editedAt > q.startedAtMs
            if (!candTouched) break
            nextIdx++
        }
        q.nextIdx = nextIdx
        if (nextIdx < q.stops.size) {
            val nextPin = snap.pinById[q.stops[nextIdx].id] ?: q.stops[nextIdx]
            Toast.makeText(
                activity,
                "Stop $completedNum/${q.stops.size} logged — next: ${nextPin.name}",
                Toast.LENGTH_SHORT
            ).show()
            selectPinAndOpenCard(nextPin, true)
            openRoutePreview(nextPin.lat, nextPin.lng, nextPin.name, viewModel.travelMode)
        } else {
            activeQueue = null
            Toast.makeText(
                activity,
                "All ${q.stops.size} stops in shift route completed",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun showFolderSmartRouteDialog(layer: LayerItem, layerPins: List<PinItem>) {
        val p = currentPalette()
        val pending = layerPins.filter { PinStatus.fromRaw(it.status) == PinStatus.PENDING }
        val issues = layerPins.filter { PinStatus.fromRaw(it.status) == PinStatus.ISSUE }
        val openAll = layerPins.filter { PinStatus.fromRaw(it.status) != PinStatus.DONE }

        val actions = ArrayList<SheetActionItem>()
        if (issues.isNotEmpty()) {
            actions.add(
                SheetActionItem("Issues Only (${issues.size})", R.drawable.ic_my_location) {
                    optimizeAndStartMultiStop(issues, "${layer.name} Issues")
                }
            )
        }
        if (pending.isNotEmpty()) {
            actions.add(
                SheetActionItem("Pending Only (${pending.size})", R.drawable.ic_my_location) {
                    optimizeAndStartMultiStop(pending, "${layer.name} Pending")
                }
            )
        }
        if (openAll.isNotEmpty()) {
            actions.add(
                SheetActionItem("All Open Stops (${openAll.size})", R.drawable.ic_my_location) {
                    optimizeAndStartMultiStop(openAll, layer.name)
                }
            )
        }
        if (actions.isEmpty()) {
            Toast.makeText(activity, "No pending or issue pins in ${layer.name}", Toast.LENGTH_SHORT).show()
            return
        }
        DesignSystem.showActionBottomSheet(
            ctx = activity,
            palette = p,
            title = "Smart Multi-Stop Route",
            subtitle = "${layer.name} • Rust 2-Opt sequence",
            actions = actions
        )
    }

    fun optimizeAndStartMultiStop(candidates: List<PinItem>, label: String) {
        val loc = getCurrentLocation()
        if (loc == null) {
            Toast.makeText(activity, "Waiting for GPS fix to anchor multi-stop route", Toast.LENGTH_SHORT).show()
            return
        }
        val clean = candidates
            .distinctBy { it.id }
            .filter { it.lat.isFinite() && it.lng.isFinite() }
        if (clean.isEmpty()) {
            Toast.makeText(activity, "No stops available to optimize", Toast.LENGTH_SHORT).show()
            return
        }
        val capped = if (clean.size > 60) {
            clean.sortedBy { RoutingEngine.haversineMeters(loc.latitude, loc.longitude, it.lat, it.lng) }.take(60)
        } else clean

        val res = RustCoreBridge.optimizeRouteOrder(loc.latitude, loc.longitude, capped)
        val ordered = res?.first?.takeIf { it.isNotEmpty() } ?: capped.sortedBy {
            RoutingEngine.haversineMeters(loc.latitude, loc.longitude, it.lat, it.lng)
        }
        val distM = res?.second ?: 0.0
        activeQueue = MultiStopQueue(stops = ordered, startedAtMs = System.currentTimeMillis(), nextIdx = 0)
        closeFullPage()
        val first = ordered.first()
        selectPinAndOpenCard(first, true)
        openRoutePreview(first.lat, first.lng, first.name, viewModel.travelMode)
        val kmText = if (distM >= 1000.0) "${"%.1f".format(Locale.US, distM / 1000.0)} km" else "${distM.toInt()} m"
        Toast.makeText(
            activity,
            "$label: ${ordered.size} stops ordered (~$kmText) — auto-advances on Done/Issue",
            Toast.LENGTH_LONG
        ).show()
    }

    fun showSplitIntoTeamsDialog(layer: LayerItem, sourcePins: List<PinItem>) {
        showTeamDispatchDialog(layer.name, sourcePins, layer)
    }

    fun showLassoTeamDispatchDialog(selectedPins: List<PinItem>) {
        showTeamDispatchDialog("Map Zone (${selectedPins.size} pins)", selectedPins, null)
    }

    fun showTeamDispatchDialog(scopeTitle: String, sourcePins: List<PinItem>, layer: LayerItem?) {
        val p = currentPalette()
        val validPins = sourcePins.filter { it.lat.isFinite() && it.lng.isFinite() }
        if (validPins.isEmpty()) {
            Toast.makeText(activity, "No pins with valid coordinates to assign", Toast.LENGTH_SHORT).show()
            return
        }

        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(4))
        }

        val tvMatchCount = TextView(activity).apply {
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.accentPrimary)
            setPadding(0, 0, 0, dp(8))
        }
        box.addView(tvMatchCount)

        box.addView(TextView(activity).apply {
            text = AppStrings.dispatchFilterLabel(activity)
            textSize = 12f
            setTextColor(p.textSecondary)
            setPadding(0, 0, 0, dp(4))
        })
        val etNameFilter = EditText(activity).apply {
            hint = AppStrings.dispatchFilterHint(activity)
            textSize = 14f
            setTextColor(p.textPrimary)
            setHintTextColor(p.textSecondary)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = DesignSystem.buildOpaqueDrawable(
                ctx = activity,
                fillColor = p.surfaceTonal,
                radiusDp = 12f,
                strokeColor = p.borderSubtle,
                strokeDp = 1f
            )
        }
        box.addView(etNameFilter)

        val cbPendingOnly = CheckBox(activity).apply {
            text = AppStrings.dispatchOnlyPending(activity)
            isChecked = validPins.any { PinStatus.fromRaw(it.status) == PinStatus.PENDING }
            textSize = 13f
            setTextColor(p.textPrimary)
            setPadding(dp(4), dp(8), 0, dp(4))
        }
        box.addView(cbPendingOnly)

        data class ColumnFilterRule(val column: String, val value: String, val isKeyword: Boolean = false)
        val activeRules = mutableListOf<ColumnFilterRule>()
        var useOrLogic = false

        val htmlRowRegex = Regex("""<tr\b[^>]*>\s*<t[dh]\b[^>]*>(.*?)</t[dh]>\s*<t[dh]\b[^>]*>(.*?)</t[dh]>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        val htmlTagRegex = Regex("""<[^>]+>""")
        val htmlBrRegex = Regex("""<(?:br\s*/?|/p|/div|/li|/tr)>""", RegexOption.IGNORE_CASE)
        val zoneTokenRegex = Regex("""\bZone[\s:_\-]*([A-Za-z0-9]+(?:\s+\d+)?)(?=\s*[-,|/]|$)""", RegexOption.IGNORE_CASE)

        fun cleanHtmlCell(raw: String): String =
            raw.replace(htmlTagRegex, " ")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&nbsp;", " ")
                .replace(Regex("""\s+"""), " ")
                .trim()

        fun extractPinColumns(pin: PinItem): Map<String, String> {
            val map = LinkedHashMap<String, String>()
            map["Folder"] = pin.folderPath.trim().ifBlank { "(Empty)" }
            map["Status"] = PinStatus.fromRaw(pin.status).label
            map["Assigned Team"] = pin.assignedTeam.trim().ifBlank { "(Empty)" }

            if (pin.description.isNotBlank()) {
                val desc = pin.description
                if (desc.contains("<td", ignoreCase = true) || desc.contains("<th", ignoreCase = true)) {
                    for (m in htmlRowRegex.findAll(desc)) {
                        val k = cleanHtmlCell(m.groupValues[1]).trimEnd(':', '=').trim()
                        val v = cleanHtmlCell(m.groupValues[2])
                        if (k.isNotEmpty() && k.length <= 40 && !k.startsWith("http", ignoreCase = true)) {
                            map[k] = v.ifBlank { "(Empty)" }
                        }
                    }
                }
                val plain = desc
                    .replace(htmlBrRegex, "\n")
                    .replace(htmlTagRegex, " ")
                    .replace("&amp;", "&")
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                    .replace("&nbsp;", " ")
                for (rawLine in plain.lines()) {
                    val line = rawLine.trim()
                    val sepIdx = line.indexOf(':').takeIf { it in 1..40 }
                        ?: line.indexOf('=').takeIf { it in 1..40 }
                        ?: continue
                    val k = line.substring(0, sepIdx).trim()
                    val v = line.substring(sepIdx + 1).trim()
                    if (k.isNotEmpty() && !k.startsWith("http", ignoreCase = true) && !map.containsKey(k)) {
                        map[k] = v.ifBlank { "(Empty)" }
                    }
                }
            }

            if (!map.keys.any { it.equals("Zone", ignoreCase = true) }) {
                val zMatch = zoneTokenRegex.find(pin.name) ?: zoneTokenRegex.find(pin.folderPath)
                if (zMatch != null) {
                    val zv = zMatch.groupValues[1].trim()
                    if (zv.isNotEmpty()) map["Zone"] = zv
                }
            }
            return map
        }

        val pinColumnCache = HashMap<String, Map<String, String>>(validPins.size)
        val discoveredColumns = LinkedHashSet<String>()
        discoveredColumns.add("Zone")
        discoveredColumns.add("Folder")
        discoveredColumns.add("Status")
        discoveredColumns.add("Assigned Team")
        for (pin in validPins) {
            val cols = extractPinColumns(pin)
            pinColumnCache[pin.id] = cols
            discoveredColumns.addAll(cols.keys)
        }
        val availableColumns = discoveredColumns.filter { col ->
            validPins.any { pinColumnCache[it.id]?.containsKey(col) == true }
        }

        box.addView(TextView(activity).apply {
            text = "Column Filters"
            textSize = 12f
            setTextColor(p.textSecondary)
            setPadding(0, dp(6), 0, dp(4))
        })

        val filterBarRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(4))
        }
        val btnAddRule = TextView(activity).apply {
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(11), dp(6), dp(11), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6) }
        }
        val btnLogicMode = TextView(activity).apply {
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = DesignSystem.buildOpaqueDrawable(
                ctx = activity,
                fillColor = p.surfaceTonal,
                radiusDp = 14f,
                strokeColor = p.borderSubtle,
                strokeDp = 1f
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6) }
        }
        val btnClearRules = TextView(activity).apply {
            text = "Clear All"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(PinStatus.PENDING.colorHex))
            setPadding(dp(8), dp(6), dp(8), dp(6))
            visibility = View.GONE
        }
        filterBarRow.addView(btnAddRule)
        filterBarRow.addView(btnLogicMode)
        filterBarRow.addView(btnClearRules)
        box.addView(HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(filterBarRow)
        })

        val rulesChipRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, dp(6))
        }
        val rulesChipScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            visibility = View.GONE
            addView(rulesChipRow)
        }
        box.addView(rulesChipScroll)

        var onRulesChanged: (() -> Unit)? = null

        fun refreshFilterRuleUi() {
            val modeLabel = if (useOrLogic) "OR" else "AND"
            val hasRules = activeRules.isNotEmpty()
            btnAddRule.text = if (hasRules) "+ Filter (${activeRules.size} • $modeLabel)" else "+ Filter Column"
            btnAddRule.setTextColor(if (hasRules) Color.WHITE else p.textPrimary)
            btnAddRule.background = DesignSystem.buildOpaqueDrawable(
                ctx = activity,
                fillColor = if (hasRules) p.accentPrimary else p.surfaceTonal,
                radiusDp = 14f,
                strokeColor = if (hasRules) Color.TRANSPARENT else p.borderSubtle,
                strokeDp = if (hasRules) 0f else 1f
            )
            btnLogicMode.text = if (useOrLogic) "Logic: OR (Any)" else "Logic: AND (All)"
            btnClearRules.visibility = if (hasRules) View.VISIBLE else View.GONE
            rulesChipScroll.visibility = if (hasRules) View.VISIBLE else View.GONE
            rulesChipRow.removeAllViews()
            for (i in activeRules.indices) {
                val rule = activeRules[i]
                rulesChipRow.addView(TextView(activity).apply {
                    text = if (rule.isKeyword) "${rule.column} ~ \"${rule.value}\"  ✕" else "${rule.column} = ${rule.value}  ✕"
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(p.textPrimary)
                    setPadding(dp(10), dp(5), dp(10), dp(5))
                    background = DesignSystem.buildOpaqueDrawable(
                        ctx = activity,
                        fillColor = p.surfaceTonal,
                        radiusDp = 12f,
                        strokeColor = p.borderSubtle,
                        strokeDp = 1f
                    )
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = dp(6) }
                    setOnClickListener {
                        activeRules.removeAt(i)
                        refreshFilterRuleUi()
                        onRulesChanged?.invoke()
                    }
                })
            }
        }

        btnLogicMode.setOnClickListener {
            useOrLogic = !useOrLogic
            refreshFilterRuleUi()
            onRulesChanged?.invoke()
        }
        btnClearRules.setOnClickListener {
            activeRules.clear()
            refreshFilterRuleUi()
            onRulesChanged?.invoke()
        }
        btnAddRule.setOnClickListener {
            if (availableColumns.isEmpty()) {
                Toast.makeText(activity, "No filterable columns found", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val colArray = availableColumns.toTypedArray()
            showThemedDialog(
                themedDialogBuilder("Select Column to Filter")
                    .setItems(colArray) { _, colIdx ->
                        val chosenCol = colArray[colIdx]
                        val counts = HashMap<String, Int>()
                        for (pin in validPins) {
                            val v = pinColumnCache[pin.id]?.get(chosenCol)?.ifBlank { "(Empty)" } ?: "(Empty)"
                            counts[v] = (counts[v] ?: 0) + 1
                        }
                        val sortedVals = counts.keys.sortedWith(
                            compareBy<String>({ it == "(Empty)" }).then(NATURAL_TEAM_COMPARATOR)
                        )
                        val displayLabels = sortedVals.map { v -> "$v (${counts[v] ?: 0})" }.toTypedArray()
                        val existingExact = activeRules
                            .filter { it.column.equals(chosenCol, ignoreCase = true) && !it.isKeyword }
                            .mapTo(HashSet()) { it.value }
                        val existingKw = activeRules
                            .firstOrNull { it.column.equals(chosenCol, ignoreCase = true) && it.isKeyword }
                            ?.value.orEmpty()
                        val checked = BooleanArray(sortedVals.size) { i -> sortedVals[i] in existingExact }
                        showThemedDialog(
                            themedDialogBuilder("Filter: $chosenCol")
                                .setMultiChoiceItems(displayLabels, checked) { _, idx, isChecked ->
                                    checked[idx] = isChecked
                                }
                                .setPositiveButton("Apply Filter") { _, _ ->
                                    activeRules.removeAll { it.column.equals(chosenCol, ignoreCase = true) }
                                    for (i in sortedVals.indices) {
                                        if (checked[i]) {
                                            activeRules.add(ColumnFilterRule(chosenCol, sortedVals[i], isKeyword = false))
                                        }
                                    }
                                    refreshFilterRuleUi()
                                    onRulesChanged?.invoke()
                                }
                                .setNeutralButton("Keyword") { _, _ ->
                                    val etKw = EditText(activity).apply {
                                        hint = "Type text to match (e.g. AKRE)"
                                        setText(existingKw)
                                        setTextColor(p.textPrimary)
                                        setHintTextColor(p.textSecondary)
                                        setPadding(dp(18), dp(14), dp(18), dp(14))
                                    }
                                    showThemedDialog(
                                        themedDialogBuilder("Keyword Filter • $chosenCol")
                                            .setView(etKw)
                                            .setPositiveButton("Apply") { _, _ ->
                                                val kw = etKw.text.toString().trim()
                                                activeRules.removeAll { it.column.equals(chosenCol, ignoreCase = true) }
                                                if (kw.isNotEmpty()) {
                                                    activeRules.add(ColumnFilterRule(chosenCol, kw, isKeyword = true))
                                                }
                                                refreshFilterRuleUi()
                                                onRulesChanged?.invoke()
                                            }
                                            .setNeutralButton("Clear") { _, _ ->
                                                activeRules.removeAll { it.column.equals(chosenCol, ignoreCase = true) }
                                                refreshFilterRuleUi()
                                                onRulesChanged?.invoke()
                                            }
                                            .setNegativeButton("Cancel", null)
                                            .create(),
                                        false
                                    )
                                }
                                .setNegativeButton("Clear") { _, _ ->
                                    activeRules.removeAll { it.column.equals(chosenCol, ignoreCase = true) }
                                    refreshFilterRuleUi()
                                    onRulesChanged?.invoke()
                                }
                                .create(),
                            false
                        )
                    }
                    .setNegativeButton("Cancel", null)
                    .create(),
                false
            )
        }
        refreshFilterRuleUi()
                                    onRulesChanged?.invoke()
                                }
                                .setNegativeButton("Cancel", null)
                                .create(),
                            false
                        )
                    }
                    .setNegativeButton("Cancel", null)
                    .create(),
                false
            )
        }
        refreshFilterRuleUi()

        box.addView(TextView(activity).apply {
            text = AppStrings.dispatchQuickCount(activity)
            textSize = 12f
            setTextColor(p.textSecondary)
            setPadding(0, dp(6), 0, dp(4))
        })

        val etTeamNames = EditText(activity).apply {
            hint = "e.g. Ali, Barzan, Team 3"
            setText("Team 1")
            textSize = 14f
            setTextColor(p.textPrimary)
            setHintTextColor(p.textSecondary)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            background = DesignSystem.buildOpaqueDrawable(
                ctx = activity,
                fillColor = p.surfaceTonal,
                radiusDp = 12f,
                strokeColor = p.borderSubtle,
                strokeDp = 1f
            )
        }

        val quickRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(8))
        }
        for (n in listOf(1, 2, 4, 6, 8, 10)) {
            quickRow.addView(TextView(activity).apply {
                text = AppStrings.dispatchTeamChip(activity, n)
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(p.textPrimary)
                setPadding(dp(11), dp(6), dp(11), dp(6))
                background = DesignSystem.buildOpaqueDrawable(
                    ctx = activity,
                    fillColor = p.surfaceTonal,
                    radiusDp = 14f,
                    strokeColor = p.borderSubtle,
                    strokeDp = 1f
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(6) }
                setOnClickListener {
                    etTeamNames.setText((1..n).joinToString(", ") { "Team $it" })
                    etTeamNames.setSelection(etTeamNames.text.length)
                }
            })
        }
        box.addView(HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(quickRow)
        })

        box.addView(TextView(activity).apply {
            text = AppStrings.dispatchTeamNamesLabel(activity)
            textSize = 12f
            setTextColor(p.textSecondary)
            setPadding(0, 0, 0, dp(4))
        })
        box.addView(etTeamNames)

        val cbExportZip = CheckBox(activity).apply {
            text = AppStrings.dispatchExportZip(activity)
            isChecked = false
            textSize = 13f
            setTextColor(p.textPrimary)
            setPadding(dp(4), dp(8), 0, dp(2))
        }
        box.addView(cbExportZip)

        fun computeMatchingPins(): List<PinItem> {
            val rawQuery = etNameFilter.text.toString().trim()
            val tokens = rawQuery.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            val onlyPending = cbPendingOnly.isChecked
            val rulesByCol = if (!useOrLogic && activeRules.isNotEmpty()) activeRules.groupBy { it.column } else emptyMap()
            fun matchesRule(actual: String, r: ColumnFilterRule): Boolean =
                if (r.isKeyword) actual.contains(r.value, ignoreCase = true)
                else actual.equals(r.value, ignoreCase = true)
            return validPins.filter { pin ->
                if (onlyPending && PinStatus.fromRaw(pin.status) != PinStatus.PENDING) return@filter false
                if (activeRules.isNotEmpty()) {
                    val cols = pinColumnCache[pin.id].orEmpty()
                    val ruleMatch = if (useOrLogic) {
                        activeRules.any { r ->
                            matchesRule(cols[r.column]?.ifBlank { "(Empty)" } ?: "(Empty)", r)
                        }
                    } else {
                        rulesByCol.all { (col, colRules) ->
                            val actual = cols[col]?.ifBlank { "(Empty)" } ?: "(Empty)"
                            colRules.any { r -> matchesRule(actual, r) }
                        }
                    }
                    if (!ruleMatch) return@filter false
                }
                if (tokens.isEmpty()) return@filter true
                tokens.any { tok ->
                    pin.name.contains(tok, ignoreCase = true) ||
                        pin.description.contains(tok, ignoreCase = true) ||
                        pin.folderPath.contains(tok, ignoreCase = true)
                }
            }
        }

        fun refreshMatchSummary() {
            val matched = computeMatchingPins()
            val alreadyAssigned = matched.count { it.assignedTeam.isNotBlank() }
            tvMatchCount.text = AppStrings.dispatchMatchedSummary(activity, matched.size, validPins.size, alreadyAssigned)
        }

        val watcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { refreshMatchSummary() }
            override fun afterTextChanged(s: android.text.Editable?) {}
        }
        etNameFilter.addTextChangedListener(watcher)
        onRulesChanged = { refreshMatchSummary() }
        cbPendingOnly.setOnCheckedChangeListener { _, _ -> refreshMatchSummary() }
        refreshMatchSummary()

        val scroll = ScrollView(activity).apply { addView(box) }

        showThemedDialog(
            themedDialogBuilder(AppStrings.dispatchTitle(activity, scopeTitle))
                .setView(scroll)
                .setPositiveButton(AppStrings.dispatchAssignBtn(activity)) { _, _ ->
                    val matched = computeMatchingPins()
                    if (matched.isEmpty()) {
                        Toast.makeText(activity, "No pins match your current filter", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    val teamNames = etTeamNames.text.toString()
                        .split(",")
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                        .distinctBy { it.lowercase(Locale.ROOT) }
                    if (teamNames.isEmpty()) {
                        Toast.makeText(activity, "Enter at least one team name", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    executeTeamDispatch(
                        scopeTitle = scopeTitle,
                        pins = matched,
                        teamNames = teamNames,
                        alsoExportZip = cbExportZip.isChecked
                    )
                }
                .setNeutralButton("Clear Teams") { _, _ ->
                    val matched = computeMatchingPins().filter { it.assignedTeam.isNotBlank() }
                    if (matched.isEmpty()) {
                        Toast.makeText(activity, "No assigned teams to clear in matching pins", Toast.LENGTH_SHORT).show()
                        return@setNeutralButton
                    }
                    val clearMap = matched.associate { it.id to "" }
                    repository.savePinsAssignedTeamBatch(matched, clearMap, notifySyncError)
                    Toast.makeText(activity, "Cleared team assignment on ${matched.size} pins", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .create(),
            false
        )
    }

    private fun executeTeamDispatch(
        scopeTitle: String,
        pins: List<PinItem>,
        teamNames: List<String>,
        alsoExportZip: Boolean
    ) {
        val teamCount = minOf(teamNames.size, pins.size)
        val activeTeams = teamNames.take(teamCount)
        Toast.makeText(activity, "Assigning ${pins.size} pins across $teamCount team(s)...", Toast.LENGTH_SHORT).show()
        AppExecutors.batchIoExecutor.execute {
            val assign = if (teamCount <= 1) {
                IntArray(pins.size) { 0 }
            } else {
                RustCoreBridge.splitPinsIntoTeams(pins, teamCount) ?: IntArray(pins.size) { i -> i % teamCount }
            }
            val teamByPinId = HashMap<String, String>(pins.size * 2)
            val buckets = Array(teamCount) { ArrayList<PinItem>() }
            for (i in pins.indices) {
                val t = assign.getOrElse(i) { 0 }.coerceIn(0, teamCount - 1)
                val teamLabel = activeTeams[t]
                teamByPinId[pins[i].id] = teamLabel
                buckets[t].add(pins[i].copy(assignedTeam = teamLabel))
            }

            var zipFile: File? = null
            val summaryLines = ArrayList<String>(teamCount)
            for (t in 0 until teamCount) {
                if (buckets[t].isNotEmpty()) {
                    summaryLines.add("${activeTeams[t]}: ${buckets[t].size} pins")
                }
            }
            if (alsoExportZip) {
                val outDir = File(activity.cacheDir, "exports").apply { mkdirs() }
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                val cleanBase = scopeTitle.replace(Regex("""[^\w\u0600-\u06FF-]+"""), "_").take(32).ifBlank { "TeamSplit" }
                val zf = File(outDir, "${cleanBase}_${teamCount}Teams_$stamp.zip")
                ZipOutputStream(BufferedOutputStream(FileOutputStream(zf), 32 * 1024)).use { zos ->
                    for (t in 0 until teamCount) {
                        val grp = buckets[t]
                        if (grp.isEmpty()) continue
                        val tName = activeTeams[t]
                        val safeTeam = tName.replace(Regex("""[^\w\u0600-\u06FF-]+"""), "_").take(24).ifBlank { "Team${t + 1}" }
                        val kmlXml = KmlCsvExporter.buildKmlXml("$scopeTitle - $tName", grp, emptyList())
                        zos.putNextEntry(ZipEntry("${cleanBase}_${safeTeam}_${grp.size}pins.kml"))
                        zos.write(kmlXml.toByteArray(Charsets.UTF_8))
                        zos.closeEntry()
                    }
                    zos.flush()
                }
                zipFile = zf
            }

            AppExecutors.postMain {
                if (activity.isFinishing || activity.isDestroyed) return@postMain
                repository.savePinsAssignedTeamBatch(pins, teamByPinId, notifySyncError)
                Toast.makeText(
                    activity,
                    "Dispatched ${pins.size} pins → ${summaryLines.joinToString(" • ")}",
                    Toast.LENGTH_LONG
                ).show()
                if (zipFile != null) {
                    val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", zipFile)
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "application/zip"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(
                            Intent.EXTRA_TEXT,
                            "$scopeTitle dispatch (${pins.size} pins):\n${summaryLines.joinToString("\n")}"
                        )
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    safeStartActivity(Intent.createChooser(share, "Share Team KML Bundle"), "No app available to share ZIP")
                }
            }
        }
    }

    fun buildShiftDashboardPage(
        layerName: String,
        pins: List<PinItem>,
        totalPending: Int,
        onBack: () -> Unit
    ): View {
        val p = currentPalette()
        val (outer, body) = makePageFrame("Shift Pace • $layerName", onBack, null, true)
        val nowMs = System.currentTimeMillis()
        val events = ArrayList<Triple<Int, String, Long>>(pins.size)
        for (pin in pins) {
            val st = PinStatus.fromRaw(pin.status)
            if (st == PinStatus.PENDING) continue
            val code = if (st == PinStatus.DONE) 0 else 1
            val op = pin.editedBy.ifBlank { "Field" }
            val ts = if (pin.editedAt > 0L) pin.editedAt else pin.updatedAt
            if (ts > 0L) events.add(Triple(code, op, ts))
        }

        val pace = RustCoreBridge.computeShiftPace(nowMs, totalPending, events)
        val summaryCard = DesignSystem.createGroupedCard(activity, p, radiusDp = 16f, paddingHDp = 14, paddingVDp = 12)
        val pphText = if (pace != null && pace.folderPinsPerHour > 0.0) {
            "${"%.1f".format(Locale.US, pace.folderPinsPerHour)} pins/hr"
        } else "No logged activity yet"
        val etaText = if (pace != null && pace.estRemainingMinutes >= 0) {
            val h = pace.estRemainingMinutes / 60
            val m = pace.estRemainingMinutes % 60
            if (h > 0) "Est. ${h}h ${m}m left ($totalPending pending)" else "Est. ${m}m left ($totalPending pending)"
        } else "$totalPending pending pins"

        summaryCard.addView(TextView(activity).apply {
            text = pphText
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
            DesignSystem.applyTabularNumerals(this)
        })
        summaryCard.addView(TextView(activity).apply {
            text = etaText
            textSize = 13f
            setTextColor(p.textSecondary)
            setPadding(0, dp(2), 0, dp(10))
        })

        val rows = pace?.teams.orEmpty()
        summaryCard.addView(MaterialButton(activity).apply {
            text = "Copy Mid-Shift WhatsApp Summary"
            textSize = 13f
            isAllCaps = false
            insetTop = 0
            insetBottom = 0
            cornerRadius = dp(12)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
            DesignSystem.applyPrimaryCtaButton(this, p)
            UiAnimations.attachSnappyPress(this)
            setOnClickListener {
                val report = buildString {
                    append("*Shift Pace — $layerName*\n")
                    append("Pace: $pphText • $etaText\n")
                    for (r in rows) {
                        val flag = buildString {
                            if (r.isStalled) append(" [STALLED ${r.idleMinutes}m]")
                            if (r.isHighIssue) append(" [HIGH ISSUES]")
                        }
                        append("• ${r.operator}: ${r.doneCount} done, ${r.issueCount} issue (${"%.1f".format(Locale.US, r.pinsPerHour)}/hr)$flag\n")
                    }
                }.trim()
                val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("Shift Pace", report))
                Toast.makeText(activity, "Shift pace summary copied", Toast.LENGTH_SHORT).show()
            }
        })
        body.addView(summaryCard)

        if (rows.isEmpty()) {
            body.addView(TextView(activity).apply {
                text = "No team edits recorded yet in this folder."
                textSize = 13f
                setTextColor(p.textSecondary)
                setPadding(dp(4), dp(14), dp(4), dp(4))
            })
        } else {
            for (r in rows) {
                val rowCard = DesignSystem.createGroupedCard(activity, p, radiusDp = 14f, paddingHDp = 14, paddingVDp = 10).apply {
                    val lp = (layoutParams as? LinearLayout.LayoutParams) ?: LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                    lp.topMargin = dp(8)
                    layoutParams = lp
                }
                val alertTag = buildString {
                    if (r.isStalled) append(" • STALLED (${r.idleMinutes}m idle)")
                    if (r.isHighIssue) append(" • HIGH ISSUE RATE")
                }
                rowCard.addView(TextView(activity).apply {
                    text = "${r.operator}$alertTag"
                    textSize = 13.5f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(if (r.isStalled || r.isHighIssue) Color.parseColor("#E65100") else p.textPrimary)
                })
                rowCard.addView(TextView(activity).apply {
                    text = "Done: ${r.doneCount} • Issues: ${r.issueCount} • Pace: ${"%.1f".format(Locale.US, r.pinsPerHour)}/hr • Idle ${r.idleMinutes}m"
                    textSize = 12f
                    setTextColor(p.textSecondary)
                    DesignSystem.applyTabularNumerals(this)
                    setPadding(0, dp(2), 0, 0)
                })
                body.addView(rowCard)
            }
        }
        return outer
    }

    fun buildAuditAndBulkTapPage(
        layerName: String,
        pins: List<PinItem>,
        onBack: () -> Unit
    ): View {
        pendingAuditPins = pins
        val p = currentPalette()
        val (outer, body) = makePageFrame("Audit & Anomalies • $layerName", onBack, null, true)

        val events = ArrayList<Triple<Int, PinItem, Long>>(pins.size)
        for ((idx, pin) in pins.withIndex()) {
            val ts = if (pin.editedAt > 0L) pin.editedAt else pin.updatedAt
            if (ts > 0L && PinStatus.fromRaw(pin.status) != PinStatus.PENDING) {
                events.add(Triple(idx, pin, ts))
            }
        }
        val anomalies = RustCoreBridge.detectBulkTapAnomalies(events).orEmpty()

        body.addView(MaterialButton(activity).apply {
            text = "Compare KoboToolbox CSV / KML"
            textSize = 13f
            isAllCaps = false
            insetTop = 0
            insetBottom = 0
            cornerRadius = dp(12)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(44)
            ).apply { bottomMargin = dp(10) }
            DesignSystem.applyPrimaryCtaButton(this, p)
            UiAnimations.attachSnappyPress(this)
            setOnClickListener {
                runCatching { koboAuditPicker.launch(arrayOf("*/*")) }
                    .onFailure { Toast.makeText(activity, "Could not open file picker", Toast.LENGTH_SHORT).show() }
            }
        })

        if (anomalies.isEmpty()) {
            body.addView(DesignSystem.createGroupedCard(activity, p, radiusDp = 14f, paddingHDp = 14, paddingVDp = 12).apply {
                addView(TextView(activity).apply {
                    text = "No bulk-tap bursts or impossible speed jumps detected in ${events.size} logged edits."
                    textSize = 13f
                    setTextColor(p.textSecondary)
                })
            })
        } else {
            for (a in anomalies) {
                val card = DesignSystem.createGroupedCard(activity, p, radiusDp = 14f, paddingHDp = 14, paddingVDp = 10).apply {
                    val lp = (layoutParams as? LinearLayout.LayoutParams) ?: LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                    lp.topMargin = dp(8)
                    layoutParams = lp
                }
                val kindLabel = if (a.kind == 1) {
                    "Bulk-Tap Burst: ${a.pinCount} pins in ${a.durationSeconds}s (${a.distanceMeters.toInt()}m)"
                } else {
                    val kmh = if (a.durationSeconds > 0) (a.distanceMeters / a.durationSeconds) * 3.6 else 0.0
                    "Speed Spike: ${a.distanceMeters.toInt()}m in ${a.durationSeconds}s (~${kmh.toInt()} km/h)"
                }
                card.addView(TextView(activity).apply {
                    text = "${a.operator} • $kindLabel"
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#D84315"))
                })
                val samplePin = pins.getOrNull(a.samplePinIndex)
                if (samplePin != null) {
                    card.addView(TextView(activity).apply {
                        text = "Tap to inspect: ${samplePin.name.ifBlank { "Pin" }}"
                        textSize = 12f
                        setTextColor(p.textSecondary)
                        setPadding(0, dp(2), 0, 0)
                    })
                    card.setOnClickListener {
                        closeFullPage()
                        selectPinAndOpenCard(samplePin, true)
                    }
                }
                body.addView(card)
            }
        }
        return outer
    }

    private fun runKoboAuditWithUri(uri: Uri) {
        val pins = pendingAuditPins
        if (pins.isEmpty()) return
        Toast.makeText(activity, "Auditing against KoboToolbox export...", Toast.LENGTH_SHORT).show()
        AppExecutors.batchIoExecutor.execute {
            val text = runCatching {
                activity.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            }.getOrNull().orEmpty()
            val coordRegex = Regex("""(-?\d{1,2}\.\d{3,})\s*[,;\t ]+\s*(-?\d{1,3}\.\d{3,})""")
            val refCoords = coordRegex.findAll(text).mapNotNull { m ->
                val a = m.groupValues[1].toDoubleOrNull()
                val b = m.groupValues[2].toDoubleOrNull()
                if (a == null || b == null) return@mapNotNull null
                // Support both lat,lng (CSV) and lng,lat (KML) for Iraq/Kurdistan coordinates
                when {
                    abs(a) <= 90.0 && abs(b) <= 180.0 && a in 25.0..45.0 && b in 35.0..55.0 -> a to b
                    abs(b) <= 90.0 && abs(a) <= 180.0 && b in 25.0..45.0 && a in 35.0..55.0 -> b to a
                    abs(a) <= 90.0 && abs(b) <= 180.0 -> a to b
                    else -> null
                }
            }.toList()

            val drifted = ArrayList<Pair<PinItem, Double>>()
            if (refCoords.isNotEmpty()) {
                for (pin in pins) {
                    if (PinStatus.fromRaw(pin.status) == PinStatus.PENDING) continue
                    val nearestM = refCoords.minOf { (la, ln) ->
                        RoutingEngine.haversineMeters(pin.lat, pin.lng, la, ln)
                    }
                    if (nearestM > 25.0) drifted.add(pin to nearestM)
                }
                drifted.sortByDescending { it.second }
            }

            AppExecutors.postMain {
                if (activity.isFinishing || activity.isDestroyed) return@postMain
                if (refCoords.isEmpty()) {
                    Toast.makeText(activity, "No valid coordinates found in selected file", Toast.LENGTH_LONG).show()
                    return@postMain
                }
                if (drifted.isEmpty()) {
                    Toast.makeText(
                        activity,
                        "Kobo audit clean: ${refCoords.size} reference points checked, 0 pins >25m drift",
                        Toast.LENGTH_LONG
                    ).show()
                    return@postMain
                }
                val top = drifted.take(20)
                val labels = top.map { (pin, m) ->
                    "${pin.name.ifBlank { "Pin" }} — ${m.toInt()}m drift (${pin.editedBy.ifBlank { "Field" }})"
                }.toTypedArray()
                showThemedDialog(
                    themedDialogBuilder("Kobo GPS Drift (${drifted.size} pins >25m)")
                        .setItems(labels) { _, which ->
                            val picked = top.getOrNull(which)?.first ?: return@setItems
                            closeFullPage()
                            selectPinAndOpenCard(picked, true)
                        }
                        .setNegativeButton("Close", null)
                        .create(),
                    false
                )
            }
        }
    }
}
