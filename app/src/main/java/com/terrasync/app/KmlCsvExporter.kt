package com.terrasync.app

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object KmlCsvExporter {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val UNSAFE_FILE_REGEX = Regex("[^a-zA-Z0-9._-]")

    private fun safeFileName(name: String): String {
        return name.replace(UNSAFE_FILE_REGEX, "_").take(40).ifBlank { "TerraSync_Layer" }
    }

    private fun cleanupOldExports(dir: File) {
        val cutoff = System.currentTimeMillis() - 24L * 3600L * 1000L
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.lastModified() < cutoff) runCatching { f.delete() }
        }
    }

    /** Builds the KML text with the Rust core. Throws when the engine could not build it. */
    internal fun buildKmlXml(
        exportTitle: String,
        pinsCopy: List<PinItem>,
        tracksCopy: List<TrackItem>
    ): String = RustCoreBridge.buildKmlXml(exportTitle, pinsCopy, tracksCopy)
        ?: throw IllegalStateException("KML could not be built")

    fun exportAndShareKml(
        ctx: Context,
        layer: LayerItem,
        pins: List<PinItem>,
        tracks: List<TrackItem>,
        filterSuffix: String = "",
        extraShareText: String? = null
    ) {
        val appCtx = ctx.applicationContext
        val pinsCopy = pins.toList()
        val tracksCopy = tracks.toList()
        if (pinsCopy.size >= 500) {
            AppToast.show(ctx, "Preparing KML export...")
        }
        RoutingEngine.ioExecutor.execute {
            val result = runCatching {
                val dir = File(appCtx.cacheDir, "exports").apply { mkdirs() }
                cleanupOldExports(dir)
                val suffixClean = filterSuffix.trim()
                val exportTitle = if (suffixClean.isNotBlank()) "${layer.name} ($suffixClean)" else layer.name
                val baseName = if (suffixClean.isNotBlank()) {
                    "${safeFileName(layer.name)}_${safeFileName(suffixClean)}"
                } else {
                    safeFileName(layer.name)
                }
                val file = File(dir, "$baseName.kml")
                check(RustCoreBridge.exportKmlToFile(file, exportTitle, pinsCopy, tracksCopy)) { "KML export failed" }
                file to "Export KML: $exportTitle"
            }
            mainHandler.post {
                val act = ctx as? android.app.Activity
                if (act != null && (act.isFinishing || act.isDestroyed)) return@post
                result.onSuccess { (file, title) ->
                    shareFile(ctx, file, "application/vnd.google-earth.kml+xml", title, extraShareText)
                }.onFailure {
                    AppToast.show(appCtx, "Failed to export KML file")
                }
            }
        }
    }

    fun exportAndShareCsv(ctx: Context, layer: LayerItem, pins: List<PinItem>) {
        val appCtx = ctx.applicationContext
        val pinsCopy = pins.toList()
        if (pinsCopy.size >= 500) {
            AppToast.show(ctx, "Preparing CSV export...")
        }
        RoutingEngine.batchIoExecutor.execute {
            val result = runCatching {
                val dir = File(appCtx.cacheDir, "exports").apply { mkdirs() }
                cleanupOldExports(dir)
                val file = File(dir, "${safeFileName(layer.name)}.csv")
                check(RustCoreBridge.exportCsvToFile(file, pinsCopy)) { "CSV export failed" }
                file
            }
            mainHandler.post {
                val act = ctx as? android.app.Activity
                if (act != null && (act.isFinishing || act.isDestroyed)) return@post
                result.onSuccess { file ->
                    shareFile(ctx, file, "text/csv", "Export CSV: ${layer.name}", null)
                }.onFailure {
                    AppToast.show(appCtx, "Failed to export CSV file")
                }
            }
        }
    }

    fun exportBackupAllLocalFoldersZip(
        ctx: Context,
        localLayers: List<LayerItem>,
        allPins: List<PinItem>,
        allTracks: List<TrackItem>
    ) {
        if (localLayers.isEmpty()) {
            AppToast.show(ctx, AppStrings.noLocalFoldersBackup(ctx))
            return
        }
        val appCtx = ctx.applicationContext
        val layersSnap = localLayers.toList()
        val pinsSnap = allPins.toList()
        val tracksSnap = allTracks.toList()
        AppToast.show(ctx, AppStrings.preparingBackup(ctx))

        RoutingEngine.batchIoExecutor.execute {
            val pinsByLayer = pinsSnap.groupBy { it.layerId }
            val tracksByLayer = tracksSnap.groupBy { it.layerId }
            val result = runCatching {
                val dir = File(appCtx.cacheDir, "exports").apply { mkdirs() }
                cleanupOldExports(dir)
                val stamp = TimeFormatters.fileStamp(System.currentTimeMillis())
                val zipFile = File(dir, "TerraSync_Local_Backup_$stamp.zip")
                ZipOutputStream(zipFile.outputStream().buffered()).use { zos ->
                    layersSnap.forEachIndexed { idx, layer ->
                        val entryName = "%02d_%s.kml".format(Locale.US, idx + 1, safeFileName(layer.name))
                        val kmlXml = buildKmlXml(
                            exportTitle = layer.name,
                            pinsCopy = pinsByLayer[layer.id].orEmpty(),
                            tracksCopy = tracksByLayer[layer.id].orEmpty()
                        )
                        zos.putNextEntry(ZipEntry(entryName))
                        zos.write(kmlXml.toByteArray(Charsets.UTF_8))
                        zos.closeEntry()
                    }
                }
                zipFile
            }
            mainHandler.post {
                val act = ctx as? android.app.Activity
                if (act != null && (act.isFinishing || act.isDestroyed)) return@post
                result.onSuccess { file ->
                    shareFile(
                        ctx,
                        file,
                        "application/zip",
                        "TerraSync Local Backup (${layersSnap.size} folders)",
                        null
                    )
                }.onFailure {
                    AppToast.show(appCtx, "Failed to create local backup")
                }
            }
        }
    }

    /** One KML export: the file is named from [name]; empty entries are skipped. */
    data class KmlEntry(val name: String, val pins: List<PinItem>, val tracks: List<TrackItem> = emptyList())

    private val UNSAFE_UNICODE_NAME = Regex("""[^\w؀-ۿ-]+""")

    /**
     * Writes one .kml per entry into cache/exports (call off the main thread).
     * Returns the written files in order; throws if any file could not be built.
     */
    fun writeKmlFiles(ctx: Context, entries: List<KmlEntry>): List<File> {
        val dir = File(ctx.applicationContext.cacheDir, "exports").apply { mkdirs() }
        cleanupOldExports(dir)
        val used = HashSet<String>()
        val out = ArrayList<File>(entries.size)
        for (e in entries) {
            if (e.pins.isEmpty() && e.tracks.isEmpty()) continue
            val safe = e.name.replace(UNSAFE_UNICODE_NAME, "_").trim('_').take(60).ifBlank { "TerraSync" }
            val count = if (e.pins.isNotEmpty()) "_${e.pins.size}pins" else ""
            var fileName = "$safe$count.kml"
            var n = 2
            while (!used.add(fileName.lowercase(Locale.ROOT))) fileName = "$safe${count}_${n++}.kml"
            val file = File(dir, fileName)
            file.writeText(buildKmlXml(e.name, e.pins, e.tracks), Charsets.UTF_8)
            out.add(file)
        }
        return out
    }

    /** Shares one file with ACTION_SEND, or several together with ACTION_SEND_MULTIPLE. */
    fun shareKmlFiles(ctx: Context, files: List<File>, title: String, extraText: String? = null) {
        if (files.isEmpty()) return
        if (files.size == 1) {
            shareFile(ctx, files[0], KML_MIME, title, extraText)
            return
        }
        val uris = ArrayList<android.net.Uri>(files.size)
        for (f in files) uris.add(FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f))
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = KML_MIME
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            if (!extraText.isNullOrBlank()) putExtra(Intent.EXTRA_TEXT, extraText)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, title).apply {
            if (ctx !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { ctx.startActivity(chooser) }.onFailure {
            AppToast.show(ctx, "No app available to share file")
        }
    }

    private const val KML_MIME = "application/vnd.google-earth.kml+xml"

    private fun shareFile(ctx: Context, file: File, mime: String, title: String, extraText: String? = null) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            if (!extraText.isNullOrBlank()) {
                putExtra(Intent.EXTRA_TEXT, extraText)
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, title).apply {
            if (ctx !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            ctx.startActivity(chooser)
        }.onFailure {
            AppToast.show(ctx, "No app available to share file")
        }
    }
}
