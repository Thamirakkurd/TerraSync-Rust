package com.terrasync.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Hidden performance test (long-press the version on the About page).
 *
 * Runs the same scripted camera moves every time on a fixed spot in Duhok, measures every
 * map frame drawn, times pin tap checks, then shows a score against the screen's own refresh
 * rate ("ideal"), so a fast and a weak phone are each judged against what they can show.
 * Touching the map, leaving the app or starting navigation stops it.
 */
class PerformanceTestController(
    private val activity: AppCompatActivity,
    private val getBackend: () -> MapBackend?,
    private val getVisiblePins: () -> List<PinItem>,
    private val isNavigating: () -> Boolean,
    private val stopFollowingGps: () -> Unit,
    private val closeFullPage: () -> Unit,
    private val appVersion: () -> String,
    private val themedDialogBuilder: (String) -> AlertDialog.Builder,
    private val showThemedDialog: (AlertDialog, Boolean) -> AlertDialog,
    private val isActivityAlive: () -> Boolean
) {
    private data class Step(val lat: Double, val lng: Double, val zoom: Double, val bearing: Float, val ms: Long)

    private data class Phase(
        val name: String,
        /** Where the camera jumps before measuring (not measured). */
        val start: Step,
        /** Time to let tiles load at [start] before measuring. */
        val settleMs: Long,
        val moves: List<Step>,
        /** Diagnostic part: shown separately and left out of the score. */
        val check: Boolean = false,
        val before: (() -> Unit)? = null,
        val after: (() -> Unit)? = null
    )

    private data class PhaseResult(
        val name: String,
        val fps: Double,
        val smoothPct: Int,
        val worstMs: Int,
        val frames: Int,
        val check: Boolean = false
    )

    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var cancelled = false
    private var savedCamera: DoubleArray? = null

    fun isRunning(): Boolean = running

    fun start() {
        if (running) return
        val host = getBackend()?.perfHost()
        if (host == null) {
            toast("Performance test is not available on this map")
            return
        }
        if (isNavigating()) {
            toast("Stop navigation first, then run the performance test")
            return
        }
        closeFullPage()
        stopFollowingGps()
        running = true
        cancelled = false
        savedCamera = host.perfCamera()
        Toast.makeText(activity, "Performance test: about a minute. Don't touch the screen.", Toast.LENGTH_LONG).show()
        val phases = buildPhases()
        val results = ArrayList<PhaseResult>()
        // Give the page close and the toast a moment before the first move.
        handler.postDelayed({ runPhase(host, phases, 0, results) }, 800L)
    }

    /** Called when the user touches the map; a touched run can't be compared, so it stops. */
    fun onUserTouchedMap() {
        if (running) stop("Performance test stopped: the screen was touched")
    }

    fun onPause() {
        if (running) stop("Performance test stopped: the app was left")
    }

    fun destroy() {
        cancelled = true
        running = false
        handler.removeCallbacksAndMessages(null)
    }

    private fun stop(message: String) {
        cancelled = true
        running = false
        handler.removeCallbacksAndMessages(null)
        val host = getBackend()?.perfHost()
        host?.perfStopFrames()
        host?.perfSetPinsVisible(true)
        host?.perfSetMapVisible(true)
        restoreCamera(host)
        if (isActivityAlive()) toast(message)
    }

    // --- Script ----------------------------------------------------------------------------

    private fun buildPhases(): List<Phase> {
        val lat = TEST_LAT
        val lng = TEST_LNG
        val dLat = 900.0 / 110_540.0
        val dLng = 900.0 / (111_320.0 * cos(Math.toRadians(lat)))
        val out = ArrayList<Phase>()
        out += Phase(
            "Street-zoom pan", Step(lat, lng, 17.5, 0f, 0), 3_000,
            listOf(Step(lat, lng + dLng, 17.5, 0f, 2_500), Step(lat + dLat, lng + dLng, 17.5, 0f, 2_500))
        )
        out += Phase(
            "Zoom out and in", Step(lat, lng, 17.5, 0f, 0), 1_500,
            listOf(Step(lat, lng, 13.0, 0f, 2_500), Step(lat, lng, 17.0, 0f, 2_500))
        )
        out += Phase(
            "Rotate", Step(lat, lng, 16.5, 0f, 0), 1_500,
            listOf(Step(lat, lng, 16.5, 170f, 2_500), Step(lat, lng, 16.5, 0f, 2_500))
        )
        val pins = getVisiblePins()
        val host = getBackend()?.perfHost()
        var allPins: Phase? = null
        if (pins.isNotEmpty() && host != null) {
            var minLat = 90.0; var maxLat = -90.0; var minLng = 180.0; var maxLng = -180.0
            for (p in pins) {
                if (!p.lat.isFinite() || !p.lng.isFinite()) continue
                if (p.lat < minLat) minLat = p.lat
                if (p.lat > maxLat) maxLat = p.lat
                if (p.lng < minLng) minLng = p.lng
                if (p.lng > maxLng) maxLng = p.lng
            }
            val fit = if (minLat <= maxLat) host.perfFitZoom(minLat, minLng, maxLat, maxLng, 0.08) else null
            if (fit != null) {
                val (cLat, cLng, z) = fit
                val zoom = z.coerceAtMost(16.0)
                // Pan a quarter of the visible width and back.
                val span = (maxLng - minLng).coerceAtLeast(0.002) * 0.25
                val phase = Phase(
                    "All pins on screen (${String.format(Locale.US, "%,d", pins.size)})",
                    Step(cLat, cLng, zoom, 0f, 0), 2_000,
                    listOf(Step(cLat, cLng + span, zoom, 0f, 2_500), Step(cLat, cLng, zoom, 0f, 2_500))
                )
                allPins = phase
                out += phase
            }
        }
        // Checks to see where the time goes: the "All pins" view with only the map, then with
        // only the pins, and the turn with the map hidden.
        if (host != null) {
            allPins?.let { phase ->
                out += phase.copy(
                    name = "Check: all pins view, pins hidden", settleMs = 1_500, check = true,
                    before = { host.perfSetPinsVisible(false) },
                    after = { host.perfSetPinsVisible(true) }
                )
                out += phase.copy(
                    name = "Check: all pins view, map hidden", settleMs = 1_500, check = true,
                    before = { host.perfSetMapVisible(false) },
                    after = { host.perfSetMapVisible(true) }
                )
            }
            out += Phase(
                "Check: rotate, map hidden", Step(lat, lng, 16.5, 0f, 0), 1_500,
                listOf(Step(lat, lng, 16.5, 170f, 2_500), Step(lat, lng, 16.5, 0f, 2_500)),
                check = true,
                before = { host.perfSetMapVisible(false) },
                after = { host.perfSetMapVisible(true) }
            )
        }
        return out
    }

    private fun runPhase(host: MapPerfHost, phases: List<Phase>, index: Int, results: MutableList<PhaseResult>) {
        if (cancelled || !isActivityAlive()) return
        if (index >= phases.size) {
            val tapMs = if (getVisiblePins().isNotEmpty()) measureTaps(host) else null
            finish(host, results, tapMs)
            return
        }
        val phase = phases[index]
        phase.before?.invoke()
        host.perfMoveTo(phase.start.lat, phase.start.lng, phase.start.zoom, phase.start.bearing, 0)
        handler.postDelayed({
            if (cancelled) return@postDelayed
            host.perfStartFrames()
            val startNs = System.nanoTime()
            runMove(host, phase.moves, 0) {
                val endNs = System.nanoTime()
                val frames = host.perfStopFrames()
                results += summarize(phase.name, frames, startNs, endNs).copy(check = phase.check)
                phase.after?.invoke()
                runPhase(host, phases, index + 1, results)
            }
        }, phase.settleMs)
    }

    private fun runMove(host: MapPerfHost, moves: List<Step>, i: Int, done: () -> Unit) {
        if (cancelled) return
        if (i >= moves.size) {
            done()
            return
        }
        val m = moves[i]
        host.perfMoveTo(m.lat, m.lng, m.zoom, m.bearing, m.ms)
        handler.postDelayed({ runMove(host, moves, i + 1, done) }, m.ms + 60L)
    }

    /** 200 tap checks at fixed pseudo-random screen points; average milliseconds per tap. */
    private fun measureTaps(host: MapPerfHost): Double? {
        val (w, h) = host.perfViewSize()
        if (w <= 0 || h <= 0) return null
        val rnd = java.util.Random(42L)
        val n = 200
        val t0 = SystemClock.elapsedRealtimeNanos()
        repeat(n) {
            host.perfHitTest(rnd.nextFloat() * w, rnd.nextFloat() * h)
        }
        val t1 = SystemClock.elapsedRealtimeNanos()
        return (t1 - t0) / 1_000_000.0 / n
    }

    private fun summarize(name: String, frames: LongArray, startNs: Long, endNs: Long): PhaseResult {
        val seconds = ((endNs - startNs) / 1e9).coerceAtLeast(0.001)
        val fps = frames.size / seconds
        val vsyncNs = 1e9 / refreshRate()
        var smooth = 0
        var worst = 0L
        for (i in 1 until frames.size) {
            val dt = frames[i] - frames[i - 1]
            if (dt <= vsyncNs * 1.5) smooth++
            if (dt > worst) worst = dt
        }
        val intervals = (frames.size - 1).coerceAtLeast(1)
        return PhaseResult(
            name = name,
            fps = fps,
            smoothPct = (smooth * 100.0 / intervals).roundToInt().coerceIn(0, 100),
            worstMs = (worst / 1_000_000L).toInt(),
            frames = frames.size
        )
    }

    // --- Result ----------------------------------------------------------------------------

    private fun finish(host: MapPerfHost, results: List<PhaseResult>, tapMs: Double?) {
        running = false
        restoreCamera(host)
        val scored = results.filter { !it.check }
        if (!isActivityAlive() || scored.isEmpty()) return
        val hz = refreshRate()
        val score = (scored.sumOf { (it.fps / hz).coerceAtMost(1.0) } / scored.size * 100.0).roundToInt()
        val rating = when {
            score >= 90 -> "Excellent"
            score >= 70 -> "Good"
            score >= 50 -> "Fair"
            else -> "Slow"
        }
        val previous = DevicePrefs.getLastPerfScore(activity)
        DevicePrefs.setLastPerfScore(activity, score)

        val text = buildString {
            append("Speed: $score% of ideal · $rating\n")
            append("Ideal = this screen's ${hz.roundToInt()} Hz\n")
            if (previous != null) {
                val diff = score - previous
                append("Last run: $previous% (${if (diff >= 0) "+" else ""}$diff)\n")
            }
            append('\n')
            for (r in scored) {
                append("${r.name}\n")
                append("  ${r.fps.roundToInt()} FPS · ${r.smoothPct}% smooth · worst frame ${r.worstMs} ms\n")
            }
            if (tapMs != null) {
                append("Pin tap check: ${String.format(Locale.US, "%.2f", tapMs)} ms each\n")
            }
            val checks = results.filter { it.check }
            if (checks.isNotEmpty()) {
                append("\nChecks (not in the score)\n")
                for (r in checks) {
                    append("${r.name.removePrefix("Check: ")}\n")
                    append("  ${r.fps.roundToInt()} FPS · ${r.smoothPct}% smooth · worst frame ${r.worstMs} ms\n")
                }
            }
            append('\n')
            append("${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}\n")
            append("App ${appVersion()} · Map: ${host.perfMapMode()}\n")
            append("Prepared map (test): ${if (DevicePrefs.isPreparedMapTest(activity)) "on" else "off"}")
        }

        showThemedDialog(
            themedDialogBuilder("Performance test")
                .setMessage(text)
                .setPositiveButton("Copy") { _, _ ->
                    val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("TerraSync performance test", text))
                    toast("Result copied")
                }
                .setNegativeButton("Close", null)
                .create(),
            false
        )
    }

    private fun restoreCamera(host: MapPerfHost?) {
        val cam = savedCamera ?: return
        savedCamera = null
        host?.perfMoveTo(cam[0], cam[1], cam[2], cam[3].toFloat(), 0)
    }

    private fun refreshRate(): Double {
        val rate = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                activity.display?.refreshRate
            } else {
                @Suppress("DEPRECATION")
                (activity.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.refreshRate
            }
        }.getOrNull() ?: 60f
        return rate.toDouble().coerceIn(30.0, 240.0)
    }

    private fun toast(msg: String) {
        Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        // Duhok city centre: dense streets and buildings, the same spot on every run.
        const val TEST_LAT = 36.8669
        const val TEST_LNG = 42.9900
    }
}
