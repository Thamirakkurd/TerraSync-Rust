package com.terrasync.app

import android.location.Location
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID

object RustCoreBridge {

    private val loaded: Boolean = try {
        System.loadLibrary("terrasync_core")
        nativePing() == 1
    } catch (_: Throwable) {
        false
    }

    fun isAvailable(): Boolean = loaded

    fun activeModulesSummary(): String =
        "KML/CSV, TSR1/Nav, MVT Pins+Tracks & Kurdish, PMTiles v3, Contours, Search, Clusters, Lasso, Reports, Audit"

    @JvmStatic private external fun nativePing(): Int
    @JvmStatic private external fun nativeDecodePolyline6(encoded: String): ByteArray?
    @JvmStatic private external fun nativeLoadNavRoute(routeId: Long, coordsLngLat: DoubleArray): Boolean
    @JvmStatic private external fun nativeTrackNavRoute(routeId: Long, expectedLen: Int, lat: Double, lng: Double, lastSegIdx: Int): ByteArray?
    @JvmStatic private external fun nativeExportCsvFile(payload: ByteArray, outPath: String): Boolean
    @JvmStatic private external fun nativeDecodeTerrariumGrid(pixels: IntArray, w: Int, h: Int, n: Int): FloatArray?
    @JvmStatic private external fun nativeBuildContoursGeoJsonBatch(payload: ByteArray): ByteArray?
    @JvmStatic private external fun nativeCountOutsideWorkingHours(payload: ByteArray): Int
    @JvmStatic private external fun nativeParseKmlBytes(data: ByteArray): ByteArray?
    @JvmStatic private external fun nativeParseKmlFile(path: String): ByteArray?
    @JvmStatic private external fun nativeBuildKmlBytes(payload: ByteArray): ByteArray?
    @JvmStatic private external fun nativeExportKmlFile(payload: ByteArray, outPath: String): Boolean
    @JvmStatic private external fun nativeRouteOffline(
        tsrPath: String, lastModified: Long, fileSize: Long,
        startLat: Double, startLng: Double, endLat: Double, endLng: Double, modeCode: Int
    ): ByteArray?
    @JvmStatic private external fun nativeEvictRoadGraph(tsrPath: String)
    @JvmStatic private external fun nativePatchMvtKurdish(rawMvt: ByteArray): ByteArray?
    @JvmStatic private external fun nativeGunzipAndPatchMvt(rawOrGz: ByteArray): ByteArray?
    @JvmStatic private external fun nativeWarmPmTiles(path: String, lastModified: Long, fileSize: Long): Boolean
    @JvmStatic private external fun nativeLookupPmTile(path: String, lastModified: Long, fileSize: Long, tileId: Long): ByteArray?
    @JvmStatic private external fun nativeLookupAndPatchPmTile(
        path: String, lastModified: Long, fileSize: Long, tileId: Long, tileIsGzipped: Boolean
    ): ByteArray?
    @JvmStatic private external fun nativeEvictPmTiles(path: String)
    @JvmStatic private external fun nativeExtractContours(
        elev: FloatArray, z: Int, x: Int, y: Int, n: Int, step: Int, majorStep: Int
    ): ByteArray?
    @JvmStatic private external fun nativeQuerySearchIndex(version: Long, expectedLen: Int, queryPayload: ByteArray): ByteArray?
    @JvmStatic private external fun nativeFindNearestPin(version: Long, expectedLen: Int, queryPayload: ByteArray): ByteArray?
    @JvmStatic private external fun nativeCountVisibleStatuses(version: Long, expectedLen: Int, filterPayload: ByteArray): ByteArray?
    @JvmStatic private external fun nativeLoadGeoPins(version: Long, payload: ByteArray): Boolean
    @JvmStatic private external fun nativeBuildPinsOverviewGeoJson(version: Long, expectedLen: Int, filterPayload: ByteArray, maxPins: Int): ByteArray?
    @JvmStatic private external fun nativeBuildPinsGeoJsonAll(version: Long, expectedLen: Int, filterPayload: ByteArray): ByteArray?
    @JvmStatic private external fun nativeIsGeoPinsSynced(version: Long, expectedLen: Int): Boolean
    @JvmStatic private external fun nativeSetMvtPinsFilter(payload: ByteArray): Boolean
    @JvmStatic private external fun nativeRenderPinsMvtTile(z: Int, x: Int, y: Int): ByteArray?
    @JvmStatic private external fun nativeLoadGeoTracks(version: Long, payload: ByteArray): Boolean
    @JvmStatic private external fun nativeIsGeoTracksSynced(version: Long, expectedLen: Int): Boolean
    @JvmStatic private external fun nativeClearGeoTracks()
    @JvmStatic private external fun nativeFilterDirtyMvtTiles(version: Long, packedTiles: LongArray): LongArray?
    @JvmStatic private external fun nativeComputeResidentBounds(version: Long, pinsLen: Int, tracksLen: Int, layerId: String): ByteArray?
    @JvmStatic private external fun nativePatchGeoPins(oldVersion: Long, newVersion: Long, expectedLen: Int, payload: ByteArray): Boolean
    @JvmStatic private external fun nativeClearGeoPins()
    @JvmStatic private external fun nativeFilterPinsInPolygon(version: Long, expectedLen: Int, payload: ByteArray): ByteArray?
    @JvmStatic private external fun nativeAnalyzeSameCoordClusters(payload: ByteArray): ByteArray?
    @JvmStatic private external fun nativeSortAndScorePins(payload: ByteArray): ByteArray?
    @JvmStatic private external fun nativeFindExactStackedPins(version: Long, expectedLen: Int, payload: ByteArray): ByteArray?
    @JvmStatic private external fun nativeDeduplicatePins(payload: ByteArray): ByteArray?
    @JvmStatic private external fun nativeFindDuplicateExtraIds(payload: ByteArray): ByteArray?
    @JvmStatic private external fun nativeBuildDailyReport(payload: ByteArray): ByteArray?

    fun parseKml(memBytes: ByteArray?, tempFile: File?, layerId: String): ParsedKml? {
        if (!loaded) return null
        val encoded = runCatching {
            when {
                memBytes != null -> nativeParseKmlBytes(memBytes)
                tempFile != null -> nativeParseKmlFile(tempFile.absolutePath)
                else -> null
            }
        }.getOrNull() ?: return null
        return runCatching { decodeParsedKml(encoded, layerId) }.getOrNull()
    }

    fun buildKmlXml(exportTitle: String, pins: List<PinItem>, tracks: List<TrackItem>): String? {
        if (!loaded) return null
        val payload = runCatching { encodeKmlExportPayload(exportTitle, pins, tracks) }.getOrNull() ?: return null
        val xmlBytes = runCatching { nativeBuildKmlBytes(payload) }.getOrNull() ?: return null
        return String(xmlBytes, Charsets.UTF_8)
    }

    fun exportKmlToFile(outFile: File, exportTitle: String, pins: List<PinItem>, tracks: List<TrackItem>): Boolean {
        if (!loaded) return false
        val payload = runCatching { encodeKmlExportPayload(exportTitle, pins, tracks) }.getOrNull() ?: return false
        return runCatching { nativeExportKmlFile(payload, outFile.absolutePath) }.getOrDefault(false)
    }

    fun routeOffline(
        tsrFile: File, startLat: Double, startLng: Double, endLat: Double, endLng: Double, mode: TravelMode
    ): Pair<NavRoute?, String?>? {
        if (!loaded || !tsrFile.exists()) return null
        val modeCode = when (mode) {
            TravelMode.CAR -> 0
            TravelMode.BICYCLE -> 1
            TravelMode.WALKING -> 2
        }
        val encoded = runCatching {
            nativeRouteOffline(tsrFile.absolutePath, tsrFile.lastModified(), tsrFile.length(), startLat, startLng, endLat, endLng, modeCode)
        }.getOrNull() ?: return null
        return runCatching { decodeRouteResult(encoded, mode) }.getOrNull()
    }

    fun evictRoadGraph(tsrPath: String) {
        if (!loaded) return
        runCatching { nativeEvictRoadGraph(tsrPath) }
    }

    fun patchMvtKurdish(rawMvt: ByteArray): ByteArray? =
        if (!loaded) null else runCatching { nativePatchMvtKurdish(rawMvt) }.getOrNull()

    fun gunzipAndPatchMvt(rawOrGz: ByteArray): ByteArray? =
        if (!loaded) null else runCatching { nativeGunzipAndPatchMvt(rawOrGz) }.getOrNull()

    fun warmPmTilesArchive(file: File, lastModified: Long = file.lastModified(), fileSize: Long = file.length()): Boolean =
        if (!loaded || !file.exists()) false else runCatching {
            nativeWarmPmTiles(file.absolutePath, lastModified, fileSize)
        }.getOrDefault(false)

    fun lookupPmTile(file: File, tileId: Long, lastModified: Long = file.lastModified(), fileSize: Long = file.length()): ByteArray? =
        if (!loaded) null else runCatching {
            nativeLookupPmTile(file.absolutePath, lastModified, fileSize, tileId)
        }.getOrNull()

    fun lookupAndPatchPmTile(file: File, tileId: Long, tileIsGzipped: Boolean, lastModified: Long = file.lastModified(), fileSize: Long = file.length()): ByteArray? =
        if (!loaded) null else runCatching {
            nativeLookupAndPatchPmTile(file.absolutePath, lastModified, fileSize, tileId, tileIsGzipped)
        }.getOrNull()

    fun evictPmTilesArchive(path: String) {
        if (!loaded) return
        runCatching { nativeEvictPmTiles(path) }
    }

    fun extractContourLines(
        elev: FloatArray, z: Int, x: Int, y: Int, n: Int, step: Int, majorStep: Int
    ): List<Triple<Boolean, Int, List<Pair<Double, Double>>>>? {
        if (!loaded) return null
        val payload = runCatching { nativeExtractContours(elev, z, x, y, n, step, majorStep) }.getOrNull() ?: return null
        return runCatching {
            val buf = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
            val lineCount = buf.int.coerceAtLeast(0)
            val out = ArrayList<Triple<Boolean, Int, List<Pair<Double, Double>>>>(lineCount)
            repeat(lineCount) {
                val isMajor = buf.get().toInt() != 0
                val level = buf.int
                val ptCount = buf.int.coerceAtLeast(0)
                val pts = ArrayList<Pair<Double, Double>>(ptCount)
                repeat(ptCount) {
                    val lng = buf.double
                    val lat = buf.double
                    pts.add(lat to lng)
                }
                if (pts.size >= 2) out.add(Triple(isMajor, level, pts))
            }
            out
        }.getOrNull()
    }
            
true
        
    fun findExactStackedPins(
        version: Long,
        pins: List<PinItem>,
        targetPin: PinItem,
        hiddenLayerIds: Set<String>,
        visibleStatuses: Set<String>,
        sentIds: Set<String>,
        cellSize: Double = STACKED_CELL_SIZE
    ): List<PinItem>? {
        if (!loaded) return null
        return runCatching {
            val out = java.io.ByteArrayOutputStream(128 + hiddenLayerIds.size * 24 + sentIds.size * 24)
            val nb = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            fun putInt(v: Int) { nb.clear(); nb.putInt(v); out.write(nb.array(), 0, 4) }
            fun putDouble(v: Double) { nb.clear(); nb.putDouble(v); out.write(nb.array(), 0, 8) }
            fun putStr(s: String) { val b = s.toByteArray(Charsets.UTF_8); putInt(b.size); if (b.isNotEmpty()) out.write(b) }
            putStr(targetPin.id)
            putDouble(targetPin.lat)
            putDouble(targetPin.lng)
            putDouble(cellSize)
            var mask = 0
            if (PinStatus.DONE.key in visibleStatuses) mask = mask or 1
            if (PinStatus.ISSUE.key in visibleStatuses) mask = mask or 2
            if (PinStatus.PENDING.key in visibleStatuses) mask = mask or 4
            out.write(mask)
            putInt(hiddenLayerIds.size)
            for (id in hiddenLayerIds) putStr(id)
            putInt(sentIds.size)
            for (id in sentIds) putStr(id)
            val res = nativeFindExactStackedPins(version, pins.size, out.toByteArray()) ?: return@runCatching null
            val bb = ByteBuffer.wrap(res).order(ByteOrder.LITTLE_ENDIAN)
            val cnt = bb.int.coerceAtLeast(0)
            if (cnt == 0) return@runCatching listOf(targetPin)
            val stack = ArrayList<PinItem>(cnt)
            repeat(cnt) { pins.getOrNull(bb.int)?.let { stack.add(it) } }
            if (stack.isEmpty()) listOf(targetPin) else stack
        }.getOrNull()
    }

    fun patchGeoPins(
        oldVersion: Long,
        newVersion: Long,
        expectedLen: Int,
        updatedPins: List<PinItem>
    ): Boolean {
        if (!loaded || updatedPins.isEmpty()) return false
        return runCatching {
            val out = java.io.ByteArrayOutputStream((updatedPins.size * 72 + 16).coerceAtMost(2 * 1024 * 1024))
            val nb = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            fun putInt(v: Int) { nb.clear(); nb.putInt(v); out.write(nb.array(), 0, 4) }
            fun putDouble(v: Double) { nb.clear(); nb.putDouble(v); out.write(nb.array(), 0, 8) }
            fun putStr(s: String) { val b = s.toByteArray(Charsets.UTF_8); putInt(b.size); if (b.isNotEmpty()) out.write(b) }
            putInt(updatedPins.size)
            for (p in updatedPins) {
                putStr(p.id)
                putStr(p.layerId)
                putStr(p.name)
                val code = when (PinStatus.fromRaw(p.status)) {
                    PinStatus.DONE -> 0
                    PinStatus.ISSUE -> 1
                    PinStatus.PENDING -> 2
                }
                out.write(code)
                putDouble(p.lng)
                putDouble(p.lat)
            }
            out.write(byteArrayOf('W'.code.toByte(), '1'.code.toByte(), '2'.code.toByte(), 'S'.code.toByte()))
            for (p in updatedPins) {
                putStr(p.description)
                putStr(p.issueReason)
            }
            nativePatchGeoPins(oldVersion, newVersion, expectedLen, out.toByteArray())
        }.getOrDefault(false)
    }

    data class BulkTapAnomaly(
        val kind: Int,
        val operator: String,
        val pinCount: Int,
        val distanceMeters: Double,
        val durationSeconds: Int,
        val samplePinIndex: Int
    )

    data class TeamPaceRow(
        val operator: String,
        val doneCount: Int,
        val issueCount: Int,
        val pinsPerHour: Double,
        val idleMinutes: Int,
        val isStalled: Boolean,
        val isHighIssue: Boolean
    )

    data class ShiftPaceSummary(
        val folderPinsPerHour: Double,
        val estRemainingMinutes: Int,
        val teams: List<TeamPaceRow>
    )

    fun detectBulkTapAnomalies(events: List<Triple<Int, PinItem, Long>>): List<BulkTapAnomaly>? {
        if (!isAvailable()) return null
        return runCatching {
            val baos = java.io.ByteArrayOutputStream(4 + events.size * 48)
            fun putI32(v: Int) {
                baos.write(v and 0xFF); baos.write((v ushr 8) and 0xFF)
                baos.write((v ushr 16) and 0xFF); baos.write((v ushr 24) and 0xFF)
            }
            fun putI64(v: Long) {
                for (s in 0 until 8) baos.write(((v ushr (s * 8)) and 0xFFL).toInt())
            }
            fun putF64(v: Double) = putI64(java.lang.Double.doubleToRawLongBits(v))
            fun putStr(s: String) {
                val b = s.toByteArray(Charsets.UTF_8)
                putI32(b.size); baos.write(b)
            }
            putI32(events.size)
            for ((idx, pin, ts) in events) {
                putI32(idx)
                putF64(pin.lat)
                putF64(pin.lng)
                putStr(pin.editedBy.ifBlank { "Unknown" })
                putI64(ts)
            }
            val raw = nativeDetectBulkTapAnomalies(baos.toByteArray()) ?: return@runCatching null
            val out = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            val cnt = out.int
            val list = ArrayList<BulkTapAnomaly>(cnt)
            for (i in 0 until cnt) {
                val kind = out.get().toInt() and 0xFF
                val slen = out.int
                val sbytes = ByteArray(slen)
                out.get(sbytes)
                val op = String(sbytes, Charsets.UTF_8)
                val pcnt = out.int
                val dist = out.double
                val dur = out.int
                val sampleIdx = out.int
                list.add(BulkTapAnomaly(kind, op, pcnt, dist, dur, sampleIdx))
            }
            list
        }.getOrNull()
    }

    fun computeShiftPace(
        nowMs: Long,
        totalPending: Int,
        events: List<Triple<Int, String, Long>>
    ): ShiftPaceSummary? {
        if (!isAvailable()) return null
        return runCatching {
            val baos = java.io.ByteArrayOutputStream(16 + events.size * 32)
            fun putI32(v: Int) {
                baos.write(v and 0xFF); baos.write((v ushr 8) and 0xFF)
                baos.write((v ushr 16) and 0xFF); baos.write((v ushr 24) and 0xFF)
            }
            fun putI64(v: Long) {
                for (s in 0 until 8) baos.write(((v ushr (s * 8)) and 0xFFL).toInt())
            }
            fun putStr(s: String) {
                val b = s.toByteArray(Charsets.UTF_8)
                putI32(b.size); baos.write(b)
            }
            putI64(nowMs)
            putI32(totalPending)
            putI32(events.size)
            for ((st, op, ts) in events) {
                baos.write(st and 0xFF)
                putStr(op)
                putI64(ts)
            }
            val raw = nativeComputeShiftPace(baos.toByteArray()) ?: return@runCatching null
            val out = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            val folderPph = out.double
            val estRem = out.int
            val cnt = out.int
            val rows = ArrayList<TeamPaceRow>(cnt)
            for (i in 0 until cnt) {
                val slen = out.int
                val sbytes = ByteArray(slen)
                out.get(sbytes)
                val op = String(sbytes, Charsets.UTF_8)
                val done = out.int
                val issue = out.int
                val pph = out.double
                val idle = out.int
                val flags = out.get().toInt() and 0xFF
                rows.add(
                    TeamPaceRow(
                        operator = op,
                        doneCount = done,
                        issueCount = issue,
                        pinsPerHour = pph,
                        idleMinutes = idle,
                        isStalled = (flags and 1) != 0,
                        isHighIssue = (flags and 2) != 0
                    )
                )
            }
            ShiftPaceSummary(folderPph, estRem, rows)
        }.getOrNull()
    }

    fun optimizeRouteOrder(
        startLat: Double,
        startLng: Double,
        pins: List<PinItem>
    ): Pair<List<PinItem>, Double>? {
        if (!isAvailable() || pins.isEmpty()) return null
        return runCatching {
            val bb = ByteBuffer.allocate(20 + pins.size * 16).order(ByteOrder.LITTLE_ENDIAN)
            bb.putDouble(startLat)
            bb.putDouble(startLng)
            bb.putInt(pins.size)
            for (p in pins) {
                bb.putDouble(p.lat)
                bb.putDouble(p.lng)
            }
            val raw = nativeOptimizeRouteOrder(bb.array()) ?: return@runCatching null
            val out = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            val totalMeters = out.double
            val count = out.int
            val ordered = ArrayList<PinItem>(count)
            for (i in 0 until count) {
                val idx = out.int
                if (idx in pins.indices) ordered.add(pins[idx])
            }
            ordered to totalMeters
        }.getOrNull()
    }

    fun splitPinsIntoTeams(pins: List<PinItem>, teamCount: Int): IntArray? {
        if (!isAvailable() || pins.isEmpty() || teamCount < 1) return null
        return runCatching {
            val bb = ByteBuffer.allocate(8 + pins.size * 16).order(ByteOrder.LITTLE_ENDIAN)
            bb.putInt(teamCount)
            bb.putInt(pins.size)
            for (p in pins) {
                bb.putDouble(p.lat)
                bb.putDouble(p.lng)
            }
            val raw = nativeSplitPinsIntoTeams(bb.array()) ?: return@runCatching null
            val out = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            val count = out.int
            val res = IntArray(count)
            for (i in 0 until count) res[i] = out.int
            res
        }.getOrNull()
    }
}
