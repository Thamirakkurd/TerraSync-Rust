package com.terrasync.app

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object VtmMapDownloader {
    const val IRAQ_MAP_URL = "https://download.mapsforge.org/maps/v5/asia/iraq.map"
    const val IRAQ_MAP_NAME = "iraq.map"

    private val downloading = AtomicBoolean(false)

    fun mapsDir(ctx: Context): File = File(ctx.filesDir, "vtm_maps").apply { mkdirs() }

    fun iraqMapFile(ctx: Context): File = File(mapsDir(ctx), IRAQ_MAP_NAME)

    fun isIraqMapInstalled(ctx: Context): Boolean {
        val f = iraqMapFile(ctx)
        return f.isFile && f.length() > 1_000_000L
    }

    fun installedSizeMb(ctx: Context): Double {
        val f = iraqMapFile(ctx)
        return if (f.isFile) f.length() / (1024.0 * 1024.0) else 0.0
    }

    fun deleteIraqMap(ctx: Context): Boolean = iraqMapFile(ctx).delete()

    fun downloadIraqMap(
        ctx: Context,
        onProgress: (pct: Int, mbDone: Double, mbTotal: Double) -> Unit,
        onDone: (Result<File>) -> Unit
    ) {
        if (!downloading.compareAndSet(false, true)) {
            onDone(Result.failure(IllegalStateException("Download already in progress")))
            return
        }
        Thread({
            val dest = iraqMapFile(ctx)
            val tmp = File(mapsDir(ctx), "$IRAQ_MAP_NAME.tmp")
            try {
                val client = OkHttpClient.Builder()
                    .connectTimeout(20, TimeUnit.SECONDS)
                    .readTimeout(60, TimeUnit.SECONDS)
                    .followRedirects(true)
                    .build()
                val req = Request.Builder()
                    .url(IRAQ_MAP_URL)
                    .header("User-Agent", RoutingEngine.userAgent.ifBlank { "TerraSync/3.24 (Android)" })
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val body = resp.body ?: error("Empty response")
                    val total = body.contentLength().coerceAtLeast(1L)
                    var readTotal = 0L
                    var lastPct = -1
                    body.byteStream().use { input ->
                        FileOutputStream(tmp).use { output ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                                readTotal += n
                                val pct = ((readTotal * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    val doneMb = readTotal / (1024.0 * 1024.0)
                                    val totMb = total / (1024.0 * 1024.0)
                                    AppExecutors.postMain { onProgress(pct, doneMb, totMb) }
                                }
                            }
                            output.fd.sync()
                        }
                    }
                }
                if (dest.exists()) dest.delete()
                if (!tmp.renameTo(dest)) error("Failed to finalize iraq.map")
                AppExecutors.postMain { onDone(Result.success(dest)) }
            } catch (t: Throwable) {
                tmp.delete()
                AppExecutors.postMain { onDone(Result.failure(t)) }
            } finally {
                downloading.set(false)
            }
        }, "VtmMapDownloader").start()
    }
}
