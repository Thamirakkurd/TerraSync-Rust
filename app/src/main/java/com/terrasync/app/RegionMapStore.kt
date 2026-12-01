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
 * TerraSync's regions come with their road graph for offline routing (maps.json "roads"): one
 * download gets both, the road graph going to filesDir/offline_routes as
 * `pack_region_<id>.tsr` (OfflineRoutingEngine reads every pack there); deleting the map
 * deletes it too. It replaces the old separate road pack of that area.
 *
 * Regions also come with a places file (maps.json "places": restaurants, fuel, mosques,
 * hospitals, pharmacies) for the offline category search, in the same download:
 * vtm_maps/places-<id>.tsv.gz, read by [PlacesIndex].
 *
 * Also here: the world overview built into the app (assets/maps/world.map, the map server's
 * world file), copied once to no-backup storage because the map reader needs a real file.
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
        /** Build stamp: a file rebuilt on the same date is still an update. */
        val version: String? = null,
        /** The region's road graph, downloaded with the map. */
        val roads: Roads? = null,
        /** The region's places file (category search), downloaded with the map. */
        val places: Roads? = null
    ) {
        fun contains(lat: Double, lng: Double): Boolean = RegionMapStore.areaContains(bbox, rings, lat, lng)
        val boxArea: Double get() = (bbox[2] - bbox[0]) * (bbox[3] - bbox[1])
        /** Map, roads and places together, as the download size shown to people. */
        val totalBytes: Long get() = bytes + (roads?.bytes ?: 0L) + (places?.bytes ?: 0L)
    }

    /** A file that comes with a region's map (its roads or its places). */
    class Roads(val url: String, val bytes: Long, val sha256: String?)

    class Installed(
        val id: String,
        val name: String,
        val date: String,
        val bytes: Long,
        val bbox: DoubleArray,
        val rings: List<DoubleArray>,
        val file: File,
        val isLegacy: Boolean,
        val version: String? = null,
        /** Its road graph, when downloaded. */
        val roadsFile: File? = null,
        /** Its places file, when downloaded. */
        val placesFile: File? = null
    ) {
        /** Map, roads and places on the phone. */
        val totalBytes: Long get() = bytes + (roadsFile?.length() ?: 0L) + (placesFile?.length() ?: 0L)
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
        /** A closed map offer stays away this long. */
        private const val OFFER_QUIET_MS = 7L * 24 * 60 * 60 * 1000
        /** Leftovers of the prepared-map test (a test copy of a region), removed at start. */
        private const val TEST_PREFIX = "test-"
        /** Old separate road packs that a region's own road graph replaces. */
        private val OLD_ROAD_PACKS = mapOf("kurdistan" to "kurdistan_north", "iraq" to "iraq_south")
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
                        isRegion = true,
                        version = o.optString("version").ifBlank { null },
                        roads = partOf(o.optJSONObject("roads")),
                        places = partOf(o.optJSONObject("places"))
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

        private fun partOf(r: JSONObject?): Roads? {
            r ?: return null
            val url = r.optString("url")
            if (url.isBlank() || r.optLong("bytes") <= 0L) return null
            return Roads(url, r.optLong("bytes"), r.optString("sha256").ifBlank { null })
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

    @Volatile private var worldFile: File? = null

    init {
        // Leftovers of the old single Iraq download, which can't be resumed any more.
        File(dir, "$LEGACY_FILE.part").let { ParallelFileDownloader.clearPartialFiles(it) }
        File(dir, "$LEGACY_FILE.tmp").delete()
        catalog = runCatching { parseCatalog(File(dir, "maps.json").readText()) }.getOrDefault(emptyList())
        removeRetiredFiles()
        installed = scanInstalled()
        retireOldRoadPacks()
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
        (if (entry.isRegion) "region-" else "country-") + safeId(entry.id)

    private fun safeId(id: String): String = id.replace(Regex("[^A-Za-z0-9_-]"), "_")

    private val routesDir: File get() = File(appCtx.filesDir, "offline_routes").apply { mkdirs() }

    /** Road graph file of the region [id] (OfflineRoutingEngine reads every pack in its folder). */
    private fun roadsFileName(id: String): String = OfflineRoutingEngine.packFileName("region_" + safeId(id))

    /** Places file of the region [id] (category search). */
    private fun placesFile(id: String): File = File(dir, "places-" + safeId(id) + ".tsv.gz")

    /** Places files of the downloaded maps, for [PlacesIndex.load]. */
    fun placesFiles(): List<File> = installed.mapNotNull { it.placesFile }

    /** True when a downloaded region has no places file yet (its map needs the update). */
    fun placesMissing(): Boolean = installed.any { !it.isLegacy && it.placesFile == null }

    /**
     * Files of things that are gone: the prepared-map test copies, and the World map once
     * downloaded from the country list (now built into the app).
     */
    private fun removeRetiredFiles() {
        val files = dir.listFiles() ?: return
        for (f in files) {
            if (f.name.startsWith(TEST_PREFIX)) {
                f.delete()
                continue
            }
            if (!f.name.endsWith(".json") || f.name == "maps.json") continue
            val id = runCatching { JSONObject(f.readText()).optString("id") }.getOrNull()
            if (id == WORLD_ID) {
                File(dir, f.name.removeSuffix(".json") + ".map").delete()
                f.delete()
            }
        }
    }

    /** An old separate road pack goes once its region's own road graph is on the phone. */
    private fun retireOldRoadPacks() {
        for (inst in installed) {
            if (inst.roadsFile == null) continue
            val old = OLD_ROAD_PACKS[inst.id] ?: continue
            if (File(routesDir, OfflineRoutingEngine.packFileName(old)).isFile) {
                runCatching { OfflineRoutingEngine.deletePackRegion(appCtx, old) }
            }
        }
    }

    /** Old separate road packs still on the phone (shown on the maps page so they can be deleted). */
    fun oldRoadPacks(): List<Pair<String, File>> = OLD_ROAD_PACKS.values.mapNotNull { packId ->
        File(routesDir, OfflineRoutingEngine.packFileName(packId)).takeIf { it.isFile }?.let { packId to it }
    }

    fun deleteOldRoadPack(packId: String, onDone: () -> Unit) {
        AppExecutors.batchIoExecutor.execute {
            runCatching { OfflineRoutingEngine.deletePackRegion(appCtx, packId) }
            notifyListeners()
            mainHandler.post { onDone() }
        }
    }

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
                val id = o.getString("id")
                if (id == WORLD_ID) return@runCatching
                out += Installed(
                    id = id,
                    name = o.optString("name"),
                    date = o.optString("date"),
                    bytes = map.length(),
                    bbox = DoubleArray(4) { b.optDouble(it) },
                    rings = ringsOf(o.optJSONObject("outline")),
                    file = map,
                    isLegacy = false,
                    version = o.optString("version").ifBlank { null },
                    roadsFile = File(routesDir, roadsFileName(id)).takeIf { it.isFile && it.length() > 0L },
                    placesFile = placesFile(id).takeIf { it.isFile && it.length() > 0L }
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
                if (needsMap(e, inst) || (e.roads != null && inst.roadsFile == null) ||
                    (e.places != null && inst.placesFile == null)
                ) out[e.id] = e
            }
        }
        return out.values.toList()
    }

    /** The installed map is older than [e] (by date, or a rebuild with a new stamp). */
    private fun needsMap(e: Entry, inst: Installed?): Boolean =
        inst == null || inst.isLegacy || !inst.file.isFile || e.date > inst.date ||
            (e.date == inst.date && e.version != null && e.version != inst.version)

    /** True once per new set of updates, so the question is asked once (the page still offers them). */
    /** The map offer at the bottom of the map was closed for [id]: not offered again for a week. */
    fun dismissOffer(id: String) {
        prefs.edit().putLong("offer_closed_$id", System.currentTimeMillis()).apply()
    }

    fun isOfferDismissed(id: String): Boolean {
        val at = prefs.getLong("offer_closed_$id", 0L)
        return at > 0L && System.currentTimeMillis() - at < OFFER_QUIET_MS
    }

    fun shouldAskAboutUpdates(list: List<Entry>): Boolean {
        if (list.isEmpty()) return false
        val key = list.joinToString(",") { "${it.id}@${it.date}@${it.version}" }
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
            val name = catalog.firstOrNull { it.id == id }?.name ?: id
            return name to p
        }
        return null
    }

    /**
     * Downloads [entry]: the map, and for TerraSync's regions its road graph, as one download.
     * A map that is already current is not fetched again (only missing roads / places are).
     */
    fun download(entry: Entry) {
        if (isDownloading(entry.id)) return
        val inst = installed.firstOrNull { it.id == entry.id }
        val needMap = needsMap(entry, inst)
        val roads = entry.roads
        val needRoads = roads != null && (needMap || inst?.roadsFile == null)
        val places = entry.places
        val needPlaces = places != null && (needMap || inst?.placesFile == null)
        val total = (if (needMap) entry.bytes else 0L) + (if (needRoads) roads!!.bytes else 0L) +
            (if (needPlaces) places!!.bytes else 0L)
        if (total <= 0L && !needMap) return
        val free = runCatching { dir.usableSpace }.getOrDefault(Long.MAX_VALUE)
        if (total > 0 && free < total + SPARE_BYTES) {
            progress[entry.id] = Progress(false, 0, total, 0, "", "Not enough free storage (need ${formatSize(total + SPARE_BYTES)})")
            notifyListeners()
            return
        }
        val handle = ParallelFileDownloader.Handle()
        downloads[entry.id] = handle
        progress[entry.id] = Progress(true, 0, total, 0, "Starting…", null)
        notifyListeners()
        OfflineDownloadService.startOrUpdate(appCtx)

        Thread({
            val base = baseName(entry)
            val part = File(dir, "$base.map.part")
            val roadsPart = File(dir, "$base.tsr.part")
            val placesPart = File(dir, "$base.places.part")
            val dest = File(dir, "$base.map")
            val side = File(dir, "$base.json")
            var lastEmit = 0L
            var before = 0L // bytes of the parts already finished
            fun emit(done: Long, status: String, force: Boolean) {
                val now = SystemClock.elapsedRealtime()
                if (!force && now - lastEmit < 350L) return
                lastEmit = now
                val sum = before + done
                val pct = if (total > 0) ((sum * 100L) / total).toInt().coerceIn(0, 99) else 0
                progress[entry.id] = Progress(true, sum, total, pct, status, null)
                notifyListeners()
            }
            try {
                if (needMap) {
                    val ok = ParallelFileDownloader.downloadToFile(entry.url, part, entry.name, handle) { done, _, _, status, force ->
                        emit(done, status, force)
                    }
                    if (!ok) return@Thread
                    before += entry.bytes
                }
                if (needRoads) {
                    val ok = ParallelFileDownloader.downloadToFile(roads!!.url, roadsPart, entry.name, handle) { done, _, _, status, force ->
                        emit(done, status, force)
                    }
                    if (!ok) return@Thread
                    before += roads.bytes
                }
                if (needPlaces) {
                    val ok = ParallelFileDownloader.downloadToFile(places!!.url, placesPart, entry.name, handle) { done, _, _, status, force ->
                        emit(done, status, force)
                    }
                    if (!ok) return@Thread
                }
                progress[entry.id] = Progress(true, total, total, 100, "Checking…", null)
                notifyListeners()
                if (needMap) {
                    verify(part, entry)?.let { problem ->
                        ParallelFileDownloader.clearPartialFiles(part)
                        error(problem)
                    }
                }
                if (needRoads) {
                    verifyRoads(roadsPart, roads!!)?.let { problem ->
                        ParallelFileDownloader.clearPartialFiles(roadsPart)
                        error(problem)
                    }
                }
                if (needPlaces) {
                    verifyRoads(placesPart, places!!)?.let { problem ->
                        ParallelFileDownloader.clearPartialFiles(placesPart)
                        error(problem)
                    }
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
                if (entry.version != null) meta.put("version", entry.version)
                val sideTmp = File(dir, "$base.json.tmp")
                sideTmp.writeText(meta.toString())
                if (needMap) {
                    // Replacing an older version: the open map keeps reading the old file until remounted.
                    if (!part.renameTo(dest)) {
                        part.copyTo(dest, overwrite = true)
                        part.delete()
                    }
                    ParallelFileDownloader.metaFileFor(part).delete()
                }
                if (needRoads) {
                    val name = roadsFileName(entry.id)
                    // Drops the old graph from the router's memory before the file is replaced.
                    runCatching { OfflineRoutingEngine.deleteRegion(appCtx, name) }
                    val roadsDest = File(routesDir, name)
                    if (!roadsPart.renameTo(roadsDest)) {
                        roadsPart.copyTo(roadsDest, overwrite = true)
                        roadsPart.delete()
                    }
                    ParallelFileDownloader.metaFileFor(roadsPart).delete()
                }
                if (needPlaces) {
                    val placesDest = placesFile(entry.id)
                    if (!placesPart.renameTo(placesDest)) {
                        placesPart.copyTo(placesDest, overwrite = true)
                        placesPart.delete()
                    }
                    ParallelFileDownloader.metaFileFor(placesPart).delete()
                }
                sideTmp.renameTo(side)
                progress.remove(entry.id)
                retireLegacyIfReplaced()
                installed = scanInstalled()
                retireOldRoadPacks()
                recentlyFinished[entry.id] = SystemClock.elapsedRealtime()
                rescanInstalled()
            } catch (_: ParallelFileDownloader.CancelledException) {
                progress.remove(entry.id)
            } catch (t: Throwable) {
                if (handle.cancelled.get()) {
                    progress.remove(entry.id)
                } else {
                    val partial = ParallelFileDownloader.readPartialProgress(part)
                    progress[entry.id] = Progress(
                        false, partial?.downloadedBytes ?: 0L, total, partial?.percent ?: 0, "",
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

    /** What [download] would fetch now: the map and/or its roads and places, in bytes. */
    fun downloadBytes(entry: Entry): Long {
        val inst = installed.firstOrNull { it.id == entry.id }
        val needMap = needsMap(entry, inst)
        val needRoads = entry.roads != null && (needMap || inst?.roadsFile == null)
        val needPlaces = entry.places != null && (needMap || inst?.placesFile == null)
        return (if (needMap) entry.bytes else 0L) + (if (needRoads) entry.roads?.bytes ?: 0L else 0L) +
            (if (needPlaces) entry.places?.bytes ?: 0L else 0L)
    }

    /** Maps whose download finished in the last few seconds (the map's "updated" note). */
    private val recentlyFinished = ConcurrentHashMap<String, Long>()

    /** True once for a map whose download just finished; the caller shows "updated". */
    fun takeJustFinished(id: String): Boolean {
        val at = recentlyFinished.remove(id) ?: return false
        return SystemClock.elapsedRealtime() - at < 15_000L
    }

    /** Problem with a downloaded road graph or places file (both gzip), or null when it is complete. */
    private fun verifyRoads(file: File, roads: Roads): String? {
        if (roads.bytes > 0 && file.length() != roads.bytes) return "Download incomplete, please try again"
        val head = ByteArray(2)
        val n = runCatching { file.inputStream().use { it.read(head) } }.getOrDefault(-1)
        if (n != 2 || head[0] != 0x1f.toByte() || head[1] != 0x8b.toByte()) return "Download damaged, please try again"
        val want = roads.sha256 ?: return null
        return if (sha256Of(file).equals(want, ignoreCase = true)) null else "Download damaged, please try again"
    }

    private fun sha256Of(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val r = input.read(buf)
                if (r <= 0) break
                md.update(buf, 0, r)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Problem with a downloaded file, or null when it is a complete map file. */
    private fun verify(file: File, entry: Entry): String? {
        if (entry.bytes > 0 && file.length() != entry.bytes) return "Download incomplete, please try again"
        val magic = ByteArray(20)
        val n = runCatching { file.inputStream().use { it.read(magic) } }.getOrDefault(-1)
        if (n != 20 || String(magic, Charsets.US_ASCII) != "mapsforge binary OSM") return "Not a map file"
        val want = entry.sha256 ?: return null
        return if (sha256Of(file).equals(want, ignoreCase = true)) null else "Download damaged, please try again"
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
                if (inst.roadsFile != null) runCatching { OfflineRoutingEngine.deleteRegion(appCtx, inst.roadsFile.name) }
                inst.placesFile?.delete()
            }
            catalog.firstOrNull { it.id == id }?.let {
                ParallelFileDownloader.clearPartialFiles(File(dir, baseName(it) + ".map.part"))
                ParallelFileDownloader.clearPartialFiles(File(dir, baseName(it) + ".tsr.part"))
                ParallelFileDownloader.clearPartialFiles(File(dir, baseName(it) + ".places.part"))
            }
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
