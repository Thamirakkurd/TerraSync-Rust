package com.terrasync.app

import android.content.Context
import android.os.StatFs
import android.os.SystemClock
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import okhttp3.Call
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

data class OfflineRoadRegion(
    val fileName: String,
    val name: String,
    val minLat: Double,
    val minLng: Double,
    val maxLat: Double,
    val maxLng: Double,
    val nodeCount: Int,
    val edgeCount: Int,
    val sizeBytes: Long,
    val downloadedAt: Long
) {
    fun contains(lat: Double, lng: Double, padDeg: Double = 0.015): Boolean {
        return lat in (minLat - padDeg)..(maxLat + padDeg) &&
            lng in (minLng - padDeg)..(maxLng + padDeg)
    }

    fun areaDegSq(): Double {
        return ((maxLat - minLat).coerceAtLeast(0.0001)) * ((maxLng - minLng).coerceAtLeast(0.0001))
    }
}

object OfflineRoutingEngine {

    private const val MAGIC = 0x54535231 // TSR1
    internal const val PREBUILT_ROAD_PACK_BASE_URL =
        "https://github.com/Thamirakkurd/TerraSync-Rust/releases/download/road-packs"

    internal fun prebuiltPackUrl(packId: String): String =
        "$PREBUILT_ROAD_PACK_BASE_URL/${packFileName(packId)}"

    private data class CachedHeader(val lastModified: Long, val sizeBytes: Long, val region: OfflineRoadRegion)
    private val headerCache = ConcurrentHashMap<String, CachedHeader>()

    private class DownloadJob {
        val cancelled = AtomicBoolean(false)
        @Volatile var activeCall: Call? = null
        @Volatile var parallelHandle: ParallelFileDownloader.Handle? = null
        @Volatile var workerThread: Thread? = null

        fun cancelAllCalls() {
            val single = activeCall
            activeCall = null
            single?.cancel()
            parallelHandle?.cancelAll()
        }
    }

    private val overpassClient: OkHttpClient by lazy {
        ParallelFileDownloader.client.newBuilder()
            .readTimeout(70, TimeUnit.SECONDS)
            .build()
    }

    private val activeDownloads = ConcurrentHashMap<String, DownloadJob>()

    private fun dir(ctx: Context): File = File(ctx.filesDir, "offline_routes").apply { mkdirs() }

    private fun safeName(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(36).ifBlank { "region" }

    fun packFileName(packId: String): String = "pack_${safeName(packId)}.tsr"

    const val MIN_FREE_BYTES_ROADS = 120L * 1024L * 1024L

    fun availableStorageBytes(ctx: Context): Long {
        return runCatching { StatFs(ctx.filesDir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
    }

    fun hasEnoughStorage(ctx: Context, requiredBytes: Long): Boolean {
        return availableStorageBytes(ctx) >= requiredBytes
    }

    fun cleanupOrphanedTempFiles(ctx: Context) {
        runCatching {
            val base = dir(ctx)
            val entries = base.listFiles() ?: return@runCatching
            val activeKeys = activeDownloads.entries
                .filter { !it.value.cancelled.get() }
                .map { safeName(it.key) }
                .toSet()
            for (entry in entries) {
                if (entry.isFile && (entry.name.endsWith(".part") || entry.name.endsWith(".tmp"))) {
                    val stem = entry.name.substringBefore(".tsr")
                    val belongsToActive = activeKeys.any { stem == "pack_$it" || stem.startsWith("${it}_") }
                    val hasResumeMeta = entry.name.endsWith(".part") && ParallelFileDownloader.metaFileFor(entry).exists()
                    if (!belongsToActive && !hasResumeMeta) entry.delete()
                } else if (entry.isDirectory && entry.name.startsWith("staging_")) {
                    val key = entry.name.removePrefix("staging_")
                    if (key !in activeKeys) {
                        for (child in entry.listFiles().orEmpty()) {
                            if (child.name.startsWith("stage.db") || child.name.endsWith(".part") || child.name.endsWith(".tmp")) {
                                child.delete()
                            }
                        }
                        if (entry.listFiles().isNullOrEmpty()) {
                            entry.delete()
                        }
                    }
                }
            }
        }
    }

    private fun stagingDir(ctx: Context, jobKey: String): File =
        File(dir(ctx), "staging_${safeName(jobKey)}")

    fun hasPartialPackData(ctx: Context, packId: String): Boolean {
        val base = dir(ctx)
        val fileName = packFileName(packId)
        if (File(base, "$fileName.part").exists() || File(base, "$fileName.tmp").exists()) return true
        val stage = stagingDir(ctx, packId)
        if (!stage.exists() || !stage.isDirectory) return false
        val entries = stage.listFiles()
        return !entries.isNullOrEmpty()
    }

    fun getPackRegion(ctx: Context, packId: String): OfflineRoadRegion? {
        val fileName = packFileName(packId)
        val f = File(dir(ctx), fileName)
        if (!f.exists() || !f.isFile) {
            headerCache.remove(fileName)
            return null
        }
        return readHeader(f)
    }

    fun isDownloading(packId: String): Boolean {
        val job = activeDownloads[packId] ?: return false
        return !job.cancelled.get()
    }

    fun cancelDownload(packId: String) {
        val job = activeDownloads[packId] ?: return
        job.cancelled.set(true)
        job.cancelAllCalls()
        job.workerThread?.interrupt()
    }

    fun deletePackRegion(ctx: Context, packId: String): Boolean {
        cancelDownload(packId)
        val fileName = packFileName(packId)
        val base = dir(ctx)
        ParallelFileDownloader.clearPartialFiles(File(base, "$fileName.part"))
        File(base, "$fileName.tmp").delete()
        stagingDir(ctx, packId).deleteRecursively()
        return deleteRegion(ctx, fileName)
    }

    fun listRegions(ctx: Context): List<OfflineRoadRegion> {
        val files = dir(ctx).listFiles { f -> f.isFile && f.name.endsWith(".tsr") } ?: return emptyList()
        return files.mapNotNull { readHeader(it) }.sortedByDescending { it.downloadedAt }
    }

    fun deleteRegion(ctx: Context, fileName: String): Boolean {
        val f = File(dir(ctx), fileName)
        RustCoreBridge.evictRoadGraph(f.absolutePath)
        headerCache.remove(fileName)
        return f.exists() && f.delete()
    }

    fun hasAnyRegion(ctx: Context): Boolean {
        val files = dir(ctx).listFiles { f -> f.isFile && f.name.endsWith(".tsr") }
        return !files.isNullOrEmpty()
    }

    internal fun writeTsrHeader(
        dos: DataOutputStream,
        regionName: String,
        sLat: Double,
        wLng: Double,
        nLat: Double,
        eLng: Double,
        now: Long,
        nodeCount: Int,
        edgeCount: Int,
        nameCount: Int
    ) {
        dos.writeInt(MAGIC)
        dos.writeUTF(regionName)
        dos.writeDouble(sLat)
        dos.writeDouble(wLng)
        dos.writeDouble(nLat)
        dos.writeDouble(eLng)
        dos.writeLong(now)
        dos.writeInt(nodeCount)
        dos.writeInt(edgeCount)
        dos.writeInt(nameCount)
    }

    internal fun readTsrHeaderFromStream(
        fileName: String,
        sizeBytes: Long,
        input: InputStream
    ): OfflineRoadRegion? {
        return runCatching {
            DataInputStream(GZIPInputStream(BufferedInputStream(input, 8192))).use { dis ->
                val magic = dis.readInt()
                if (magic != MAGIC) return null
                val name = dis.readUTF()
                val minLat = dis.readDouble()
                val minLng = dis.readDouble()
                val maxLat = dis.readDouble()
                val maxLng = dis.readDouble()
                val downloadedAt = dis.readLong()
                val nodeCount = dis.readInt()
                val edgeCount = dis.readInt()
                OfflineRoadRegion(
                    fileName = fileName,
                    name = name,
                    minLat = minLat,
                    minLng = minLng,
                    maxLat = maxLat,
                    maxLng = maxLng,
                    nodeCount = nodeCount,
                    edgeCount = edgeCount,
                    sizeBytes = sizeBytes,
                    downloadedAt = downloadedAt
                )
            }
        }.getOrNull()
    }

    internal fun streamOverpassNodes(
        input: InputStream,
        onCheckCancel: () -> Unit = {},
        onNode: (id: Long, lat: Double, lon: Double) -> Unit
    ): Pair<Boolean, String?> {
        var parsedElements = false
        var remarkErr: String? = null
        JsonReader(InputStreamReader(BufferedInputStream(input, 32 * 1024), Charsets.UTF_8)).use { reader ->
            reader.beginObject()
            while (reader.hasNext()) {
                onCheckCancel()
                when (reader.nextName()) {
                    "remark" -> remarkErr = if (reader.peek() == JsonToken.STRING) reader.nextString() else { reader.skipValue(); null }
                    "elements" -> {
                        parsedElements = true
                        reader.beginArray()
                        while (reader.hasNext()) {
                            onCheckCancel()
                            var elemType = ""
                            var id = 0L
                            var lat = Double.NaN
                            var lon = Double.NaN
                            reader.beginObject()
                            while (reader.hasNext()) {
                                when (reader.nextName()) {
                                    "type" -> elemType = if (reader.peek() == JsonToken.STRING) reader.nextString() else { reader.skipValue(); "" }
                                    "id" -> id = if (reader.peek() == JsonToken.NUMBER) reader.nextLong() else { reader.skipValue(); 0L }
                                    "lat" -> lat = if (reader.peek() == JsonToken.NUMBER) reader.nextDouble() else { reader.skipValue(); Double.NaN }
                                    "lon" -> lon = if (reader.peek() == JsonToken.NUMBER) reader.nextDouble() else { reader.skipValue(); Double.NaN }
                                    else -> reader.skipValue()
                                }
                            }
                            reader.endObject()
                            if (elemType == "node" && id != 0L && !lat.isNaN() && !lon.isNaN()) {
                                onNode(id, lat, lon)
                            }
                        }
                        reader.endArray()
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
        }
        return parsedElements to remarkErr
    }

    internal fun streamOverpassWays(
        input: InputStream,
        onCheckCancel: () -> Unit = {},
        onWay: (wid: Long, hw: String, access: String, roadName: String, onewayTag: String, junction: String, nodeIds: List<Long>) -> Unit
    ) {
        val wayNodeIds = ArrayList<Long>(64)
        JsonReader(InputStreamReader(BufferedInputStream(input, 32 * 1024), Charsets.UTF_8)).use { reader ->
            reader.beginObject()
            while (reader.hasNext()) {
                onCheckCancel()
                if (reader.nextName() == "elements") {
                    reader.beginArray()
                    while (reader.hasNext()) {
                        onCheckCancel()
                        var elemType = ""
                        var wid = 0L
                        var hw = ""
                        var access = ""
                        var roadName = ""
                        var onewayTag = ""
                        var junction = ""
                        wayNodeIds.clear()

                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "type" -> elemType = if (reader.peek() == JsonToken.STRING) reader.nextString() else { reader.skipValue(); "" }
                                "id" -> wid = if (reader.peek() == JsonToken.NUMBER) reader.nextLong() else { reader.skipValue(); 0L }
                                "nodes" -> {
                                    if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                                        reader.beginArray()
                                        while (reader.hasNext()) {
                                            if (reader.peek() == JsonToken.NUMBER) wayNodeIds.add(reader.nextLong()) else reader.skipValue()
                                        }
                                        reader.endArray()
                                    } else {
                                        reader.skipValue()
                                    }
                                }
                                "tags" -> {
                                    if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                                        reader.beginObject()
                                        while (reader.hasNext()) {
                                            when (reader.nextName()) {
                                                "highway" -> hw = if (reader.peek() == JsonToken.STRING) reader.nextString() else { reader.skipValue(); "" }
                                                "access" -> access = if (reader.peek() == JsonToken.STRING) reader.nextString() else { reader.skipValue(); "" }
                                                "name" -> roadName = if (reader.peek() == JsonToken.STRING) reader.nextString().trim() else { reader.skipValue(); "" }
                                                "oneway" -> onewayTag = if (reader.peek() == JsonToken.STRING) reader.nextString() else { reader.skipValue(); "" }
                                                "junction" -> junction = if (reader.peek() == JsonToken.STRING) reader.nextString() else { reader.skipValue(); "" }
                                                else -> reader.skipValue()
                                            }
                                        }
                                        reader.endObject()
                                    } else {
                                        reader.skipValue()
                                    }
                                }
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                        if (elemType == "way" && wid != 0L && hw.isNotEmpty() && wayNodeIds.size >= 2) {
                            onWay(wid, hw, access, roadName, onewayTag, junction, wayNodeIds)
                        }
                    }
                    reader.endArray()
                } else {
                    reader.skipValue()
                }
            }
            reader.endObject()
        }
    }

    private fun readHeader(file: File): OfflineRoadRegion? {
        val lm = file.lastModified()
        val len = file.length()
        val cached = headerCache[file.name]
        if (cached != null && cached.lastModified == lm && cached.sizeBytes == len) {
            return cached.region
        }
        return FileInputStream(file).use { fis ->
            readTsrHeaderFromStream(file.name, len, fis)?.also { reg ->
                headerCache[file.name] = CachedHeader(lm, len, reg)
            }
        }
    }

    private class CancelledSignal : Exception("Cancelled")

    private data class ChunkSpec(val label: String, val query: String)

    fun downloadPackRoadGraph(
        ctx: Context,
        packId: String,
        regionName: String,
        minLat: Double,
        minLng: Double,
        maxLat: Double,
        maxLng: Double,
        onProgress: (String, Int) -> Unit,
        onDone: (OfflineRoadRegion?, String?) -> Unit
    ) {
        downloadRoadGraphInternal(ctx, packId, regionName, minLat, minLng, maxLat, maxLng, onProgress, onDone)
    }

    internal interface TsrCompilerBackend : AutoCloseable {
        fun streamChunkIntoDb(chunkFile: File, chunkLabel: String, basePct: Int, chunkCount: Int)
        fun clearChunkNodes()
        fun counts(): Triple<Int, Int, Int>
        fun estimatedOutputBytes(): Long
        fun writeTsr(
            partFile: File,
            outFile: File,
            regionName: String,
            sLat: Double,
            wLng: Double,
            nLat: Double,
            eLng: Double,
            now: Long,
            nodeCount: Int,
            edgeCount: Int,
            nameCount: Int
        ): OfflineRoadRegion
    }

    private class RustTsrStagingCompiler(
        private var handle: Long,
        private val checkCancelled: () -> Unit,
        private val emitProgress: (String, Int, Boolean) -> Unit
    ) : TsrCompilerBackend {
        override fun streamChunkIntoDb(chunkFile: File, chunkLabel: String, basePct: Int, chunkCount: Int) {
            checkCancelled()
            emitProgress("Compiling roads ($chunkLabel)...", basePct + (50 / chunkCount), true)
            val err = RustCoreBridge.tsrCompilerIngestChunk(handle, chunkFile.absolutePath)
            checkCancelled()
            if (err != null) {
                throw IllegalStateException(err)
            }
            emitProgress("Compiled roads ($chunkLabel)...", basePct + (72 / chunkCount), false)
        }

        override fun clearChunkNodes() {
            // Chunk node map is cleared automatically in Rust after each chunk
        }

        override fun counts(): Triple<Int, Int, Int> =
            RustCoreBridge.tsrCompilerCounts(handle) ?: Triple(0, 0, 0)

        override fun estimatedOutputBytes(): Long = 64L * 1024L * 1024L

        override fun writeTsr(
            partFile: File,
            outFile: File,
            regionName: String,
            sLat: Double,
            wLng: Double,
            nLat: Double,
            eLng: Double,
            now: Long,
            nodeCount: Int,
            edgeCount: Int,
            nameCount: Int
        ): OfflineRoadRegion {
            checkCancelled()
            emitProgress("Saving offline road graph (92%)...", 92, true)
            val (sizeBytes, err) = RustCoreBridge.tsrCompilerWriteTsr(
                handle = handle,
                partPath = partFile.absolutePath,
                outPath = outFile.absolutePath,
                regionName = regionName,
                sLat = sLat,
                wLng = wLng,
                nLat = nLat,
                eLng = eLng,
                now = now
            )
            if (err != null) throw IllegalStateException(err)
            checkCancelled()
            return OfflineRoadRegion(
                fileName = outFile.name,
                name = regionName,
                minLat = sLat,
                minLng = wLng,
                maxLat = nLat,
                maxLng = eLng,
                nodeCount = nodeCount,
                edgeCount = edgeCount,
                sizeBytes = if (sizeBytes > 0L) sizeBytes else outFile.length(),
                downloadedAt = now
            )
        }

        override fun close() {
            val h = handle
            if (h > 0L) {
                handle = -1L
                RustCoreBridge.tsrCompilerDestroy(h)
                RustCoreBridge.trimNativeMemory(aggressive = false)
            }
        }
    }

    private fun openTsrCompiler(
        checkCancelled: () -> Unit,
        emitProgress: (String, Int, Boolean) -> Unit
    ): TsrCompilerBackend {
        val rustHandle = RustCoreBridge.tsrCompilerCreate()
        check(rustHandle > 0L) { "Road engine is not available on this phone" }
        return RustTsrStagingCompiler(rustHandle, checkCancelled, emitProgress)
    }

    internal fun compileLocalOverpassChunksToTsr(
        ctx: Context,
        regionName: String,
        packId: String?,
        minLat: Double,
        minLng: Double,
        maxLat: Double,
        maxLng: Double,
        chunkFiles: List<File>,
        checkCancelled: () -> Unit = {}
    ): OfflineRoadRegion? {
        val jobKey = packId ?: safeName(regionName)
        val stageDir = stagingDir(ctx, "test_$jobKey")
        val sLat = minOf(minLat, maxLat)
        val nLat = maxOf(minLat, maxLat)
        val wLng = minOf(minLng, maxLng)
        val eLng = maxOf(minLng, maxLng)
        val fileName = if (packId != null) packFileName(packId) else "${safeName(regionName)}.tsr"
        val outFile = File(dir(ctx), fileName)
        val partFile = File(dir(ctx), "$fileName.part")
        var finished = false
        try {
            openTsrCompiler(checkCancelled) { _, _, _ -> }.use { compiler ->
                val chunkCount = chunkFiles.size.coerceAtLeast(1)
                for ((idx, chunkFile) in chunkFiles.withIndex()) {
                    checkCancelled()
                    compiler.streamChunkIntoDb(chunkFile, chunkFile.name, (idx * 80) / chunkCount, chunkCount)
                    compiler.clearChunkNodes()
                }
                val (nodeCount, edgeCount, nameCount) = compiler.counts()
                if (nodeCount == 0 || edgeCount == 0) return null
                val meta = compiler.writeTsr(
                    partFile = partFile,
                    outFile = outFile,
                    regionName = regionName,
                    sLat = sLat,
                    wLng = wLng,
                    nLat = nLat,
                    eLng = eLng,
                    now = System.currentTimeMillis(),
                    nodeCount = nodeCount,
                    edgeCount = edgeCount,
                    nameCount = nameCount
                )
                RustCoreBridge.evictRoadGraph(outFile.absolutePath)
                headerCache[fileName] = CachedHeader(outFile.lastModified(), outFile.length(), meta)
                finished = true
                return meta
            }
        } finally {
            partFile.takeIf { it.exists() }?.delete()
            if (finished) stageDir.deleteRecursively() else stageDir.deleteRecursively()
        }
    }

    private fun downloadRoadGraphInternal(
        ctx: Context,
        packId: String?,
        regionName: String,
        minLat: Double,
        minLng: Double,
        maxLat: Double,
        maxLng: Double,
        onProgress: (String, Int) -> Unit,
        onDone: (OfflineRoadRegion?, String?) -> Unit
    ) {
        val jobKey = packId ?: safeName(regionName)
        val job = DownloadJob()
        val prevCancelledJob: DownloadJob? = synchronized(activeDownloads) {
            val existing = activeDownloads[jobKey]
            if (existing != null && !existing.cancelled.get()) {
                onDone(null, "Road download already running")
                return
            }
            activeDownloads[jobKey] = job
            existing
        }

        Thread {
            val stageDir = stagingDir(ctx, jobKey)
            var activePartFile: File? = null
            var compiler: TsrCompilerBackend? = null
            var finishedCleanly = false
            var resultRegion: OfflineRoadRegion? = null
            var resultError: String? = null
            var lastProgressMs = 0L

            fun emitProgress(msg: String, pct: Int, force: Boolean = false) {
                val now = SystemClock.elapsedRealtime()
                if (!force && now - lastProgressMs < 350L) return
                lastProgressMs = now
                onProgress(msg, pct.coerceIn(0, 100))
            }

            fun checkCancelled() {
                if (job.cancelled.get()) throw CancelledSignal()
            }

            fun sleepWithCancel(delayMs: Long) {
                var remaining = delayMs
                while (remaining > 0L) {
                    checkCancelled()
                    val step = minOf(remaining, 200L)
                    try {
                        Thread.sleep(step)
                    } catch (_: InterruptedException) {
                        checkCancelled()
                    }
                    remaining -= step
                }
            }

            fun formatTransferSize(bytes: Long): String {
                val kb = (bytes / 1024L).coerceAtLeast(1L)
                return if (kb >= 1024L) "${"%.1f".format(java.util.Locale.US, bytes / (1024.0 * 1024.0))} MB" else "$kb KB"
            }

            try {
                prevCancelledJob?.workerThread?.let { prev ->
                    runCatching { prev.join(5000L) }
                }
                checkCancelled()
                if (!hasEnoughStorage(ctx, MIN_FREE_BYTES_ROADS)) {
                    resultError = "Not enough free storage to download offline roads"
                } else {
                    val sLat = minOf(minLat, maxLat)
                    val nLat = maxOf(minLat, maxLat)
                    val wLng = minOf(minLng, maxLng)
                    val eLng = maxOf(minLng, maxLng)
                    val maxSpan = maxOf(nLat - sLat, eLng - wLng)

                    // 1. Try pre-built TSR1 release asset first via shared ParallelFileDownloader
                    if (packId != null) {
                        val fileName = packFileName(packId)
                        val outFile = File(dir(ctx), fileName)
                        val partFile = File(dir(ctx), "$fileName.part")
                        activePartFile = partFile
                        val pHandle = ParallelFileDownloader.Handle()
                        job.parallelHandle = pHandle
                        try {
                            val downloadedOk = ParallelFileDownloader.downloadToFile(
                                url = prebuiltPackUrl(packId),
                                partFile = partFile,
                                label = "$regionName roads",
                                handle = pHandle
                            ) { _, _, pct, statusText, force ->
                                emitProgress(statusText, pct, force = force)
                            }
                            if (downloadedOk) {
                                checkCancelled()
                                emitProgress("Verifying $regionName roads...", 99, force = true)
                                val validated = FileInputStream(partFile).use { fis ->
                                    readTsrHeaderFromStream(fileName, partFile.length(), fis)
                                }
                                if (validated != null && validated.nodeCount > 0 && validated.edgeCount > 0) {
                                    if (!partFile.renameTo(outFile)) {
                                        partFile.copyTo(outFile, overwrite = true)
                                        partFile.delete()
                                    }
                                    val finalMeta = validated.copy(sizeBytes = outFile.length())
                                    RustCoreBridge.evictRoadGraph(outFile.absolutePath)
                                    headerCache[fileName] = CachedHeader(outFile.lastModified(), outFile.length(), finalMeta)
                                    emitProgress("Downloaded $regionName roads", 100, force = true)
                                    finishedCleanly = true
                                    resultRegion = finalMeta
                                } else {
                                    partFile.delete()
                                }
                            } else if (ParallelFileDownloader.readPartialProgress(partFile) == null) {
                                partFile.delete()
                            }
                        } catch (_: ParallelFileDownloader.CancelledException) {
                            throw CancelledSignal()
                        } catch (cs: CancelledSignal) {
                            throw cs
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            if (ParallelFileDownloader.readPartialProgress(partFile) == null) partFile.delete()
                            if (job.cancelled.get()) throw CancelledSignal()
                            // Fall back to Overpass below
                        } finally {
                            job.parallelHandle = null
                        }
                    }

                if (!finishedCleanly) {
                    val fullStreetRegex =
                        "^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|service|track|path|footway|cycleway|motorway_link|trunk_link|primary_link|secondary_link|tertiary_link|road)$"
                    val arterialRegex =
                        "^(motorway|trunk|primary|secondary|tertiary|motorway_link|trunk_link|primary_link|secondary_link|tertiary_link)$"
                    val highwayOnlyRegex =
                        "^(motorway|trunk|primary|secondary|tertiary|motorway_link|trunk_link|primary_link|secondary_link|tertiary_link)$"

                    fun buildQuery(regex: String, aLat: Double, aLng: Double, bLat: Double, bLng: Double): String = """
                        [out:json][timeout:60];
                        way["highway"~"$regex"]($aLat,$aLng,$bLat,$bLng);
                        out body;
                        >;
                        out skel qt;
                    """.trimIndent()

                    val chunks: List<ChunkSpec> = when (packId) {
                        OfflineMapManager.PACK_KURDISTAN_ID -> listOf(
                            ChunkSpec("Kurdistan highways", buildQuery(arterialRegex, sLat, wLng, nLat, eLng)),
                            ChunkSpec("Duhok & Zakho streets", buildQuery(fullStreetRegex, 36.78, 42.55, 37.22, 43.30)),
                            ChunkSpec("Akre & Shekhan streets", buildQuery(fullStreetRegex, 36.65, 43.28, 37.10, 44.08)),
                            ChunkSpec("Erbil streets", buildQuery(fullStreetRegex, 36.05, 43.88, 36.32, 44.18)),
                            ChunkSpec("Sulaymaniyah streets", buildQuery(fullStreetRegex, 35.48, 45.32, 35.65, 45.55))
                        )
                        OfflineMapManager.PACK_SOUTHERN_IRAQ_ID -> {
                            val midLat = (sLat + nLat) * 0.5
                            listOf(
                                ChunkSpec("Southern Iraq North highways", buildQuery(highwayOnlyRegex, midLat - 0.02, wLng, nLat, eLng)),
                                ChunkSpec("Southern Iraq South highways", buildQuery(highwayOnlyRegex, sLat, wLng, midLat + 0.02, eLng))
                            )
                        }
                        else -> {
                            val reg = if (maxSpan <= 1.4) fullStreetRegex else highwayOnlyRegex
                            listOf(ChunkSpec("$regionName roads", buildQuery(reg, sLat, wLng, nLat, eLng)))
                        }
                    }

                    val endpoints = listOf(
                        "https://overpass-api.de/api/interpreter",
                        "https://overpass.private.coffee/api/interpreter"
                    )

                    val activeCompiler = openTsrCompiler(::checkCancelled, ::emitProgress).also {
                        compiler = it
                    }

                    fun downloadChunkToFile(cIdx: Int, chunk: ChunkSpec, outFile: File): String? {
                        val partFile = File(stageDir, "${outFile.name}.part")
                        var lastErr = "Could not download road data"
                        val basePct = (cIdx * 80) / chunks.size

                        for ((epIdx, ep) in endpoints.withIndex()) {
                            checkCancelled()
                            emitProgress("Downloading roads (${cIdx + 1}/${chunks.size}: ${chunk.label})...", basePct, force = true)
                            partFile.delete()
                            var call: Call? = null
                            try {
                                val form = FormBody.Builder()
                                    .add("data", chunk.query)
                                    .build()
                                val req = Request.Builder()
                                    .url(ep)
                                    .post(form)
                                    .build()
                                val activeCall = overpassClient.newCall(req)
                                call = activeCall
                                job.activeCall = activeCall
                                checkCancelled()
                                activeCall.execute().use { resp ->
                                    val code = resp.code
                                    val bodyStream = resp.body?.byteStream()
                                    if (code == 200 && bodyStream != null) {
                                        var bytesWritten = 0L
                                        val buf = ByteArray(32 * 1024)
                                        BufferedInputStream(bodyStream, 32 * 1024).use { input ->
                                            BufferedOutputStream(FileOutputStream(partFile), 32 * 1024).use { output ->
                                                while (true) {
                                                    checkCancelled()
                                                    val n = input.read(buf)
                                                    if (n <= 0) break
                                                    output.write(buf, 0, n)
                                                    bytesWritten += n
                                                    emitProgress(
                                                        "Downloading roads (${cIdx + 1}/${chunks.size}: ${chunk.label} • ${formatTransferSize(bytesWritten)})",
                                                        basePct + (40 / chunks.size)
                                                    )
                                                }
                                                output.flush()
                                            }
                                        }
                                        checkCancelled()
                                        if (bytesWritten > 64L) {
                                            if (!partFile.renameTo(outFile)) {
                                                partFile.copyTo(outFile, overwrite = true)
                                                partFile.delete()
                                            }
                                            return null
                                        } else {
                                            lastErr = "Overpass returned empty response"
                                            partFile.delete()
                                        }
                                    } else {
                                        lastErr = "Overpass server HTTP $code"
                                    }
                                }
                            } catch (cs: CancelledSignal) {
                                partFile.delete()
                                throw cs
                            } catch (e: CancellationException) {
                                partFile.delete()
                                throw e
                            } catch (e: Exception) {
                                partFile.delete()
                                if (job.cancelled.get() || call?.isCanceled() == true) throw CancelledSignal()
                                lastErr = e.message ?: "Network error"
                            } finally {
                                if (job.activeCall === call) job.activeCall = null
                            }
                            if (epIdx < endpoints.lastIndex) {
                                sleepWithCancel(1500L * (epIdx + 1))
                            }
                        }
                        return lastErr
                    }

                    var fetchedAny = false
                    var lastErr = "Could not download road data"

                    for ((cIdx, chunk) in chunks.withIndex()) {
                        checkCancelled()
                        val basePct = (cIdx * 80) / chunks.size
                        val chunkFile = File(stageDir, "chunk_$cIdx.json")
                        var chunkProcessed = false

                        for (attempt in 0..1) {
                            checkCancelled()
                            if (!chunkFile.exists() || chunkFile.length() <= 128L) {
                                val dlErr = downloadChunkToFile(cIdx, chunk, chunkFile)
                                if (dlErr != null) {
                                    lastErr = dlErr
                                    break
                                }
                            }
                            try {
                                activeCompiler.streamChunkIntoDb(chunkFile, chunk.label, basePct, chunks.size)
                                activeCompiler.clearChunkNodes()
                                chunkFile.delete()
                                fetchedAny = true
                                chunkProcessed = true
                                break
                            } catch (cs: CancelledSignal) {
                                throw cs
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                chunkFile.delete()
                                activeCompiler.clearChunkNodes()
                                lastErr = e.message ?: "Malformed road chunk"
                                if (attempt == 1) break
                            }
                        }
                        if (!chunkProcessed) continue
                    }

                    checkCancelled()
                    val (nodeCount, edgeCount, nameCount) = activeCompiler.counts()

                    if (!fetchedAny || nodeCount == 0 || edgeCount == 0) {
                        resultError = if (!fetchedAny) lastErr else "No routable roads found in this area"
                    } else if (!hasEnoughStorage(ctx, maxOf(64L * 1024L * 1024L, activeCompiler.estimatedOutputBytes()))) {
                        resultError = "Not enough free storage to save offline road graph"
                    } else {
                        emitProgress("Saving offline roads ($nodeCount nodes)...", 85, force = true)
                        val fileName = if (packId != null) packFileName(packId) else "${safeName(regionName)}_${System.currentTimeMillis() % 10000}.tsr"
                        val outFile = File(dir(ctx), fileName)
                        val partFile = File(dir(ctx), "$fileName.part")
                        activePartFile = partFile
                        val now = System.currentTimeMillis()
                        val meta = activeCompiler.writeTsr(
                            partFile = partFile,
                            outFile = outFile,
                            regionName = regionName,
                            sLat = sLat,
                            wLng = wLng,
                            nLat = nLat,
                            eLng = eLng,
                            now = now,
                            nodeCount = nodeCount,
                            edgeCount = edgeCount,
                            nameCount = nameCount
                        )
                        RustCoreBridge.evictRoadGraph(outFile.absolutePath)
                        headerCache[fileName] = CachedHeader(outFile.lastModified(), outFile.length(), meta)
                        finishedCleanly = true
                        resultRegion = meta
                    }
                    }
                }
            } catch (_: CancelledSignal) {
                resultError = "Cancelled"
            } catch (_: OutOfMemoryError) {
                resultError = "Not enough memory to process road data"
            } catch (t: Throwable) {
                resultError = t.message ?: "Failed to compile offline graph"
            } finally {
                runCatching { compiler?.close() }
                if (finishedCleanly) {
                    stageDir.deleteRecursively()
                }
                if (finishedCleanly) {
                    activePartFile?.let { ParallelFileDownloader.clearPartialFiles(it) }
                    if (packId != null) {
                        ParallelFileDownloader.clearPartialFiles(File(dir(ctx), "${packFileName(packId)}.part"))
                    }
                }
                job.activeCall = null
                activeDownloads.remove(jobKey, job)
            }
            onDone(resultRegion, resultError)
        }.apply {
            job.workerThread = this
            name = "terrasync-road-dl-$jobKey"
            isDaemon = true
            start()
        }
    }

    fun routeOffline(
        ctx: Context,
        startLat: Double,
        startLng: Double,
        endLat: Double,
        endLng: Double,
        mode: TravelMode
    ): Pair<NavRoute?, String?> {
        val regions = listRegions(ctx)
        if (regions.isEmpty()) {
            return null to "No offline maps with routing downloaded (Settings → Offline Maps)"
        }
        // Prefer the smallest (most detailed) matching bounding box first
        val sortedByDetail = regions.sortedBy { it.areaDegSq() }
        val candidates = sortedByDetail.filter { it.contains(startLat, startLng) && it.contains(endLat, endLng) }
            .ifEmpty { sortedByDetail.filter { it.contains(startLat, startLng, 0.08) && it.contains(endLat, endLng, 0.08) } }
        if (candidates.isEmpty()) {
            return null to "Route outside downloaded offline map regions"
        }

        var lastFailure = "Could not compute offline route"
        for (region in candidates) {
            val tsrFile = File(dir(ctx), region.fileName)
            val nativeRes = RustCoreBridge.routeOffline(tsrFile, startLat, startLng, endLat, endLng, mode) ?: continue
            if (nativeRes.first != null) return nativeRes
            if (!nativeRes.second.isNullOrBlank()) lastFailure = nativeRes.second!!
        }
        return null to lastFailure
    }
}
