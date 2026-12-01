package com.terrasync.app

import android.content.Context
import android.net.ConnectivityManager
import androidx.appcompat.app.AlertDialog

/**
 * Asks before starting a big map download (over [BIG_BYTES]): "Download Turkey (585 MB)?", and
 * says so when the phone is not on Wi-Fi. Small maps and resuming a started download go ahead.
 */
object MapDownloadConfirm {
    const val BIG_BYTES = 100L * 1024L * 1024L

    fun run(
        context: Context,
        store: RegionMapStore,
        entry: RegionMapStore.Entry,
        themedDialogBuilder: (String) -> AlertDialog.Builder,
        showThemedDialog: (AlertDialog, Boolean) -> Unit,
        onGo: () -> Unit
    ) {
        val started = (store.progressOf(entry)?.doneBytes ?: 0L) > 0L
        val size = store.downloadBytes(entry)
        if (size <= BIG_BYTES || started) {
            onGo()
            return
        }
        val name = AppStrings.regionName(context, entry.id, entry.name)
        val builder = themedDialogBuilder(AppStrings.mapBigDownloadTitle(context, name, store.formatSize(size)))
            .setPositiveButton(AppStrings.mapDownloadBtn(context)) { _, _ -> onGo() }
            .setNegativeButton(AppStrings.cancel(context), null)
        if (!isOnWifi(context)) builder.setMessage(AppStrings.mapNotOnWifi(context))
        showThemedDialog(builder.create(), false)
    }

    /** True on Wi-Fi or another network that is not charged by use. */
    fun isOnWifi(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.activeNetwork != null && !cm.isActiveNetworkMetered
    }.getOrDefault(true)
}
