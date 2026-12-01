package com.terrasync.app

import android.content.Context

/**
 * The "Prepared map (test)" setting (Settings > Map), for the speed test only: downloads the
 * prepared copy of the installed Kurdistan map (maps.json "tests"); while the setting is on,
 * VtmBackend draws that copy instead and draws areas in one pass. Off by default.
 */
object PreparedMapTest {

    /** Setting turned on: download the test copy if it is missing or a newer one is out. */
    fun start(store: RegionMapStore, retryAfterRefresh: Boolean = true) {
        val entry = store.testEntry()
        if (entry == null) {
            if (retryAfterRefresh) store.refreshCatalog(force = true) { start(store, retryAfterRefresh = false) }
            return
        }
        val region = entry.replaces ?: return
        if (!store.isInstalled(region) || store.isDownloading(entry.id)) return
        val have = store.installedTest(region)
        if (have != null && have.second >= entry.date) return
        store.clearError(entry)
        store.download(entry)
    }

    /** One line under the setting: what the test map is doing. */
    fun status(context: Context, store: RegionMapStore): String {
        val entry = store.testEntry()
        val region = entry?.replaces ?: "kurdistan"
        if (!store.isInstalled(region)) return AppStrings.preparedMapNeedsRegion(context)
        if (entry != null) {
            if (store.isDownloading(entry.id)) {
                return AppStrings.preparedMapDownloading(context, store.progressOf(entry)?.percent ?: 0)
            }
            store.progressOf(entry)?.error?.let { return it }
        }
        val have = store.installedTest(region)
        if (have != null) {
            return AppStrings.preparedMapReady(context, MapDates.display(have.second), store.formatSize(have.first.length()))
        }
        if (entry == null) return AppStrings.preparedMapNoList(context)
        return AppStrings.preparedMapWillDownload(context, store.formatSize(entry.bytes))
    }
}
