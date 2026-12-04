package com.terrasync.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.widget.ImageButton
import android.widget.ImageView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.materialswitch.MaterialSwitch
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.text.Editable
import android.text.TextWatcher
import android.util.Xml
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import org.json.JSONArray
import androidx.core.widget.doAfterTextChanged
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.io.BufferedOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Streaming Excel (.xlsx) & CSV/TSV importer for v3.19.0:
 *  - Multi-sheet .xlsx support + streaming XML/CSV parsing (zero extra dependencies)
 *  - Pre-import column/value & keyword filter with live matched-row counter
 *  - Multi-column Name & Description builders + live Pin #1 preview
 *  - Auto-Group into subfolders (Group By column -> folderPath / KML <Folder>)
 *  - Direct Team (assignedTeam) & Status column mapping
 *  - Auto-fix coordinates: combined lat/lng or Kobo _geolocation, swapped Iraq/Kurdistan coords, UTM Zone 38N -> WGS84
 *  - Duplicate protection (same name or <2m) + 1-tap saved column presets
 *  - Import straight into TerraSync as a folder OR export & share as .kml
 */
class SheetImportController(
    private val activity: AppCompatActivity,
    private val dp: (Int) -> Int,
    private val currentPalette: () -> ThemePalette,
    private val themedDialogBuilder: (String) -> AlertDialog.Builder,
    private val showThemedDialog: (AlertDialog, Boolean) -> AlertDialog,
    private val onImportParsedKml: (List<Pair<ParsedKml, String>>) -> Unit,
    private val safeStartActivity: (Intent, String) -> Unit
) {
    private data class SheetTable(
        val sheetName: String,
        val headers: List<String>,
        val rows: List<List<String>>
    )

    private data class WorkbookSummary(
        val tempFile: File,
        val isXlsx: Boolean,
        val displayName: String,
        val sheetNames: List<String>
    )

    companion object {
        private const val PREFS_PRESETS = "terrasync_sheet_import_presets"

        fun isSpreadsheetFile(displayName: String, mimeType: String?): Boolean {
            val lower = displayName.lowercase(Locale.ROOT)
            if (lower.endsWith(".xlsx") || lower.endsWith(".csv") || lower.endsWith(".tsv")) return true
            val m = mimeType?.lowercase(Locale.ROOT).orEmpty()
            return m.contains("spreadsheetml") ||
                m == "text/csv" ||
                m == "text/comma-separated-values" ||
                m == "text/tab-separated-values" ||
                m == "application/csv" ||
                m == "text/x-comma-separated-values" ||
                m == "application/vnd.ms-excel"
        }
    }

    fun openImportWizard(uri: Uri, rawDisplayName: String) {
        val baseName = rawDisplayName.substringBeforeLast('.').ifBlank { AppStrings.importedSheet(activity) }
        val isXlsx = rawDisplayName.lowercase(Locale.ROOT).endsWith(".xlsx") ||
            (activity.contentResolver.getType(uri)?.lowercase(Locale.ROOT)?.contains("spreadsheetml") == true)
        AppToast.show(activity, AppStrings.readingSheet(activity))

        AppExecutors.batchIoExecutor.execute {
            val tempDir = File(activity.cacheDir, "sheet_import").apply { mkdirs() }
            val tempFile = File(tempDir, "import_${System.currentTimeMillis()}.${if (isXlsx) "xlsx" else "csv"}")
            val copied = runCatching {
                activity.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(tempFile).use { output -> input.copyTo(output, 32 * 1024) }
                }
                tempFile.exists() && tempFile.length() > 0L
            }.getOrDefault(false)

            if (!copied) {
                AppExecutors.postMain {
                    AppToast.show(activity, AppStrings.couldNotReadFile(activity), long = true)
                }
                return@execute
            }

            val sheets = if (isXlsx) {
                runCatching { listXlsxSheetNames(tempFile) }.getOrDefault(emptyList())
            } else {
                listOf(baseName)
            }

            if (sheets.isEmpty()) {
                tempFile.delete()
                AppExecutors.postMain {
                    AppToast.show(activity, AppStrings.noReadableSheets(activity), long = true)
                }
                return@execute
            }

            val wb = WorkbookSummary(tempFile, isXlsx, baseName, sheets)
            AppExecutors.postMain {
                if (activity.isFinishing || activity.isDestroyed) return@postMain
                if (sheets.size > 1) {
                    // Tick one or more sheets; each becomes its own folder (or KML file).
                    val checked = BooleanArray(sheets.size)
                    var chooseDialog: AlertDialog? = null
                    // Continue is greyed out (not just disabled: the themed colour hid it) until a sheet is ticked.
                    fun syncContinue() {
                        chooseDialog?.getButton(AlertDialog.BUTTON_POSITIVE)?.let { b ->
                            val on = checked.any { it }
                            b.isEnabled = on
                            b.alpha = if (on) 1f else 0.38f
                        }
                    }
                    chooseDialog = showThemedDialog(
                        themedDialogBuilder(AppStrings.selectSheetsTitle(activity, sheets.size))
                            .setMultiChoiceItems(sheets.toTypedArray(), checked) { _, which, isChecked ->
                                checked[which] = isChecked
                                syncContinue()
                            }
                            .setPositiveButton(AppStrings.continueBtn(activity)) { _, _ ->
                                val picked = checked.indices.filter { checked[it] }
                                if (picked.isEmpty()) tempFile.delete() else loadSheetsAndShowMapper(wb, picked)
                            }
                            .setNegativeButton(AppStrings.cancel(activity)) { _, _ -> tempFile.delete() }
                            .setOnCancelListener { tempFile.delete() }
                            .create(),
                        false
                    )
                    syncContinue()
                } else {
                    loadSheetsAndShowMapper(wb, listOf(0))
                }
            }
        }
    }

    private fun loadSheetsAndShowMapper(wb: WorkbookSummary, sheetIdxs: List<Int>) {
        val label = if (sheetIdxs.size == 1) "\"${wb.sheetNames[sheetIdxs[0]]}\"" else AppStrings.sheetsCount(activity, sheetIdxs.size)
        AppToast.show(activity, AppStrings.loadingSheet(activity, label))
        AppExecutors.batchIoExecutor.execute {
            val tables = sheetIdxs.mapNotNull { idx ->
                runCatching {
                    if (wb.isXlsx) readXlsxSheet(wb.tempFile, idx, wb.sheetNames[idx])
                    else readCsvSheet(wb.tempFile, wb.sheetNames[idx])
                }.getOrNull()?.takeIf { it.headers.isNotEmpty() && it.rows.isNotEmpty() }
            }
            wb.tempFile.delete()

            AppExecutors.postMain {
                if (activity.isFinishing || activity.isDestroyed) return@postMain
                if (tables.isEmpty()) {
                    AppToast.show(activity, AppStrings.sheetNoRows(activity), long = true)
                    return@postMain
                }
                if (tables.size < sheetIdxs.size) {
                    AppToast.show(activity, AppStrings.someSheetsEmpty(activity, sheetIdxs.size - tables.size), long = true)
                }
                showColumnMapperDialog(tables)
            }
        }
    }

    /** [table]'s rows in the column order of [headers] (columns matched by name; missing ones are empty). */
    private fun rowsInColumnsOf(table: SheetTable, headers: List<String>): List<List<String>> {
        val own = table.headers.map { it.trim().lowercase(Locale.ROOT) }
        val map = headers.map { h -> own.indexOf(h.trim().lowercase(Locale.ROOT)) }
        return table.rows.map { r -> map.map { idx -> if (idx >= 0) r.getOrElse(idx) { "" } else "" } }
    }

    /**
     * Column setup for one or more sheets. The first sheet's columns are set up; the other sheets
     * use the same columns (matched by name). Each sheet becomes its own folder (or KML file),
     * named in the name box (the sheet name to start with).
     */
    private fun showColumnMapperDialog(tables: List<SheetTable>) {
        val p = currentPalette()
        val night = p.isDark
        val table = tables.first()
        val headers = table.headers
        val multi = tables.size > 1
        val sheetRows: List<List<List<String>>> = tables.map { t -> if (t === table) t.rows else rowsInColumnsOf(t, headers) }
        val allRows: List<List<String>> = sheetRows.flatten()
        // Name boxes (one per sheet): the folder / KML file name.
        val nameBoxes = ArrayList<EditText>(tables.size)
        var nameTypedByUser = false
        var settingNameFromFilter = false
        fun sheetTitle(i: Int): String = nameBoxes.getOrNull(i)?.text?.toString()?.trim()?.ifBlank { null } ?: tables[i].sheetName

        var latCol = guessCol(headers, listOf("lat", "latitude", "y", "northing", "geo_lat"))
        var lngCol = guessCol(headers, listOf("lng", "lon", "long", "longitude", "x", "easting", "geo_lng"))
        var combinedCol = if (latCol < 0 || lngCol < 0) {
            guessCol(headers, listOf("_geolocation", "geolocation", "location", "coords", "coordinates", "gps", "point"))
        } else -1

        val nameCols = mutableListOf<Int>()
        val guessName = guessCol(headers, listOf("name", "meter", "id", "point", "code", "customer", "title", "account"))
        if (guessName >= 0) nameCols.add(guessName) else if (headers.isNotEmpty()) nameCols.add(0)

        val descCols = mutableListOf<Int>()
        var groupByCol = guessCol(headers, listOf("feeder", "zone", "folder", "area", "sector", "city"))
        var teamCol = guessCol(headers, listOf("team", "assigned", "assignedteam", "crew", "technician", "group"))
        var statusCol = guessCol(headers, listOf("status", "state", "result"))

        var filterCol = -1
        var filterSelectedValues = linkedSetOf<String>()
        var filterKeyword = ""
        var skipDuplicates = false
        var combineSheets = false
        var dispatchEnabled = false
        var dispatchTeamNames = listOf("Team 1")
        var dispatchSplitFolders = false
        var dispatchExportZip = false

        val sheetDialog = BottomSheetDialog(activity)
        val sheetRoot = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            DesignSystem.applyFloatingSurface(
                activity,
                this,
                p,
                radiusDp = 28f,
                elevationDp = 12f,
                topOnly = true,
                fillOverride = p.surfaceCanvas,
                strokeOverride = if (night) p.borderSubtle else Color.TRANSPARENT
            )
            setPadding(0, dp(10), 0, dp(14))
        }

        var sheetBehaviorRef: BottomSheetBehavior<View>? = null
        val topDragBar = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setOnTouchListener { _, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> sheetBehaviorRef?.isDraggable = true
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> sheetBehaviorRef?.isDraggable = false
                }
                false
            }
        }

        // Drag handle
        topDragBar.addView(View(activity).apply {
            background = GradientDrawable().apply {
                setColor(p.handleColor)
                cornerRadius = dp(2).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(dp(38), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(10)
            }
        })

        // Header row: title + circular close button
        val headerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), 0, dp(16), dp(6))
        }
        headerRow.addView(TextView(activity).apply {
            text = if (multi) AppStrings.importSheetsTitle(activity, tables.size) else AppStrings.importOneSheetTitle(activity, table.sheetName)
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10)
            }
        })
        headerRow.addView(ImageButton(activity).apply {
            setImageResource(R.drawable.ic_close)
            setColorFilter(p.textSecondary)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                setColor(p.surfaceTonal)
                cornerRadius = dp(17).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            UiAnimations.attachSnappyPress(this, 0.92f)
            setOnClickListener { sheetDialog.dismiss() }
        })
        topDragBar.addView(headerRow)
        sheetRoot.addView(topDragBar)

        // Compact status pills row
        val pillsRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(2), dp(20), dp(10))
        }
        fun makeStatPill(bgColor: Int, fgColor: Int): TextView = TextView(activity).apply {
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(fgColor)
            DesignSystem.applyTabularNumerals(this)
            setPadding(dp(9), dp(4), dp(9), dp(4))
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(10).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6) }
        }
        val tvPillValid = makeStatPill(p.accentPrimarySoft, p.accentPrimary)
        val tvPillRows = makeStatPill(p.surfaceTonal, p.textSecondary)
        val tvPillSkipped = makeStatPill(p.redSoft, p.red).apply { visibility = View.GONE }
        pillsRow.addView(tvPillValid)
        pillsRow.addView(tvPillRows)
        pillsRow.addView(tvPillSkipped)
        sheetRoot.addView(pillsRow)

        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), 0, dp(18), dp(12))
        }

        // Name of what gets made: the folder (Import to App) or the KML file (Export .KML).
        val tvFolderNamesHeader = TextView(activity).apply {
            text = if (multi) AppStrings.folderNamesPerSheet(activity) else AppStrings.folderFileName(activity)
            textSize = 11f
            letterSpacing = 0.06f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textSecondary)
            setPadding(dp(2), dp(2), 0, dp(6))
        }
        if (multi) {
            val swCombine = MaterialSwitch(activity).apply {
                isChecked = combineSheets
                DesignSystem.styleMaterialSwitch(this, p)
                setOnCheckedChangeListener { _, isChecked ->
                    combineSheets = isChecked
                    tvFolderNamesHeader.text = if (!combineSheets) AppStrings.folderNamesPerSheet(activity) else AppStrings.folderFileName(activity)
                    for (i in 1 until nameBoxes.size) {
                        nameBoxes[i].visibility = if (combineSheets) View.GONE else View.VISIBLE
                    }
                }
            }
            val combineCard = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(8), dp(12), dp(8))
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
                ).apply { bottomMargin = dp(8) }
            }
            val combineTextCol = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) }
            }
            combineTextCol.addView(TextView(activity).apply {
                text = AppStrings.combineIntoOneFolder(activity)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(p.textPrimary)
            })
            combineTextCol.addView(TextView(activity).apply {
                text = AppStrings.combineIntoOneFolderSub(activity)
                textSize = 11.5f
                setTextColor(p.textSecondary)
            })
            combineCard.addView(combineTextCol)
            combineCard.addView(swCombine)
            body.addView(combineCard)
        }
        body.addView(tvFolderNamesHeader)
        tables.forEach { t ->
            val box = DesignSystem.createThemedEditText(activity, p, t.sheetName, initialText = t.sheetName).apply {
                (layoutParams as? LinearLayout.LayoutParams)?.bottomMargin = dp(8)
                doAfterTextChanged { if (!settingNameFromFilter) nameTypedByUser = true }
            }
            nameBoxes.add(box)
            body.addView(box)
        }

        // Mini pin preview card
        val previewCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = DesignSystem.buildOpaqueDrawable(
                ctx = activity,
                fillColor = p.surfaceTonal,
                radiusDp = 14f,
                strokeColor = p.borderSubtle,
                strokeDp = 1f
            )
        }
        previewCard.addView(TextView(activity).apply {
            text = AppStrings.previewFirstPin(activity)
            textSize = 10.5f
            letterSpacing = 0.06f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textSecondary)
        })
        val tvPrevTitle = TextView(activity).apply {
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
            setPadding(0, dp(3), 0, 0)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val tvPrevCoords = TextView(activity).apply {
            textSize = 12f
            setTextColor(p.textSecondary)
            DesignSystem.applyTabularNumerals(this)
            setPadding(0, dp(2), 0, 0)
        }
        val tvPrevMeta = TextView(activity).apply {
            textSize = 12f
            setTextColor(p.textSecondary)
            setPadding(0, dp(2), 0, 0)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        previewCard.addView(tvPrevTitle)
        previewCard.addView(tvPrevCoords)
        previewCard.addView(tvPrevMeta)
        body.addView(previewCard)

        fun makeMiniChip(label: String, onClick: () -> Unit): TextView = TextView(activity).apply {
            text = label
            textSize = 11.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            background = DesignSystem.buildOpaqueDrawable(
                ctx = activity,
                fillColor = p.surfaceTonal,
                radiusDp = 12f
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(6) }
            UiAnimations.attachSnappyPress(this, 0.96f)
            setOnClickListener { onClick() }
        }

        fun makeGroupedCard(): LinearLayout = LinearLayout(activity).apply {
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

        val btnMapRows = LinkedHashMap<String, TextView>()
        fun addGroupedMappingRow(card: LinearLayout, key: String, title: String, addTopDivider: Boolean, onClick: () -> Unit) {
            if (addTopDivider) {
                card.addView(View(activity).apply {
                    setBackgroundColor(p.divider)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                        marginStart = dp(14)
                        marginEnd = dp(14)
                    }
                })
            }
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
                setPadding(dp(14), dp(10), dp(12), dp(10))
                UiAnimations.applyRowRipple(activity, this, night)
                setOnClickListener { onClick() }
            }
            val textCol = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(8)
                }
            }
            textCol.addView(TextView(activity).apply {
                text = title
                textSize = 11.5f
                setTextColor(p.textSecondary)
            })
            val tvVal = TextView(activity).apply {
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                setTextColor(p.textPrimary)
                setPadding(0, dp(2), 0, 0)
            }
            btnMapRows[key] = tvVal
            textCol.addView(tvVal)
            row.addView(textCol)
            row.addView(ImageView(activity).apply {
                setImageResource(R.drawable.ic_ts_chevron_right)
                setColorFilter(p.iconMuted)
                layoutParams = LinearLayout.LayoutParams(dp(18), dp(18))
            })
            card.addView(row)
        }

        fun colLabel(idx: Int): String = if (idx in headers.indices) headers[idx] else AppStrings.noneWord(activity)

        fun rowMatchesFilter(row: List<String>): Boolean {
            if (filterCol in headers.indices) {
                val cell = row.getOrElse(filterCol) { "" }.trim()
                if (filterSelectedValues.isNotEmpty() && cell !in filterSelectedValues) return false
                if (filterKeyword.isNotBlank() && !cell.contains(filterKeyword, ignoreCase = true)) return false
            }
            return true
        }

        fun extractLatLng(row: List<String>): Pair<Double, Double>? {
            if (combinedCol in headers.indices) {
                val raw = row.getOrElse(combinedCol) { "" }.trim()
                val nums = Regex("""-?\d+(?:[.,]\d+)?(?:[eE][+-]?\d+)?""")
                    .findAll(raw)
                    .mapNotNull { it.value.replace(',', '.').toDoubleOrNull() }
                    .toList()
                if (nums.size >= 2) return normalizeCoords(nums[0], nums[1])
            }
            if (latCol in headers.indices && lngCol in headers.indices) {
                val a = row.getOrElse(latCol) { "" }.trim().replace(",", ".").toDoubleOrNull()
                val b = row.getOrElse(lngCol) { "" }.trim().replace(",", ".").toDoubleOrNull()
                if (a != null && b != null) return normalizeCoords(a, b)
            }
            return null
        }

        fun buildPinName(row: List<String>, rowIdx: Int): String {
            val parts = nameCols.mapNotNull { c ->
                row.getOrElse(c) { "" }.trim().takeIf { it.isNotEmpty() }
            }
            return if (parts.isNotEmpty()) parts.joinToString(" - ") else "Pin ${rowIdx + 1}"
        }

        fun buildPinDesc(row: List<String>): String {
            return descCols.mapNotNull { c ->
                val v = row.getOrElse(c) { "" }.trim()
                if (v.isNotEmpty()) "${headers[c]}: $v" else null
            }.joinToString("\n")
        }

        fun refreshUi() {
            btnMapRows["coords"]?.apply {
                val configured = combinedCol >= 0 || (latCol >= 0 && lngCol >= 0)
                text = if (combinedCol >= 0) AppStrings.combinedColumnValue(activity, colLabel(combinedCol)) else AppStrings.latLngColumnsValue(activity, colLabel(latCol), colLabel(lngCol))
                setTextColor(if (configured) p.textPrimary else p.red)
                setTypeface(null, if (configured) Typeface.BOLD else Typeface.NORMAL)
            }
            btnMapRows["name"]?.apply {
                val hasName = nameCols.isNotEmpty()
                text = if (!hasName) AppStrings.autoPinNumber(activity) else nameCols.joinToString(" + ") { colLabel(it) }
                setTextColor(if (hasName) p.textPrimary else p.textSecondary)
                setTypeface(null, if (hasName) Typeface.BOLD else Typeface.NORMAL)
            }
            btnMapRows["desc"]?.apply {
                val hasDesc = descCols.isNotEmpty()
                text = if (!hasDesc) AppStrings.noneWord(activity) else descCols.joinToString(", ") { colLabel(it) }
                setTextColor(if (hasDesc) p.textPrimary else p.textSecondary)
                setTypeface(null, if (hasDesc) Typeface.BOLD else Typeface.NORMAL)
            }
            btnMapRows["filter"]?.apply {
                val hasFilter = filterCol >= 0 && (filterSelectedValues.isNotEmpty() || filterKeyword.isNotBlank())
                if (filterCol < 0) {
                    text = AppStrings.allRowsTapToFilter(activity)
                    setTextColor(p.textSecondary)
                    setTypeface(null, Typeface.NORMAL)
                } else {
                    val vDesc = when {
                        filterSelectedValues.isNotEmpty() -> AppStrings.valuesCount(activity, filterSelectedValues.size)
                        filterKeyword.isNotBlank() -> "contains \"$filterKeyword\""
                        else -> AppStrings.all(activity)
                    }
                    text = "${DesignSystem.isolateBidi(colLabel(filterCol))}: ${DesignSystem.isolateBidi(vDesc)}"
                    setTextColor(if (hasFilter) p.accentPrimary else p.textSecondary)
                    setTypeface(null, if (hasFilter) Typeface.BOLD else Typeface.NORMAL)
                }
            }
            btnMapRows["extra"]?.apply {
                val hasExtra = groupByCol >= 0 || teamCol >= 0 || statusCol >= 0
                text = AppStrings.groupTeamStatusValue(
                    activity,
                    DesignSystem.isolateBidi(colLabel(groupByCol)),
                    DesignSystem.isolateBidi(colLabel(teamCol)),
                    DesignSystem.isolateBidi(colLabel(statusCol))
                )
                setTextColor(if (hasExtra) p.textPrimary else p.textSecondary)
                setTypeface(null, if (hasExtra) Typeface.BOLD else Typeface.NORMAL)
            }
            btnMapRows["dispatch"]?.apply {
                if (!dispatchEnabled || dispatchTeamNames.isEmpty()) {
                    text = AppStrings.dispatchOffValue(activity)
                    setTextColor(p.textSecondary)
                    setTypeface(null, Typeface.NORMAL)
                } else {
                    val namesSummary = if (dispatchTeamNames.size <= 3) {
                        dispatchTeamNames.joinToString(", ") { DesignSystem.isolateBidi(it) }
                    } else {
                        "${DesignSystem.isolateBidi(AppStrings.teamsCountShort(activity, dispatchTeamNames.size))} (${dispatchTeamNames.take(2).joinToString(", ") { DesignSystem.isolateBidi(it) }}…)"
                    }
                    val extras = buildList {
                        if (dispatchSplitFolders) add(AppStrings.separateFolders(activity))
                        if (dispatchExportZip) add("+ ZIP")
                    }.joinToString(" • ") { DesignSystem.isolateBidi(it) }
                    text = if (extras.isNotEmpty()) DesignSystem.joinBidi(namesSummary, extras) else namesSummary
                    setTextColor(p.accentPrimary)
                    setTypeface(null, Typeface.BOLD)
                }
            }

            var matched = 0
            var valid = 0
            var firstTitle = ""
            var firstCoords = ""
            var firstMeta = ""
            for (i in allRows.indices) {
                val r = allRows[i]
                if (!rowMatchesFilter(r)) continue
                matched++
                val ll = extractLatLng(r)
                if (ll != null) {
                    valid++
                    if (firstTitle.isEmpty()) {
                        firstTitle = buildPinName(r, i)
                        firstCoords = "${"%.5f".format(Locale.US, ll.first)}, ${"%.5f".format(Locale.US, ll.second)}"
                        val d = buildPinDesc(r).replace("\n", " | ")
                        val grp = if (groupByCol >= 0) r.getOrElse(groupByCol) { "" }.trim() else ""
                        val tm = if (teamCol >= 0) r.getOrElse(teamCol) { "" }.trim() else ""
                        val meta = listOfNotNull(
                            grp.takeIf { it.isNotEmpty() }?.let { AppStrings.folderValue(activity, it) },
                            tm.takeIf { it.isNotEmpty() }?.let { AppStrings.teamValue(activity, it) }
                        ).joinToString(" • ")
                        firstMeta = listOf(meta, d).filter { it.isNotBlank() }.joinToString(" • ")
                    }
                }
            }
            val skipped = matched - valid
            tvPillValid.text = AppStrings.validCount(activity, valid)
            tvPillRows.text = AppStrings.rowsMatched(activity, matched, allRows.size)
            // One filter value picked: the folder takes its name (until a name is typed).
            if (!multi && !nameTypedByUser) {
                val auto = if (filterCol >= 0 && filterSelectedValues.size == 1) filterSelectedValues.first() else table.sheetName
                nameBoxes.firstOrNull()?.let { box ->
                    if (box.text.toString() != auto) {
                        settingNameFromFilter = true
                        box.setText(auto)
                        settingNameFromFilter = false
                    }
                }
            }
            if (skipped > 0) {
                tvPillSkipped.visibility = View.VISIBLE
                tvPillSkipped.text = AppStrings.skippedCount(activity, skipped)
            } else {
                tvPillSkipped.visibility = View.GONE
            }
            if (firstTitle.isNotEmpty()) {
                tvPrevTitle.text = firstTitle
                tvPrevCoords.visibility = View.VISIBLE
                tvPrevCoords.text = firstCoords
                tvPrevMeta.visibility = if (firstMeta.isNotBlank()) View.VISIBLE else View.GONE
                tvPrevMeta.text = firstMeta
            } else {
                tvPrevTitle.text = AppStrings.noValidCoords(activity)
                tvPrevCoords.visibility = View.GONE
                tvPrevMeta.visibility = View.VISIBLE
                tvPrevMeta.text = AppStrings.checkLatLngColumns(activity)
            }
        }

        // Section 1 header: COLUMN MAPPING + right-aligned Preset chips
        val mapHeaderRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(14), dp(0), dp(6))
        }
        mapHeaderRow.addView(TextView(activity).apply {
            text = AppStrings.columnMappingTitle(activity)
            textSize = 11f
            letterSpacing = 0.06f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textSecondary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        mapHeaderRow.addView(makeMiniChip(AppStrings.loadPreset(activity)) {
            val prefs = activity.getSharedPreferences(PREFS_PRESETS, Context.MODE_PRIVATE)
            val names = prefs.all.keys.sorted()
            if (names.isEmpty()) {
                AppToast.show(activity, AppStrings.noSavedPresets(activity))
                return@makeMiniChip
            }
            showThemedDialog(
                themedDialogBuilder(AppStrings.loadColumnPreset(activity))
                    .setItems(names.toTypedArray()) { _, which ->
                        val raw = prefs.getString(names[which], null) ?: return@setItems
                        runCatching {
                            val obj = JSONObject(raw)
                            fun findByName(k: String): Int {
                                val v = obj.optString(k, "")
                                return if (v.isBlank()) -1 else headers.indexOfFirst { it.equals(v, ignoreCase = true) }
                            }
                            latCol = findByName("lat")
                            lngCol = findByName("lng")
                            combinedCol = findByName("combined")
                            groupByCol = findByName("groupBy")
                            teamCol = findByName("team")
                            statusCol = findByName("status")
                            nameCols.clear()
                            val na = obj.optJSONArray("nameCols") ?: JSONArray()
                            for (i in 0 until na.length()) {
                                val idx = headers.indexOfFirst { it.equals(na.optString(i), ignoreCase = true) }
                                if (idx >= 0 && idx !in nameCols) nameCols.add(idx)
                            }
                            descCols.clear()
                            val da = obj.optJSONArray("descCols") ?: JSONArray()
                            for (i in 0 until da.length()) {
                                val idx = headers.indexOfFirst { it.equals(da.optString(i), ignoreCase = true) }
                                if (idx >= 0 && idx !in descCols) descCols.add(idx)
                            }
                            refreshUi()
                            AppToast.show(activity, AppStrings.loadedPreset(activity, names[which]))
                        }
                    }
                    .setNegativeButton(AppStrings.cancel(activity), null)
                    .create(),
                false
            )
        })
        mapHeaderRow.addView(makeMiniChip(AppStrings.savePreset(activity)) {
            val et = EditText(activity).apply {
                hint = AppStrings.presetNameHint(activity)
                setTextColor(p.textPrimary)
                setHintTextColor(p.textSecondary)
                setPadding(dp(16), dp(12), dp(16), dp(12))
            }
            showThemedDialog(
                themedDialogBuilder(AppStrings.saveColumnPreset(activity))
                    .setView(et)
                    .setPositiveButton(AppStrings.saveShort(activity)) { _, _ ->
                        val pname = et.text.toString().trim()
                        if (pname.isEmpty()) return@setPositiveButton
                        val obj = JSONObject().apply {
                            put("lat", if (latCol >= 0) headers[latCol] else "")
                            put("lng", if (lngCol >= 0) headers[lngCol] else "")
                            put("combined", if (combinedCol >= 0) headers[combinedCol] else "")
                            put("groupBy", if (groupByCol >= 0) headers[groupByCol] else "")
                            put("team", if (teamCol >= 0) headers[teamCol] else "")
                            put("status", if (statusCol >= 0) headers[statusCol] else "")
                            put("nameCols", JSONArray(nameCols.map { headers[it] }))
                            put("descCols", JSONArray(descCols.map { headers[it] }))
                        }
                        activity.getSharedPreferences(PREFS_PRESETS, Context.MODE_PRIVATE)
                            .edit().putString(pname, obj.toString()).apply()
                        AppToast.show(activity, AppStrings.savedColumnPreset(activity, pname))
                    }
                    .setNegativeButton(AppStrings.cancel(activity), null)
                    .create(),
                false
            )
        })
        body.addView(mapHeaderRow)

        // Grouped Card 1: Column Mapping (Coordinates, Name, Description)
        val mappingCard = makeGroupedCard()
        addGroupedMappingRow(mappingCard, "coords", AppStrings.coordinatesMappingRow(activity), addTopDivider = false) {
            val options = arrayOf(AppStrings.pickLatColumn(activity), AppStrings.pickLngColumn(activity), AppStrings.useCombinedColumn(activity))
            showThemedDialog(
                themedDialogBuilder(AppStrings.coordinateColumns(activity))
                    .setItems(options) { _, which ->
                        val labels = (listOf(AppStrings.noneWord(activity)) + headers).toTypedArray()
                        when (which) {
                            0 -> showThemedDialog(
                                themedDialogBuilder(AppStrings.latColumnTitle(activity))
                                    .setItems(labels) { _, w -> latCol = w - 1; combinedCol = -1; refreshUi() }.create(),
                                false
                            )
                            1 -> showThemedDialog(
                                themedDialogBuilder(AppStrings.lngColumnTitle(activity))
                                    .setItems(labels) { _, w -> lngCol = w - 1; combinedCol = -1; refreshUi() }.create(),
                                false
                            )
                            2 -> showThemedDialog(
                                themedDialogBuilder(AppStrings.combinedColumnTitle(activity))
                                    .setItems(labels) { _, w -> combinedCol = w - 1; refreshUi() }.create(),
                                false
                            )
                        }
                    }
                    .create(),
                false
            )
        }
        addGroupedMappingRow(mappingCard, "name", AppStrings.pinNameColumnsRow(activity), addTopDivider = true) {
            val checked = BooleanArray(headers.size) { it in nameCols }
            showThemedDialog(
                themedDialogBuilder(AppStrings.selectPinNameColumns(activity))
                    .setMultiChoiceItems(headers.toTypedArray(), checked) { _, idx, isChecked ->
                        if (isChecked) {
                            if (idx !in nameCols) nameCols.add(idx)
                        } else {
                            nameCols.remove(idx)
                        }
                    }
                    .setPositiveButton(AppStrings.doneBtn(activity)) { _, _ -> refreshUi() }
                    .create(),
                false
            )
        }
        addGroupedMappingRow(mappingCard, "desc", AppStrings.pinDescColumnsRow(activity), addTopDivider = true) {
            val checked = BooleanArray(headers.size) { it in descCols }
            showThemedDialog(
                themedDialogBuilder(AppStrings.selectDescColumns(activity))
                    .setMultiChoiceItems(headers.toTypedArray(), checked) { _, idx, isChecked ->
                        if (isChecked) {
                            if (idx !in descCols) descCols.add(idx)
                        } else {
                            descCols.remove(idx)
                        }
                    }
                    .setPositiveButton(AppStrings.doneBtn(activity)) { _, _ -> refreshUi() }
                    .create(),
                false
            )
        }
        body.addView(mappingCard)

        // Section 2 header: FILTER & TEAMS
        body.addView(TextView(activity).apply {
            text = AppStrings.filterAndTeamsTitle(activity)
            textSize = 11f
            letterSpacing = 0.06f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textSecondary)
            setPadding(dp(2), dp(14), dp(2), dp(6))
        })

        // Grouped Card 2: Filter Rows, Optional Group/Team/Status, Dispatch/Split Teams
        val filterCard = makeGroupedCard()
        addGroupedMappingRow(filterCard, "filter", AppStrings.filterRowsRow(activity), addTopDivider = false) {
            val labels = (listOf(AppStrings.noFilterAllRows(activity)) + headers).toTypedArray()
            showThemedDialog(
                themedDialogBuilder(AppStrings.filterByColumn(activity))
                    .setItems(labels) { _, w ->
                        if (w == 0) {
                            filterCol = -1
                            filterSelectedValues.clear()
                            filterKeyword = ""
                            refreshUi()
                            return@setItems
                        }
                        val col = w - 1
                        val valueCounts = LinkedHashMap<String, Int>()
                        for (r in allRows) {
                            val v = r.getOrElse(col) { "" }.trim()
                            if (v.isNotEmpty()) valueCounts[v] = (valueCounts[v] ?: 0) + 1
                        }
                        val sortedVals = valueCounts.keys.sortedWith(NATURAL_TEAM_COMPARATOR).take(80)
                        val displayVals = sortedVals.map { "$it (${valueCounts[it]})" }.toTypedArray()
                        val checked = BooleanArray(sortedVals.size) { i ->
                            col == filterCol && sortedVals[i] in filterSelectedValues
                        }
                        showThemedDialog(
                            themedDialogBuilder(AppStrings.filterOnColumn(activity, headers[col]))
                                .setMultiChoiceItems(displayVals, checked) { _, idx, isChecked ->
                                    checked[idx] = isChecked
                                }
                                .setPositiveButton(AppStrings.applyFilter(activity)) { _, _ ->
                                    filterCol = col
                                    filterSelectedValues = linkedSetOf()
                                    for (i in sortedVals.indices) {
                                        if (checked[i]) filterSelectedValues.add(sortedVals[i])
                                    }
                                    filterKeyword = ""
                                    refreshUi()
                                }
                                .setNeutralButton(AppStrings.keywordBtn(activity)) { _, _ ->
                                    val etKw = EditText(activity).apply {
                                        hint = AppStrings.keywordHint(activity)
                                        setText(if (col == filterCol) filterKeyword else "")
                                        setTextColor(p.textPrimary)
                                        setHintTextColor(p.textSecondary)
                                        setPadding(dp(18), dp(14), dp(18), dp(14))
                                    }
                                    showThemedDialog(
                                        themedDialogBuilder(AppStrings.keywordFilterTitle(activity, headers[col]))
                                            .setView(etKw)
                                            .setPositiveButton(AppStrings.applyBtn(activity)) { _, _ ->
                                                filterCol = col
                                                filterSelectedValues.clear()
                                                filterKeyword = etKw.text.toString().trim()
                                                refreshUi()
                                            }
                                            .setNeutralButton(AppStrings.clearBtn(activity)) { _, _ ->
                                                filterCol = -1
                                                filterSelectedValues.clear()
                                                filterKeyword = ""
                                                refreshUi()
                                            }
                                            .setNegativeButton(AppStrings.cancel(activity), null)
                                            .create(),
                                        false
                                    )
                                }
                                .setNegativeButton(AppStrings.clearBtn(activity)) { _, _ ->
                                    filterCol = -1
                                    filterSelectedValues.clear()
                                    filterKeyword = ""
                                    refreshUi()
                                }
                                .create(),
                            false
                        )
                    }
                    .create(),
                false
            )
        }
        addGroupedMappingRow(filterCard, "extra", AppStrings.subfolderTeamStatusRow(activity), addTopDivider = true) {
            val opts = arrayOf(
                AppStrings.splitIntoFoldersOpt(activity, colLabel(groupByCol)),
                AppStrings.assignedTeamColumnOpt(activity, colLabel(teamCol)),
                AppStrings.statusColumnOpt(activity, colLabel(statusCol))
            )
            showThemedDialog(
                themedDialogBuilder(AppStrings.optionalFieldMapping(activity))
                    .setItems(opts) { _, which ->
                        val labels = (listOf(AppStrings.noneWord(activity)) + headers).toTypedArray()
                        when (which) {
                            0 -> showThemedDialog(
                                themedDialogBuilder(AppStrings.splitFoldersBy(activity))
                                    .setItems(labels) { _, w -> groupByCol = w - 1; refreshUi() }.create(),
                                false
                            )
                            1 -> showThemedDialog(
                                themedDialogBuilder(AppStrings.assignedTeamColumnTitle(activity))
                                    .setItems(labels) { _, w -> teamCol = w - 1; refreshUi() }.create(),
                                false
                            )
                            2 -> showThemedDialog(
                                themedDialogBuilder(AppStrings.statusColumnTitle(activity))
                                    .setItems(labels) { _, w -> statusCol = w - 1; refreshUi() }.create(),
                                false
                            )
                        }
                    }
                    .create(),
                false
            )
        }
        addGroupedMappingRow(filterCard, "dispatch", AppStrings.dispatchTitle(activity), addTopDivider = true) {
            val dBox = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(10), dp(20), dp(4))
            }
            dBox.addView(TextView(activity).apply {
                text = AppStrings.dispatchQuickCount(activity)
                textSize = 12f
                setTextColor(p.textSecondary)
                setPadding(0, 0, 0, dp(4))
            })
            val etTeams = EditText(activity).apply {
                hint = AppStrings.teamNamesHint(activity)
                setText(dispatchTeamNames.ifEmpty { listOf("Team 1") }.joinToString(", "))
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
                        etTeams.setText((1..n).joinToString(", ") { "Team $it" })
                        etTeams.setSelection(etTeams.text.length)
                    }
                })
            }
            dBox.addView(HorizontalScrollView(activity).apply {
                isHorizontalScrollBarEnabled = false
                addView(quickRow)
            })
            dBox.addView(TextView(activity).apply {
                text = AppStrings.dispatchTeamNamesLabel(activity)
                textSize = 12f
                setTextColor(p.textSecondary)
                setPadding(0, 0, 0, dp(4))
            })
            dBox.addView(etTeams)

            val cbSplitFolders = CheckBox(activity).apply {
                text = AppStrings.folderPerTeam(activity)
                isChecked = dispatchSplitFolders
                textSize = 13f
                setTextColor(p.textPrimary)
                setPadding(dp(4), dp(8), 0, dp(2))
            }
            dBox.addView(cbSplitFolders)

            val cbZip = CheckBox(activity).apply {
                text = AppStrings.dispatchExportZip(activity)
                isChecked = dispatchExportZip
                textSize = 13f
                setTextColor(p.textPrimary)
                setPadding(dp(4), dp(4), 0, dp(2))
            }
            dBox.addView(cbZip)

            showThemedDialog(
                themedDialogBuilder(AppStrings.dispatchTitle(activity))
                    .setView(ScrollView(activity).apply { addView(dBox) })
                    .setPositiveButton(AppStrings.applyBtn(activity)) { _, _ ->
                        val parsed = etTeams.text.toString()
                            .split(",")
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                            .distinctBy { it.lowercase(Locale.ROOT) }
                        if (parsed.isEmpty()) {
                            AppToast.show(activity, AppStrings.enterTeamName(activity))
                            return@setPositiveButton
                        }
                        dispatchTeamNames = parsed
                        dispatchSplitFolders = cbSplitFolders.isChecked
                        dispatchExportZip = cbZip.isChecked
                        dispatchEnabled = true
                        refreshUi()
                    }
                    .setNeutralButton(AppStrings.offBtn(activity)) { _, _ ->
                        dispatchEnabled = false
                        dispatchSplitFolders = false
                        dispatchExportZip = false
                        refreshUi()
                    }
                    .setNegativeButton(AppStrings.cancel(activity), null)
                    .create(),
                false
            )
        }
        body.addView(filterCard)

        // MaterialSwitch row for Skip duplicate pins
        val swDedup = MaterialSwitch(activity).apply {
            isChecked = skipDuplicates
            DesignSystem.styleMaterialSwitch(this, p)
            setOnCheckedChangeListener { _, isChecked -> skipDuplicates = isChecked }
        }
        val dedupCard = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(8), dp(12), dp(8))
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
            ).apply { topMargin = dp(10) }
            setOnClickListener { swDedup.toggle() }
        }
        val dedupTextCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }
        dedupTextCol.addView(TextView(activity).apply {
            text = AppStrings.skipDuplicatePins(activity)
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
        })
        dedupTextCol.addView(TextView(activity).apply {
            text = AppStrings.sameCoordsWithin2m(activity)
            textSize = 11.5f
            setTextColor(p.textSecondary)
        })
        dedupCard.addView(dedupTextCol)
        dedupCard.addView(swDedup)
        body.addView(dedupCard)

        fun buildGroupedPinSets(
            baseTitle: String,
            rows: List<List<String>>,
            prefixWithSheet: Boolean = multi
        ): List<Pair<String, List<PinItem>>> {
            // With several sheets, sub-folders carry the sheet's name ("2nd visits - Zone A").
            val now = System.currentTimeMillis()
            val buckets = LinkedHashMap<String, ArrayList<PinItem>>()
            val seenCoordKeys = HashSet<Long>()
            for (i in rows.indices) {
                val r = rows[i]
                if (!rowMatchesFilter(r)) continue
                val ll = extractLatLng(r) ?: continue
                val name = buildPinName(r, i)
                if (skipDuplicates) {
                    val coordKey = (Math.round(ll.first * 50_000.0) shl 28) xor (Math.round(ll.second * 50_000.0) and 0x0FFFFFFFL)
                    if (!seenCoordKeys.add(coordKey)) continue
                }
                val desc = buildPinDesc(r)
                val grpVal = if (groupByCol >= 0) r.getOrElse(groupByCol) { "" }.trim() else ""
                val team = if (teamCol >= 0) r.getOrElse(teamCol) { "" }.trim() else ""
                val status = if (statusCol >= 0) parseStatusCell(r.getOrElse(statusCol) { "" }) else PinStatus.PENDING.key
                val bucketTitle = when {
                    groupByCol < 0 -> baseTitle
                    grpVal.isNotEmpty() -> if (prefixWithSheet) DesignSystem.joinBidi(baseTitle, grpVal, sep = " - ") else grpVal
                    else -> AppStrings.otherGroupName(activity, baseTitle)
                }
                buckets.getOrPut(bucketTitle) { ArrayList() }.add(
                    PinItem(
                        id = UUID.randomUUID().toString(),
                        layerId = "",
                        name = name,
                        description = desc,
                        lat = ll.first,
                        lng = ll.second,
                        status = status,
                        updatedAt = now,
                        folderPath = grpVal,
                        assignedTeam = team
                    )
                )
            }
            return buckets.entries
                .map { it.key to it.value }
                .sortedWith(compareBy(NATURAL_TEAM_COMPARATOR) { it.first })
        }

        val scroll = ScrollView(activity).apply {
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            setOnTouchListener { _, ev ->
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) sheetBehaviorRef?.isDraggable = false
                false
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(body)
        }
        sheetRoot.addView(scroll)

        // Sticky footer divider + 2-button action row
        sheetRoot.addView(View(activity).apply {
            setBackgroundColor(p.divider)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        })
        val footerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            isBaselineAligned = false
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(4))
        }
        val btnExport = MaterialButton(activity).apply {
            text = AppStrings.exportDotKmlBtn(activity)
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            isAllCaps = false
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            insetTop = 0
            insetBottom = 0
            cornerRadius = dp(14)
            setTextColor(p.textPrimary)
            backgroundTintList = ColorStateList.valueOf(p.surfaceTonal)
            strokeColor = ColorStateList.valueOf(p.borderSubtle)
            strokeWidth = dp(1)
            elevation = 0f
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(10) }
            UiAnimations.attachSnappyPress(this, 0.97f)
            setOnClickListener {
                // Pins of each sheet, under the name in its name box (or merged when combineSheets is on).
                val perSheet = if (combineSheets) {
                    val combinedTitle = sheetTitle(0)
                    val allCombinedPins = buildGroupedPinSets(combinedTitle, allRows, prefixWithSheet = false).flatMap { it.second }
                    if (allCombinedPins.isEmpty()) emptyList() else listOf(combinedTitle to allCombinedPins)
                } else {
                    tables.indices.map { i ->
                        sheetTitle(i) to buildGroupedPinSets(sheetTitle(i), sheetRows[i]).flatMap { it.second }
                    }.filter { it.second.isNotEmpty() }
                }
                val total = perSheet.sumOf { it.second.size }
                if (total == 0) {
                    AppToast.show(activity, AppStrings.noValidPinsExport(activity))
                    return@setOnClickListener
                }
                sheetDialog.dismiss()
                val dispatch = dispatchEnabled && dispatchTeamNames.isNotEmpty()
                if (perSheet.size == 1 && !dispatch) {
                    exportPinsAsKml(perSheet[0].first, perSheet[0].second)
                    return@setOnClickListener
                }
                val teamsCopy = dispatchTeamNames.toList()
                if (dispatch) AppToast.show(activity, AppStrings.splittingPins(activity, total, teamsCopy.size))
                AppExecutors.batchIoExecutor.execute {
                    // One KML per sheet (and per team when teams are on), all in one ZIP.
                    val entries = ArrayList<Pair<String, List<PinItem>>>()
                    val teamTotals = LinkedHashMap<String, Int>()
                    for ((title, pins) in perSheet) {
                        if (!dispatch) {
                            entries += title to pins
                            continue
                        }
                        val split = splitAcrossTeams(pins, teamsCopy)
                        for ((team, grp) in split) {
                            if (grp.isEmpty()) continue
                            entries += "$title - $team" to grp
                            teamTotals[team] = (teamTotals[team] ?: 0) + grp.size
                        }
                    }
                    if (entries.size == 1) {
                        AppExecutors.postMain {
                            if (activity.isFinishing || activity.isDestroyed) return@postMain
                            exportPinsAsKml(entries[0].first, entries[0].second)
                        }
                        return@execute
                    }
                    val zipBase = if (perSheet.size == 1) perSheet[0].first else nameOfZip(tables)
                    val summaryLines = if (dispatch) teamTotals.map { (t, n) -> "$t: ${AppStrings.pinsCount(activity, n)}" }
                        else entries.map { (t, ps) -> "$t: ${AppStrings.pinsCount(activity, ps.size)}" }
                    val zipFile = writeKmlZipFile(zipBase, entries)
                    AppExecutors.postMain {
                        if (activity.isFinishing || activity.isDestroyed) return@postMain
                        if (zipFile != null) {
                            shareTeamZipFile(zipBase, total, summaryLines, zipFile)
                        } else {
                            AppToast.show(activity, AppStrings.couldNotBuildKmlFiles(activity))
                        }
                    }
                }
            }
        }
        val btnImport = MaterialButton(activity).apply {
            text = AppStrings.importToAppBtn(activity)
            textSize = 13.5f
            setTypeface(null, Typeface.BOLD)
            isAllCaps = false
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            insetTop = 0
            insetBottom = 0
            cornerRadius = dp(14)
            setTextColor(p.onActionDark)
            backgroundTintList = ColorStateList.valueOf(p.actionDark)
            strokeWidth = 0
            elevation = 0f
            stateListAnimator = null
            layoutParams = LinearLayout.LayoutParams(0, dp(46), 1.25f)
            UiAnimations.attachSnappyPress(this, 0.97f)
            setOnClickListener {
                // Each sheet is its own folder (its sub-groups too), named from its name box (or merged into one folder).
                val perSheet = if (combineSheets) {
                    val combinedTitle = sheetTitle(0)
                    val groupedSets = buildGroupedPinSets(combinedTitle, allRows, prefixWithSheet = false)
                    if (groupedSets.isEmpty()) emptyList()
                    else listOf(combinedTitle to groupedSets)
                } else {
                    tables.indices.map { i ->
                        sheetTitle(i) to buildGroupedPinSets(sheetTitle(i), sheetRows[i])
                    }.filter { (_, groups) -> groups.isNotEmpty() }
                }
                if (perSheet.isEmpty()) {
                    AppToast.show(activity, AppStrings.noValidPinsImport(activity))
                    return@setOnClickListener
                }
                sheetDialog.dismiss()
                fun batchOf(title: String, pins: List<PinItem>): Pair<ParsedKml, String> {
                    val localId = LocalFolderStore.newLocalLayerId()
                    return ParsedKml(pins = pins.map { it.copy(layerId = localId) }, tracks = emptyList(), documentName = title) to title
                }
                if (!dispatchEnabled || dispatchTeamNames.isEmpty()) {
                    onImportParsedKml(perSheet.flatMap { (_, groups) -> groups.map { (gTitle, gPins) -> batchOf(gTitle, gPins) } })
                    return@setOnClickListener
                }
                val teamsCopy = dispatchTeamNames.toList()
                val splitFoldersCopy = dispatchSplitFolders
                val exportZipCopy = dispatchExportZip
                val total = perSheet.sumOf { (_, groups) -> groups.sumOf { it.second.size } }
                AppToast.show(activity, AppStrings.dispatchingPins(activity, total, teamsCopy.size))
                AppExecutors.batchIoExecutor.execute {
                    val batches = ArrayList<Pair<ParsedKml, String>>()
                    val zipEntries = ArrayList<Pair<String, List<PinItem>>>()
                    val teamTotals = LinkedHashMap<String, Int>()
                    for ((title, groups) in perSheet) {
                        val allPins = groups.flatMap { it.second }
                        val split = splitAcrossTeams(allPins, teamsCopy)
                        val teamByPinId = HashMap<String, String>(allPins.size * 2)
                        for ((team, grp) in split) {
                            for (pin in grp) teamByPinId[pin.id] = team
                            if (grp.isNotEmpty()) {
                                teamTotals[team] = (teamTotals[team] ?: 0) + grp.size
                                zipEntries += "$title - $team" to grp
                            }
                        }
                        if (splitFoldersCopy) {
                            for ((team, grp) in split) if (grp.isNotEmpty()) batches += batchOf("$title - $team", grp)
                        } else {
                            for ((gTitle, gPins) in groups) {
                                batches += batchOf(gTitle, gPins.map { it.copy(assignedTeam = teamByPinId[it.id] ?: it.assignedTeam) })
                            }
                        }
                    }
                    val summaryLines = teamTotals.map { (t, n) -> "$t: ${AppStrings.pinsCount(activity, n)}" }
                    val zipBase = if (perSheet.size == 1) perSheet[0].first else nameOfZip(tables)
                    val zipFile = if (exportZipCopy) writeKmlZipFile(zipBase, zipEntries) else null
                    AppExecutors.postMain {
                        if (activity.isFinishing || activity.isDestroyed) return@postMain
                        onImportParsedKml(batches)
                        AppToast.show(activity, AppStrings.dispatchedPins(activity, total, summaryLines.joinToString(" • ")), long = true)
                        if (zipFile != null) {
                            shareTeamZipFile(zipBase, total, summaryLines, zipFile)
                        }
                    }
                }
            }
        }
        footerRow.addView(btnExport)
        footerRow.addView(btnImport)
        sheetRoot.addView(footerRow)

        refreshUi()
        sheetDialog.setContentView(sheetRoot)
        sheetDialog.window?.let { WindowCompat.setDecorFitsSystemWindows(it, false) }
        ViewCompat.setOnApplyWindowInsetsListener(sheetRoot) { v, insets ->
            val bottomInset = maxOf(
                insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom,
                insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            )
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, dp(14) + bottomInset)
            insets
        }
        sheetDialog.setOnShowListener {
            sheetDialog.window?.let { WindowCompat.setDecorFitsSystemWindows(it, false) }
            val bottomSheet = sheetDialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            if (bottomSheet != null) {
                bottomSheet.setBackgroundColor(Color.TRANSPARENT)
                val maxH = (activity.resources.displayMetrics.heightPixels * 0.90f).toInt()
                bottomSheet.layoutParams = bottomSheet.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }
                sheetRoot.layoutParams = sheetRoot.layoutParams.apply { height = ViewGroup.LayoutParams.WRAP_CONTENT }
                sheetBehaviorRef = BottomSheetBehavior.from(bottomSheet).apply {
                    maxHeight = maxH
                    skipCollapsed = true
                    isDraggable = false
                    state = BottomSheetBehavior.STATE_EXPANDED
                }
            }
            ViewCompat.requestApplyInsets(sheetRoot)
        }
        sheetDialog.show()
    }

    /** Splits [pins] across [teams] (nearby pins stay together; Rust core). Team name to its pins, in team order. */
    private fun splitAcrossTeams(pins: List<PinItem>, teams: List<String>): List<Pair<String, List<PinItem>>> {
        val teamCount = minOf(teams.size, pins.size).coerceAtLeast(1)
        val active = teams.take(teamCount)
        val assign = if (teamCount <= 1) {
            IntArray(pins.size) { 0 }
        } else {
            RustCoreBridge.splitPinsIntoTeams(pins, teamCount) ?: IntArray(pins.size) { i -> i % teamCount }
        }
        val buckets = Array(teamCount) { ArrayList<PinItem>() }
        for (i in pins.indices) {
            val t = assign.getOrElse(i) { 0 }.coerceIn(0, teamCount - 1)
            buckets[t].add(pins[i].copy(assignedTeam = active[t]))
        }
        return active.indices.map { active[it] to buckets[it] }
    }

    /** ZIP name when several sheets go out together: the sheet names, shortened. */
    private fun nameOfZip(tables: List<SheetTable>): String =
        tables.joinToString(" + ") { it.sheetName }.take(40).ifBlank { "Sheets" }

    /** One KML file per entry (named after it) in one ZIP; null if it could not be written. */
    private fun writeKmlZipFile(zipBase: String, entries: List<Pair<String, List<PinItem>>>): File? = try {
        val outDir = File(activity.cacheDir, "exports").apply { mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val unsafe = Regex("""[^\w\u0600-\u06FF-]+""")
        val cleanBase = zipBase.replace(unsafe, "_").take(40).ifBlank { "TerraSync" }
        val zf = File(outDir, "${cleanBase}_$stamp.zip")
        val usedNames = HashSet<String>()
        ZipOutputStream(BufferedOutputStream(FileOutputStream(zf), 32 * 1024)).use { zos ->
            for ((name, pins) in entries) {
                if (pins.isEmpty()) continue
                val safe = name.replace(unsafe, "_").take(60).ifBlank { "Pins" }
                var fileName = "${safe}_${pins.size}pins.kml"
                var n = 2
                while (!usedNames.add(fileName)) fileName = "${safe}_${pins.size}pins_${n++}.kml"
                val kmlXml = KmlCsvExporter.buildKmlXml(name, pins, emptyList())
                zos.putNextEntry(ZipEntry(fileName))
                zos.write(kmlXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            zos.flush()
        }
        zf
    } catch (t: Exception) {
        null
    }

    private fun shareTeamZipFile(
        scopeTitle: String,
        pinCount: Int,
        summaryLines: List<String>,
        zipFile: File
    ) {
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", zipFile)
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(
                Intent.EXTRA_TEXT,
                AppStrings.dispatchShareText(activity, scopeTitle, pinCount, summaryLines.joinToString("\n"))
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        safeStartActivity(Intent.createChooser(share, AppStrings.shareTeamKml(activity)), AppStrings.noAppToShare(activity))
    }

    private fun exportPinsAsKml(title: String, pins: List<PinItem>) {
        AppToast.show(activity, AppStrings.buildingKmlFor(activity, pins.size))
        AppExecutors.batchIoExecutor.execute {
            val outDir = File(activity.cacheDir, "exports").apply { mkdirs() }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            val safe = title.replace(Regex("""[^\w\u0600-\u06FF-]+"""), "_").take(36).ifBlank { "SheetExport" }
            val kmlFile = File(outDir, "${safe}_${pins.size}pins_$stamp.kml")
            val written = runCatching {
                kmlFile.writeText(KmlCsvExporter.buildKmlXml(title, pins, emptyList()), Charsets.UTF_8)
            }.isSuccess
            if (!written) {
                AppExecutors.postMain { AppToast.show(activity, AppStrings.couldNotBuildKml(activity)) }
                return@execute
            }

            AppExecutors.postMain {
                if (activity.isFinishing || activity.isDestroyed) return@postMain
                val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", kmlFile)
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "application/vnd.google-earth.kml+xml"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TEXT, "$title (${AppStrings.pinsCount(activity, pins.size)})")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                safeStartActivity(Intent.createChooser(share, AppStrings.shareConvertedKml(activity)), AppStrings.noAppToShare(activity))
            }
        }
    }

    private fun guessCol(headers: List<String>, keywords: List<String>): Int {
        for (kw in keywords) {
            val exact = headers.indexOfFirst { it.trim().equals(kw, ignoreCase = true) }
            if (exact >= 0) return exact
        }
        for (kw in keywords) {
            val partial = headers.indexOfFirst { it.trim().contains(kw, ignoreCase = true) }
            if (partial >= 0) return partial
        }
        return -1
    }

    private fun parseStatusCell(raw: String): String {
        val s = raw.trim().lowercase(Locale.ROOT)
        return when {
            s.contains("done") || s.contains("complete") || s.contains("finish") || s == "ok" -> PinStatus.DONE.key
            s.contains("issue") || s.contains("problem") || s.contains("fail") || s.contains("tamper") || s.contains("error") -> PinStatus.ISSUE.key
            else -> PinStatus.PENDING.key
        }
    }

    private fun normalizeCoords(a: Double, b: Double): Pair<Double, Double>? {
        if (!a.isFinite() || !b.isFinite()) return null
        if (abs(a) < 1e-6 && abs(b) < 1e-6) return null
        // UTM Zone 38N (Iraq / Kurdistan): Easting ~100k..900k, Northing ~3M..5M
        if (a in 100_000.0..900_000.0 && b in 3_000_000.0..5_000_000.0) {
            return utm38NToWgs84(a, b)
        }
        if (b in 100_000.0..900_000.0 && a in 3_000_000.0..5_000_000.0) {
            return utm38NToWgs84(b, a)
        }
        // Auto-fix swapped Lat/Lng for Iraq/Kurdistan (lat ~29..38, lng ~38..49)
        if (a in 38.5..50.0 && b in 28.0..38.5) {
            return b to a
        }
        if (abs(a) <= 90.0 && abs(b) <= 180.0) return a to b
        if (abs(b) <= 90.0 && abs(a) <= 180.0) return b to a
        return null
    }

    private fun utm38NToWgs84(easting: Double, northing: Double): Pair<Double, Double> {
        val a = 6378137.0
        val e2 = 0.00669438
        val ePrime2 = e2 / (1.0 - e2)
        val k0 = 0.9996
        val x = easting - 500000.0
        val y = northing
        val m = y / k0
        val mu = m / (a * (1.0 - e2 / 4.0 - 3.0 * e2 * e2 / 64.0 - 5.0 * e2 * e2 * e2 / 256.0))
        val e1 = (1.0 - sqrt(1.0 - e2)) / (1.0 + sqrt(1.0 - e2))
        val phi1 = mu +
            (3.0 * e1 / 2.0 - 27.0 * e1.pow(3) / 32.0) * sin(2.0 * mu) +
            (21.0 * e1.pow(2) / 16.0 - 55.0 * e1.pow(4) / 32.0) * sin(4.0 * mu) +
            (151.0 * e1.pow(3) / 96.0) * sin(6.0 * mu)
        val n1 = a / sqrt(1.0 - e2 * sin(phi1).pow(2))
        val t1 = tan(phi1).pow(2)
        val c1 = ePrime2 * cos(phi1).pow(2)
        val r1 = a * (1.0 - e2) / (1.0 - e2 * sin(phi1).pow(2)).pow(1.5)
        val d = x / (n1 * k0)
        val latRad = phi1 - (n1 * tan(phi1) / r1) * (
            d * d / 2.0 -
                (5.0 + 3.0 * t1 + 10.0 * c1 - 4.0 * c1 * c1 - 9.0 * ePrime2) * d.pow(4) / 24.0 +
                (61.0 + 90.0 * t1 + 298.0 * c1 + 45.0 * t1 * t1 - 252.0 * ePrime2 - 3.0 * c1 * c1) * d.pow(6) / 720.0
            )
        val lon0 = 45.0 * PI / 180.0 // Zone 38N central meridian
        val lonRad = lon0 + (
            d - (1.0 + 2.0 * t1 + c1) * d.pow(3) / 6.0 +
                (5.0 - 2.0 * c1 + 28.0 * t1 - 3.0 * c1 * c1 + 8.0 * ePrime2 + 24.0 * t1 * t1) * d.pow(5) / 120.0
            ) / cos(phi1)
        return (latRad * 180.0 / PI) to (lonRad * 180.0 / PI)
    }

    // --- Streaming .xlsx reader (ZipFile + XmlPullParser) ---

    private fun listXlsxSheetNames(file: File): List<String> {
        val names = ArrayList<String>()
        ZipFile(file).use { zip ->
            val wbEntry = zip.getEntry("xl/workbook.xml") ?: return emptyList()
            zip.getInputStream(wbEntry).use { stream ->
                val parser = Xml.newPullParser()
                parser.setInput(stream, "UTF-8")
                var ev = parser.eventType
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG && parser.name == "sheet") {
                        val n = parser.getAttributeValue(null, "name") ?: "Sheet ${names.size + 1}"
                        names.add(n)
                    }
                    ev = parser.next()
                }
            }
        }
        return names
    }

    private fun readXlsxSheet(file: File, sheetIdx: Int, sheetName: String): SheetTable {
        val sharedStrings = ArrayList<String>()
        var headers: List<String> = emptyList()
        val rows = ArrayList<List<String>>()

        ZipFile(file).use { zip ->
            zip.getEntry("xl/sharedStrings.xml")?.let { ssEntry ->
                zip.getInputStream(ssEntry).use { stream ->
                    val parser = Xml.newPullParser()
                    parser.setInput(stream, "UTF-8")
                    var ev = parser.eventType
                    var inSi = false
                    var inPhonetic = false
                    val sb = StringBuilder()
                    while (ev != XmlPullParser.END_DOCUMENT) {
                        when (ev) {
                            XmlPullParser.START_TAG -> {
                                when (parser.name) {
                                    "si" -> { inSi = true; inPhonetic = false; sb.setLength(0) }
                                    "rPh" -> inPhonetic = true
                                    "t" -> if (inSi && !inPhonetic) sb.append(parser.nextText())
                                }
                            }
                            XmlPullParser.END_TAG -> {
                                when (parser.name) {
                                    "rPh" -> inPhonetic = false
                                    "si" -> { sharedStrings.add(sb.toString()); inSi = false; inPhonetic = false }
                                }
                            }
                        }
                        ev = parser.next()
                    }
                }
            }

            val resolvedSheetPath = resolveXlsxSheetEntryPath(zip, sheetIdx)
            val sheetEntry = resolvedSheetPath?.let { zip.getEntry(it) }
                ?: zip.getEntry("xl/worksheets/sheet${sheetIdx + 1}.xml")
                ?: zip.entries().asSequence().firstOrNull { it.name.startsWith("xl/worksheets/sheet") && it.name.endsWith(".xml") }
                ?: return SheetTable(sheetName, emptyList(), emptyList())

            zip.getInputStream(sheetEntry).use { stream ->
                val parser = Xml.newPullParser()
                parser.setInput(stream, "UTF-8")
                var ev = parser.eventType
                var curRow = ArrayList<String>()
                var cellType = ""
                var cellColIdx = -1
                val cellBuf = StringBuilder()
                var cellHasVal = false

                while (ev != XmlPullParser.END_DOCUMENT) {
                    when (ev) {
                        XmlPullParser.START_TAG -> when (parser.name) {
                            "row" -> curRow = ArrayList()
                            "c" -> {
                                cellType = parser.getAttributeValue(null, "t") ?: ""
                                val ref = parser.getAttributeValue(null, "r") ?: ""
                                cellColIdx = parseColIndex(ref)
                                cellBuf.setLength(0)
                                cellHasVal = false
                            }
                            "v", "t" -> {
                                val rawVal = parser.nextText()
                                val decoded = if (cellType == "s") {
                                    rawVal.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: rawVal
                                } else rawVal
                                cellBuf.append(decoded)
                                cellHasVal = true
                            }
                        }
                        XmlPullParser.END_TAG -> when (parser.name) {
                            "c" -> if (cellHasVal) {
                                val targetIdx = if (cellColIdx >= 0) cellColIdx else curRow.size
                                while (curRow.size <= targetIdx) curRow.add("")
                                curRow[targetIdx] = cellBuf.toString()
                                cellHasVal = false
                            }
                            "row" -> {
                            if (curRow.any { it.isNotBlank() }) {
                                if (headers.isEmpty()) {
                                    headers = curRow.mapIndexed { i, h -> h.trim().ifBlank { "Col ${i + 1}" } }
                                } else {
                                    rows.add(curRow)
                                }
                            }
                        }
                        }
                    }
                    ev = parser.next()
                }
            }
        }
        return SheetTable(sheetName, headers, rows)
    }

    private fun resolveXlsxSheetEntryPath(zip: ZipFile, sheetIdx: Int): String? {
        val wbEntry = zip.getEntry("xl/workbook.xml") ?: return null
        var targetRid: String? = null
        zip.getInputStream(wbEntry).use { stream ->
            val parser = Xml.newPullParser()
            parser.setInput(stream, "UTF-8")
            var ev = parser.eventType
            var idx = 0
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && parser.name == "sheet") {
                    if (idx == sheetIdx) {
                        for (a in 0 until parser.attributeCount) {
                            val local = parser.getAttributeName(a)?.substringAfterLast(':')
                            if (local == "id") {
                                targetRid = parser.getAttributeValue(a)
                                break
                            }
                        }
                        break
                    }
                    idx++
                }
                ev = parser.next()
            }
        }
        val rid = targetRid?.takeIf { it.isNotBlank() } ?: return null
        val relsEntry = zip.getEntry("xl/_rels/workbook.xml.rels") ?: return null
        zip.getInputStream(relsEntry).use { stream ->
            val parser = Xml.newPullParser()
            parser.setInput(stream, "UTF-8")
            var ev = parser.eventType
            while (ev != XmlPullParser.END_DOCUMENT) {
                if (ev == XmlPullParser.START_TAG && parser.name == "Relationship") {
                    if (parser.getAttributeValue(null, "Id") == rid) {
                        val rawTarget = parser.getAttributeValue(null, "Target")?.trimStart('/') ?: return null
                        return if (rawTarget.startsWith("xl/")) rawTarget else "xl/$rawTarget"
                    }
                }
                ev = parser.next()
            }
        }
        return null
    }

    private fun parseColIndex(cellRef: String): Int {
        var idx = 0
        for (ch in cellRef) {
            if (ch in 'A'..'Z') idx = idx * 26 + (ch - 'A' + 1)
            else if (ch in 'a'..'z') idx = idx * 26 + (ch - 'a' + 1)
            else break
        }
        return idx - 1
    }

    // --- Streaming CSV / TSV reader ---

    private fun readCsvSheet(file: File, sheetName: String): SheetTable {
        var headers: List<String> = emptyList()
        val rows = ArrayList<List<String>>()
        BufferedReader(InputStreamReader(file.inputStream(), Charsets.UTF_8)).use { br ->
            val firstLine = br.readLine() ?: return SheetTable(sheetName, emptyList(), emptyList())
            val cleanFirst = firstLine.removePrefix("\uFEFF")
            val sep = when {
                cleanFirst.count { it == '\t' } > cleanFirst.count { it == ',' } -> '\t'
                cleanFirst.count { it == ';' } > cleanFirst.count { it == ',' } -> ';'
                else -> ','
            }
            headers = splitCsvLine(cleanFirst, sep).mapIndexed { i, h -> h.trim().ifBlank { "Col ${i + 1}" } }
            val recordBuf = StringBuilder()
            var inQuotedRecord = false
            var line = br.readLine()
            while (line != null) {
                if (inQuotedRecord) recordBuf.append('\n') else recordBuf.setLength(0)
                recordBuf.append(line)
                for (ch in line) if (ch == '"') inQuotedRecord = !inQuotedRecord
                if (!inQuotedRecord) {
                    val fullRec = recordBuf.toString()
                    if (fullRec.isNotBlank()) rows.add(splitCsvLine(fullRec, sep))
                }
                line = br.readLine()
            }
            if (inQuotedRecord && recordBuf.isNotBlank()) rows.add(splitCsvLine(recordBuf.toString(), sep))
        }
        return SheetTable(sheetName, headers, rows)
    }

    private fun splitCsvLine(line: String, sep: Char): List<String> {
        val out = ArrayList<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == sep && !inQuotes -> {
                    out.add(sb.toString())
                    sb.setLength(0)
                }
                else -> sb.append(c)
            }
            i++
        }
        out.add(sb.toString())
        return out
    }
}
