package com.terrasync.app

import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/**
 * Folder "Filter on map": pick one column of a folder, tick values, and the map shows only that
 * folder's pins whose column matches any ticked value (OR). Other folders are not touched.
 */
class FolderMapFilterController(
    private val activity: AppCompatActivity,
    private val viewModel: MapViewModel,
    private val themedDialogBuilder: (String) -> AlertDialog.Builder,
    private val showThemedDialog: (AlertDialog, Boolean) -> AlertDialog,
    private val isActivityAlive: () -> Boolean,
    /** Called after the filter was set (non-null) or cleared (null), with the matching pins. */
    private val onFilterChanged: (LayerItem, FolderColumnFilter?, List<PinItem>) -> Unit
) {

    private class ColumnInfo(val name: String, val counts: Map<String, Int>)

    fun open(layer: LayerItem) {
        val pins = viewModel.folderSnapshot.pinsByLayerId[layer.id].orEmpty()
        if (pins.isEmpty()) {
            AppToast.show(activity, AppStrings.noColumnsToFilter(activity))
            return
        }
        AppExecutors.uiQueryExecutor.execute {
            val counts = LinkedHashMap<String, LinkedHashMap<String, Int>>()
            for (pin in pins) {
                for ((k, v) in PinColumns.extract(pin)) {
                    val m = counts.getOrPut(k) { LinkedHashMap() }
                    m[v] = (m[v] ?: 0) + 1
                }
            }
            // Skip columns that are one value per pin (IDs, names): nothing to group by there.
            val columns = counts
                .filter { (_, m) -> m.size in 1..MAX_VALUES && !(pins.size > 30 && m.size == pins.size) }
                .map { (k, m) -> ColumnInfo(k, m) }
            AppExecutors.postMain {
                if (!isActivityAlive()) return@postMain
                if (columns.isEmpty()) {
                    AppToast.show(activity, AppStrings.noColumnsToFilter(activity))
                } else {
                    showColumnPicker(layer, columns)
                }
            }
        }
    }

    private fun showColumnPicker(layer: LayerItem, columns: List<ColumnInfo>) {
        val current = viewModel.folderColumnFilter?.takeIf { it.layerId == layer.id }
        val labels = columns.map { c ->
            val mark = if (current?.column == c.name) "✓ " else ""
            "$mark${c.name}  (${c.counts.size})"
        }.toTypedArray()
        val builder = themedDialogBuilder(AppStrings.chooseFilterColumn(activity))
            .setItems(labels) { _, which -> showValuePicker(layer, columns[which]) }
            .setNegativeButton(AppStrings.cancel(activity), null)
        if (current != null) {
            builder.setNeutralButton(AppStrings.clearFilterBtn(activity)) { _, _ -> clear(layer) }
        }
        showThemedDialog(builder.create(), false)
    }

    private fun showValuePicker(layer: LayerItem, column: ColumnInfo) {
        val current = viewModel.folderColumnFilter
            ?.takeIf { it.layerId == layer.id && it.column == column.name }
        val currentLower = current?.values?.mapTo(HashSet()) { it.trim().lowercase() }.orEmpty()
        val values = column.counts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key.lowercase() })
        val labels = values.map { "${it.key}  (${it.value})" }.toTypedArray()
        val checked = BooleanArray(values.size) { values[it].key.trim().lowercase() in currentLower }

        val builder = themedDialogBuilder(AppStrings.chooseFilterValues(activity, column.name))
            .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton(AppStrings.showOnMapBtn(activity)) { _, _ ->
                val picked = LinkedHashSet<String>()
                for (i in values.indices) if (checked[i]) picked.add(values[i].key)
                if (picked.isEmpty()) {
                    AppToast.show(activity, AppStrings.tickAtLeastOneValue(activity))
                    return@setPositiveButton
                }
                apply(layer, FolderColumnFilter(layer.id, column.name, picked))
            }
            .setNegativeButton(AppStrings.cancel(activity), null)
        if (viewModel.folderColumnFilter?.layerId == layer.id) {
            builder.setNeutralButton(AppStrings.clearFilterBtn(activity)) { _, _ -> clear(layer) }
        }
        showThemedDialog(builder.create(), false)
    }

    private fun apply(layer: LayerItem, filter: FolderColumnFilter) {
        viewModel.folderColumnFilter = filter
        DevicePrefs.setFolderColumnFilter(activity, filter)
        val excluded = viewModel.folderFilterExcludedIds()
        val matching = viewModel.folderSnapshot.pinsByLayerId[layer.id].orEmpty().filter { it.id !in excluded }
        onFilterChanged(layer, filter, matching)
    }

    private fun clear(layer: LayerItem) {
        viewModel.folderColumnFilter = null
        DevicePrefs.setFolderColumnFilter(activity, null)
        onFilterChanged(layer, null, emptyList())
    }

    private companion object {
        const val MAX_VALUES = 300
    }
}
