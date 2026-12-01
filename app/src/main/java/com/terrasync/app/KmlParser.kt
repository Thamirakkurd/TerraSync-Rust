package com.terrasync.app

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream

data class ParsedKml(
    val pins: List<PinItem>,
    val tracks: List<TrackItem>,
    val documentName: String = ""
)

object KmlParser {

    private const val MAX_KML_BYTES = 25 * 1024 * 1024
    private const val IN_MEMORY_THRESHOLD_BYTES = 256 * 1024

    private class BoundedPayload(
        val memBytes: ByteArray? = null,
        val tempFile: File? = null
    ) : AutoCloseable {
        fun isZip(): Boolean {
            val b = memBytes
            if (b != null) return b.size >= 2 && b[0] == 0x50.toByte() && b[1] == 0x4B.toByte()
            val f = tempFile ?: return false
            if (f.length() < 2L) return false
            return FileInputStream(f).use { fis ->
                val b0 = fis.read()
                val b1 = fis.read()
                b0 == 0x50 && b1 == 0x4B
            }
        }

        fun openStream(): InputStream {
            memBytes?.let { return ByteArrayInputStream(it) }
            val f = tempFile ?: return ByteArrayInputStream(ByteArray(0))
            return BufferedInputStream(FileInputStream(f), 32 * 1024)
        }

        override fun close() {
            tempFile?.let { runCatching { it.delete() } }
        }
    }

    private fun readBoundedPayload(input: InputStream, maxBytes: Int = MAX_KML_BYTES): BoundedPayload? {
        val memOut = ByteArrayOutputStream(minOf(32 * 1024, maxBytes))
        var tmpFile: File? = null
        var fileOut: BufferedOutputStream? = null
        val buf = ByteArray(16 * 1024)
        var total = 0
        try {
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (n == 0) continue
                total += n
                if (total > maxBytes) {
                    fileOut?.close()
                    tmpFile?.delete()
                    return null
                }
                if (fileOut == null) {
                    if (memOut.size() + n <= IN_MEMORY_THRESHOLD_BYTES) {
                        memOut.write(buf, 0, n)
                    } else {
                        tmpFile = File.createTempFile("ts_kml_", ".tmp")
                        fileOut = BufferedOutputStream(FileOutputStream(tmpFile), 32 * 1024)
                        val existing = memOut.toByteArray()
                        if (existing.isNotEmpty()) fileOut.write(existing)
                        fileOut.write(buf, 0, n)
                    }
                } else {
                    fileOut.write(buf, 0, n)
                }
            }
            fileOut?.flush()
            fileOut?.close()
            fileOut = null
            return if (tmpFile != null) {
                BoundedPayload(tempFile = tmpFile)
            } else {
                BoundedPayload(memBytes = memOut.toByteArray())
            }
        } catch (t: Throwable) {
            runCatching { fileOut?.close() }
            tmpFile?.delete()
            throw t
        }
    }

    /** Reads a KML or KMZ file. The Rust core does the parsing (it also repairs stray "&", control characters and a BOM). */
    fun parse(inputStream: InputStream, layerId: String): ParsedKml {
        val empty = ParsedKml(emptyList(), emptyList(), "")
        val initialPayload = readBoundedPayload(inputStream) ?: return empty
        return initialPayload.use { src ->
            val xmlPayload: BoundedPayload = if (src.isZip()) {
                val extracted = extractKmlFromKmz(src) ?: return@use empty
                src.close() // release zip container before parsing XML
                extracted
            } else {
                src
            }
            xmlPayload.use { kml -> RustCoreBridge.parseKml(kml.memBytes, kml.tempFile, layerId) ?: empty }
        }
    }

    private fun extractKmlFromKmz(zipPayload: BoundedPayload): BoundedPayload? {
        var fallbackKml: BoundedPayload? = null
        zipPayload.openStream().use { rawStream ->
            ZipInputStream(rawStream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.lowercase(Locale.ROOT).endsWith(".kml")) {
                        val base = entry.name.substringAfterLast('/').lowercase(Locale.ROOT)
                        val data = readBoundedPayload(zis)
                        if (data != null) {
                            if (base == "doc.kml") {
                                fallbackKml?.close()
                                return data
                            }
                            if (fallbackKml == null) {
                                fallbackKml = data
                            } else {
                                data.close()
                            }
                        }
                    }
                    entry = zis.nextEntry
                }
            }
        }
        return fallbackKml
    }
}
