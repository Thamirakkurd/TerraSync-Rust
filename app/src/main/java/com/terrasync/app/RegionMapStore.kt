package com.terrasync.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Offline maps by region (the map is offline only: nothing is drawn where no map is downloaded).
 *
 * What can be downloaded comes from maps.json on the repo's "maps" release
 * (.github/workflows/maps.yml): TerraSync's own regions (Kurdistan, Iraq) with their outlines,
 * and the map server's whole-country files for other countries, with their bounding boxes.
 * Installed maps live in filesDir/vtm_maps as `<base>.map` + `<base>.json` (what was installed:
 * id, name, date, size, area). Updates are only downloaded when the user agrees.
 *
 * The Iraq file of the old download (vtm_maps/iraq.map) keeps working as a "legacy" map until
 * both new Iraq regions are installed, then it is removed.
 *
 * Also here: the world overview built into the app (assets/maps/world.map, the map server's
 * world file), copied once to no-backup storage because the map reader needs a real file; and
 * the test copies of a region (maps.json "tests", e.g. the prepared Kurdistan map), installed as
 * `test-<id>.map` and drawn instead of their region only while the test setting is on.
 */
class RegionMapStore private constructor(context: Context) {

    /** A map that can be downloaded: one of TerraSync's regions or a map server country file. */
    class Entry(
        val id: String,
        val name: String,
        val country: String?,
        val url: String,
        val bytes: Long,
        val date: String,
        val sha256: String?,
        /** minLng, minLat, maxLng, maxLat */
        val bbox: DoubleArray,
        /** Outline rings as [lng0, lat0, lng1, lat1, ...]; empty for country files (box only). */
        val rings: List<DoubleArray>,
        val isRegion: Boolean,
        /** Test copy of the region [replaces] (maps.json "tests"); never offered on the map. */
        val isTest: Boolean = false,
        val replaces: String? = null
    ) {
        fun contains(lat: Double, lng: Double): Boolean = RegionMapStore.areaContains(bbox, rings, lat, lng)
        val boxArea: Double get() = (bbox[2] - bbox[0]) * (bbox[3] - bbox[1])
    }

    class Installed(
        val id: String,
        val name: String,
        val date: String,
        val bytes: Long,
        val bbox: DoubleArray,
        val rings: List<DoubleArray>,
        val file: File,
        val isLegacy: Boolean
    ) {
        fun contains(lat: Double, lng: Double): Boolean = RegionMapStore.areaContains(bbox, rings, lat, lng)
    }

    /** Download state of one map, for the card on the map and the offline maps page. */
    data class Progress(
        val active: Boolean,
        val doneBytes: Long,
        val totalBytes: Long,
        val percent: Int,
        val status: String,
        val error: String?
    )

    companion object {
        const val CATALOG_URL = "https://github.com/Thamirakkurd/TerraSync-Rust/releases/download/maps/maps.json"
        private const val LEGACY_FILE = "iraq.map"
        private const val LEGACY_ID = "legacy-iraq"
        /** Iraq as the old whole-country file covered it. */
        private val LEGACY_BBOX = doubleArrayOf(38.79, 29.06, 48.57, 37.38)
        private const val CATALOG_MAX_AGE_MS = 6L * 60L * 60L * 1000L
        private const val SPARE_BYTES = 64L * 1024L * 1024L
        private const val PREFS = "region_maps"
        /** The map server's world file is offered by the built-in overview, not as a download. */
        private const val WORLD_ID = "world/world"
        private const val WORLD_ASSET = "maps/world.map"
        /** Name of the copy; a new built-in world file gets a new name (old copies are removed). */
        private const val WORLD_FILE = "world-v1.map"
        private const val TEST_PREFIX = "test-"
        /** The world overview (land and sea) is drawn up to this zoom, under any downloaded maps. */
        const val WORLD_MAX_ZOOM = 7
        /** The download card shows from this zoom (about a country on screen), not further out. */
        const val CARD_MIN_ZOOM = 7.0

        @Volatile private var instance: RegionMapStore? = null

        fun getInstance(context: Context): RegionMapStore =
            instance ?: synchronized(this) {
                instance ?: RegionMapStore(context.applicationContext).also { instance = it }
            }

        /** Even-odd test over all rings; a bounding box alone when there is no outline. */
        internal fun areaContains(bbox: DoubleArray, rings: List<DoubleArray>, lat: Double, lng: Double): Boolean {
            if (bbox.size < 4 || lng < bbox[0] || lat < bbox[1] || lng > bbox[2] || lat > bbox[3]) return false
            if (rings.isEmpty()) return true
            var inside = false
            for (r in rings) {
                val n = r.size / 2
                var j = n - 1
                for (i in 0 until n) {
                    val xi = r[i * 2]
                    val yi = r[i * 2 + 1]
                    val xj = r[j * 2]
                    val yj = r[j * 2 + 1]
                    if ((yi > lat) != (yj > lat) && lng < (xj - xi) * (lat - yi) / (yj - yi) + xi) inside = !inside
                    j = i
                }
            }
            return inside
        }

        /** maps.json -> entries (regions first). Unknown or broken items are skipped. */
        internal fun parseCatalog(text: String): List<Entry> {
            val root = JSONObject(text)
            val out = ArrayList<Entry>()
            fun bboxOf(o: JSONObject): DoubleArray? {
                val a = o.optJSONArray("bbox") ?: return null
                if (a.length() < 4) return null
                return DoubleArray(4) { a.optDouble(it) }.takeIf { b -> b.all { it.isFinite() } }
            }
            root.optJSONArray("regions")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val bbox = bboxOf(o) ?: continue
                    val url = o.optString("url")
                    if (url.isBlank()) continue
                    out += Entry(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        country = o.optString("country").ifBlank { null },
                        url = url,
                        bytes = o.optLong("bytes"),
                        date = o.optString("date"),
                        sha256 = o.optString("sha256").ifBlank { null },
                        bbox = bbox,
                        rings = ringsOf(o.optJSONObject("outline")),
                        isRegion = true
                    )
                }
            }
            root.optJSONArray("countries")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    if (o.optString("id") == WORLD_ID) continue
                    val bbox = bboxOf(o) ?: continue
                    val url = o.optString("url")
                    if (url.isBlank()) continue
                    out += Entry(
                        id = o.optString("id"),
                        name = o.optString("name"),
                        country = null,
                        url = url,
                        bytes = o.optLong("bytes"),
                        date = o.optString("date"),
                        sha256 = null,
                        bbox = bbox,
                        rings = emptyList(),
                        isRegion = false
                    )
                }
            }
            return out.filter { it.id.isNotBlank() && it.name.isNotBlank() }
        }

        /**
         * maps.json "tests" -> test copies of regions. They take the area of the region they
         * replace from that region's entry in [regions].
         */
        internal fun parseTests(text: String, regions: List<Entry>): List<Entry> {
            val arr = JSONObject(text).optJSONArray("tests") ?: return emptyList()
            val out = ArrayList<Entry>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val region = regions.firstOrNull { it.isRegion && it.id == o.optString("replaces") } ?: continue
                val url = o.optString("url")
                val id = o.optString("id")
                if (url.isBlank() || id.isBlank()) continue
                out += Entry(
                    id = id,
                    name = region.name,
                    country = region.country,
                    url = url,
                    bytes = o.optLong("bytes"),
                    date = o.optString("date"),
                    sha256 = o.optString("sha256").ifBlank { null },
                    bbox = region.bbox,
                    rings = region.rings,
                    isRegion = true,
                    isTest = true,
                    replaces = region.id
                )
            }
            return out
        }

        /** GeoJSON (Multi)Polygon coordinates -> flat rings. */
        internal fun ringsOf(geom: JSONObject?): List<DoubleArray> {
            geom ?: return emptyList()
            val coords = geom.optJSONArray("coordinates") ?: return emptyList()
            val polygons: List<JSONArray> = when (geom.optString("type")) {
                "Polygon" -> listOf(coords)
                "MultiPolygon" -> (0 until coords.length()).mapNotNull { coords.optJSONArray(it) }
                else -> emptyList()
            }
            val rings = ArrayList<DoubleArray>()
            for (poly in polygons) {
                for (r in 0 until poly.length()) {
                    val ring = poly.optJSONArray(r) ?: continue
                    val flat = DoubleArray(ring.length() * 2)
                    for (k in 0 until ring.length()) {
                        val pt = ring.optJSONArray(k) ?: continue
                        flat[k * 2] = pt.optDouble(0)
                        flat[k * 2 + 1] = pt.optDouble(1)
                    }
                    if (flat.size >= 6) rings += flat
                }
            }
            return rings
        }

        private fun ringsToJson(rings: List<DoubleArray>): JSONObject {
            val polys = JSONArray()
            for (r in rings) {
                val ring = JSONArray()
                for (k in 0 until r.size / 2) ring.put(JSONArray().put(r[k * 2]).put(r[k * 2 + 1]))
                // Each ring stored as its own polygon: the even-odd test reads them the same way.
                polys.put(JSONArray().put(ring))
            }
            return JSONObject().put("type", "MultiPolygon").put("coordinates", polys)
        }
    }

    private val appCtx = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val dir: File get() = File(appCtx.filesDir, "vtm_maps").apply { mkdirs() }
    private val prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val downloads = ConcurrentHashMap<String, ParallelFileDownloader.Handle>()
    private val progress = ConcurrentHashMap<String, Progress>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val catalogFetching = AtomicBoolean(false)
    @Volatile private var lastCatalogFetchMs = 0L
    @Volatile private var installedChanged: (() -> Unit)? = null

    /** Everything that can be downloaded (cached copy of maps.json until refreshed). */
    @Volatile var catalog: List<Entry> = emptyList()
        private set

    @Volatile var installed: List<Installed> = emptyList()
        private set

    /** Test copies of regions (maps.json "tests"). */
    @Volatile var tests: List<Entry> = emptyList()
        private set

    @Volatile private var worldFile: File? = null

    init {
        // Leftovers of the old single Iraq download, which can't be resumed any more.
        File(dir, "$LEGACY_FILE.part").let { ParallelFileDownloader.clearPartialFiles(it) }
        File(dir, "$LEGACY_FILE.tmp").delete()
        runCatching {
            val text = File(dir, "maps.json").readText()
            catalog = parseCatalog(text)
            tests = parseTests(text, catalog)
        }
        installed = scanInstalled()
        prepareWorldMap()
    }

    // ---- World overview (built in) ----

    /** The built-in world overview, once copied out of the app (null until then, or if missing). */
    fun worldMapFile(): File? = worldFile

    private fun prepareWorldMap() {
        val base = appCtx.noBackupFilesDir
        val dest = File(base, WORLD_FILE)
        if (dest.isFile && dest.length() > 1024L) {
            worldFile = dest
            return
        }
        AppExecutors.batchIoExecutor.execute {
            val ok = runCatching {
                base.listFiles()?.filter { it.name.startsWith("world-") && it.name != WORLD_FILE }?.forEach { it.delete() }
                val tmp = File(base, "$WORLD_FILE.tmp")
                appCtx.assets.open(WORLD_ASSET).use { input -> tmp.outputStream().use { input.copyTo(it, 256 * 1024) } }
                tmp.renameTo(dest)
            }.getOrDefault(false)
            if (ok && dest.isFile) {
                worldFile = dest
                // The map may have been mounted without it: mount again.
                mainHandler.post { installedChanged?.invoke() }
            }
        }
    }

    fun addListener(l: () -> Unit) { listeners.addIfAbsent(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    /** Called on the main thread when maps are installed, replaced or deleted (the map must remount). */
    fun setOnInstalledChanged(l: (() -> Unit)?) { installedChanged = l }

    private fun notifyListeners() {
        mainHandler.post { listeners.forEach { runCatching { it() } } }
    }

    // ---- What is installed ----

    private fun baseName(entry: Entry): String =
        (if (entry.isTest) TEST_PREFIX else if (entry.isRegion) "region-" else "country-") +
            entry.id.replace(Regex("[^A-Za-z0-9_-]"), "_")

    private fun scanInstalled(): List<Installed> {
        val out = ArrayList<Installed>()
        val files = dir.listFiles() ?: return out
        for (side in files) {
            if (!side.isFile || !side.name.endsWith(".json") || side.name == "maps.json") continue
            if (side.name.startsWith(TEST_PREFIX)) continue
            val map = File(dir, side.name.removeSuffix(".json") + ".map")
            if (!map.isFile || map.length() < 1024L) continue
            runCatching {
                val o = JSONObject(side.readText())
                val b = o.optJSONArray("bbox") ?: return@runCatching
                out += Installed(
                    id = o.getString("id"),
                    name = o.optString("name"),
                    date = o.optString("date"),
                    bytes = map.length(),
                    bbox = DoubleArray(4) { b.optDouble(it) },
                    rings = ringsOf(o.optJSONObject("outline")),
                    file = map,
                    isLegacy = false
                )
            }
        }
        val legacy = File(dir, LEGACY_FILE)
        if (legacy.isFile && legacy.length() > 1_000_000L) {
            out += Installed(LEGACY_ID, "Iraq", "", legacy.length(), LEGACY_BBOX, emptyList(), legacy, isLegacy = true)
        }
        return out.sortedBy { it.name.lowercase() }
    }

    private fun rescanInstalled() {
        installed = scanInstalled()
        mainHandler.post { installedChanged?.invoke() }
        notifyListeners()
    }

    /** Map files to draw, all together. */
    fun installedFiles(): List<File> = installed.map { it.file }

    /**
     * Map files to draw; with [useTests], an installed region's test copy (when downloaded) is
     * drawn instead of the region's own file.
     */
    fun mapFilesToDraw(useTests: Boolean): List<File> {
        if (!useTests) return installedFiles()
        return installed.map { inst -> installedTest(inst.id)?.first ?: inst.file }
    }

    /** Downloaded test copy of the region [regionId] and its date, or null. */
    fun installedTest(regionId: String): Pair<File, String>? {
        val files = dir.listFiles() ?: return null
        for (side in files) {
            if (!side.name.startsWith(TEST_PREFIX) || !side.name.endsWith(".json")) continue
            val map = File(dir, side.name.removeSuffix(".json") + ".map")
            if (!map.isFile || map.length() < 1024L) continue
            val meta = runCatching { JSONObject(side.readText()) }.getOrNull() ?: continue
            if (meta.optString("replaces") == regionId) return map to meta.optString("date")
        }
        return null
    }

    /** Test copy offered for an installed region (from maps.json), or null. */
    fun testEntry(): Entry? {
        val have = installed.map { it.id }.toSet()
        return tests.firstOrNull { it.replaces in have } ?: tests.firstOrNull()
    }

    fun isInstalled(id: String): Boolean = installed.any { it.id == id }

    /** True when a downloaded map covers this point. */
    fun isCovered(lat: Double, lng: Double): Boolean = installed.any { it.contains(lat, lng) }

    /**
     * Maps to offer at this point, best first: TerraSync's regions by outline, otherwise the
     * smallest country files whose box holds it. Installed maps are left out.
     */
    fun candidatesAt(lat: Double, lng: Double): List<Entry> {
        val have = installed.map { it.id }.toSet()
        val regions = catalog.filter { it.isRegion && it.id !in have && it.contains(lat, lng) }
        if (regions.isNotEmpty()) return regions
        return catalog.filter { !it.isRegion && it.id !in have && it.contains(lat, lng) }.sortedBy { it.boxArea }
    }

    /** Newer maps for what is installed (the old Iraq file is replaced by the Iraq regions). */
    fun updates(): List<Entry> {
        val out = LinkedHashMap<String, Entry>()
        val have = installed.associateBy { it.id }
        for (inst in installed) {
            if (inst.isLegacy) {
                catalog.filter { it.isRegion && it.country == "Iraq" && it.id !in have }.forEach { out[it.id] = it }
            } else {
                val e = catalog.firstOrNull { it.id == inst.id } ?: continue
                if (e.date > inst.date) out[e.id] = e
            }
        }
        return out.values.toList()
    }

    /** True once per new set of updates, so the question is asked once (the page still offers them). */
    fun shouldAskAboutUpdates(list: List<Entry>): Boolean {
        if (list.isEmpty()) return false
        val key = list.joinToString(",") { "${it.id}@${it.date}" }
        if (prefs.getString("asked_updates", null) == key) return false
        prefs.edit().putString("asked_updates", key).apply()
        return true
    }

    // ---- maps.json ----

    /** Fetches maps.json (at most every few hours unless [force]); keeps the cached copy offline. */
    fun refreshCatalog(force: Boolean = false, onDone: ((Boolean) -> Unit)? = null) {
        val now = System.currentTimeMillis()
        if (!force && catalog.isNotEmpty() && now - lastCatalogFetchMs < CATALOG_MAX_AGE_MS) {
            onDone?.invoke(false)
            return
        }
        if (!catalogFetching.compareAndSet(false, true)) {
            onDone?.invoke(false)
            return
        }
        AppExecutors.batchIoExecutor.execute {
            var ok = false
            try {
                val req = Request.Builder().url(CATALOG_URL).build()
                ParallelFileDownloader.client.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val text = resp.body?.string().orEmpty()
                        val parsed = parseCatalog(text)
                        if (parsed.isNotEmpty()) {
                            val tmp = File(dir, "maps.json.tmp")
                            tmp.writeText(text)
                            tmp.renameTo(File(dir, "maps.json"))
                            tests = runCatching { parseTests(text, parsed) }.getOrDefault(emptyList())
                            catalog = parsed
                            lastCatalogFetchMs = now
                            ok = true
                        }
                    }
                }
            } catch (_: Throwable) {
            } finally {
                catalogFetching.set(false)
            }
            notifyListeners()
            mainHandler.post { onDone?.invoke(ok) }
        }
    }

    // ---- Downloads ----

    fun isDownloading(id: String): Boolean = downloads[id]?.cancelled?.get() == false

    fun hasActiveDownload(): Boolean = downloads.values.any { !it.cancelled.get() }

    /** Current download state, a paused part file, or null when nothing was started. */
    fun progressOf(entry: Entry): Progress? {
        progress[entry.id]?.let { return it }
        val partial = ParallelFileDownloader.readPartialProgress(File(dir, baseName(entry) + ".map.part")) ?: return null
        return Progress(false, partial.downloadedBytes, partial.totalBytes, partial.percent, "", null)
    }

    /** Name and percent of a running download, for the notification. */
    fun activeSummary(): Pair<String, Progress>? {
        for ((id, h) in downloads) {
            if (h.cancelled.get()) continue
            val p = progress[id] ?: continue
            val name = (catalog + tests).firstOrNull { it.id == id }?.name ?: id
            return name to p
        }
        return null
    }

    fun download(entry: Entry) {
        if (isDownloading(entry.id)) return
        val free = runCatching { dir.usableSpace }.getOrDefault(Long.MAX_VALUE)
        if (entry.bytes > 0 && free < entry.bytes + SPARE_BYTES) {
            progress[entry.id] = Progress(false, 0, entry.bytes, 0, "", "Not enough free storage (need ${formatSize(entry.bytes + SPARE_BYTES)})")
            notifyListeners()
            return
        }
        val handle = ParallelFileDownloader.Handle()
        downloads[entry.id] = handle
        progress[entry.id] = Progress(true, 0, entry.bytes, 0, "Starting…", null)
        notifyListeners()
        OfflineDownloadService.startOrUpdate(appCtx)

        Thread({
            val base = baseName(entry)
            val part = File(dir, "$base.map.part")
            val dest = File(dir, "$base.map")
            val side = File(dir, "$base.json")
            var lastEmit = 0L
            try {
                val ok = ParallelFileDownloader.downloadToFile(entry.url, part, entry.name, handle) { done, total, pct, status, force ->
                    val now = SystemClock.elapsedRealtime()
                    if (!force && now - lastEmit < 350L) return@downloadToFile
                    lastEmit = now
                    progress[entry.id] = Progress(true, done, if (total > 0) total else entry.bytes, pct, status, null)
                    notifyListeners()
                }
                if (ok) {
                    progress[entry.id] = Progress(true, entry.bytes, entry.bytes, 100, "Checking…", null)
                    notifyListeners()
                    val problem = verify(part, entry)
                    if (problem != null) {
                        ParallelFileDownloader.clearPartialFiles(part)
                        error(problem)
                    }
                    val meta = JSONObject()
                        .put("id", entry.id)
                        .put("name", entry.name)
                        .put("country", entry.country ?: "")
                        .put("date", entry.date)
                        .put("bytes", entry.bytes)
                        .put("bbox", JSONArray().apply { entry.bbox.forEach { put(it) } })
                        .put("outline", ringsToJson(entry.rings))
                        .put("source", entry.url)
                    if (entry.replaces != null) meta.put("replaces", entry.replaces)
                    val sideTmp = File(dir, "$base.json.tmp")
                    sideTmp.writeText(meta.toString())
                    // Replacing an older version: the open map keeps reading the old file until remounted.
                    if (!part.renameTo(dest)) {
                        part.copyTo(dest, overwrite = true)
                        part.delete()
                    }
                    sideTmp.renameTo(side)
                    ParallelFileDownloader.metaFileFor(part).delete()
                    progress.remove(entry.id)
                    retireLegacyIfReplaced()
                    rescanInstalled()
                }
            } catch (_: ParallelFileDownloader.CancelledException) {
                progress.remove(entry.id)
            } catch (t: Throwable) {
                if (handle.cancelled.get()) {
                    progress.remove(entry.id)
                } else {
                    val partial = ParallelFileDownloader.readPartialProgress(part)
                    progress[entry.id] = Progress(
                        false, partial?.downloadedBytes ?: 0L, entry.bytes, partial?.percent ?: 0, "",
                        t.message ?: "Download failed"
                    )
                }
            } finally {
                downloads.remove(entry.id, handle)
                notifyListeners()
                mainHandler.post { if (!OfflineMapManager.getInstance(appCtx).hasAnyActiveDownload()) OfflineDownloadService.stop(appCtx) }
            }
        }, "terrasync-region-map-dl").apply {
            handle.workerThread = this
            isDaemon = true
            start()
        }
    }

    /** Problem with a downloaded file, or null when it is a complete map file. */
    private fun verify(file: File, entry: Entry): String? {
        if (entry.bytes > 0 && file.length() != entry.bytes) return "Download incomplete, please try again"
        val magic = ByteArray(20)
        val n = runCatching { file.inputStream().use { it.read(magic) } }.getOrDefault(-1)
        if (n != 20 || String(magic, Charsets.US_ASCII) != "mapsforge binary OSM") return "Not a map file"
        val want = entry.sha256 ?: return null
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val r = input.read(buf)
                if (r <= 0) break
                md.update(buf, 0, r)
            }
        }
        val got = md.digest().joinToString("") { "%02x".format(it) }
        return if (got.equals(want, ignoreCase = true)) null else "Download damaged, please try again"
    }

    /** The old whole-Iraq file goes once both new Iraq regions are installed. */
    private fun retireLegacyIfReplaced() {
        val legacy = File(dir, LEGACY_FILE)
        if (!legacy.isFile) return
        val have = scanInstalled().map { it.id }.toSet()
        val iraqRegions = catalog.filter { it.isRegion && it.country == "Iraq" }.map { it.id }
        if (iraqRegions.isNotEmpty() && iraqRegions.all { it in have }) legacy.delete()
    }

    fun pause(id: String) {
        downloads[id]?.cancelAll()
        notifyListeners()
    }

    fun pauseAll() {
        downloads.values.forEach { it.cancelAll() }
        notifyListeners()
    }

    /** Removes an installed map (and any unfinished download of it). */
    fun delete(id: String, onDone: () -> Unit) {
        pause(id)
        AppExecutors.batchIoExecutor.execute {
            val inst = installed.firstOrNull { it.id == id }
            if (inst != null) {
                inst.file.delete()
                if (!inst.isLegacy) File(dir, inst.file.name.removeSuffix(".map") + ".json").delete()
            }
            catalog.firstOrNull { it.id == id }?.let { ParallelFileDownloader.clearPartialFiles(File(dir, baseName(it) + ".map.part")) }
            progress.remove(id)
            rescanInstalled()
            mainHandler.post { onDone() }
        }
    }

    /** Clears a failed download's message (and its partial file) so it can start again. */
    fun clearError(entry: Entry) {
        if (progress[entry.id]?.error != null) progress.remove(entry.id)
        notifyListeners()
    }

    fun formatSize(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return when {
            mb >= 1024.0 -> String.format(java.util.Locale.US, "%.1f GB", mb / 1024.0)
            mb >= 10.0 -> String.format(java.util.Locale.US, "%.0f MB", mb)
            else -> String.format(java.util.Locale.US, "%.1f MB", mb)
        }
    }
}

/** Map dates ("2026-11-30") as people read them ("30 Nov 2026"). */
object MapDates {
    fun display(isoDate: String): String = runCatching {
        val parsed = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(isoDate) ?: return isoDate
        java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(parsed)
    }.getOrDefault(isoDate)
}
