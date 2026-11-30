package com.terrasync.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.File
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

class OfflineMapManager private constructor(context: Context) {

    companion object {
        const val PACK_KURDISTAN_ID = "kurdistan_north"
        const val PACK_SOUTHERN_IRAQ_ID = "iraq_south"
        private const val MIN_FREE_BYTES_MAP = 150L * 1024L * 1024L

        val REGIONAL_PACKS = listOf(
            OfflinePackSpec(
                id = PACK_KURDISTAN_ID,
                title = "Kurdistan & Iraq (.map)",
                subtitle = "Duhok, Akre, Zakho, Erbil, Sulaymaniyah, Kirkuk + embedded offline roads",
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
    private val mapDownloads = ConcurrentHashMap<String, ParallelFileDownloader.Handle>()
    private val mapErrors = ConcurrentHashMap<String, String>()
    private val roadProgressNotes = ConcurrentHashMap<String, String>()
    private val roadProgressPercents = ConcurrentHashMap<String, Int>()
    private val roadErrors = ConcurrentHashMap<String, String>()
    private val autoChainRoads = ConcurrentHashMap<String, Boolean>()
    private data class RoadDiskSnapshot(val region: OfflineRoadRegion?, val hasPartial: Boolean)
    private val roadDiskCache = ConcurrentHashMap<String, RoadDiskSnapshot>()
    @Volatile private var uiListener: (() -> Unit)? = null
    @Volatile private var serviceListener: (() -> Unit)? = null
    @Volatile private var mapPackInstalledListener: ((String) -> Unit)? = null

    init {
        REGIONAL_PACKS.forEach { refreshDiskAsync(it.id) }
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
    fun setOnMapPackInstalledListener(listener: ((String) -> Unit)?) { mapPackInstalledListener = listener }

    private fun mapPartFile(): File = File(VtmMapDownloader.mapsDir(appCtx), "${VtmMapDownloader.IRAQ_MAP_NAME}.part")

    private fun isMapDownloading(packId: String): Boolean =
        mapDownloads[packId]?.cancelled?.get() == false

    fun hasAnyActiveDownload(): Boolean {
        if (mapDownloads.values.any { !it.cancelled.get() }) return true
        return REGIONAL_PACKS.any { OfflineRoutingEngine.isDownloading(it.id) }
    }

    fun getActiveSummary(): ActiveDownloadSummary? {
        for (pack in REGIONAL_PACKS) {
            val st = getState(pack.id)
            if (st.isDownloading) {
                return ActiveDownloadSummary(pack.id, pack.title, "Vector Map", st.statusText, st.progressPercent, st.progressPercent <= 0)
            }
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
        val mapInstalled = VtmMapDownloader.isIraqMapInstalled(appCtx)
        val mapFile = VtmMapDownloader.iraqMapFile(appCtx)
        val partial = if (!mapInstalled) ParallelFileDownloader.readPartialProgress(mapPartFile()) else null
        val mapSize = if (mapInstalled) mapFile.length() else (partial?.downloadedBytes ?: 0L)
        val mErr = mapErrors[packId]
        val rErr = roadErrors[packId]
        return OfflinePackState(
            isDownloaded = mapInstalled,
            isDownloading = isMapDownloading(packId),
            progressPercent = if (mapInstalled) 100 else (partial?.percent ?: 0),
            sizeBytes = mapSize,
            statusText = when {
                mErr != null && !mapInstalled -> mErr
                mapInstalled && road != null -> "Map ${formatSize(mapSize)} + Roads ${formatSize(road.sizeBytes)}"
                mapInstalled -> "Vector Map Ready (${formatSize(mapSize)})"
                partial != null -> "Paused ${partial.percent}% (${formatSize(partial.downloadedBytes)})"
                else -> "Not downloaded (online only)"
            },
            mapError = mErr,
            hasRoadGraph = road != null,
            isRoadDownloading = roadDl,
            isRoadQueued = !roadDl && road == null && autoChainRoads[packId] == true,
            roadProgressPercent = if (roadDl) (roadProgressPercents[packId] ?: 0) else 0,
            roadSizeBytes = road?.sizeBytes ?: 0L,
            roadStatusText = when {
                roadDl -> roadProgressNotes[packId].orEmpty().ifBlank { "Downloading offline roads..." }
                road != null -> "Offline routing ready (${formatSize(road.sizeBytes)})"
                rErr != null -> rErr
                autoChainRoads[packId] == true -> "Queued after vector map"
                else -> ""
            },
            roadError = rErr,
            hasPartialRoadData = snap.hasPartial,
            hasPartialMapData = partial != null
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
                if (!isMapDownloading(packId)) {
                    states[packId] = buildState(packId)
                }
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

    fun downloadPack(pack: OfflinePackSpec, @Suppress("UNUSED_PARAMETER") pixelRatio: Float) {
        mapErrors.remove(pack.id)
        roadErrors.remove(pack.id)
        if (VtmMapDownloader.isIraqMapInstalled(appCtx)) {
            downloadRoadGraphOnly(pack)
            return
        }
        if (!OfflineRoutingEngine.hasEnoughStorage(appCtx, MIN_FREE_BYTES_MAP)) {
            val msg = "Not enough free storage (need ${formatSize(MIN_FREE_BYTES_MAP)})"
            mapErrors[pack.id] = msg
            states[pack.id] = buildState(pack.id)
            notifyListeners()
            return
        }
        val handle = ParallelFileDownloader.Handle()
        val prev = mapDownloads.putIfAbsent(pack.id, handle)
        if (prev != null && !prev.cancelled.get()) return
        mapDownloads[pack.id] = handle

        val needRoads = roadDiskCache[pack.id]?.region == null
        autoChainRoads[pack.id] = needRoads
        states[pack.id] = buildState(pack.id).copy(isDownloading = true, statusText = "Downloading Iraq/Kurdistan .map...")
        notifyListeners()
        OfflineDownloadService.startOrUpdate(appCtx)

        Thread({
            val dest = VtmMapDownloader.iraqMapFile(appCtx)
            val part = mapPartFile()
            var lastEmit = 0L
            var ok = false
            var cancelled = false
            try {
                ok = ParallelFileDownloader.downloadToFile(
                    url = VtmMapDownloader.IRAQ_MAP_URL,
                    partFile = part,
                    label = "Iraq/Kurdistan .map",
                    handle = handle
                ) { doneBytes, _, pct, status, force ->
                    val now = SystemClock.elapsedRealtime()
                    if (!force && now - lastEmit < 350L) return@downloadToFile
                    lastEmit = now
                    runOnMain {
                        if (!isMapDownloading(pack.id)) return@runOnMain
                        states[pack.id] = buildState(pack.id).copy(
                            isDownloading = true,
                            progressPercent = pct,
                            sizeBytes = doneBytes,
                            statusText = status
                        )
                        notifyListeners()
                    }
                }
                if (ok) {
                    if (dest.exists()) dest.delete()
                    if (!part.renameTo(dest)) {
                        part.copyTo(dest, overwrite = true)
                        part.delete()
                    }
                    ParallelFileDownloader.metaFileFor(part).delete()
                }
            } catch (_: ParallelFileDownloader.CancelledException) {
                cancelled = true
            } catch (t: Throwable) {
                if (!handle.cancelled.get()) mapErrors[pack.id] = t.message ?: "Download failed"
                else cancelled = true
            } finally {
                mapDownloads.remove(pack.id, handle)
            }
            runOnMain {
                REGIONAL_PACKS.forEach { states[it.id] = buildState(it.id) }
                notifyListeners()
                if (ok) {
                    mapPackInstalledListener?.invoke(pack.id)
                    if (autoChainRoads.remove(pack.id) == true && roadDiskCache[pack.id]?.region == null) {
                        downloadRoadGraphOnly(pack)
                    } else if (!hasAnyActiveDownload()) {
                        OfflineDownloadService.stop(appCtx)
                    }
                } else {
                    if (!cancelled && mapErrors[pack.id] == null) {
                        mapErrors[pack.id] = "Download interrupted — tap Resume"
                        states[pack.id] = buildState(pack.id)
                        notifyListeners()
                    }
                    if (!hasAnyActiveDownload()) OfflineDownloadService.stop(appCtx)
                }
            }
        }, "terrasync-vtm-map-dl").apply {
            handle.workerThread = this
            isDaemon = true
            start()
        }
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
        mapDownloads[packId]?.cancelAll()
        autoChainRoads.remove(packId)
        OfflineRoutingEngine.cancelDownload(packId)
        states[packId] = buildState(packId)
        notifyListeners()
        if (!hasAnyActiveDownload()) OfflineDownloadService.stop(appCtx)
    }

    fun pauseAllDownloads() {
        REGIONAL_PACKS.forEach { pauseDownload(it.id) }
    }

    fun deletePack(packId: String, onDone: (String) -> Unit) {
        pauseDownload(packId)
        mapErrors.remove(packId)
        roadErrors.remove(packId)
        AppExecutors.batchIoExecutor.execute {
            val removedMap = if (packId == PACK_KURDISTAN_ID) {
                ParallelFileDownloader.clearPartialFiles(mapPartFile())
                VtmMapDownloader.deleteIraqMap(appCtx)
            } else false
            val removedRoads = OfflineRoutingEngine.deletePackRegion(appCtx, packId)
            roadDiskCache[packId] = RoadDiskSnapshot(null, false)
            runOnMain {
                REGIONAL_PACKS.forEach { states[it.id] = buildState(it.id) }
                notifyListeners()
                if (removedMap) mapPackInstalledListener?.invoke(packId)
                onDone(
                    when {
                        removedMap && removedRoads -> "Offline map & roads deleted"
                        removedMap -> "Offline vector map deleted"
                        removedRoads -> "Offline roads deleted"
                        else -> "Already removed"
                    }
                )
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
