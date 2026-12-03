package com.terrasync.app

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Selective, non-forced in-app updater.
 *
 * Fetches `docs/update.json` at most once every [CHECK_INTERVAL_MS] and only prompts
 * when `versionCode > BuildConfig.VERSION_CODE`, `apkUrl` is non-blank, and the user
 * has not dismissed that version with "Later".
 */
object AppUpdateChecker {
    private const val UPDATE_JSON_URL =
        "https://raw.githubusercontent.com/Thamirakkurd/TerraSync-Rust/main/docs/update.json"
    private const val PREFS_NAME = "terrasync_prefs_v2"
    private const val KEY_LAST_CHECK_MS = "app_update_last_check_ms"
    private const val KEY_DISMISSED_CODE = "app_update_dismissed_version_code"
    private const val CHECK_INTERVAL_MS = 6L * 3600_000L

    private val checkInFlight = AtomicBoolean(false)

    fun checkForUpdate(
        activity: AppCompatActivity,
        themedDialogBuilder: (String) -> AlertDialog.Builder,
        showThemedDialog: (AlertDialog, Boolean) -> AlertDialog,
        isActivityAlive: () -> Boolean
    ) {
        val appCtx = activity.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastCheck = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
        if (now - lastCheck < CHECK_INTERVAL_MS) return
        if (!checkInFlight.compareAndSet(false, true)) return

        AppExecutors.batchIoExecutor.execute {
            try {
                prefs.edit().putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis()).apply()
                val conn = (URL(UPDATE_JSON_URL).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8_000
                    readTimeout = 8_000
                    instanceFollowRedirects = true
                    requestMethod = "GET"
                }
                val body = try {
                    if (conn.responseCode != HttpURLConnection.HTTP_OK) return@execute
                    conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                } finally {
                    conn.disconnect()
                }
                val json = JSONObject(body)
                val remoteCode = json.optInt("versionCode", 0)
                val versionName = json.optString("versionName", "").trim()
                val apkUrl = json.optString("apkUrl", "").trim()
                val notes = json.optString("notes", "").trim()

                if (remoteCode <= BuildConfig.VERSION_CODE || apkUrl.isBlank()) return@execute
                val dismissedCode = prefs.getInt(KEY_DISMISSED_CODE, 0)
                if (remoteCode == dismissedCode) return@execute

                AppExecutors.postMain {
                    if (!isActivityAlive()) return@postMain
                    val msg = buildString {
                        if (versionName.isNotEmpty()) {
                            append(AppStrings.appUpdateVersionLabel(activity, versionName))
                        }
                        if (notes.isNotEmpty()) {
                            if (isNotEmpty()) append("\n\n")
                            append(notes)
                        }
                    }
                    val builder = themedDialogBuilder(AppStrings.appUpdateAvailableTitle(activity))
                    if (msg.isNotEmpty()) builder.setMessage(msg)
                    builder.setPositiveButton(AppStrings.updateNowBtn(activity)) { _, _ ->
                        downloadAndInstallApk(
                            activity = activity,
                            apkUrl = apkUrl,
                            themedDialogBuilder = themedDialogBuilder,
                            showThemedDialog = showThemedDialog,
                            isActivityAlive = isActivityAlive
                        )
                    }
                    builder.setNegativeButton(AppStrings.laterBtn(activity)) { _, _ ->
                        prefs.edit().putInt(KEY_DISMISSED_CODE, remoteCode).apply()
                    }
                    showThemedDialog(builder.create(), false)
                }
            } catch (_: Throwable) {
                // Fail silently on network or parse errors.
            } finally {
                checkInFlight.set(false)
            }
        }
    }

    private fun downloadAndInstallApk(
        activity: AppCompatActivity,
        apkUrl: String,
        themedDialogBuilder: (String) -> AlertDialog.Builder,
        showThemedDialog: (AlertDialog, Boolean) -> AlertDialog,
        isActivityAlive: () -> Boolean
    ) {
        if (!isActivityAlive()) return
        val cancelled = AtomicBoolean(false)
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density + 0.5f).toInt()

        val progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            max = 100
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val tvStatus = TextView(activity).apply {
            text = AppStrings.downloadingUpdateIndeterminate(activity, "0.0")
            textSize = 13f
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
            addView(progressBar)
            addView(tvStatus)
        }
        val progressDialog = showThemedDialog(
            themedDialogBuilder(AppStrings.downloadingUpdateTitle(activity))
                .setView(box)
                .setCancelable(true)
                .setNegativeButton(AppStrings.cancel(activity)) { _, _ -> cancelled.set(true) }
                .create(),
            false
        ).apply {
            setOnCancelListener { cancelled.set(true) }
        }

        val appCtx = activity.applicationContext
        AppExecutors.batchIoExecutor.execute {
            val updatesDir = File(appCtx.cacheDir, "updates").apply { mkdirs() }
            val tmpFile = File(updatesDir, "TerraSync-update.apk.tmp")
            val apkFile = File(updatesDir, "TerraSync-update.apk")
            tmpFile.delete()
            apkFile.delete()

            val result = runCatching {
                val conn = (URL(apkUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    requestMethod = "GET"
                }
                try {
                    if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                        error("HTTP ${conn.responseCode}")
                    }
                    val totalBytes = conn.contentLengthLong
                    var downloaded = 0L
                    var lastUiMs = 0L
                    BufferedInputStream(conn.inputStream, 32 * 1024).use { input ->
                        FileOutputStream(tmpFile).use { output ->
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                if (cancelled.get()) error("cancelled")
                                val read = input.read(buf)
                                if (read <= 0) break
                                output.write(buf, 0, read)
                                downloaded += read
                                val now = System.currentTimeMillis()
                                if (now - lastUiMs >= 150L) {
                                    lastUiMs = now
                                    val snapDone = downloaded
                                    AppExecutors.postMain {
                                        if (!isActivityAlive() || !progressDialog.isShowing) return@postMain
                                        val mbDone = String.format(Locale.US, "%.1f", snapDone / (1024.0 * 1024.0))
                                        if (totalBytes > 0L) {
                                            val pct = ((snapDone * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                            val mbTotal = String.format(Locale.US, "%.1f", totalBytes / (1024.0 * 1024.0))
                                            progressBar.isIndeterminate = false
                                            progressBar.progress = pct
                                            tvStatus.text = AppStrings.downloadingUpdateProgress(activity, pct, mbDone, mbTotal)
                                        } else {
                                            progressBar.isIndeterminate = true
                                            tvStatus.text = AppStrings.downloadingUpdateIndeterminate(activity, mbDone)
                                        }
                                    }
                                }
                            }
                            output.flush()
                        }
                    }
                } finally {
                    conn.disconnect()
                }
                if (!tmpFile.renameTo(apkFile)) {
                    tmpFile.copyTo(apkFile, overwrite = true)
                    tmpFile.delete()
                }
                apkFile
            }

            AppExecutors.postMain {
                if (progressDialog.isShowing) runCatching { progressDialog.dismiss() }
                if (cancelled.get()) {
                    tmpFile.delete()
                    apkFile.delete()
                    return@postMain
                }
                if (!isActivityAlive()) return@postMain
                result.onFailure {
                    tmpFile.delete()
                    apkFile.delete()
                    AppToast.show(activity, AppStrings.updateDownloadFailed(activity), long = true)
                }.onSuccess { file ->
                    launchPackageInstaller(activity, file)
                }
            }
        }
    }

    private fun launchPackageInstaller(activity: AppCompatActivity, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            AppToast.show(activity, AppStrings.allowUnknownAppInstallsHint(activity), long = true)
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${activity.packageName}")
            }
            runCatching { activity.startActivity(intent) }
            return
        }
        val authority = "${BuildConfig.APPLICATION_ID}.fileprovider"
        val uri = FileProvider.getUriForFile(activity, authority, apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { activity.startActivity(installIntent) }
            .onFailure { AppToast.show(activity, AppStrings.updateDownloadFailed(activity), long = true) }
    }
}
