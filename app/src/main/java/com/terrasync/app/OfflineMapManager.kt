package com.terrasync.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class OfflinePackSpec(
    val id: String,
    val title: String,
    val subtitle: String,
    val minLat: Double,
    val maxLat: Double,
    val minLng: Double,
    val maxLng: Double,
    val minZoom: Double,
    val maxZoom: Double
)

data class OfflinePackState(
    val isDownloaded: Boolean = false,
    val isDownloading: Boolean = false,
    val progressPercent: Int = 0,
    val completedResources: Long = 0L,
    val requiredResources: Long = 0L,
    val sizeBytes: Long = 0L,
    val statusText: String = "Not downloaded (online only)",
    val mapError: String? = null,
    val hasRoadGraph: Boolean = false,
    val isRoadDownloading: Boolean = false,
    val isRoadQueued: Boolean = false,
    val roadProgressPercent: Int = 0,
    val roadSizeBytes: Long = 0L,
    val roadStatusText: String = "",
    val roadError: String? = null,
    val hasPartialRoadData: Boolean = false,
    val hasPartialMapData: Boolean = false
) {
    val hasAnyData: Boolean
        get() = isDownloaded || isDownloading || hasPartialMapData ||
            hasRoadGraph || isRoadDownloading || hasPartialRoadData
}

data class ActiveDownloadSummary(
    val packId: String,
    val packTitle: String,
    val stageLabel: String,
    val detailText: String,
    val percent: Int,
    val indeterminate: Boolean
)

/**
 * Offline road packs (routing graphs) and the download notification. The offline map files
 * themselves are handled by [RegionMapStore]; their downloads count here too, so the
 * notification and its Pause button cover both.
 */
class OfflineMapManager private constructor(context: Context) {

    companion object {
        const val PACK_KURDISTAN_ID = "kurdistan_north"
        const val PACK_SOUTHERN_IRAQ_ID = "iraq_south"
        private const val MIN_FREE_BYTES_MAP = 150L * 1024L * 1024L

        val REGIONAL_PACKS = listOf(
            OfflinePackSpec(
                id = PACK_KURDISTAN_ID,
                title = "Kurdistan Roads",
                subtitle = "Duhok, Akre, Zakho, Erbil, Sulaymaniyah, Kirkuk offline road graph",
                minLat = 34.45, maxLat = 37.38, minLng = 42.35, maxLng = 46.35,
                minZoom = 6.0, maxZoom = 14.0
            ),
            OfflinePackSpec(
                id = PACK_SOUTHERN_IRAQ_ID,
                title = "Southern Iraq Roads",
                subtitle = "Baghdad, Anbar, Diyala, Karbala, Najaf, Basra offline road graph",
                minLat = 29.05, maxLat = 34.45, minLng = 38.75, maxLng = 48.65,
                minZoom = 6.0, maxZoom = 12.0
            )
        )

        @Volatile private var instance: OfflineMapManager? = null

        fun getInstance(context: Context): OfflineMapManager =
            instance ?: synchronized(this) {
                instance ?: OfflineMapManager(context.applicationContext).also { instance = it }
            }
    }

    private val appCtx: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val states = ConcurrentHashMap<String, OfflinePackState>()
    private val roadProgressNotes = ConcurrentHashMap<String, String>()
    private val roadProgressPercents = ConcurrentHashMap<String, Int>()
    private val roadErrors = ConcurrentHashMap<String, String>()
    private data class RoadDiskSnapshot(val region: OfflineRoadRegion?, val hasPartial: Boolean)
    private val roadDiskCache = ConcurrentHashMap<String, RoadDiskSnapshot>()
    @Volatile private var uiListener: (() -> Unit)? = null
    @Volatile private var serviceListener: (() -> Unit)? = null
    private val regionMaps = RegionMapStore.getInstance(appCtx)

    init {
        REGIONAL_PACKS.forEach { refreshDiskAsync(it.id) }
        regionMaps.addListener { notifyListeners() }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    private fun notifyListeners() {
        runOnMain {
            uiListener?.invoke()
            serviceListener?.invoke()
        }
    }

    fun setStateListener(listener: (() -> Unit)?) { uiListener = listener }
    fun setServiceListener(listener: (() -> Unit)?) { serviceListener = listener }
    fun hasAnyActiveDownload(): Boolean {
        if (regionMaps.hasActiveDownload()) return true
        return REGIONAL_PACKS.any { OfflineRoutingEngine.isDownloading(it.id) }
    }

    fun getActiveSummary(): ActiveDownloadSummary? {
        regionMaps.activeSummary()?.let { (name, p) ->
            return ActiveDownloadSummary("map", name, "Offline Map", p.status, p.percent, p.percent <= 0)
        }
        for (pack in REGIONAL_PACKS) {
            val st = getState(pack.id)
            if (st.isRoadDownloading || OfflineRoutingEngine.isDownloading(pack.id)) {
                return ActiveDownloadSummary(pack.id, pack.title, "Road Routing", st.roadStatusText.ifBlank { "Downloading roads..." }, st.roadProgressPercent, st.roadProgressPercent <= 0)
            }
        }
        return null
    }

    fun getState(packId: String): OfflinePackState = states[packId] ?: buildState(packId)

    private fun buildState(packId: String): OfflinePackState {
        val snap = roadDiskCache[packId] ?: RoadDiskSnapshot(null, false)
        val road = snap.region
        val roadDl = OfflineRoutingEngine.isDownloading(packId)
        val rErr = roadErrors[packId]
        return OfflinePackState(
            isDownloaded = road != null,
            isDownloading = false,
            progressPercent = if (road != null) 100 else 0,
            sizeBytes = road?.sizeBytes ?: 0L,
            statusText = if (road != null) "Offline routing ready (${formatSize(road.sizeBytes)})" else "Not downloaded",
            mapError = null,
            hasRoadGraph = road != null,
            isRoadDownloading = roadDl,
            isRoadQueued = false,
            roadProgressPercent = if (roadDl) (roadProgressPercents[packId] ?: 0) else 0,
            roadSizeBytes = road?.sizeBytes ?: 0L,
            roadStatusText = when {
                roadDl -> roadProgressNotes[packId].orEmpty().ifBlank { "Downloading offline roads..." }
                road != null -> "Offline routing ready (${formatSize(road.sizeBytes)})"
                rErr != null -> rErr
                else -> ""
            },
            roadError = rErr,
            hasPartialRoadData = snap.hasPartial,
            hasPartialMapData = false
        )
    }

    private fun refreshDiskAsync(packId: String) {
        AppExecutors.batchIoExecutor.execute {
            val snap = RoadDiskSnapshot(
                region = OfflineRoutingEngine.getPackRegion(appCtx, packId),
                hasPartial = OfflineRoutingEngine.hasPartialPackData(appCtx, packId)
            )
            roadDiskCache[packId] = snap
            runOnMain {
                states[packId] = buildState(packId)
                notifyListeners()
            }
        }
    }

    fun formatSize(bytes: Long): String {
        val kb = (bytes / 1024L).coerceAtLeast(0L)
        return if (kb >= 1024L) "${"%.1f".format(Locale.US, bytes / (1024.0 * 1024.0))} MB" else "$kb KB"
    }

    fun refreshAll(onReady: (() -> Unit)? = null) {
        REGIONAL_PACKS.forEach { refreshDiskAsync(it.id) }
        runOnMain { onReady?.invoke() }
    }

    fun downloadPack(pack: OfflinePackSpec) {
        downloadRoadGraphOnly(pack)
    }

    fun downloadRoadGraphOnly(pack: OfflinePackSpec) {
        if (OfflineRoutingEngine.isDownloading(pack.id)) return
        roadErrors.remove(pack.id)
        roadProgressPercents[pack.id] = 0
        roadProgressNotes[pack.id] = "Starting offline roads..."
        states[pack.id] = buildState(pack.id).copy(isRoadDownloading = true)
        notifyListeners()
        OfflineDownloadService.startOrUpdate(appCtx)
        OfflineRoutingEngine.downloadPackRoadGraph(
            appCtx, pack.id, pack.title, pack.minLat, pack.minLng, pack.maxLat, pack.maxLng,
            onProgress = { msg, pct ->
                runOnMain {
                    roadProgressNotes[pack.id] = msg
                    roadProgressPercents[pack.id] = pct
                    states[pack.id] = buildState(pack.id)
                    notifyListeners()
                }
            },
            onDone = { reg, err ->
                runOnMain {
                    roadProgressNotes.remove(pack.id)
                    roadProgressPercents.remove(pack.id)
                    if (reg != null) {
                        roadErrors.remove(pack.id)
                        roadDiskCache[pack.id] = RoadDiskSnapshot(reg, false)
                    } else if (err != null && err != "Cancelled") {
                        roadErrors[pack.id] = err
                    }
                    states[pack.id] = buildState(pack.id)
                    notifyListeners()
                    if (!hasAnyActiveDownload()) OfflineDownloadService.stop(appCtx)
                }
            }
        )
    }

    fun pauseDownload(packId: String) {
        OfflineRoutingEngine.cancelDownload(packId)
        states[packId] = buildState(packId)
        notifyListeners()
        if (!hasAnyActiveDownload()) OfflineDownloadService.stop(appCtx)
    }

    fun pauseAllDownloads() {
        regionMaps.pauseAll()
        REGIONAL_PACKS.forEach { pauseDownload(it.id) }
    }

    fun deletePack(packId: String, onDone: (String) -> Unit) {
        pauseDownload(packId)
        roadErrors.remove(packId)
        AppExecutors.batchIoExecutor.execute {
            val removedRoads = OfflineRoutingEngine.deletePackRegion(appCtx, packId)
            roadDiskCache[packId] = RoadDiskSnapshot(null, false)
            runOnMain {
                REGIONAL_PACKS.forEach { states[it.id] = buildState(it.id) }
                notifyListeners()
                onDone(if (removedRoads) "Offline roads deleted" else "Already removed")
            }
        }
    }

    fun estimateAmbientCacheBytes(): Long {
        var sum = 0L
        appCtx.cacheDir.walkTopDown().maxDepth(4).forEach { f -> if (f.isFile) sum += f.length() }
        return sum
    }

    fun clearAmbientCache(onDone: (String) -> Unit) {
        AppExecutors.batchIoExecutor.execute {
            runCatching { TempCacheCleaner.purge(appCtx.cacheDir) }
            runOnMain { onDone("Temporary cache cleared") }
        }
    }
}
