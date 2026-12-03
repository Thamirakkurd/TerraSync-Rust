package com.terrasync.app

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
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
import okhttp3.Call
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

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
    @Volatile private var pendingInstallApkPath: String? = null

    fun resumePendingInstallIfAllowed(activity: AppCompatActivity) {
        val path = pendingInstallApkPath ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !activity.packageManager.canRequestPackageInstalls()
        ) {
            return
        }
        pendingInstallApkPath = null
        val file = File(path)
        if (!file.exists()) return
        launchPackageInstaller(activity, file)
    }

    fun checkForUpdate(
        activity: AppCompatActivity,
        themedDialogBuilder: (String) -> AlertDialog.Builder,
        showThemedDialog: (AlertDialog, Boolean) -> AlertDialog,
        isActivityAlive: () -> Boolean,
        force: Boolean = false,
        currentPalette: () -> ThemePalette = { DesignSystem.palette(false) }
    ) {
        val appCtx = activity.applicationContext
        if (!NetworkState.hasValidatedInternet(appCtx)) {
            if (force) {
                AppExecutors.postMain {
                    if (isActivityAlive()) {
                        AppToast.show(activity, AppStrings.noInternetConnection(activity))
                    }
                }
            }
            return
        }
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastCheck = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
        if (!force && now - lastCheck < CHECK_INTERVAL_MS) return
        if (!checkInFlight.compareAndSet(false, true)) return
        if (force) {
            AppExecutors.postMain {
                if (isActivityAlive()) {
                    AppToast.show(activity, AppStrings.checkingForUpdates(activity))
                }
            }
        }

        AppExecutors.batchIoExecutor.execute {
            try {
                val req = Request.Builder().url(UPDATE_JSON_URL).get().build()
                val body = RoutingEngine.sharedOkHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@execute
                    resp.body?.string() ?: return@execute
                }
                val json = JSONObject(body)
                prefs.edit().putLong(KEY_LAST_CHECK_MS, System.currentTimeMillis()).apply()

                val remoteCode = json.optInt("versionCode", 0)
                val versionName = json.optString("versionName", "").trim()
                val apkUrl = json.optString("apkUrl", "").trim()
                val notes = json.optString("notes", "").trim()
                val expectedSha = json.optString("sha256", "").trim().lowercase(Locale.US)

                if (remoteCode <= BuildConfig.VERSION_CODE || apkUrl.isBlank()) {
                    if (force) {
                        AppExecutors.postMain {
                            if (isActivityAlive()) {
                                AppToast.show(activity, AppStrings.alreadyOnLatestVersion(activity))
                            }
                        }
                    }
                    return@execute
                }
                if (!force) {
                    val dismissedCode = prefs.getInt(KEY_DISMISSED_CODE, 0)
                    if (remoteCode == dismissedCode) return@execute
                }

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
                            expectedSha = expectedSha,
                            themedDialogBuilder = themedDialogBuilder,
                            showThemedDialog = showThemedDialog,
                            isActivityAlive = isActivityAlive,
                            currentPalette = currentPalette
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
        expectedSha: String,
        themedDialogBuilder: (String) -> AlertDialog.Builder,
        showThemedDialog: (AlertDialog, Boolean) -> AlertDialog,
        isActivityAlive: () -> Boolean,
        currentPalette: () -> ThemePalette
    ) {
        if (!isActivityAlive()) return
        val cancelled = AtomicBoolean(false)
        val activeCall = AtomicReference<Call?>(null)
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density + 0.5f).toInt()
        val p = currentPalette()

        val progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            max = 100
            indeterminateTintList = ColorStateList.valueOf(p.accentPrimary)
            progressTintList = ColorStateList.valueOf(p.accentPrimary)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val tvStatus = TextView(activity).apply {
            text = AppStrings.downloadingUpdateIndeterminate(activity, "0.0")
            textSize = 13f
            setTextColor(p.textSecondary)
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
                .setNegativeButton(AppStrings.cancel(activity)) { _, _ ->
                    cancelled.set(true)
                    activeCall.get()?.cancel()
                }
                .create(),
            false
        ).apply {
            setOnCancelListener {
                cancelled.set(true)
                activeCall.get()?.cancel()
            }
        }

        val appCtx = activity.applicationContext
        AppExecutors.batchIoExecutor.execute {
            val updatesDir = File(appCtx.cacheDir, "updates").apply { mkdirs() }
            val tmpFile = File(updatesDir, "TerraSync-update.apk.tmp")
            val apkFile = File(updatesDir, "TerraSync-update.apk")
            tmpFile.delete()
            apkFile.delete()

            val result = runCatching {
                val call = RoutingEngine.sharedOkHttpClient.newCall(
                    Request.Builder().url(apkUrl).get().build()
                )
                activeCall.set(call)
                try {
                    call.execute().use { resp ->
                        if (!resp.isSuccessful) {
                            error("HTTP ${resp.code}")
                        }
                        val respBody = resp.body ?: error("Empty response body")
                        val totalBytes = respBody.contentLength()
                        val digest = if (expectedSha.length == 64) {
                            MessageDigest.getInstance("SHA-256")
                        } else {
                            null
                        }
                        var downloaded = 0L
                        var lastUiMs = 0L
                        BufferedInputStream(respBody.byteStream(), 32 * 1024).use { input ->
                            FileOutputStream(tmpFile).use { output ->
                                val buf = ByteArray(16 * 1024)
                                while (true) {
                                    if (cancelled.get()) error("cancelled")
                                    val read = input.read(buf)
                                    if (read <= 0) break
                                    output.write(buf, 0, read)
                                    digest?.update(buf, 0, read)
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
                        if (digest != null) {
                            val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                            if (actualSha != expectedSha) {
                                error("SHA-256 mismatch")
                            }
                        }
                    }
                } finally {
                    activeCall.set(null)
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
            pendingInstallApkPath = apkFile.absolutePath
            AppToast.show(activity, AppStrings.allowUnknownAppInstallsHint(activity), long = true)
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${activity.packageName}")
            }
            runCatching { activity.startActivity(intent) }
            return
        }
        pendingInstallApkPath = null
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
