package com.terrasync.app

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView

/**
 * Screen tour (debug builds only; release builds get an empty copy).
 *
 * The screen-tour workflow runs the app on an emulator and drives it with intents:
 *   am start ... --es ts_tour setup                      sample pins + the Kurdistan map download
 *   am start ... --es ts_tour round --es ts_round night_en   theme + language for the next start
 *   am start ... --es ts_tour step --es ts_step search --ei ts_id 7
 * Each step opens one screen the way a user would, waits until it has settled, then logs
 * "TS_TOUR ready <id>" so the workflow takes the screenshot.
 */
internal class ScreenTour(private val activity: MainActivity) {

    private val main = Handler(Looper.getMainLooper())
    private var mapReadyLogged = false

    /** True when the intent was a tour command (it is then handled here). */
    fun handle(intent: Intent?): Boolean {
        val tourIntent = intent ?: return false
        val cmd = tourIntent.getStringExtra(EXTRA_CMD) ?: return false
        tourIntent.removeExtra(EXTRA_CMD)
        when (cmd) {
            "setup" -> setup()
            "round" -> setRound(tourIntent.getStringExtra("ts_round").orEmpty())
            "step" -> {
                val id = tourIntent.getIntExtra("ts_id", 0)
                val step = tourIntent.getStringExtra("ts_step").orEmpty()
                main.post { runStep(id, step) }
            }
        }
        return true
    }

    // ---------------------------------------------------------------- setup

    private fun setup() {
        val ctx = activity.applicationContext
        DevicePrefs.setCustomName(ctx, "Thamir")
        DevicePrefs.setOperatorSetupDone(ctx, true)
        DevicePrefs.setThemeMode(ctx, "day")
        DevicePrefs.setAppLanguage(ctx, AppLanguage.ENGLISH)
        DevicePrefs.setShowBookmarkTitles(ctx, true) // pin names on the map, like on the phones
        AppExecutors.batchIoExecutor.execute {
            val have = LocalFolderStore.loadAll(ctx).layers.any { it.name == SAMPLE_FOLDER }
            if (!have) {
                val layerId = LocalFolderStore.newLocalLayerId()
                val parsed = activity.assets.open("tour/sample.kml").use { KmlParser.parse(it, layerId) }
                LocalFolderStore.saveNewLayer(
                    ctx, layerId, SAMPLE_FOLDER, DevicePrefs.getDeviceStamp(ctx), DevicePrefs.getDeviceId(ctx), parsed
                )
                log("sample pins: ${parsed.pins.size}")
            }
            LocalFolderStore.flushPendingWritesForTest(ctx)
            log("setup_done")
        }
        val store = activity.regionMaps
        store.addListener { checkMapReady() }
        startMapDownload(1)
    }

    /** The app may be fetching the map list itself at start: wait for it, then download. */
    private fun startMapDownload(attempt: Int) {
        val store = activity.regionMaps
        store.refreshCatalog(force = attempt == 1) { ok ->
            main.post {
                val entry = store.catalog.firstOrNull { it.id == MAP_ID }
                log("catalog try=$attempt ok=$ok kurdistan=${entry != null}")
                when {
                    entry == null && attempt < 40 -> main.postDelayed({ startMapDownload(attempt + 1) }, 3000)
                    entry == null -> log("map list not available")
                    store.isInstalled(MAP_ID) && !store.placesMissing() -> checkMapReady()
                    else -> {
                        store.download(entry)
                        watchDownload(entry, -1)
                    }
                }
            }
        }
    }

    /** Logs the download every 10 % (and any error) so the workflow log shows what happens. */
    private fun watchDownload(entry: RegionMapStore.Entry, lastTenth: Int) {
        if (mapReadyLogged) return
        val store = activity.regionMaps
        val pr = store.progressOf(entry)
        var tenth = lastTenth
        if (pr != null) {
            if (pr.error != null) {
                log("download error: ${pr.error}")
                return
            }
            tenth = pr.percent / 10
            if (tenth != lastTenth) log("download ${pr.percent}% ${pr.status}")
        }
        main.postDelayed({ watchDownload(entry, tenth) }, 2000)
    }

    private fun checkMapReady() {
        val store = activity.regionMaps
        if (mapReadyLogged || !store.isInstalled(MAP_ID) || store.placesMissing()) return
        mapReadyLogged = true
        log("map_ready")
    }

    private fun setRound(round: String) {
        val ctx = activity.applicationContext
        DevicePrefs.setThemeMode(ctx, if (round.startsWith("night")) "night" else "day")
        DevicePrefs.setAppLanguage(
            ctx,
            when {
                round.startsWith("ku") -> AppLanguage.KURDISH_SORANI
                round.startsWith("ar") -> AppLanguage.ARABIC
                else -> AppLanguage.ENGLISH
            }
        )
        // Settings are saved in the background: give them time before the workflow stops the app.
        main.postDelayed({ log("round_set $round") }, 2500)
    }

    // ---------------------------------------------------------------- steps

    private val samplePins: List<PinItem>
        get() {
            val layer = sampleLayer ?: return emptyList()
            return activity.pinsByLayerId[layer.id].orEmpty()
        }
    private val sampleLayer: LayerItem? get() = activity.layers.firstOrNull { it.name == SAMPLE_FOLDER }

    private fun pinNamed(prefix: String): PinItem? = samplePins.firstOrNull { it.name.startsWith(prefix) }

    private fun runStep(id: Int, step: String) {
        if (activity.isFinishing || activity.isDestroyed) return
        resetUi()
        var settleMs = 2200L
        val ok = runCatching {
            when (step) {
                "map" -> { cameraOnSample(14.6); settleMs = 4500 }
                "map_street" -> { activity.mapBackend?.setCamera(36.2236, 43.9935, 17.2, animate = false); settleMs = 5000 }
                "map_overview" -> { activity.mapBackend?.setCamera(36.35, 44.2, 8.6, animate = false); settleMs = 5000 }
                "pin_card" -> { openPin("T-100"); settleMs = 3500 }
                "pin_card_short" -> { openPin("T-121"); settleMs = 3500 }
                "pin_more" -> { openPin("T-100"); later(1600) { clickContentDescription(AppStrings.moreActions(activity)) }; settleMs = 3200 }
                "pin_edit" -> { openPin("T-100"); later(1600) { clickText(AppStrings.edit(activity)) }; settleMs = 3200 }
                "pin_history" -> {
                    val layer = sampleLayer
                    val pin = pinNamed("T-100")
                    if (layer != null && pin != null) activity.openFullPage { activity.buildEditHistoryPage(layer, pin.id) }
                }
                "stacked" -> { openPin("T-161"); settleMs = 3500 }
                "place_card" -> {
                    activity.mapBackend?.setCamera(36.2105, 44.0010, 16.0, animate = false)
                    activity.selectCoordinateOnMap(LatLng(36.2105, 44.0010), null)
                    settleMs = 4500
                }
                "route" -> {
                    val pin = pinNamed("T-127") ?: samplePins.firstOrNull()
                    if (pin != null) activity.openRoutePreview(pin.lat, pin.lng, pin.name)
                    settleMs = 8000
                }
                "search" -> clickId(R.id.btnTabSearch)
                "search_name" -> { clickId(R.id.btnTabSearch); later(900) { typeInPage("ankawa") }; settleMs = 4000 }
                "search_name_ku" -> { clickId(R.id.btnTabSearch); later(900) { typeInPage("عەنکاوە") }; settleMs = 4000 }
                "search_paste" -> {
                    clickId(R.id.btnTabSearch)
                    later(900) {
                        typeInPage(
                            "📍 T-104 - Ankawa\nhttps://maps.google.com/?q=36.2219,43.9978\n" +
                                "Latitude: 36.2219\nLongitude: 43.9978"
                        )
                    }
                    settleMs = 3500
                }
                "search_category" -> {
                    cameraOnSample(14.0)
                    clickId(R.id.btnTabSearch)
                    later(1000) { clickText(AppStrings.categoryPlural(activity, PlacesIndex.Category.RESTAURANT)) }
                    settleMs = 5500
                }
                "folders" -> clickId(R.id.btnTabBookmarks)
                "pins_list" -> { clickId(R.id.btnTabBookmarks); later(1000) { clickText(SAMPLE_FOLDER) }; settleMs = 3500 }
                "history_all" -> sampleLayer?.let { layer -> activity.openFullPage { activity.buildEditHistoryPage(layer) } }
                "filter" -> clickId(R.id.btnTabFilter)
                "layers" -> activity.showMapLayersSheet()
                "daily_report" -> sampleLayer?.let { layer ->
                    activity.showDailyWhatsAppReportDialog(layer, samplePins, activity.tracks.filter { it.layerId == layer.id })
                }
                "settings" -> clickId(R.id.btnTabSettings)
                "settings_map" -> settingsSection(SettingsSection.MAP_SHADERS)
                "settings_lang" -> settingsSection(SettingsSection.LANGUAGE_LABELS)
                "settings_nav" -> settingsSection(SettingsSection.NAVIGATION_ROUTING)
                "settings_data" -> settingsSection(SettingsSection.FIELD_DATA_SYNC)
                "settings_offline" -> { settingsSection(SettingsSection.OFFLINE_CACHE); settleMs = 3000 }
                "about" -> {
                    clickId(R.id.btnTabSettings)
                    later(700) { activity.pushSubPage({ activity.popSubPage { activity.buildSettingsPage() } }) { activity.buildAboutPage() } }
                }
                "import_pick" -> {
                    // A workbook with two sheets of visits (and a summary sheet), as if picked from Files.
                    val file = java.io.File(activity.cacheDir, "SRs_Field_Visits.xlsx")
                    activity.assets.open("tour/visits.xlsx").use { input -> file.outputStream().use { input.copyTo(it) } }
                    activity.folderActionsController.handleImportUri(android.net.Uri.fromFile(file))
                    settleMs = 3500
                }
                "lasso" -> { cameraOnSample(14.6); clickId(R.id.btnLasso); settleMs = 3000 }
                "ruler" -> { cameraOnSample(14.6); clickId(R.id.btnRuler); settleMs = 3000 }
                else -> log("unknown step $step")
            }
        }
        ok.exceptionOrNull()?.let { log("step $step failed: ${it.javaClass.simpleName}: ${it.message}") }
        main.postDelayed({ log("ready $id $step") }, settleMs)
    }

    private fun resetUi() {
        activity.hideSoftKeyboard()
        clickIdIfShown(R.id.btnLassoClose)
        clickIdIfShown(R.id.btnRulerClose)
        runCatching { activity.placeSearch.exit() }
        runCatching { activity.hideInScreenSheet() }
        runCatching { activity.closeFullPage() }
    }

    private fun cameraOnSample(zoom: Double) {
        val pins = samplePins
        if (pins.isEmpty()) return
        val lat = (pins.minOf { it.lat } + pins.maxOf { it.lat }) / 2.0
        val lng = (pins.minOf { it.lng } + pins.maxOf { it.lng }) / 2.0
        activity.mapBackend?.setCamera(lat, lng, zoom, animate = false)
    }

    private fun openPin(prefix: String) {
        val pin = pinNamed(prefix) ?: samplePins.firstOrNull() ?: return
        activity.mapBackend?.setCamera(pin.lat, pin.lng, 16.0, animate = false)
        activity.selectPinAndOpenCard(pin, false)
    }

    private fun settingsSection(section: SettingsSection) {
        clickId(R.id.btnTabSettings)
        later(700) { activity.openSettingsSection(section) }
    }

    private fun later(ms: Long, action: () -> Unit) {
        main.postDelayed({ runCatching(action).onFailure { log("later failed: ${it.message}") } }, ms)
    }

    private fun clickId(id: Int) {
        activity.findViewById<View>(id)?.performClick() ?: log("no view for id $id")
    }

    private fun clickIdIfShown(id: Int) {
        val v = activity.findViewById<View>(id) ?: return
        if (v.isShown) v.performClick()
    }

    private fun typeInPage(text: String) {
        val edit = findView(activity.window.decorView) { it is EditText && it.isShown } as? EditText
        if (edit == null) {
            log("no text box")
            return
        }
        edit.requestFocus()
        edit.setText(text)
        edit.setSelection(edit.text?.length ?: 0)
    }

    private fun clickText(text: String) {
        val v = findView(activity.window.decorView) { it is TextView && it.isShown && it.text?.toString()?.trim() == text.trim() }
        if (v == null) {
            log("no view with text '$text'")
            return
        }
        clickableAncestor(v)?.performClick()
    }

    private fun clickContentDescription(desc: String) {
        val v = findView(activity.window.decorView) { it.isShown && it.contentDescription?.toString() == desc }
        if (v == null) {
            log("no view with description '$desc'")
            return
        }
        clickableAncestor(v)?.performClick()
    }

    private fun clickableAncestor(v: View): View? {
        var cur: View? = v
        while (cur != null) {
            if (cur.isClickable) return cur
            cur = cur.parent as? View
        }
        return null
    }

    private fun findView(root: View, match: (View) -> Boolean): View? {
        if (match(root)) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findView(root.getChildAt(i), match)?.let { return it }
            }
        }
        return null
    }

    private fun log(msg: String) {
        Log.i(TAG, msg)
    }

    companion object {
        private const val TAG = "TS_TOUR"
        private const val EXTRA_CMD = "ts_tour"
        private const val SAMPLE_FOLDER = "Erbil Feeder 7"
        private const val MAP_ID = "kurdistan"
    }
}
