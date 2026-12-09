package com.terrasync.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.button.MaterialButton

class MainActivity : AppCompatActivity() {

    companion object {
        internal val ALL_STATUSES = setOf("pending", "done", "issue")

        /** First start without a location: the world overview (Middle East in the middle). */
        private const val WORLD_VIEW_LAT = 30.0
        private const val WORLD_VIEW_LNG = 42.0
        private const val WORLD_VIEW_ZOOM = 3.0
        /** First start: zoom when the map moves to the user's location (a town on screen). */
        private const val FIRST_START_ZOOM = 12.0

        private val SCALE_STEPS_METRIC = doubleArrayOf(
            5.0, 10.0, 20.0, 50.0, 100.0, 200.0, 500.0, 1000.0, 2000.0, 5000.0,
            10000.0, 20000.0, 50000.0, 100000.0, 200000.0
        )
        private val SCALE_STEPS_IMPERIAL = doubleArrayOf(
            20.0, 50.0, 100.0, 200.0, 500.0, 1000.0, 2640.0, 5280.0, 10560.0,
            26400.0, 52800.0, 105600.0, 264000.0
        )
        private val SCALE_LABELS_METRIC = arrayOf(
            "5 m", "10 m", "20 m", "50 m", "100 m", "200 m", "500 m", "1 km", "2 km", "5 km",
            "10 km", "20 km", "50 km", "100 km", "200 km"
        )
        private val SCALE_LABELS_IMPERIAL = arrayOf(
            "20 ft", "50 ft", "100 ft", "200 ft", "500 ft", "1000 ft", "0.5 mi", "1 mi", "2 mi",
            "5 mi", "10 mi", "20 mi", "50 mi"
        )
    }

    private lateinit var vtmMapContainer: FrameLayout
    internal var mapBackend: MapBackend? = null
    private lateinit var topCluster: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var routeFromBanner: LinearLayout
    private lateinit var tvRouteFromText: TextView
    private lateinit var tvRouteFromHint: TextView
    private lateinit var btnClearRouteFrom: ImageButton
    private lateinit var syncStatusContainer: FrameLayout
    private lateinit var btnSyncStatus: ImageButton
    private lateinit var tvSyncPendingBadge: TextView
    private lateinit var undoController: StatusUndoController
    private lateinit var btnCompass: ImageButton
    private lateinit var btnStyleToggle: ImageButton
    internal lateinit var btnSentToggle: TextView
    private lateinit var btnLasso: ImageButton
    private lateinit var btnRuler: ImageButton
    private lateinit var lassoOverlay: LassoOverlayView
    private lateinit var lassoCard: LinearLayout
    private lateinit var tvLassoTitle: TextView
    private lateinit var tvLassoSubtitle: TextView
    private lateinit var btnLassoMarkSent: TextView
    private lateinit var btnLassoDispatch: TextView
    private lateinit var btnLassoStatus: TextView
    private lateinit var btnLassoRedraw: TextView
    private lateinit var btnLassoUndo: TextView
    private lateinit var btnLassoReset: TextView
    private lateinit var btnLassoModeToggle: TextView
    private lateinit var btnLassoClose: ImageButton
    private lateinit var leftBottomColumn: LinearLayout
    private lateinit var rightChromeColumn: LinearLayout
    private lateinit var rightArcCluster: FrameLayout
    private lateinit var zoomPillContainer: LinearLayout
    private lateinit var zoomPillDivider: View
    private lateinit var btnZoomIn: ImageButton
    private lateinit var btnZoomOut: ImageButton
    private lateinit var btnLocate: ImageButton
    private lateinit var btnTabSearch: ImageButton
    private lateinit var btnTabBookmarks: ImageButton
    private lateinit var btnTabSettings: ImageButton
    private lateinit var btnTabFilter: ImageButton
    private lateinit var bottomDock: LinearLayout
    private lateinit var mapControlsRow: LinearLayout
    private lateinit var bottomNavDock: SwipeDockFrameLayout
    private lateinit var bottomIconRow: LinearLayout
    private lateinit var fullScreenSwipeUpCatcher: View
    private var activeOpenNavTab: Int = -1
    /** Icon colour of the Filter tab while a filter is on (null = no filter). */
    private var filterTabTint: Int? = null
    private var isFullScreenMapMode: Boolean
        get() = viewModel.isFullScreenMap
        set(value) { viewModel.isFullScreenMap = value }
    private var isCompassVisible: Boolean = false
    private var isSwappingSheetInPlace: Boolean = false
    private lateinit var speedBadge: LinearLayout
    private lateinit var tvSpeedValue: TextView
    private lateinit var tvSpeedUnit: TextView
    private lateinit var rulerCard: LinearLayout
    private lateinit var btnRulerUndo: ImageButton
    private lateinit var tvRulerDistance: TextView
    private lateinit var tvRulerSubtitle: TextView
    private lateinit var btnRulerReset: TextView
    private lateinit var btnRulerArea: TextView
    private lateinit var btnRulerClose: ImageButton
    private lateinit var navBanner: LinearLayout
    private lateinit var tvNavArrow: TextView
    private lateinit var tvNavStepDist: TextView
    private lateinit var tvNavInstruction: TextView
    private lateinit var navBottomBar: LinearLayout
    private lateinit var tvNavEta: TextView
    private lateinit var tvNavMeta: TextView
    internal lateinit var btnNavVoice: ImageButton
    private lateinit var btnNavStop: ImageButton
    private lateinit var tvScaleLabel: TextView
    private lateinit var scaleBarLine: ScaleBarView
    private lateinit var scaleBarContainer: LinearLayout

    private lateinit var inScreenSheet: LinearLayout
    private lateinit var sheetDragHandle: View
    internal lateinit var sheetStickyHeader: LinearLayout
    private lateinit var sheetScrollView: androidx.core.widget.NestedScrollView
    internal lateinit var sheetContent: LinearLayout
    private lateinit var sheetBehavior: BottomSheetBehavior<LinearLayout>
    internal lateinit var pageOverlayContainer: FrameLayout

    private val viewModel: MapViewModel by viewModels()
    private var isActivityStarted = false
    private var isActivityResumed = false
    internal lateinit var offlineMaps: OfflineMapManager
    internal lateinit var regionMaps: RegionMapStore
    private var mapDownloadCard: MapDownloadCard? = null
    private var mapUpdateStrip: MapUpdateStrip? = null
    /** First start: the location question is open; its answer continues the first-start steps. */
    private var firstStartAskingLocation = false
    /** First start: move the map to the first location fix (until the user moves the map). */
    private var firstStartMoveToFix = false
    internal lateinit var repository: TerraSyncRepository
    internal val repo: SyncRepo get() = repository.syncRepo
    private lateinit var gpsController: GpsLocationController
    private lateinit var navigationController: NavigationController
    private lateinit var mapToolsController: MapToolsController
    private lateinit var pinCardController: PinCardSheetController
    private lateinit var placeDialogController: PlaceAndPinDialogController
    private lateinit var searchController: SearchController
    internal lateinit var placeSearch: PlaceSearchController
    /** Screen tour for the emulator screenshots (debug builds only; does nothing in release). */
    private val screenTour by lazy { ScreenTour(this) }
    internal lateinit var folderActionsController: FolderActionsController
    private lateinit var bookmarksPageController: BookmarksPageController
    private lateinit var pinsListController: PinsListController
    private lateinit var syncQueueSheetController: SyncQueueSheetController

    internal val layers: List<LayerItem> get() = viewModel.folderSnapshot.layers
    internal val pins: List<PinItem> get() = viewModel.folderSnapshot.pins
    internal val tracks: List<TrackItem> get() = viewModel.folderSnapshot.tracks
    private val pinById: Map<String, PinItem> get() = viewModel.folderSnapshot.pinById
    private val layerById: Map<String, LayerItem> get() = viewModel.folderSnapshot.layerById
    internal val pinsByLayerId: Map<String, List<PinItem>> get() = viewModel.folderSnapshot.pinsByLayerId
    private val tracksByLayerId: Map<String, List<TrackItem>> get() = viewModel.folderSnapshot.tracksByLayerId


    internal var visibleStatuses: MutableSet<String>
        get() = viewModel.visibleStatuses
        set(value) { viewModel.visibleStatuses = value }
    internal val isLiveConnected: Boolean
        get() = viewModel.folderSnapshot.isLiveConnected
    internal var mapStyleMode: MapStyleMode
        get() = viewModel.mapStyleMode
        set(value) { viewModel.mapStyleMode = value }
    internal var travelMode: TravelMode
        get() = viewModel.travelMode
        set(value) { viewModel.travelMode = value }
    internal var cachedScaleBarEnabled: Boolean = true
    internal var cachedSpeedUnit: SpeedUnit = SpeedUnit.METRIC
    internal var lastScaleLabel: String = ""
    internal var lastScaleWidthPx: Int = -1
    private var lastScaleZoom: Double = Double.NaN
    private var lastScaleLat: Double = Double.NaN
    private var isFollowingGps: Boolean
        get() = viewModel.isFollowingGps
        set(value) { viewModel.isFollowingGps = value }
    private var hasAutoZoomedInitial: Boolean
        get() = viewModel.hasAutoZoomedInitial
        set(value) { viewModel.hasAutoZoomedInitial = value }
    private var statusBarInsetTop = 0
    private var navBarInsetBottom = 0
    private var imeInsetBottom = 0
    private var sideInsetLeft = 0
    private var sideInsetRight = 0
    private var activeSheetPeekDp = 280
    internal var sheetQuickSelectPinId: String? = null
    internal var activePageCleanup: (() -> Unit)? = null
    /** The open page's own back step (e.g. leave select mode); returns true when it used the back press. */
    internal var activePageBackHandler: (() -> Boolean)? = null
    private var sheetOpenSeq: Int = 0
    private var isSheetPendingOpen: Boolean = false

    internal var hideSentPins: Boolean
        get() = viewModel.hideSentPins
        set(value) { viewModel.hideSentPins = value }
    internal var selectedTeamFilter: String
        get() = viewModel.selectedTeamFilter
        set(value) { viewModel.selectedTeamFilter = value }
    internal var folderColumnFilter: FolderColumnFilter?
        get() = viewModel.folderColumnFilter
        set(value) { viewModel.folderColumnFilter = value }
    private val isLassoMode: Boolean get() = viewModel.isLassoMode
    private val lassoPendingPinIds: List<String> get() = viewModel.lassoPendingPinIds
    internal var isRulerMode: Boolean
        get() = viewModel.isRulerMode
        set(value) { viewModel.isRulerMode = value }
    private val selectedPinId: String? get() = viewModel.selectedPinId
    internal val currentLocation: Location?
        get() = if (::gpsController.isInitialized) gpsController.currentLocation else null
    private val previewRoute: NavRoute? get() = viewModel.previewRoute
    private val activeNavRoute: NavRoute? get() = viewModel.activeNavRoute

    // Full-screen overlay stack
    internal val pageBackStack = mutableListOf<() -> Unit>()
    private var backCallback: OnBackPressedCallback? = null
    internal var liveBookmarksRefresh: (() -> Unit)? = null
    internal var livePinListRefresh: (() -> Unit)? = null
    internal var liveEditHistoryRefresh: (() -> Unit)? = null

    internal lateinit var supervisorOpsController: SupervisorOpsController
    internal lateinit var performanceTestController: PerformanceTestController

    internal lateinit var teamLiveController: TeamLiveController

    internal val kmlPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) handleImportUri(uri)
    }

    private val backupCreateLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        AppToast.show(this, "Creating TerraSync backup...")
        AppExecutors.batchIoExecutor.execute {
            val res = BackupManager.exportToUri(applicationContext, uri, getInstalledVersionName())
            AppExecutors.postMain {
                if (isFinishing || isDestroyed) return@postMain
                res.onSuccess { s ->
                    AppToast.show(this, "Backup saved (${s.layerCount} folders, ${s.pinCount} pins)", long = true)
                }.onFailure { e ->
                    AppToast.show(this, e.message ?: "Backup failed", long = true)
                }
            }
        }
    }

    private val backupRestoreLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        AppExecutors.batchIoExecutor.execute {
            val inspect = BackupManager.inspectBackupUri(applicationContext, uri)
            AppExecutors.postMain {
                if (isFinishing || isDestroyed) return@postMain
                inspect.onFailure { e ->
                    AppToast.show(this, e.message ?: AppStrings.invalidBackupFile(this), long = true)
                }.onSuccess { info ->
                    val dateStr = if (info.exportedAt > 0L) {
                        java.text.SimpleDateFormat("dd MMM yyyy HH:mm", java.util.Locale.US)
                            .format(java.util.Date(info.exportedAt))
                    } else AppStrings.unknownDate(this)
                    val counts = if (info.layerCount >= 0 && info.pinCount >= 0) {
                        AppStrings.backupCountsSummary(this, info.layerCount, info.pinCount)
                    } else AppStrings.localFoldersAndSettings(this)
                    showThemedDialog(
                        themedDialogBuilder(AppStrings.restoreBackupTitle(this))
                            .setMessage(AppStrings.restoreBackupMsg(this, dateStr, info.appVersion, counts))
                            .setPositiveButton(AppStrings.restoreBtn(this)) { _, _ ->
                                AppToast.show(this, AppStrings.restoringBackup(this))
                                AppExecutors.batchIoExecutor.execute {
                                    val res = BackupManager.restoreFromUri(applicationContext, uri)
                                    AppExecutors.postMain {
                                        if (isFinishing || isDestroyed) return@postMain
                                        res.onSuccess { restored ->
                                            visibleStatuses = DevicePrefs.getVisibleStatuses(this).toMutableSet()
                                            hideSentPins = DevicePrefs.isHideSentPins(this)
                                            selectedTeamFilter = DevicePrefs.getSelectedTeamFilter(this)
                                            viewModel.folderColumnFilter = DevicePrefs.getFolderColumnFilter(this)
                                            mapStyleMode = DevicePrefs.getMapStyleMode(this)
                                            travelMode = DevicePrefs.getTravelMode(this)
                                            cachedScaleBarEnabled = DevicePrefs.isScaleBarEnabled(this)
                                            cachedSpeedUnit = DevicePrefs.getSpeedUnit(this)
                                            lastScaleLabel = ""
                                            lastScaleWidthPx = -1
                                            UiAnimations.invalidateReducedMotionCache()
                                            RustCoreBridge.clearGeoPinsCache()
                                                                                applyMapChromeTheme()
                                            refreshLocalizedChrome()
                                            applyKeepAwakeFlag()
                                            applyLassoButtonVisibility()
                                            applyZoomButtonsVisibility()
                                            loadMapStyle()
                                            repository.refreshJoinedSync()
                                            repository.applyMergedFolders()
                                            renderMapData()
                                            AppToast.show(this, "Restored ${restored.layerCount} folders & ${restored.pinCount} pins", long = true)
                                        }.onFailure { e ->
                                            AppToast.show(this, e.message ?: "Restore failed", long = true)
                                        }
                                    }
                                }
                            }
                            .setNegativeButton("Cancel", null)
                            .create(),
                        true
                    )
                }
            }
        }
    }

    internal fun launchExportBackup() {
        runCatching { backupCreateLauncher.launch(BackupManager.suggestedFileName()) }
            .onFailure { AppToast.show(this, "Could not open file saver") }
    }

    internal fun launchRestoreBackup() {
        runCatching { backupRestoreLauncher.launch(arrayOf("*/*")) }
            .onFailure { AppToast.show(this, "Could not open file picker") }
    }

    private val locPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (firstStartAskingLocation) {
            firstStartAskingLocation = false
            continueFirstStart(granted)
            return@registerForActivityResult
        }
        if (granted) {
            if (!ensureLocationServiceOn()) return@registerForActivityResult
            startLiveGpsUpdates()
            if (::navigationController.isInitialized) navigationController.handleLocationPermissionGranted()
        } else {
            if (::navigationController.isInitialized) navigationController.onLocationPermissionDenied()
            AppToast.show(this, "Location permission denied")
        }
    }

    private var pendingBatteryExemptionAfterBgLoc = false

    private val bgLocPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ ->
        if (pendingBatteryExemptionAfterBgLoc) {
            pendingBatteryExemptionAfterBgLoc = false
            requestIgnoreBatteryOptimizations()
        }
    }

    internal fun requestIgnoreBatteryOptimizations() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.M) return
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:$packageName")
        }
        runCatching { startActivity(intent) }
            .onFailure { safeStartActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    }

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    internal fun ensureNotificationPermissionForDownloads() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun applyTransparentSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.clearFlags(
            WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or
                WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            run { window.navigationBarDividerColor = Color.TRANSPARENT }
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
            window.isStatusBarContrastEnforced = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyTransparentSystemBars()
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        val installedVer = getInstalledVersionName()
        val appUserAgent = "TerraSync/$installedVer (https://github.com/Thamirakkurd/TerraSync)"
        RoutingEngine.userAgent = appUserAgent
        RoutingEngine.appContext = applicationContext

        offlineMaps = OfflineMapManager.getInstance(this).apply { refreshAll() }
        regionMaps = RegionMapStore.getInstance(this).apply {
            // A map was downloaded, updated or deleted: draw the new set.
            setOnInstalledChanged {
                if (!isFinishing && !isDestroyed) {
                    loadMapStyle()
                    mapDownloadCard?.refresh()
                }
            }
        }
        repository = TerraSyncRepository(applicationContext).apply {
            onSnapshotUpdated = { snap ->
                if (!isFinishing && !isDestroyed) {
                    onRepositorySnapshotUpdated(snap)
                }
            }
        }
        LocalFolderStore.onWriteError = { err ->
            AppExecutors.postMain {
                if (!isFinishing && !isDestroyed) AppToast.show(this, AppStrings.localSaveFailed(this, err), long = true)
            }
        }
        LocalFolderStore.preloadAsync(applicationContext) {
            repository.applyMergedFolders()
        }
        AppExecutors.batchIoExecutor.execute {
            OfflineRoutingEngine.cleanupOrphanedTempFiles(applicationContext)
        }
        setContentView(R.layout.activity_main)

        visibleStatuses = DevicePrefs.getVisibleStatuses(this).toMutableSet()
        hideSentPins = DevicePrefs.isHideSentPins(this)
        selectedTeamFilter = DevicePrefs.getSelectedTeamFilter(this)
        viewModel.folderColumnFilter = DevicePrefs.getFolderColumnFilter(this)
        mapStyleMode = DevicePrefs.getMapStyleMode(this)
        travelMode = DevicePrefs.getTravelMode(this)
        cachedScaleBarEnabled = DevicePrefs.isScaleBarEnabled(this)
        cachedSpeedUnit = DevicePrefs.getSpeedUnit(this)

        bindViews()
        gpsController = GpsLocationController(
            context = this,
            viewModel = viewModel,
            getBackend = { mapBackend },
            speedBadge = speedBadge,
            tvSpeedValue = tvSpeedValue,
            tvSpeedUnit = tvSpeedUnit,
            btnLocate = btnLocate,
            isOverlayVisible = { ::pageOverlayContainer.isInitialized && pageOverlayContainer.visibility == View.VISIBLE },
            isActivityStarted = { isActivityStarted },
            isActivityResumed = { isActivityResumed },
            currentPalette = ::currentPalette,
            themedDialogBuilder = ::themedDialogBuilder,
            showThemedDialog = ::showThemedDialog,
            getCachedSpeedUnit = { cachedSpeedUnit }
        )

        val root = findViewById<ViewGroup>(R.id.rootContainer)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val navOnly = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            statusBarInsetTop = sys.top
            navBarInsetBottom = navOnly.bottom
            imeInsetBottom = ime.bottom
            sideInsetLeft = sys.left
            sideInsetRight = sys.right
            val isLayoutRtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val insetStart = if (isLayoutRtl) sideInsetRight else sideInsetLeft
            val insetEnd = if (isLayoutRtl) sideInsetLeft else sideInsetRight
            (topCluster.layoutParams as ViewGroup.MarginLayoutParams).apply {
                topMargin = statusBarInsetTop + dp(12)
                marginStart = insetStart + dp(14)
                marginEnd = insetEnd + dp(14)
            }
            (navBanner.layoutParams as ViewGroup.MarginLayoutParams).apply {
                topMargin = statusBarInsetTop + dp(12)
                marginStart = insetStart + dp(14)
                marginEnd = insetEnd + dp(14)
            }
            (bottomDock.layoutParams as ViewGroup.MarginLayoutParams).apply {
                bottomMargin = maxOf(navBarInsetBottom, dp(12)) + dp(10)
                marginStart = insetStart
                marginEnd = insetEnd
            }
            (fullScreenSwipeUpCatcher.layoutParams as ViewGroup.MarginLayoutParams).apply {
                height = maxOf(navBarInsetBottom, dp(14)) + dp(28)
            }
            (inScreenSheet.layoutParams as ViewGroup.MarginLayoutParams).apply {
                topMargin = 0
                marginStart = insetStart
                marginEnd = insetEnd
            }
            val maxSheetH = (resources.displayMetrics.heightPixels - statusBarInsetTop - dp(12)).coerceAtLeast(dp(240))
            if (::sheetBehavior.isInitialized) {
                sheetBehavior.maxHeight = maxSheetH
            }
            applySheetBottomInset(maxOf(navBarInsetBottom, imeInsetBottom))
            applyPageBottomInset(maxOf(navBarInsetBottom, imeInsetBottom))
            topCluster.requestLayout()
            navBanner.requestLayout()
            bottomDock.requestLayout()
            fullScreenSwipeUpCatcher.requestLayout()
            inScreenSheet.requestLayout()
            if (imeInsetBottom > 0 && ::sheetBehavior.isInitialized && sheetBehavior.state != BottomSheetBehavior.STATE_HIDDEN) {
                if (sheetBehavior.state != BottomSheetBehavior.STATE_EXPANDED) {
                    sheetBehavior.state = BottomSheetBehavior.STATE_EXPANDED
                }
                if (::sheetScrollView.isInitialized) {
                    sheetScrollView.post { sheetScrollView.fullScroll(View.FOCUS_DOWN) }
                    sheetScrollView.postDelayed({
                        if (!isFinishing && !isDestroyed) sheetScrollView.fullScroll(View.FOCUS_DOWN)
                    }, 120L)
                }
            }
            insets
        }

        UiAnimations.attachImePaddingGlide(
            inScreenSheet,
            navBottomProvider = { navBarInsetBottom },
            restingBottomProvider = { maxOf(navBarInsetBottom, imeInsetBottom) },
            applyBottom = ::applySheetBottomInset
        )
        UiAnimations.attachImePaddingGlide(
            pageOverlayContainer,
            navBottomProvider = { navBarInsetBottom },
            restingBottomProvider = { maxOf(navBarInsetBottom, imeInsetBottom) },
            applyBottom = ::applyPageBottomInset
        )

        sheetBehavior = BottomSheetBehavior.from(inScreenSheet).apply {
            state = BottomSheetBehavior.STATE_HIDDEN
            isHideable = true
            isFitToContents = true
            skipCollapsed = false
            maxHeight = (resources.displayMetrics.heightPixels - statusBarInsetTop - dp(12)).coerceAtLeast(dp(240))
            addBottomSheetCallback(object : BottomSheetBehavior.BottomSheetCallback() {
                override fun onStateChanged(bottomSheet: View, newState: Int) {
                    if (newState == BottomSheetBehavior.STATE_HIDDEN) {
                        isSheetPendingOpen = false
                        sheetQuickSelectPinId = null
                        clearSheetStickyHeader()
                        clearSelectedMarker()
                        if (::navigationController.isInitialized) navigationController.cancelPreviewOnSheetClosed()
                        if (activeNavRoute == null) {
                            resetMapPadding()
                        }
                        if (!isFullScreenMapMode) {
                            bottomDock.translationY = 0f
                            UiAnimations.fadeShow(bottomDock, 165L)
                        }
                        // Category search: closing a place card goes back to its list.
                        if (::placeSearch.isInitialized) placeSearch.onSheetHidden(activeNavRoute != null)
                    } else if ((newState == BottomSheetBehavior.STATE_COLLAPSED || newState == BottomSheetBehavior.STATE_EXPANDED) &&
                        !isRulerMode && !isLassoMode && activeNavRoute == null
                    ) {
                        bottomDock.animate().cancel()
                        bottomDock.alpha = 0f
                        bottomDock.translationY = 0f
                        bottomDock.visibility = View.GONE
                    }
                }
                override fun onSlide(bottomSheet: View, slideOffset: Float) {
                    if (UiAnimations.isReducedMotion(this@MainActivity)) return
                    if (isSwappingSheetInPlace || isFullScreenMapMode || isRulerMode || isLassoMode || activeNavRoute != null) return
                    bottomDock.animate().cancel()
                    if (slideOffset < -0.15f) {
                        val reveal = ((-slideOffset - 0.15f) / 0.85f).coerceIn(0f, 1f)
                        if (bottomDock.visibility != View.VISIBLE) {
                            bottomDock.visibility = View.VISIBLE
                        }
                        bottomDock.alpha = reveal
                        bottomDock.translationY = (1f - reveal) * dp(14)
                    } else if (bottomDock.visibility == View.VISIBLE) {
                        bottomDock.alpha = 0f
                        bottomDock.visibility = View.INVISIBLE
                    }
                }
            })
        }

        navigationController = NavigationController(
            activity = this,
            viewModel = viewModel,
            getBackend = { mapBackend },
            gpsController = gpsController,
            topCluster = topCluster,
            routeFromBanner = routeFromBanner,
            tvRouteFromText = tvRouteFromText,
            navBanner = navBanner,
            tvNavArrow = tvNavArrow,
            tvNavStepDist = tvNavStepDist,
            tvNavInstruction = tvNavInstruction,
            navBottomBar = navBottomBar,
            tvNavEta = tvNavEta,
            tvNavMeta = tvNavMeta,
            bottomDock = bottomDock,
            bottomNavDock = bottomNavDock,
            btnRuler = btnRuler,
            btnLasso = btnLasso,
            sheetContent = sheetContent,
            sheetBehavior = sheetBehavior,
            undoController = undoController,
            dp = ::dp,
            currentPalette = ::currentPalette,
            isActivityAlive = { !isFinishing && !isDestroyed },
            isActivityResumed = { isActivityResumed },
            getCachedSpeedUnit = { cachedSpeedUnit },
            launchLocationPermission = {
                locPermLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            },
            clearSheetStickyHeader = ::clearSheetStickyHeader,
            clearQuickSelectPinId = { sheetQuickSelectPinId = null },
            showInScreenSheet = ::showInScreenSheet,
            hideInScreenSheet = ::hideInScreenSheet,
            safeStartActivity = ::safeStartActivity,
            applyKeepAwakeFlag = ::applyKeepAwakeFlag,
            applyLassoButtonVisibility = ::applyLassoButtonVisibility,
            applyZoomButtonsVisibility = ::applyZoomButtonsVisibility,
            dismissToolsForNav = {
                if (::placeSearch.isInitialized) placeSearch.exit()
                if (isFullScreenMapMode) setFullScreenMapMode(false, animate = false)
                if (isLassoMode) toggleLassoMode(false)
                if (isRulerMode) toggleRulerMode(false)
            }
        ).apply { initTts() }

        mapToolsController = MapToolsController(
            activity = this,
            viewModel = viewModel,
            getBackend = { mapBackend },
            gpsController = gpsController,
            mapView = vtmMapContainer,
            lassoOverlay = lassoOverlay,
            lassoCard = lassoCard,
            tvLassoTitle = tvLassoTitle,
            tvLassoSubtitle = tvLassoSubtitle,
            btnLassoModeToggle = btnLassoModeToggle,
            btnLassoMarkSent = btnLassoMarkSent,
            btnLassoDispatch = btnLassoDispatch,
            btnLassoStatus = btnLassoStatus,
            btnLassoRedraw = btnLassoRedraw,
            btnLassoUndo = btnLassoUndo,
            btnLassoReset = btnLassoReset,
            rulerCard = rulerCard,
            btnRulerUndo = btnRulerUndo,
            tvRulerDistance = tvRulerDistance,
            tvRulerSubtitle = tvRulerSubtitle,
            btnRulerReset = btnRulerReset,
            btnRulerArea = btnRulerArea,
            btnSentToggle = btnSentToggle,
            bottomDock = bottomDock,
            bottomNavDock = bottomNavDock,
            pageOverlayContainer = pageOverlayContainer,
            undoController = undoController,
            dp = ::dp,
            currentPalette = ::currentPalette,
            themedDialogBuilder = ::themedDialogBuilder,
            showThemedDialog = ::showThemedDialog,
            isActivityAlive = { !isFinishing && !isDestroyed },
            getInsetsTopBottom = { statusBarInsetTop to navBarInsetBottom },
            getSpeedUnit = { DevicePrefs.getSpeedUnit(this@MainActivity) },
            updateFilterIconTint = ::updateFilterIconTint,
            applyMapChromeTheme = ::applyMapChromeTheme,
            isFullScreenMapMode = { isFullScreenMapMode },
            setFullScreenMapMode = ::setFullScreenMapMode,
            hideInScreenSheet = ::hideInScreenSheet,
            isSheetHidden = { sheetBehavior.state == BottomSheetBehavior.STATE_HIDDEN },
            closeFullPage = ::closeFullPage,
            showPinCard = { pin, animateSwap -> showPinCard(pin, animateSwap = animateSwap) },
            showTappedPlaceCard = ::showTappedPlaceCard,
            onReverseGeocodeResult = { _, bestTitle, bestSub, distShort ->
                if (::placeDialogController.isInitialized) {
                    placeDialogController.updateReverseGeocodeViews(bestTitle, bestSub, distShort)
                }
            },
            onJoinShareCode = ::joinShareCode,
            onImportUri = ::handleImportUri
        )

        pinCardController = PinCardSheetController(
            activity = this,
            viewModel = viewModel,
            repository = repository,
            sheetContent = sheetContent,
            undoController = undoController,
            dp = ::dp,
            currentPalette = ::currentPalette,
            themedDialogBuilder = ::themedDialogBuilder,
            showThemedDialog = ::showThemedDialog,
            hideSoftKeyboard = ::hideSoftKeyboard,
            clearSheetStickyHeader = ::clearSheetStickyHeader,
            clearQuickSelectPinId = { sheetQuickSelectPinId = null },
            showInScreenSheet = { peekDp, inPlace, expandToFit -> showInScreenSheet(peekDp, inPlace, expandToFit) },
            hideInScreenSheet = ::hideInScreenSheet,
            safeStartActivity = { intent, msg -> safeStartActivity(intent, msg) },
            copyToClipboard = ::copyToClipboard,
            findExactStackedPins = ::findExactStackedPins,
            renderSelectedMarker = { mapBackend?.syncOverlays() },
            renderMapData = ::renderMapData,
            updateSentToggleUi = ::updateSentToggleUi,
            getCurrentLocation = { currentLocation },
            openRoutePreview = { lat, lng, title, mode -> openRoutePreview(lat, lng, title, mode) },
            setRouteOrigin = ::setRouteOrigin,
            showFieldQuickSelectSheet = { pin, isIssue -> placeDialogController.showFieldQuickSelectSheet(pin, isIssue) },
            showEditPinDialog = { pin -> placeDialogController.showEditPinDialog(pin) },
            notifySyncError = ::notifySyncError,
            openPinEditHistory = { pin ->
                val layer = viewModel.folderSnapshot.layerById[pin.layerId]
                if (layer != null) {
                    hideInScreenSheet()
                    openFullPage { buildEditHistoryPage(layer, onlyPinId = pin.id) }
                }
            }
        ).apply {
            onJumpToNearestPending = { excludeId ->
                mapToolsController.jumpToNearestPendingPin(excludeId)
            }
        }

        placeDialogController = PlaceAndPinDialogController(
            activity = this,
            viewModel = viewModel,
            repository = repository,
            sheetStickyHeader = sheetStickyHeader,
            sheetScrollView = sheetScrollView,
            sheetContent = sheetContent,
            sheetBehavior = sheetBehavior,
            dp = ::dp,
            currentPalette = ::currentPalette,
            themedDialogBuilder = ::themedDialogBuilder,
            showThemedDialog = ::showThemedDialog,
            isActivityAlive = { !isFinishing && !isDestroyed },
            hideSoftKeyboard = ::hideSoftKeyboard,
            clearSheetStickyHeader = ::clearSheetStickyHeader,
            setQuickSelectPinId = { id -> sheetQuickSelectPinId = id },
            showInScreenSheet = { peekDp, inPlace, expandToFit -> showInScreenSheet(peekDp, inPlace, expandToFit) },
            hideInScreenSheet = ::hideInScreenSheet,
            safeStartActivity = { intent, msg -> safeStartActivity(intent, msg) },
            copyToClipboard = ::copyToClipboard,
            makePinShareMessage = { name, lat, lng, pinId -> pinCardController.makePinShareMessage(name, lat, lng, pinId) },
            getCurrentLocation = { currentLocation },
            openRoutePreview = { lat, lng, title, mode -> openRoutePreview(lat, lng, title, mode) },
            setRouteOrigin = ::setRouteOrigin,
            ensurePinVisibleOnMap = ::ensurePinVisibleOnMap,
            renderMapData = ::renderMapData,
            showStatusUndo = pinCardController::showStatusUndo,
            showPinCard = { pin, animateSwap, swapForward -> pinCardController.showPinCard(pin, animateSwap, swapForward) },
            notifySyncError = ::notifySyncError
        )

        searchController = SearchController(
            activity = this,
            gpsController = gpsController,
            dp = ::dp,
            currentPalette = ::currentPalette,
            getCachedSpeedUnit = { cachedSpeedUnit },
            isActivityAlive = { !isFinishing && !isDestroyed },
            hideSoftKeyboard = ::hideSoftKeyboard,
            makePageFrame = { title, onBack, rightAction, scrollable -> makePageFrame(title, onBack, rightAction, scrollable) },
            closeFullPage = ::closeFullPage,
            setActivePageCleanup = { cleanup -> activePageCleanup = cleanup },
            ensurePinVisibleOnMap = ::ensurePinVisibleOnMap,
            selectPinAndOpenCard = { pin, zoomIfFar -> selectPinAndOpenCard(pin, zoomIfFar) },
            selectCoordinateOnMap = { latLng, explicitTitle, fallbackSub, zoomTo ->
                selectCoordinateOnMap(latLng, explicitTitle, fallbackSub, zoomTo)
            },
            getMapCenter = { mapBackend?.getCenterLatLng()?.let { LatLng(it.first, it.second) } },
            onCategoryChosen = { cat -> placeSearch.show(cat) }
        )

        placeSearch = PlaceSearchController(
            activity = this,
            sheetContent = sheetContent,
            dp = ::dp,
            currentPalette = ::currentPalette,
            getMapBackend = { mapBackend },
            getCurrentLocation = { currentLocation },
            getTravelMode = { travelMode },
            clearSheetStickyHeader = ::clearSheetStickyHeader,
            showInScreenSheet = { peekDp, inPlace, expandToFit -> showInScreenSheet(peekDp, inPlace, expandToFit) },
            hideInScreenSheet = ::hideInScreenSheet,
            openRoutePreview = { lat, lng, title, mode -> openRoutePreview(lat, lng, title, mode) },
            selectCoordinateOnMap = { latLng, explicitTitle, fallbackSub, zoomTo ->
                selectCoordinateOnMap(latLng, explicitTitle, fallbackSub, zoomTo)
            },
            openOfflineMaps = {
                activeOpenNavTab = 2
                syncNavDockPills()
                openFullPage(::buildSettingsPage)
                openSettingsSection(SettingsSection.OFFLINE_CACHE)
            },
            isActivityAlive = { !isFinishing && !isDestroyed }
        )

        folderActionsController = FolderActionsController(
            activity = this,
            viewModel = viewModel,
            repository = repository,
            dp = ::dp,
            currentPalette = ::currentPalette,
            themedDialogBuilder = ::themedDialogBuilder,
            showThemedDialog = ::showThemedDialog,
            isActivityAlive = { !isFinishing && !isDestroyed },
            safeStartActivity = { intent, msg -> safeStartActivity(intent, msg) },
            showDailyReport = { layer, layerPins, layerTracks, badge ->
                showDailyWhatsAppReportDialog(layer, layerPins, layerTracks, badge)
            },
            refreshJoinedSync = ::refreshJoinedSync,
            collectLayerLatLngs = ::collectLayerLatLngs,
            zoomToKmlBounds = { pts, layerId -> zoomToKmlBounds(pts, layerId) },
            notifySyncError = ::notifySyncError
        )

        pinsListController = PinsListController(
            activity = this,
            viewModel = viewModel,
            repository = repository,
            dp = ::dp,
            currentPalette = ::currentPalette,
            themedDialogBuilder = ::themedDialogBuilder,
            showThemedDialog = ::showThemedDialog,
            getCachedSpeedUnit = { cachedSpeedUnit },
            getCurrentLocation = { currentLocation },
            isActivityAlive = { !isFinishing && !isDestroyed },
            getPageBackStack = { pageBackStack },
            setPageBackHandler = { fn -> activePageBackHandler = fn },
            makePageFrame = { title, onBack, rightAction, scrollable -> makePageFrame(title, onBack, rightAction, scrollable) },
            pushSubPage = ::pushSubPage,
            popSubPage = ::popSubPage,
            closeFullPage = ::closeFullPage,
            setLivePinListRefresh = { fn -> livePinListRefresh = fn },
            openEditHistoryPage = { layer -> buildEditHistoryPage(layer) },
            ensurePinVisibleOnMap = ::ensurePinVisibleOnMap,
            selectPinAndOpenCard = { pin, zoomIfFar -> selectPinAndOpenCard(pin, zoomIfFar) },
            collectLayerLatLngs = ::collectLayerLatLngs,
            zoomToKmlBounds = { pts, layerId -> zoomToKmlBounds(pts, layerId) },
            updateSentToggleUi = ::updateSentToggleUi,
            renderMapData = ::renderMapData,
            notifySyncError = ::notifySyncError
        )

        bookmarksPageController = BookmarksPageController(
            activity = this,
            viewModel = viewModel,
            repository = repository,
            folderActions = folderActionsController,
            searchController = searchController,
            gpsController = gpsController,
            dp = ::dp,
            currentPalette = ::currentPalette,
            getCachedSpeedUnit = { cachedSpeedUnit },
            getInsetsLTRB = {
                intArrayOf(sideInsetLeft, statusBarInsetTop, sideInsetRight, maxOf(navBarInsetBottom, imeInsetBottom))
            },
            isActivityAlive = { !isFinishing && !isDestroyed },
            hideSoftKeyboard = ::hideSoftKeyboard,
            pushSubPage = ::pushSubPage,
            popSubPage = ::popSubPage,
            closeFullPage = ::closeFullPage,
            setLiveBookmarksRefresh = { fn -> liveBookmarksRefresh = fn },
            setPageBackHandler = { fn -> activePageBackHandler = fn },
            setActivePageCleanup = { cleanup -> activePageCleanup = cleanup },
            launchKmlPicker = { kmlPicker.launch(arrayOf("*/*")) },
            openPinsListPage = { title, sourcePins, layer -> pinsListController.buildPinsListPage(title, sourcePins, layer) },
            openEditHistoryPage = { layer -> buildEditHistoryPage(layer) },
            showDailyReport = { layer, layerPins, layerTracks ->
                showDailyWhatsAppReportDialog(layer, layerPins, layerTracks)
            },
            renderMapData = ::renderMapData,
            collectLayerLatLngs = ::collectLayerLatLngs,
            zoomToKmlBounds = { pts, layerId -> zoomToKmlBounds(pts, layerId) },
            refreshJoinedSync = ::refreshJoinedSync
        )

        syncQueueSheetController = SyncQueueSheetController(
            activity = this,
            viewModel = viewModel,
            repository = repository,
            dp = ::dp,
            currentPalette = ::currentPalette,
            isActivityAlive = { !isFinishing && !isDestroyed },
            refreshJoinedSync = ::refreshJoinedSync
        )

        supervisorOpsController = SupervisorOpsController(
            activity = this,
            viewModel = viewModel,
            repository = repository,
            notifySyncError = ::notifySyncError,
            getCurrentLocation = { currentLocation },
            openRoutePreview = { lat, lng, title, mode -> navigationController.openRoutePreview(lat, lng, title, mode) },
            selectPinAndOpenCard = { pin, zoom -> selectPinAndOpenCard(pin, zoom) },
            dp = ::dp,
            currentPalette = ::currentPalette,
            themedDialogBuilder = ::themedDialogBuilder,
            showThemedDialog = ::showThemedDialog,
            closeFullPage = ::closeFullPage,
            makePageFrame = { title, onBack, rightAction, scrollable -> makePageFrame(title, onBack, rightAction, scrollable) },
            safeStartActivity = { intent, msg -> safeStartActivity(intent, msg) }
        )
        folderActionsController.onSplitIntoTeams = { layer, layerPins ->
            supervisorOpsController.showSplitIntoTeamsDialog(layer, layerPins)
        }
        bookmarksPageController.onOpenShiftDashboard = { name, lp, pend, onBack ->
            supervisorOpsController.buildShiftDashboardPage(name, lp, pend, onBack)
        }
        bookmarksPageController.onOpenAuditAnomalies = { name, lp, onBack ->
            supervisorOpsController.buildAuditAndBulkTapPage(name, lp, onBack)
        }
        bookmarksPageController.onOptimizeFolderRoute = { layer, lp ->
            supervisorOpsController.showFolderSmartRouteDialog(layer, lp)
        }
        bookmarksPageController.onSplitFolderTeams = { layer, lp ->
            supervisorOpsController.showSplitIntoTeamsDialog(layer, lp)
        }
        val folderMapFilter = FolderMapFilterController(
            activity = this,
            viewModel = viewModel,
            themedDialogBuilder = ::themedDialogBuilder,
            showThemedDialog = { dlg, destructive -> showThemedDialog(dlg, destructive) },
            isActivityAlive = { !isFinishing && !isDestroyed },
            onFilterChanged = { layer, filter, matching ->
                updateSentToggleUi()
                updateFilterIconTint()
                if (filter == null) {
                    renderMapData()
                    AppToast.show(this, AppStrings.folderFilterCleared(this))
                } else {
                    closeFullPage()
                    renderMapData()
                    zoomToKmlBounds(collectLayerLatLngs(matching, emptyList()), layer.id)
                    AppToast.show(this, AppStrings.folderFilterShowing(this, matching.size))
                }
            }
        )
        bookmarksPageController.onOpenFolderMapFilter = { layer -> folderMapFilter.open(layer) }
        teamLiveController = TeamLiveController(
            activity = this,
            repository = repository,
            getBackend = { mapBackend },
            dp = ::dp,
            currentPalette = ::currentPalette,
            makePageFrame = { title, onBack, rightAction, scrollable -> makePageFrame(title, onBack, rightAction, scrollable) },
            themedDialogBuilder = ::themedDialogBuilder,
            showThemedDialog = { dlg, destructive -> showThemedDialog(dlg, destructive) },
            hasLocationPermission = ::hasLocationPermission,
            requestLocationPermission = {
                locPermLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            },
            requestBackgroundLocationPermission = { thenAskBattery ->
                pendingBatteryExemptionAfterBgLoc = thenAskBattery
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    runCatching { bgLocPermLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }
                        .onFailure {
                            safeStartActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.parse("package:$packageName")
                                }
                            )
                            if (pendingBatteryExemptionAfterBgLoc) {
                                pendingBatteryExemptionAfterBgLoc = false
                                requestIgnoreBatteryOptimizations()
                            }
                        }
                } else if (thenAskBattery) {
                    pendingBatteryExemptionAfterBgLoc = false
                    requestIgnoreBatteryOptimizations()
                }
            },
            requestBatteryExemption = ::requestIgnoreBatteryOptimizations,
            ensureNotificationPermission = ::ensureNotificationPermissionForDownloads,
            focusOnMap = { lat, lng ->
                closeFullPage()
                mapBackend?.setCamera(lat, lng, 16.0, animate = true)
            },
            isActivityAlive = { !isFinishing && !isDestroyed }
        )
        bookmarksPageController.teamLive = teamLiveController
        performanceTestController = PerformanceTestController(
            activity = this,
            getBackend = { mapBackend },
            getVisiblePins = ::getVisiblePins,
            isNavigating = { viewModel.activeNavRoute != null },
            stopFollowingGps = {
                if (isFollowingGps) {
                    isFollowingGps = false
                    updateLocationIconTint()
                    syncGpsPollingProfile()
                }
            },
            closeFullPage = { closeFullPage() },
            appVersion = { getInstalledVersionName() },
            themedDialogBuilder = ::themedDialogBuilder,
            showThemedDialog = { dlg, destructive -> showThemedDialog(dlg, destructive) },
            isActivityAlive = { !isFinishing && !isDestroyed }
        )
        repository.addSnapshotListener { snap ->
            if (::teamLiveController.isInitialized && !isFinishing && !isDestroyed) teamLiveController.onSnapshot(snap)
        }
        repository.addSnapshotListener { snap ->
            if (::supervisorOpsController.isInitialized) {
                supervisorOpsController.onSnapshotUpdated(snap)
            }
        }

        gpsController.hasPendingRouteRequest = { navigationController.pendingRouteReq != null }
        gpsController.onPendingRouteCheck = { loc ->
            navigationController.handlePendingRouteOnFix(loc)
            if (firstStartMoveToFix) {
                firstStartMoveToFix = false
                mapBackend?.setCamera(loc.latitude, loc.longitude, FIRST_START_ZOOM, animate = true)
            }
        }
        gpsController.onActiveNavigationLocation = { loc, route, dest -> navigationController.updateNavigationProgress(loc, route, dest) }

        applyMapChromeTheme()
        refreshLocalizedChrome()
        applyKeepAwakeFlag()

        setupClickListeners()
        setupBackNavigation()

        vtmMapContainer.visibility = View.VISIBLE
        val vtm = VtmBackend(
                context = this,
                container = vtmMapContainer,
                getStyleMode = { mapStyleMode },
                isDarkTheme = { isDarkMapUi() },
                getVisiblePins = ::getVisiblePins,
                getSelectedPin = { viewModel.selectedPinId?.let { viewModel.folderSnapshot.pinById[it] } },
                getTracks = { viewModel.folderSnapshot.tracks to DevicePrefs.getHiddenLayerIds(this) },
                getRouteOverlay = {
                    val active = viewModel.activeNavRoute
                    val route = active ?: viewModel.previewRoute
                    val trimmed = if (::navigationController.isInitialized) navigationController.activeNavTrimmedGeom else null
                    val geom = if (active != null && (trimmed?.size ?: 0) >= 2) trimmed else route?.geometry
                    val mode = route?.mode ?: viewModel.travelMode
                    VtmBackend.RouteOverlay(
                        geometry = geom,
                        colorHex = mode.routeColorHex,
                        walking = mode == TravelMode.WALKING,
                        etaLabel = if (active == null && route != null) formatEtaDuration(route.totalDurationSeconds) else null
                    )
                },
                getRulerPoints = { viewModel.rulerPoints },
                getGpsPose = { if (::gpsController.isInitialized) gpsController.currentPoseOrNull() else null },
                isRulerMode = { isRulerMode },
                isRulerAreaMode = { viewModel.isRulerAreaMode },
                onPinTapped = { pin ->
                    selectPinAndOpenCard(pin, zoomIfFar = false)
                    mapBackend?.renderMapData()
                },
                onMapTapped = { lat, lng ->
                    if (activeNavRoute != null) return@VtmBackend
                    if (isRulerMode) {
                        mapToolsController.addRulerPoint(LatLng(lat, lng))
                    } else if (isFullScreenMapMode) {
                        setFullScreenMapMode(false, true)
                    } else if (!isLassoMode) {
                        selectCoordinateOnMap(LatLng(lat, lng), explicitTitle = null)
                    }
                },
                onMapLongPressed = { lat, lng ->
                    if (activeNavRoute == null && !isRulerMode && !isLassoMode) {
                        placeDialogController.showAddPinDialog(LatLng(lat, lng))
                    }
                },
                onCameraChanged = { bearing ->
                    updateScaleBar()
                    updateCompassForBearing(bearing, animate = true)
                    mapDownloadCard?.onCameraChanged()
                    if (isLassoMode && lassoPendingPinIds.isNotEmpty()) {
                        mapToolsController.clearLassoSelection()
                    }
                },
                onPlaceMarkerTapped = { place -> if (::placeSearch.isInitialized) placeSearch.onMarkerTapped(place) },
                onUserMovedMap = {
                    // The user is choosing a place: the first fix no longer moves the map there.
                    firstStartMoveToFix = false
                    if (::performanceTestController.isInitialized) performanceTestController.onUserTouchedMap()
                    // Dragging the map ends GPS follow, so the next fix no longer pulls the view back.
                    if (isFollowingGps) {
                        isFollowingGps = false
                        updateLocationIconTint()
                        syncGpsPollingProfile()
                    }
                }
            )
        // A new install starts on the world overview until the location is known (or the user
        // picks a place), so no map is offered for the wrong place.
        if (DevicePrefs.isOperatorSetupDone(this)) vtm.attach(36.8669, 42.9900, 11.0)
        else vtm.attach(WORLD_VIEW_LAT, WORLD_VIEW_LNG, WORLD_VIEW_ZOOM)
        mapBackend = vtm
        mapDownloadCard = MapDownloadCard(
            context = this,
            root = findViewById(R.id.rootContainer),
            bottomDock = findViewById(R.id.bottomDock),
            store = regionMaps,
            getCenter = { mapBackend?.getCenterLatLng() },
            getZoom = { mapBackend?.getZoom() },
            shouldHide = { mapStyleMode == MapStyleMode.SATELLITE || activeNavRoute != null || isRulerMode || isLassoMode },
            isDark = { isDarkMapUi() },
            ensureNotificationPermission = ::ensureNotificationPermissionForDownloads,
            themedDialogBuilder = ::themedDialogBuilder,
            showThemedDialog = { dlg, destructive -> showThemedDialog(dlg, destructive) }
        )
        mapDownloadCard?.refresh()
        mapUpdateStrip = MapUpdateStrip(
            context = this,
            topCluster = topCluster,
            store = regionMaps,
            isDark = { isDarkMapUi() },
            cardShowingId = { mapDownloadCard?.shownId() }
        )
        checkForMapUpdates()
        updateScaleBar()
        mapToolsController.consumePendingSharedPinOnMapReady()

        refreshJoinedSync()
        if (!screenTour.handle(intent)) handleDeepLinkIntent(intent)
        if (!DevicePrefs.isOperatorSetupDone(this)) {
            window.decorView.post {
                if (!isFinishing && !isDestroyed && !DevicePrefs.isOperatorSetupDone(this)) {
                    startFirstStart()
                }
            }
        } else {
            AppUpdateChecker.checkForUpdate(
                activity = this,
                themedDialogBuilder = ::themedDialogBuilder,
                showThemedDialog = { dlg, destructive -> showThemedDialog(dlg, destructive) },
                isActivityAlive = { !isFinishing && !isDestroyed },
                currentPalette = ::currentPalette
            )
        }
    }

    /**
     * First start, in this order: location (one line on why) -> Field Operator Stamp -> the map
     * moves to where the user is and the download card offers the map for that place. Without
     * location the map stays on the world overview and the user picks the place.
     */
    private fun startFirstStart() {
        if (hasLocationPermission()) {
            continueFirstStart(locationAllowed = true)
            return
        }
        showThemedDialog(
            themedDialogBuilder(AppStrings.firstLocationTitle(this))
                .setMessage(AppStrings.firstLocationMsg(this))
                .setCancelable(false)
                .setPositiveButton(AppStrings.continueBtn(this)) { _, _ ->
                    firstStartAskingLocation = true
                    locPermLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }
                .create()
        )
    }

    private fun continueFirstStart(locationAllowed: Boolean) {
        if (isFinishing || isDestroyed) return
        if (locationAllowed) startLiveGpsUpdates()
        showFirstInstallOperatorDialog(onClosed = {
            if (!locationAllowed || isFinishing || isDestroyed) return@showFirstInstallOperatorDialog
            val loc = currentLocation
            if (loc != null) {
                mapBackend?.setCamera(loc.latitude, loc.longitude, FIRST_START_ZOOM, animate = true)
            } else {
                firstStartMoveToFix = true
                ensureLocationServiceOn()
            }
        })
    }

    internal fun themedDialogBuilder(title: String): AlertDialog.Builder {
        val p = currentPalette()
        return AlertDialog.Builder(this)
            .setCustomTitle(DesignSystem.createThemedDialogTitle(this, title, p))
    }

    internal fun showThemedDialog(dlg: AlertDialog, destructivePositive: Boolean = false): AlertDialog {
        val p = currentPalette()
        dlg.show()
        DesignSystem.styleAlertDialog(this, dlg, p, destructivePositive = destructivePositive)
        return dlg
    }

    private fun showFirstInstallOperatorDialog(onClosed: (() -> Unit)? = null) {
        val p = currentPalette()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(4))
        }
        box.addView(TextView(this).apply {
            text = "تیما خو بنڤیسە"
            textSize = 15f
            textDirection = View.TEXT_DIRECTION_RTL
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.accentPrimary)
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = GradientDrawable().apply {
                setColor(p.accentPrimarySoft)
                cornerRadius = dp(10).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.START
                bottomMargin = dp(10)
            }
        })
        box.addView(TextView(this).apply {
            text = "Enter your operator or team name (e.g. Team 212, Ali, Supervisor) so every pin edit and cloud submission is stamped accurately."
            textSize = 13.5f
            setLineSpacing(dp(2).toFloat(), 1.08f)
            setTextColor(p.textSecondary)
            setPadding(0, 0, 0, dp(14))
        })

        val etName = DesignSystem.createThemedEditText(this, p, "Operator or Team Name").apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        }
        box.addView(etName)

        val baseDeviceStamp = DevicePrefs.getDeviceStamp(this)
        val devIdShort = DevicePrefs.getDeviceId(this).take(6)
        val tvPreview = TextView(this).apply {
            text = "Preview: $baseDeviceStamp"
            textSize = 11.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            setTextColor(p.accentPrimary)
            setTypeface(null, Typeface.BOLD)
            DesignSystem.applyTabularNumerals(this)
            setPadding(dp(4), dp(10), dp(4), dp(4))
        }
        box.addView(tvPreview)

        etName.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val typed = s?.toString()?.trim().orEmpty()
                tvPreview.text = if (typed.isNotBlank()) {
                    "Preview: $typed • #$devIdShort"
                } else {
                    "Preview: $baseDeviceStamp"
                }
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        val dlgScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(box)
        }
        val dlg = themedDialogBuilder("Field Operator Stamp")
            .setView(dlgScroll)
            .setCancelable(false)
            .setPositiveButton("Save & Continue", null)
            .setNegativeButton("Skip for now") { _, _ ->
                DevicePrefs.setOperatorSetupDone(this, true)
                AppToast.show(this, "You can set your stamp anytime in Settings → Field Data & Sync")
            }
            .create()

        fun trySave() {
            val entered = etName.text.toString().trim()
            if (entered.isBlank()) {
                AppToast.show(this, "Please enter your operator or team name (or tap Skip)")
                return
            }
            DevicePrefs.setCustomName(this, entered)
            DevicePrefs.setOperatorSetupDone(this, true)
            AppToast.show(this, "Field Stamp set: ${DevicePrefs.getDeviceStamp(this)}")
            dlg.dismiss()
        }

        etName.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                trySave()
                true
            } else false
        }

        dlg.setOnShowListener {
            DesignSystem.styleAlertDialog(this, dlg, p)
            dlg.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener { trySave() }
            etName.requestFocus()
        }
        // Saved or skipped (the dialog can't be cancelled otherwise).
        if (onClosed != null) dlg.setOnDismissListener { onClosed() }
        dlg.show()
    }

    private fun bindViews() {
        vtmMapContainer = findViewById(R.id.vtmMapContainer)
        topCluster = findViewById(R.id.topCluster)
        topBar = findViewById(R.id.topBar)
        routeFromBanner = findViewById(R.id.routeFromBanner)
        tvRouteFromText = findViewById(R.id.tvRouteFromText)
        tvRouteFromHint = findViewById(R.id.tvRouteFromHint)
        btnClearRouteFrom = findViewById(R.id.btnClearRouteFrom)
        syncStatusContainer = findViewById(R.id.syncStatusContainer)
        btnSyncStatus = findViewById(R.id.btnSyncStatus)
        tvSyncPendingBadge = findViewById(R.id.tvSyncPendingBadge)
        undoController = StatusUndoController(
            findViewById(R.id.undoBanner),
            findViewById(R.id.tvUndoMessage),
            findViewById(R.id.btnUndoAction)
        )
        btnCompass = findViewById(R.id.btnCompass)
        btnStyleToggle = findViewById(R.id.btnStyleToggle)
        btnSentToggle = findViewById(R.id.btnSentToggle)
        btnLasso = findViewById(R.id.btnLasso)
        btnRuler = findViewById(R.id.btnRuler)
        lassoOverlay = findViewById(R.id.lassoOverlay)
        lassoCard = findViewById(R.id.lassoCard)
        tvLassoTitle = findViewById(R.id.tvLassoTitle)
        tvLassoSubtitle = findViewById(R.id.tvLassoSubtitle)
        btnLassoMarkSent = findViewById(R.id.btnLassoMarkSent)
        btnLassoDispatch = findViewById(R.id.btnLassoDispatch)
        btnLassoStatus = findViewById(R.id.btnLassoStatus)
        btnLassoRedraw = findViewById(R.id.btnLassoRedraw)
        btnLassoUndo = findViewById(R.id.btnLassoUndo)
        btnLassoReset = findViewById(R.id.btnLassoReset)
        btnLassoModeToggle = findViewById(R.id.btnLassoModeToggle)
        btnLassoClose = findViewById(R.id.btnLassoClose)
        leftBottomColumn = findViewById(R.id.leftBottomColumn)
        rightChromeColumn = findViewById(R.id.rightChromeColumn)
        rightArcCluster = findViewById(R.id.rightArcCluster)
        zoomPillContainer = findViewById(R.id.zoomPillContainer)
        zoomPillDivider = findViewById(R.id.zoomPillDivider)
        btnZoomIn = findViewById(R.id.btnZoomIn)
        btnZoomOut = findViewById(R.id.btnZoomOut)
        btnLocate = findViewById(R.id.btnLocate)
        applyLassoButtonVisibility()
        applyZoomButtonsVisibility()
        applyResponsiveChromeSizing()
        btnTabSearch = findViewById(R.id.btnTabSearch)
        btnTabBookmarks = findViewById(R.id.btnTabBookmarks)
        btnTabSettings = findViewById(R.id.btnTabSettings)
        btnTabFilter = findViewById(R.id.btnTabFilter)
        bottomDock = findViewById(R.id.bottomDock)
        mapControlsRow = findViewById(R.id.mapControlsRow)
        bottomNavDock = findViewById(R.id.bottomNavDock)
        bottomIconRow = findViewById(R.id.bottomIconRow)
        fullScreenSwipeUpCatcher = findViewById(R.id.fullScreenSwipeUpCatcher)
        bottomNavDock.onSwipeProgress = { prog ->
            if (!isFullScreenMapMode &&
                activeNavRoute == null &&
                !isRulerMode &&
                !isLassoMode &&
                pageOverlayContainer.visibility != View.VISIBLE &&
                sheetBehavior.state == BottomSheetBehavior.STATE_HIDDEN &&
                !UiAnimations.isReducedMotion(this)
            ) {
                val isRtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
                val dir = if (isRtl) -1f else 1f
                topCluster.translationY = -dp(20) * prog
                topCluster.alpha = 1f - 0.25f * prog
                rightChromeColumn.translationX = dir * dp(28) * prog
                rightChromeColumn.alpha = 1f - 0.25f * prog
                leftBottomColumn.translationY = dp(18) * prog
                leftBottomColumn.alpha = 1f - 0.25f * prog
            }
        }
        bottomNavDock.onSwipeCancel = {
            if (!isFullScreenMapMode && !UiAnimations.isReducedMotion(this)) {
                listOf(topCluster, rightChromeColumn, leftBottomColumn).forEach { v ->
                    v.animate().cancel()
                    v.animate()
                        .translationX(0f)
                        .translationY(0f)
                        .alpha(1f)
                        .setDuration(150L)
                        .setInterpolator(UiAnimations.EMPHASIZED_DECELERATE)
                        .start()
                }
            }
        }
        bottomNavDock.onSwipeDown = {
            if (activeNavRoute == null &&
                !isRulerMode &&
                !isLassoMode &&
                pageOverlayContainer.visibility != View.VISIBLE &&
                sheetBehavior.state == BottomSheetBehavior.STATE_HIDDEN
            ) {
                setFullScreenMapMode(true)
            }
        }
        setupFullScreenSwipeUpCatcher()
        speedBadge = findViewById(R.id.speedBadge)
        tvSpeedValue = findViewById(R.id.tvSpeedValue)
        tvSpeedUnit = findViewById(R.id.tvSpeedUnit)
        rulerCard = findViewById(R.id.rulerCard)
        btnRulerUndo = findViewById(R.id.btnRulerUndo)
        tvRulerDistance = findViewById(R.id.tvRulerDistance)
        tvRulerSubtitle = findViewById(R.id.tvRulerSubtitle)
        btnRulerReset = findViewById(R.id.btnRulerReset)
        btnRulerArea = findViewById(R.id.btnRulerArea)
        btnRulerClose = findViewById(R.id.btnRulerClose)
        navBanner = findViewById(R.id.navBanner)
        tvNavArrow = findViewById(R.id.tvNavArrow)
        tvNavStepDist = findViewById(R.id.tvNavStepDist)
        tvNavInstruction = findViewById(R.id.tvNavInstruction)
        navBottomBar = findViewById(R.id.navBottomBar)
        tvNavEta = findViewById(R.id.tvNavEta)
        tvNavMeta = findViewById(R.id.tvNavMeta)
        btnNavVoice = findViewById(R.id.btnNavVoice)
        btnNavStop = findViewById(R.id.btnNavStop)
        tvScaleLabel = findViewById(R.id.tvScaleLabel)
        scaleBarLine = findViewById(R.id.scaleBarLine)
        scaleBarContainer = findViewById(R.id.scaleBarContainer)
        DesignSystem.applyTabularNumerals(tvSpeedValue)
        DesignSystem.applyTabularNumerals(tvScaleLabel)
        DesignSystem.applyTabularNumerals(tvRulerDistance)
        DesignSystem.applyTabularNumerals(tvNavStepDist)
        DesignSystem.applyTabularNumerals(tvNavEta)
        DesignSystem.applyTabularNumerals(tvNavMeta)
        inScreenSheet = findViewById(R.id.inScreenSheet)
        sheetDragHandle = findViewById(R.id.sheetDragHandle)
        sheetStickyHeader = findViewById(R.id.sheetStickyHeader)
        sheetScrollView = findViewById(R.id.sheetScrollView)
        sheetContent = findViewById(R.id.sheetContent)
        pageOverlayContainer = findViewById(R.id.pageOverlayContainer)
    }

    internal fun isDarkMapUi(): Boolean {
        return when (DevicePrefs.getThemeMode(this)) {
            "night" -> true
            "auto" -> (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            else -> false
        }
    }

    internal fun currentPalette(): ThemePalette = DesignSystem.palette(isDarkMapUi())

    internal fun updateSystemBarContrast(forFullPage: Boolean = ::pageOverlayContainer.isInitialized && pageOverlayContainer.visibility == View.VISIBLE) {
        val night = isDarkMapUi()
        val useLightIcons = if (forFullPage) night else (night || mapStyleMode == MapStyleMode.SATELLITE)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !useLightIcons
            isAppearanceLightNavigationBars = !useLightIcons
        }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun setupFullScreenSwipeUpCatcher() {
        var downY = 0f
        var restored = false
        val triggerPx = dp(22).toFloat()
        fullScreenSwipeUpCatcher.setOnTouchListener { _, ev ->
            if (!isFullScreenMapMode) return@setOnTouchListener false
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downY = ev.rawY
                    restored = false
                    true
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    if (!restored && (downY - ev.rawY) >= triggerPx) {
                        restored = true
                        setFullScreenMapMode(false)
                    }
                    true
                }
                android.view.MotionEvent.ACTION_UP -> {
                    if (!restored && (downY - ev.rawY) >= triggerPx * 0.5f) {
                        restored = true
                        setFullScreenMapMode(false)
                    }
                    true
                }
                else -> false
            }
        }
    }

    /** Auto-hides the top-right Compass when facing North (~0°) and smoothly fades/scales it in on rotation. */
    private fun updateCompassForBearing(bearing: Double, animate: Boolean = true) {
        if (!::btnCompass.isInitialized) return
        val norm = ((bearing % 360.0) + 540.0) % 360.0 - 180.0
        val shouldShow = kotlin.math.abs(norm) > 1.2 && !isFullScreenMapMode
        // VTM's bearing is the negative of a compass heading, so north sits at +bearing on screen.
        btnCompass.rotation = bearing.toFloat()
        if (shouldShow == isCompassVisible) {
            if (!shouldShow && btnCompass.visibility != View.INVISIBLE) {
                btnCompass.visibility = View.INVISIBLE
                btnCompass.alpha = 0f
                btnCompass.isEnabled = false
            }
            return
        }
        isCompassVisible = shouldShow
        btnCompass.animate().cancel()
        if (shouldShow) {
            btnCompass.isEnabled = true
            btnCompass.visibility = View.VISIBLE
            if (!animate || UiAnimations.isReducedMotion(this)) {
                btnCompass.alpha = 1f
                btnCompass.scaleX = 1f
                btnCompass.scaleY = 1f
                return
            }
            btnCompass.alpha = 0f
            btnCompass.scaleX = 0.84f
            btnCompass.scaleY = 0.84f
            btnCompass.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(165L)
                .setInterpolator(UiAnimations.EMPHASIZED_DECELERATE)
                .withLayer()
                .start()
        } else {
            btnCompass.isEnabled = false
            if (!animate || UiAnimations.isReducedMotion(this)) {
                btnCompass.alpha = 0f
                btnCompass.scaleX = 0.84f
                btnCompass.scaleY = 0.84f
                btnCompass.visibility = View.INVISIBLE
                return
            }
            btnCompass.animate()
                .alpha(0f)
                .scaleX(0.84f)
                .scaleY(0.84f)
                .setDuration(150L)
                .setInterpolator(UiAnimations.FAST_EXIT)
                .withLayer()
                .withEndAction {
                    if (!isCompassVisible) btnCompass.visibility = View.INVISIBLE
                }
                .start()
        }
    }

    /**
     * 120fps GPU-only Full-Screen Clean Map Mode:
     * Top controls glide UP, right-side arc + FAB glide RIGHT, bottom dock + scale bar glide DOWN.
     * Transparent Android status bar stays visible so time/signal/battery remain readable outdoors.
     */
    private fun setFullScreenMapMode(enabled: Boolean, animate: Boolean = true) {
        if (isFullScreenMapMode == enabled) return
        isFullScreenMapMode = enabled
        val isRtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val rightShift = (if (isRtl) -dp(170) else dp(170)).toFloat()
        val topShift = -dp(96).toFloat()
        val bottomShift = dp(110).toFloat()
        val hideDur = if (animate) 185L else 0L
        val showDur = if (animate) 235L else 0L

        if (enabled) {
            fullScreenSwipeUpCatcher.visibility = View.VISIBLE
            UiAnimations.animateChromeSlide(bottomNavDock, hide = true, shiftY = bottomShift, durationMs = hideDur, startDelayMs = 0L)
            UiAnimations.animateChromeSlide(leftBottomColumn, hide = true, shiftY = bottomShift, durationMs = hideDur, startDelayMs = 15L)
            UiAnimations.animateChromeSlide(rightChromeColumn, hide = true, shiftX = rightShift, durationMs = hideDur, startDelayMs = 30L)
            UiAnimations.animateChromeSlide(topCluster, hide = true, shiftY = topShift, durationMs = hideDur, startDelayMs = 45L)
        } else {
            if (animate) UiAnimations.hapticTick(bottomNavDock)
            fullScreenSwipeUpCatcher.visibility = View.GONE
            if (bottomDock.visibility != View.VISIBLE && sheetBehavior.state == BottomSheetBehavior.STATE_HIDDEN) {
                bottomDock.alpha = 1f
                bottomDock.translationY = 0f
                bottomDock.visibility = View.VISIBLE
            }
            if (activeNavRoute == null) {
                UiAnimations.animateChromeSlide(topCluster, hide = false, shiftY = topShift, durationMs = showDur, startDelayMs = 0L)
                mapBackend?.getBearing()?.let { updateCompassForBearing(it, animate = false) }
            }
            UiAnimations.animateChromeSlide(rightChromeColumn, hide = false, shiftX = rightShift, durationMs = showDur, startDelayMs = 20L)
            UiAnimations.animateChromeSlide(leftBottomColumn, hide = false, shiftY = bottomShift, durationMs = showDur, startDelayMs = 35L)
            if (activeNavRoute == null && !isRulerMode && !isLassoMode) {
                UiAnimations.animateChromeSlide(bottomNavDock, hide = false, shiftY = bottomShift, durationMs = showDur, startDelayMs = 45L)
            }
        }
    }

    /**
     * Styles the 4 individual equal-width inner pills inside the frosted bottom navigation tray.
     * On the map (activeOpenNavTab == -1), ALL 4 pills remain neutral white with dark icons.
     * Only a pressed pill or currently open section turns solid forest emerald with a white icon.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun syncNavDockPills(pressedIdx: Int = -1) {
        if (!::bottomNavDock.isInitialized) return
        val p = currentPalette()
        val tabs = listOf(btnTabSearch, btnTabBookmarks, btnTabSettings, btnTabFilter)
        tabs.forEachIndexed { idx, btn ->
            val active = (idx == activeOpenNavTab) || (idx == pressedIdx)
            val fill = if (active) p.accentPrimary else p.navPillNeutral
            // The Filter tab keeps the colour of the active filter (red = only Pending, etc.).
            val iconColor = when {
                active -> Color.WHITE
                btn === btnTabFilter -> filterTabTint ?: p.inactiveNavIcon
                else -> p.inactiveNavIcon
            }
            val content = DesignSystem.buildOpaqueDrawable(
                ctx = this,
                fillColor = fill,
                radiusDp = 25f
            )
            val mask = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadius = dp(25).toFloat()
            }
            val rippleCol = if (active) Color.parseColor("#2EFFFFFF") else p.rippleColor
            btn.background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(rippleCol),
                content,
                mask
            )
            btn.setColorFilter(iconColor)
            btn.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        if (!UiAnimations.isReducedMotion(v.context)) {
                            v.animate().cancel()
                            v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(60L)
                                .setInterpolator(UiAnimations.FAST_OUT_SLOW_IN).withLayer().start()
                        }
                        if (activeOpenNavTab != idx) {
                            (v as? ImageButton)?.let { ib ->
                                ib.background = DesignSystem.buildOpaqueDrawable(this, p.accentPrimary, 25f)
                                ib.setColorFilter(Color.WHITE)
                            }
                        }
                    }
                    android.view.MotionEvent.ACTION_UP,
                    android.view.MotionEvent.ACTION_CANCEL,
                    android.view.MotionEvent.ACTION_OUTSIDE -> {
                        if (!UiAnimations.isReducedMotion(v.context)) {
                            v.animate().cancel()
                            v.animate().scaleX(1f).scaleY(1f).setDuration(110L)
                                .setInterpolator(UiAnimations.FAST_OUT_SLOW_IN).withLayer().start()
                        }
                        if (event.actionMasked != android.view.MotionEvent.ACTION_UP || activeOpenNavTab != idx) {
                            v.post { if (activeOpenNavTab != idx) syncNavDockPills() }
                        }
                    }
                }
                false
            }
        }
    }

    internal fun applyMapChromeTheme() {
        applyTransparentSystemBars()
        val p = currentPalette()
        val night = p.isDark
        val darkMapBg = night || mapStyleMode == MapStyleMode.SATELLITE
        updateSystemBarContrast()
        val iconTint = p.iconTint
        val scaleColor = Color.parseColor(if (darkMapBg) "#F4F4F0" else "#1C1E1B")
        val scaleHaloColor = Color.parseColor(if (darkMapBg) "#CC161715" else "#E6F9F9F7")

        // Opaque milky-matte 52dp circular utility controls (#F3F5F1 Light / #222421 Dark + directional downward shadows)
        DesignSystem.applyFloatingControl(this, btnSyncStatus, p, 26f, 6f)
        DesignSystem.applyFloatingControl(this, btnCompass, p, 26f, 6f)
        DesignSystem.applyFloatingControl(this, btnStyleToggle, p, 26f, 6f)
        DesignSystem.applyFloatingControl(
            this,
            btnLasso,
            p,
            26f,
            6f,
            activeFillColor = if (isLassoMode) p.accentPrimary else null
        )
        DesignSystem.applyFloatingControl(
            this,
            btnRuler,
            p,
            26f,
            6f,
            activeFillColor = if (isRulerMode) p.accentPrimary else null
        )

        // Custom milky-matte compass dial with apricot-orange North tick (#F0651F)
        btnCompass.setImageResource(if (night) R.drawable.ic_compass_dial_dark else R.drawable.ic_compass_dial)
        btnCompass.clearColorFilter()

        // Option B: Slim Milky-Matte Vertical Zoom Pill (46dp wide, 23dp radius)
        DesignSystem.applyFloatingSurface(
            this,
            zoomPillContainer,
            p,
            radiusDp = 23f,
            elevationDp = 6f,
            fillOverride = p.surfaceFrosted,
            strokeOverride = p.floatingBorder
        )
        zoomPillDivider.setBackgroundColor(p.borderSubtle)
        UiAnimations.applyRoundedRipple(this, btnZoomIn, Color.TRANSPARENT, 20f, night)
        UiAnimations.applyRoundedRipple(this, btnZoomOut, Color.TRANSPARENT, 20f, night)
        UiAnimations.attachSnappyPress(btnZoomIn, 0.90f)
        UiAnimations.attachSnappyPress(btnZoomOut, 0.90f)

        // Two-Layer Floating Bottom Navigation Bar: Opaque Milky-Matte Outer Tray + 4 Crisp White Inner Pills
        DesignSystem.applyFloatingSurface(
            this,
            bottomNavDock,
            p,
            radiusDp = 31f,
            elevationDp = 9f,
            fillOverride = p.surfaceFrostedTray,
            strokeOverride = p.floatingBorder
        )
        bottomIconRow.background = null
        bottomIconRow.elevation = 0f
        syncNavDockPills()

        btnStyleToggle.setColorFilter(
            when (mapStyleMode) {
                MapStyleMode.SATELLITE -> p.accentWarm
                MapStyleMode.VECTOR -> iconTint
            }
        )
        btnLasso.setColorFilter(if (isLassoMode) Color.WHITE else iconTint)
        btnRuler.setColorFilter(if (isRulerMode) Color.WHITE else iconTint)
        updateSentToggleUi()
        btnZoomIn.setColorFilter(iconTint)
        btnZoomOut.setColorFilter(iconTint)
        updateFilterIconTint()
        updateLocationIconTint()
        updateSyncStatusBadge()
        undoController.applyTheme(this, p)
        btnRulerReset.text = AppStrings.clear(this)

        // Crisp minimalist bracketed scale bar (locked on 14dp left rail, zero relayout on zoom/pan)
        scaleBarContainer.background = null
        scaleBarContainer.elevation = 0f
        scaleBarContainer.setPadding(0, dp(2), dp(2), dp(2))
        tvScaleLabel.setTextColor(scaleColor)
        tvScaleLabel.setShadowLayer(4f, 0f, 0f, scaleHaloColor)
        scaleBarLine.setBarStyle(scaleColor, scaleHaloColor)
        scaleBarContainer.visibility = if (DevicePrefs.isScaleBarEnabled(this)) View.VISIBLE else View.GONE

        // Crisp circular Speed HUD with tabular numerals
        DesignSystem.applyFloatingSurface(this, speedBadge, p, radiusDp = 30f, elevationDp = 5f)
        tvSpeedValue.setTextColor(p.textPrimary)
        tvSpeedUnit.setTextColor(p.textMuted)

        DesignSystem.applyFloatingSurface(this, routeFromBanner, p, radiusDp = 20f, elevationDp = 5f, strokeOverride = p.accentPrimary)
        tvRouteFromText.setTextColor(p.textPrimary)
        tvRouteFromHint.setTextColor(p.textSecondary)
        btnClearRouteFrom.setColorFilter(p.textMuted)

        DesignSystem.applyFloatingSurface(this, rulerCard, p, radiusDp = 24f, elevationDp = 8f)
        tvRulerDistance.setTextColor(p.textPrimary)
        tvRulerSubtitle.setTextColor(p.textMuted)
        // Buttons: dark = main action, light grey = the rest, green only for "on", red only for delete.
        btnRulerReset.setTextColor(p.textPrimary)
        UiAnimations.applyRoundedRipple(this, btnRulerReset, p.surfaceTonal, 18f, night)
        UiAnimations.attachSnappyPress(btnRulerReset)
        btnRulerArea.setTextColor(p.textPrimary)
        UiAnimations.applyRoundedRipple(this, btnRulerArea, p.surfaceTonal, 18f, night)
        UiAnimations.attachSnappyPress(btnRulerArea)
        btnRulerUndo.setColorFilter(iconTint)
        UiAnimations.attachSnappyPress(btnRulerUndo)
        btnRulerClose.setColorFilter(iconTint)
        UiAnimations.attachSnappyPress(btnRulerClose)

        DesignSystem.applyFloatingSurface(this, lassoCard, p, radiusDp = 24f, elevationDp = 8f)
        tvLassoTitle.setTextColor(p.textPrimary)
        tvLassoSubtitle.setTextColor(p.textMuted)
        btnLassoClose.setColorFilter(iconTint)
        UiAnimations.attachSnappyPress(btnLassoClose)
        UiAnimations.attachSnappyPress(btnLassoModeToggle)
        btnLassoMarkSent.setTextColor(p.onActionDark)
        UiAnimations.applyRoundedRipple(this, btnLassoMarkSent, p.actionDark, 12f, isDark = true)
        UiAnimations.attachSnappyPress(btnLassoMarkSent)
        UiAnimations.applyRoundedRipple(this, btnLassoDispatch, p.surfaceTonal, 12f, isDark = p.isDark)
        btnLassoDispatch.setTextColor(p.textPrimary)
        UiAnimations.attachSnappyPress(btnLassoDispatch)
        UiAnimations.applyRoundedRipple(this, btnLassoStatus, p.surfaceTonal, 12f, isDark = p.isDark)
        btnLassoStatus.setTextColor(p.textPrimary)
        UiAnimations.attachSnappyPress(btnLassoStatus)
        btnLassoRedraw.setTextColor(p.textPrimary)
        UiAnimations.applyRoundedRipple(this, btnLassoRedraw, p.surfaceTonal, 12f, night)
        UiAnimations.attachSnappyPress(btnLassoRedraw)
        btnLassoUndo.setTextColor(p.textPrimary)
        UiAnimations.applyRoundedRipple(this, btnLassoUndo, p.surfaceTonal, 12f, night)
        UiAnimations.attachSnappyPress(btnLassoUndo)
        btnLassoReset.setTextColor(p.red)
        UiAnimations.applyRoundedRipple(this, btnLassoReset, p.redSoft, 12f, night)
        UiAnimations.attachSnappyPress(btnLassoReset)

        // Bottom Sheet: 28dp top corners, 0dp bottom, warm canvas (#FAF9F6 / #161715)
        DesignSystem.applyFloatingSurface(
            this,
            inScreenSheet,
            p,
            radiusDp = 28f,
            elevationDp = 12f,
            topOnly = true,
            fillOverride = p.surfaceCanvas,
            strokeOverride = if (night) p.borderSubtle else Color.TRANSPARENT
        )
        sheetDragHandle.background = GradientDrawable().apply {
            setColor(p.handleColor)
            cornerRadius = dp(4).toFloat()
        }
        DesignSystem.applyNavBannerSurface(this, navBanner, p)
        tvNavArrow.background = GradientDrawable().apply {
            setColor(Color.parseColor("#29FFFFFF"))
            cornerRadius = dp(12).toFloat()
        }
        tvNavStepDist.setTextColor(Color.WHITE)
        tvNavInstruction.setTextColor(Color.parseColor("#EBF9F0"))
        DesignSystem.applyFloatingSurface(this, navBottomBar, p, radiusDp = 24f, elevationDp = 8f)
        tvNavEta.setTextColor(p.accentPrimary)
        tvNavMeta.setTextColor(p.textSecondary)
        UiAnimations.applyRoundedRipple(this, btnNavVoice, p.surfaceTonal, 22f, night)
        btnNavVoice.setColorFilter(iconTint)
        UiAnimations.attachSnappyPress(btnNavVoice)
        UiAnimations.applyRoundedRipple(this, btnNavStop, p.redSoft, 22f, night)
        btnNavStop.setColorFilter(p.red)
        UiAnimations.attachSnappyPress(btnNavStop)
        UiAnimations.attachSnappyPress(btnClearRouteFrom)
        if (isLassoMode) updateLassoUi()
    }

    internal fun refreshLocalizedChrome() {
        if (::btnTabSearch.isInitialized) {
            btnTabSearch.contentDescription = AppStrings.search(this)
            btnTabBookmarks.contentDescription = AppStrings.foldersTitle(this)
            btnTabSettings.contentDescription = AppStrings.settings(this)
            btnTabFilter.contentDescription = AppStrings.filterTab(this)
            btnLasso.contentDescription = AppStrings.lassoTool(this)
        }
        applyMapChromeTheme()
        updateFilterIconTint()
        if (isRulerMode) updateRulerUi()
    }

    private fun setupClickListeners() {
        btnSyncStatus.setOnClickListener {
            UiAnimations.hapticTick(btnSyncStatus)
            UiAnimations.animatePulseBump(btnSyncStatus)
            syncQueueSheetController.show()
        }

        btnCompass.setOnClickListener {
            UiAnimations.hapticTick(btnCompass)
            UiAnimations.animatePulseBump(btnCompass, 1.08f)
            mapBackend?.resetNorth()
        }

        btnStyleToggle.setOnClickListener { showMapLayersSheet() }

        btnSentToggle.setOnClickListener {
            // Tapping the active-filter pill clears active status / unsent filters cleanly back to All Pins
            UiAnimations.hapticTick(btnSentToggle)
            visibleStatuses.clear()
            visibleStatuses.addAll(ALL_STATUSES)
            DevicePrefs.setVisibleStatuses(this, visibleStatuses)
            hideSentPins = false
            DevicePrefs.setHideSentPins(this, false)
            selectedTeamFilter = ""
            DevicePrefs.setSelectedTeamFilter(this, "")
            viewModel.folderColumnFilter = null
            DevicePrefs.setFolderColumnFilter(this, null)
            updateSentToggleUi()
            updateFilterIconTint()
            renderMapData()
            AppToast.show(this, AppStrings.showingAllPins(this))
        }
        btnLasso.setOnClickListener { toggleLassoMode(!isLassoMode) }
        btnLassoModeToggle.setOnClickListener { mapToolsController.toggleLassoMoveMapMode() }
        btnLassoMarkSent.setOnClickListener { mapToolsController.confirmLassoMarkSent() }
        btnLassoDispatch.setOnClickListener { mapToolsController.showLassoLongPressActions() }
        btnLassoStatus.setOnClickListener { mapToolsController.showLassoStatusActions() }
        mapToolsController.onOptimizeLassoRoute = { selPins ->
            supervisorOpsController.optimizeAndStartMultiStop(selPins, "Lasso Smart Route")
        }
        mapToolsController.onDispatchLassoTeams = { selPins ->
            supervisorOpsController.showLassoTeamDispatchDialog(selPins)
        }
        mapToolsController.onLassoSetStatus = { pins, status, reason ->
            repository.savePinsStatusBatch(pins, status, DevicePrefs.getDeviceStamp(this), reason, ::notifySyncError)
        }
        mapToolsController.onRestorePinSnapshots = { pins ->
            for (pin in pins) repository.restorePinStatusSnapshot(pin, ::notifySyncError)
        }
        mapToolsController.onClearLassoTeams = { pins ->
            repository.savePinsAssignedTeamBatch(pins, pins.associate { it.id to "" }, ::notifySyncError)
        }
        btnLassoMarkSent.setOnLongClickListener { UiAnimations.hapticLongPress(it);
            mapToolsController.showLassoLongPressActions()
            true
        }
        btnLassoRedraw.setOnClickListener { mapToolsController.clearLassoSelection(forgetCircle = true) }
        btnLassoUndo.setOnClickListener { mapToolsController.undoLastLassoMark() }
        btnLassoReset.setOnClickListener { mapToolsController.confirmResetCircledPins() }
        btnLassoClose.setOnClickListener { toggleLassoMode(false) }
        lassoOverlay.onLoopStarted = {
            viewModel.clearLassoSelection()
            mapToolsController.updateLassoUi()
        }
        lassoOverlay.onLoopCompleted = { poly -> mapToolsController.handleLassoLoopCompleted(poly) }
        btnRuler.setOnClickListener { toggleRulerMode(!isRulerMode) }
        btnRulerUndo.setOnClickListener { mapToolsController.undoRulerPoint() }
        btnRulerReset.setOnClickListener { mapToolsController.resetRulerPoints() }
        btnRulerArea.setOnClickListener { mapToolsController.toggleRulerArea() }
        btnRulerClose.setOnClickListener { toggleRulerMode(false) }
        btnClearRouteFrom.setOnClickListener { clearRouteOrigin() }

        btnZoomIn.setOnClickListener { mapBackend?.zoomBy(1.0) }
        btnZoomOut.setOnClickListener { mapBackend?.zoomBy(-1.0) }

        btnLocate.setOnClickListener {
            if (!hasLocationPermission()) {
                locPermLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                return@setOnClickListener
            }
            if (!ensureLocationServiceOn()) return@setOnClickListener
            val staleStream = System.currentTimeMillis() - gpsController.lastLiveLocationFixMs > 10_000L
            isFollowingGps = true
            startLiveGpsUpdates(forceRestart = staleStream)
            updateLocationIconTint()
            UiAnimations.animatePulseBump(btnLocate)
            val loc = currentLocation
            if (loc != null) {
                if (activeNavRoute != null) {
                    moveCameraForNavigation(loc, 550)
                } else {
                    mapBackend?.setCamera(loc.latitude, loc.longitude, 16.5, animate = true)
                }
            } else {
                AppToast.show(this, "Acquiring GPS fix...")
            }
        }

        btnNavVoice.setOnClickListener {
            val next = !DevicePrefs.isVoiceNav(this)
            DevicePrefs.setVoiceNav(this, next)
            btnNavVoice.alpha = if (next) 1.0f else 0.4f
            UiAnimations.animateScalePop(btnNavVoice, 0.84f, 150L)
        }
        btnNavVoice.alpha = if (DevicePrefs.isVoiceNav(this)) 1.0f else 0.4f

        btnNavStop.setOnClickListener { stopNavigation() }

        btnTabSearch.setOnClickListener {
            if (activeOpenNavTab == 0 && pageOverlayContainer.visibility == View.VISIBLE && pageBackStack.isEmpty()) return@setOnClickListener
            activeOpenNavTab = 0
            syncNavDockPills()
            openFullPage { searchController.buildSearchPage() }
        }
        btnTabBookmarks.setOnClickListener {
            if (activeOpenNavTab == 1 && pageOverlayContainer.visibility == View.VISIBLE && pageBackStack.isEmpty()) return@setOnClickListener
            activeOpenNavTab = 1
            syncNavDockPills()
            openFullPage(::buildBookmarksAndTracksPage)
        }
        btnTabSettings.setOnClickListener {
            if (activeOpenNavTab == 2 && pageOverlayContainer.visibility == View.VISIBLE && pageBackStack.isEmpty()) return@setOnClickListener
            activeOpenNavTab = 2
            syncNavDockPills()
            openFullPage(::buildSettingsPage)
        }
        btnTabFilter.setOnClickListener {
            // Filter is a sheet over the map, not a page: close any open page first.
            if (pageOverlayContainer.visibility == View.VISIBLE) closeFullPage()
            if (isLassoMode) toggleLassoMode(false)
            if (isRulerMode) toggleRulerMode(false)
            showMultiStatusFilterDialog()
        }
    }

    private fun applySheetBottomInset(bottom: Int) {
        sheetContent.setPadding(dp(16), 0, dp(16), bottom + dp(20))
    }

    private fun applyPageBottomInset(bottom: Int) {
        for (i in 0 until pageOverlayContainer.childCount) {
            pageOverlayContainer.getChildAt(i).setPadding(sideInsetLeft, statusBarInsetTop, sideInsetRight, bottom)
        }
    }

    private fun setupBackNavigation() {
        val cb = object : OnBackPressedCallback(true) {
            private var predictiveBackActive = false

            override fun handleOnBackStarted(backEvent: BackEventCompat) {
                predictiveBackActive = pageOverlayContainer.visibility == View.VISIBLE &&
                    !UiAnimations.isReducedMotion(this@MainActivity)
            }

            override fun handleOnBackProgressed(backEvent: BackEventCompat) {
                if (predictiveBackActive) {
                    UiAnimations.applyPredictiveBackProgress(
                        pageOverlayContainer,
                        backEvent.progress,
                        backEvent.swipeEdge == BackEventCompat.EDGE_LEFT
                    )
                }
            }

            override fun handleOnBackCancelled() {
                if (predictiveBackActive) {
                    predictiveBackActive = false
                    UiAnimations.cancelPredictiveBack(pageOverlayContainer)
                }
            }

            override fun handleOnBackPressed() {
                predictiveBackActive = false
                if (pageOverlayContainer.visibility == View.VISIBLE) {
                    if (activePageBackHandler?.invoke() == true) {
                        UiAnimations.resetPredictiveBack(pageOverlayContainer)
                        return
                    }
                    if (pageBackStack.isNotEmpty()) {
                        UiAnimations.resetPredictiveBack(pageOverlayContainer)
                        val back = pageBackStack.removeAt(pageBackStack.lastIndex)
                        back()
                    } else {
                        closeFullPage()
                    }
                    return
                }
                if (activeNavRoute != null) {
                    stopNavigation()
                    return
                }
                if (previewRoute != null) {
                    if (::navigationController.isInitialized) navigationController.cancelPreviewOnSheetClosed()
                    hideInScreenSheet()
                    return
                }
                if (viewModel.routeOrigin != null) {
                    clearRouteOrigin()
                    return
                }
                if (isLassoMode) {
                    toggleLassoMode(false)
                    return
                }
                if (isRulerMode) {
                    toggleRulerMode(false)
                    return
                }
                if (sheetBehavior.state != BottomSheetBehavior.STATE_HIDDEN || isSheetPendingOpen) {
                    val qsPinId = sheetQuickSelectPinId
                    if (qsPinId != null) {
                        val freshPin = pinById[qsPinId]
                        sheetQuickSelectPinId = null
                        if (freshPin != null) {
                            showPinCard(freshPin, animateSwap = true, swapForward = false)
                            return
                        }
                    }
                    hideInScreenSheet()
                    return
                }
                if (isFullScreenMapMode) {
                    setFullScreenMapMode(false)
                    return
                }
                moveTaskToBack(true)
            }
        }
        backCallback = cb
        onBackPressedDispatcher.addCallback(this, cb)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!screenTour.handle(intent)) handleDeepLinkIntent(intent)
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        if (::mapToolsController.isInitialized) mapToolsController.handleDeepLinkIntent(intent)
    }

    internal fun ensurePinVisibleOnMap(pin: PinItem) {
        if (::mapToolsController.isInitialized) mapToolsController.ensurePinVisibleOnMap(pin)
    }

    internal fun selectCoordinateOnMap(
        latLng: LatLng,
        explicitTitle: String?,
        fallbackSub: String = "",
        zoomTo: Double? = null
    ) {
        if (::mapToolsController.isInitialized) mapToolsController.selectCoordinateOnMap(latLng, explicitTitle, fallbackSub, zoomTo)
    }

    internal fun getVisiblePins(): List<PinItem> {
        val hiddenLayerIds = DevicePrefs.getHiddenLayerIds(this)
        val sentIds = if (viewModel.hideSentPins) DevicePrefs.getLocalSentPinIds(this) else emptySet()
        val teamFilter = viewModel.selectedTeamFilter
        val folderExcluded = viewModel.folderFilterExcludedIds()
        return viewModel.folderSnapshot.pins.filter { p ->
            val normStatus = PinStatus.fromRaw(p.status).key
            p.layerId !in hiddenLayerIds &&
                normStatus in viewModel.visibleStatuses &&
                p.id !in sentIds &&
                p.id !in folderExcluded &&
                p.matchesTeamFilter(teamFilter)
        }
    }

    internal fun loadMapStyle() {
        mapBackend?.loadMapStyle()
        mapDownloadCard?.refresh()
    }

    /** Fetches the list of maps; when downloaded maps have newer versions, asks once whether to get them. */
    private fun checkForMapUpdates() {
        regionMaps.refreshCatalog { _ ->
            if (isFinishing || isDestroyed) return@refreshCatalog
            mapDownloadCard?.refresh()
            val updates = regionMaps.updates()
            if (!regionMaps.shouldAskAboutUpdates(updates)) return@refreshCatalog
            val lines = updates.joinToString("\n") { e ->
                "• " + AppStrings.regionName(this, e.id, e.name) + " · " + MapDates.display(e.date) + " · " + regionMaps.formatSize(regionMaps.downloadBytes(e))
            }
            val total = updates.sumOf { regionMaps.downloadBytes(it) }
            val wifiNote = if (total > MapDownloadConfirm.BIG_BYTES && !MapDownloadConfirm.isOnWifi(this)) {
                "\n\n" + AppStrings.mapNotOnWifi(this)
            } else ""
            showThemedDialog(
                themedDialogBuilder(AppStrings.mapUpdatesTitle(this))
                    .setMessage(AppStrings.mapUpdatesMsg(this, lines) + wifiNote)
                    .setPositiveButton(AppStrings.mapUpdateBtn(this)) { _, _ ->
                        ensureNotificationPermissionForDownloads()
                        updates.forEach { regionMaps.download(it) }
                    }
                    .setNegativeButton(AppStrings.mapLaterBtn(this), null)
                    .create()
            )
        }
    }
    private fun findExactStackedPins(pin: PinItem): List<PinItem> = mapToolsController.findExactStackedPins(pin)

    internal fun updateSyncStatusBadge() {
        if (!::btnSyncStatus.isInitialized || !::tvSyncPendingBadge.isInitialized) return
        val p = currentPalette()
        val pendingUploads = if (::repository.isInitialized) repo.pendingUploadCount() else 0
        btnSyncStatus.setColorFilter(
            when {
                pendingUploads > 0 -> p.accentWarm
                isLiveConnected -> p.accentPrimary
                else -> p.amber
            }
        )
        if (pendingUploads > 0) {
            tvSyncPendingBadge.text = if (pendingUploads > 99) "99+" else "$pendingUploads"
            tvSyncPendingBadge.background = DesignSystem.buildOpaqueDrawable(
                ctx = this,
                fillColor = p.accentWarm,
                radiusDp = 9f,
                strokeColor = p.surfaceFrosted,
                strokeDp = 1.5f
            )
            UiAnimations.animateSpeedBadgeVisibility(tvSyncPendingBadge, true)
        } else {
            UiAnimations.animateSpeedBadgeVisibility(tvSyncPendingBadge, false)
        }
    }

    private var lastRenderedDataKey: String = ""

    private fun currentMapDataKey(): String {
        val snap = viewModel.folderSnapshot
        val statuses = visibleStatuses.sorted().joinToString(",")
        val hidden = DevicePrefs.getHiddenLayerIds(this).sorted().joinToString(",")
        val sentCount = DevicePrefs.getLocalSentPinIds(this).size
        return "${snap.dataVersion}|$statuses|$hideSentPins|$selectedTeamFilter|$hidden|$sentCount|${viewModel.folderColumnFilter}"
    }

    internal fun renderMapData() {
        lastRenderedDataKey = currentMapDataKey()
        updateSyncStatusBadge()
        mapBackend?.renderMapData()
    }

    internal fun updateSentToggleUi() {
        if (::btnSentToggle.isInitialized && ::mapToolsController.isInitialized) mapToolsController.updateSentToggleUi()
    }

    internal fun activeLocalSentCount(): Int =
        if (::mapToolsController.isInitialized) mapToolsController.activeLocalSentCount() else 0

    private fun toggleLassoMode(enabled: Boolean) {
        if (::mapToolsController.isInitialized) mapToolsController.toggleLassoMode(enabled)
    }

    private fun updateLassoUi() {
        if (::mapToolsController.isInitialized) mapToolsController.updateLassoUi()
    }

    private fun toggleRulerMode(enabled: Boolean) {
        if (::mapToolsController.isInitialized) mapToolsController.toggleRulerMode(enabled)
    }

    internal fun updateRulerUi() {
        if (::mapToolsController.isInitialized) mapToolsController.updateRulerUi()
    }

    private fun setRouteOrigin(lat: Double, lng: Double, label: String) {
        if (::navigationController.isInitialized) navigationController.setRouteOrigin(lat, lng, label)
    }

    private fun clearRouteOrigin() {
        if (::navigationController.isInitialized) navigationController.clearRouteOrigin()
    }

    internal fun selectPinAndOpenCard(pin: PinItem, zoomIfFar: Boolean = false) {
        if (::mapToolsController.isInitialized) mapToolsController.selectPinAndOpenCard(pin, zoomIfFar)
    }

    private fun clearSelectedMarker() {
        if (::placeDialogController.isInitialized) placeDialogController.clearTappedViews()
        if (::mapToolsController.isInitialized) mapToolsController.clearSelectedMarker()
    }

    private fun resetMapPadding() {
        if (::mapToolsController.isInitialized) mapToolsController.resetMapPadding()
    }

    internal fun showInScreenSheet(
        peekDp: Int = 280,
        inPlace: Boolean = false,
        expandToFit: Boolean = false
    ) {
        activeSheetPeekDp = peekDp
        val sheetDir = if (AppStrings.isRtl(this)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        inScreenSheet.layoutDirection = sheetDir
        sheetContent.layoutDirection = sheetDir
        if (::sheetStickyHeader.isInitialized) sheetStickyHeader.layoutDirection = sheetDir
        val bottomClearance = maxOf(navBarInsetBottom, imeInsetBottom)
        val screenH = resources.displayMetrics.heightPixels
        val maxSheetH = (screenH - statusBarInsetTop - dp(12)).coerceAtLeast(dp(240))
        sheetBehavior.maxHeight = maxSheetH
        val targetPeek = if (expandToFit) {
            val availW = (resources.displayMetrics.widthPixels - sideInsetLeft - sideInsetRight).coerceAtLeast(dp(240))
            inScreenSheet.measure(
                View.MeasureSpec.makeMeasureSpec(availW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            val measured = inScreenSheet.measuredHeight.coerceAtLeast(dp(peekDp) + bottomClearance)
            val capH = if (imeInsetBottom > 0) maxSheetH else (screenH * 0.85f).toInt().coerceAtLeast(dp(240))
            minOf(measured, capH)
        } else {
            val maxPeek = (screenH * 0.68f).toInt().coerceAtLeast(dp(200))
            minOf(dp(peekDp) + bottomClearance, maxPeek)
        }

        val alreadyOpen = sheetBehavior.state == BottomSheetBehavior.STATE_COLLAPSED ||
            sheetBehavior.state == BottomSheetBehavior.STATE_EXPANDED
        if (alreadyOpen) {
            isSwappingSheetInPlace = true
            if (::sheetScrollView.isInitialized && !inPlace) sheetScrollView.scrollTo(0, 0)
            sheetBehavior.setPeekHeight(targetPeek, !UiAnimations.isReducedMotion(this))
            inScreenSheet.requestLayout()
            if (expandToFit) {
                inScreenSheet.post {
                    if (!isFinishing && !isDestroyed && sheetBehavior.state != BottomSheetBehavior.STATE_HIDDEN) {
                        sheetBehavior.state = BottomSheetBehavior.STATE_EXPANDED
                    }
                    isSwappingSheetInPlace = false
                }
            } else {
                inScreenSheet.post { isSwappingSheetInPlace = false }
            }
        } else {
            bottomDock.translationY = 0f
            UiAnimations.fadeHide(bottomDock, 120L)
            if (::sheetScrollView.isInitialized) sheetScrollView.scrollTo(0, 0)
            sheetBehavior.setPeekHeight(targetPeek, false)
            inScreenSheet.requestLayout()
            val openToken = ++sheetOpenSeq
            isSheetPendingOpen = true
            inScreenSheet.post {
                if (!isFinishing && !isDestroyed && openToken == sheetOpenSeq) {
                    isSheetPendingOpen = false
                    sheetBehavior.state = if (expandToFit) {
                        BottomSheetBehavior.STATE_EXPANDED
                    } else {
                        BottomSheetBehavior.STATE_COLLAPSED
                    }
                }
            }
        }
    }

    internal fun clearSheetStickyHeader() {
        if (::sheetStickyHeader.isInitialized) {
            sheetStickyHeader.removeAllViews()
            sheetStickyHeader.visibility = View.GONE
        }
    }

    internal fun hideInScreenSheet() {
        hideSoftKeyboard()
        val wasPending = isSheetPendingOpen
        isSheetPendingOpen = false
        sheetOpenSeq++
        if (wasPending && sheetBehavior.state == BottomSheetBehavior.STATE_HIDDEN) {
            sheetQuickSelectPinId = null
            clearSheetStickyHeader()
            clearSelectedMarker()
            if (::navigationController.isInitialized) navigationController.cancelPreviewOnSheetClosed()
            if (activeNavRoute == null) {
                resetMapPadding()
            }
            if (!isFullScreenMapMode) {
                bottomDock.translationY = 0f
                UiAnimations.fadeShow(bottomDock, 165L)
            }
        }
        sheetBehavior.state = BottomSheetBehavior.STATE_HIDDEN
    }

    private fun showPinCard(pin: PinItem, animateSwap: Boolean = false, swapForward: Boolean = true) {
        if (::pinCardController.isInitialized) pinCardController.showPinCard(pin, animateSwap, swapForward)
    }

    private fun showTappedPlaceCard(title: String, subtitle: String, lat: Double, lng: Double) {
        if (::placeDialogController.isInitialized) placeDialogController.showTappedPlaceCard(title, subtitle, lat, lng)
    }

    // --- Route Preview (Route From + Car / Bicycle / Walk Modes) & Active Navigation ---

    internal fun openRoutePreview(destLat: Double, destLng: Double, destTitle: String, modeOverride: TravelMode = travelMode) {
        navigationController.openRoutePreview(destLat, destLng, destTitle, modeOverride)
    }

    private fun moveCameraForNavigation(loc: Location, durationMs: Int = 500) {
        navigationController.moveCameraForNavigation(loc, durationMs)
    }

    private fun stopNavigation() {
        navigationController.stopNavigation()
    }

    private fun hasLocationPermission(): Boolean = gpsController.hasLocationPermission()
    private fun ensureLocationServiceOn(): Boolean = gpsController.ensureLocationServiceOn()
    private fun syncGpsPollingProfile(forceRestart: Boolean = false) = gpsController.syncGpsPollingProfile(forceRestart)
    private fun startLiveGpsUpdates(forceRestart: Boolean = false) = gpsController.startLiveGpsUpdates(forceRestart)
    private fun stopLiveGpsUpdates() = gpsController.stopLiveGpsUpdates()
    internal fun updateSpeedBadge(loc: Location?) = gpsController.updateSpeedBadge(loc)
    private fun updateLocationIconTint() = gpsController.updateLocationIconTint()

    internal fun updateFilterIconTint() {
        val p = currentPalette()
        val noTeam = selectedTeamFilter.isBlank() && viewModel.folderColumnFilter == null
        val color = when {
            visibleStatuses.containsAll(ALL_STATUSES) && !hideSentPins && noTeam -> p.iconTint
            visibleStatuses == setOf("pending") && !hideSentPins && noTeam -> DesignSystem.statusColor(p, PinStatus.PENDING)
            visibleStatuses == setOf("issue") && !hideSentPins && noTeam -> DesignSystem.statusColor(p, PinStatus.ISSUE)
            visibleStatuses == setOf("done") && !hideSentPins && noTeam -> p.green
            else -> p.accent
        }
        filterTabTint = if (color == p.iconTint) null else color
        syncNavDockPills()
    }

    internal fun updateScaleBar() {
        if (::scaleBarContainer.isInitialized) {
            if (!cachedScaleBarEnabled) {
                if (scaleBarContainer.visibility != View.GONE) scaleBarContainer.visibility = View.GONE
                return
            } else if (scaleBarContainer.visibility != View.VISIBLE) {
                scaleBarContainer.visibility = View.VISIBLE
            }
        }
        val density = resources.displayMetrics.density
        val backend = mapBackend ?: return
        val center = backend.getCenterLatLng() ?: return
        val zoom = backend.getZoom()
        if (lastScaleWidthPx >= 0 && lastScaleZoom.isFinite() && lastScaleLat.isFinite() &&
            kotlin.math.abs(zoom - lastScaleZoom) < 0.005 &&
            kotlin.math.abs(center.first - lastScaleLat) < 0.05
        ) return
        lastScaleZoom = zoom
        lastScaleLat = center.first
        val mpp = backend.getMetersPerPhysicalPixel() ?: return
        if (mpp <= 0.0 || !mpp.isFinite()) return
        val maxPx = 110f * density
        val maxMeters = mpp * maxPx

        val label: String
        val widthPx: Int
        if (cachedSpeedUnit == SpeedUnit.IMPERIAL) {
            val maxFt = maxMeters * 3.28084
            var chosenIdx = 0
            for (i in SCALE_STEPS_IMPERIAL.indices) {
                if (SCALE_STEPS_IMPERIAL[i] <= maxFt) chosenIdx = i else break
            }
            val chosenMeters = SCALE_STEPS_IMPERIAL[chosenIdx] / 3.28084
            widthPx = (chosenMeters / mpp).toInt().coerceIn(dp(32), dp(120))
            label = SCALE_LABELS_IMPERIAL[chosenIdx]
        } else {
            var chosenIdx = 0
            for (i in SCALE_STEPS_METRIC.indices) {
                if (SCALE_STEPS_METRIC[i] <= maxMeters) chosenIdx = i else break
            }
            widthPx = (SCALE_STEPS_METRIC[chosenIdx] / mpp).toInt().coerceIn(dp(32), dp(120))
            label = SCALE_LABELS_METRIC[chosenIdx]
        }

        if (label != lastScaleLabel) {
            lastScaleLabel = label
            tvScaleLabel.text = label
        }
        if (kotlin.math.abs(widthPx - lastScaleWidthPx) >= 2) {
            lastScaleWidthPx = widthPx
            scaleBarLine.setBarWidthPx(widthPx)
        }
    }

    // --- Full-Screen Overlay Page Host ---

    internal fun hideSoftKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
        val token = currentFocus?.windowToken ?: window.decorView.windowToken
        imm?.hideSoftInputFromWindow(token, 0)
        currentFocus?.clearFocus()
    }

    internal fun openFullPage(builder: () -> View) {
        pageOverlayContainer.animate().cancel()
        activePageCleanup?.invoke()
        activePageCleanup = null
        activePageBackHandler = null
        liveBookmarksRefresh = null
        livePinListRefresh = null
        liveEditHistoryRefresh = null
        hideSoftKeyboard()
        pageBackStack.clear()
        pageOverlayContainer.setBackgroundColor(currentPalette().pageBackdrop)
        pageOverlayContainer.removeAllViews()
        pageOverlayContainer.addView(builder())
        UiAnimations.animatePageEnter(pageOverlayContainer)
        syncGpsPollingProfile()
        updateSystemBarContrast(forFullPage = true)
    }

    internal fun pushSubPage(onBack: () -> Unit, builder: () -> View) {
        pageOverlayContainer.animate().cancel()
        activePageCleanup?.invoke()
        activePageCleanup = null
        activePageBackHandler = null
        liveBookmarksRefresh = null
        livePinListRefresh = null
        liveEditHistoryRefresh = null
        hideSoftKeyboard()
        pageBackStack.add(onBack)
        pageOverlayContainer.setBackgroundColor(currentPalette().pageBackdrop)
        val v = builder()
        UiAnimations.transitionSubPagePush(pageOverlayContainer, v, AppStrings.isRtl(this))
        updateSystemBarContrast(forFullPage = true)
    }

    internal fun popSubPage(builder: () -> View) {
        pageOverlayContainer.animate().cancel()
        activePageCleanup?.invoke()
        activePageCleanup = null
        activePageBackHandler = null
        liveBookmarksRefresh = null
        livePinListRefresh = null
        liveEditHistoryRefresh = null
        offlineMaps.setStateListener(null)
        hideSoftKeyboard()
        pageOverlayContainer.setBackgroundColor(currentPalette().pageBackdrop)
        val backView = builder()
        UiAnimations.transitionSubPagePop(pageOverlayContainer, backView, AppStrings.isRtl(this))
        updateSystemBarContrast(forFullPage = true)
    }

    /** Hidden performance test (long-press the version on the About page). */
    internal fun startPerformanceTest() {
        if (::performanceTestController.isInitialized) performanceTestController.start()
    }

    internal fun closeFullPage() {
        pageOverlayContainer.animate().cancel()
        activePageCleanup?.invoke()
        activePageCleanup = null
        activePageBackHandler = null
        liveBookmarksRefresh = null
        livePinListRefresh = null
        liveEditHistoryRefresh = null
        offlineMaps.setStateListener(null)
        hideSoftKeyboard()
        pageBackStack.clear()
        // Reset nav bar pills back to neutral white whenever returning to the map
        activeOpenNavTab = -1
        syncNavDockPills()
        updateSystemBarContrast(forFullPage = false)
        if (pageOverlayContainer.visibility != View.VISIBLE) {
            pageOverlayContainer.removeAllViews()
            syncGpsPollingProfile()
            return
        }
        UiAnimations.animatePageExit(pageOverlayContainer) {
            pageOverlayContainer.removeAllViews()
            syncGpsPollingProfile()
        }
    }

    internal fun makePageFrame(
        title: String,
        onBack: () -> Unit,
        rightAction: View? = null,
        scrollable: Boolean = true
    ): Pair<LinearLayout, LinearLayout> {
        val p = currentPalette()
        val night = p.isDark

        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = if (AppStrings.isRtl(this@MainActivity)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
            setBackgroundColor(p.pageBackdrop)
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setPadding(sideInsetLeft, statusBarInsetTop, sideInsetRight, maxOf(navBarInsetBottom, imeInsetBottom))
        }

        val appBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(8), dp(14), dp(8))
        }
        appBar.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_back)
            setColorFilter(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            UiAnimations.applyRowRipple(this@MainActivity, this, night)
            UiAnimations.attachSnappyPress(this)
            setOnClickListener { onBack() }
        })
        // A title made with pageTitle() has a second, smaller line (e.g. the folder name).
        val mainTitle = title.substringBefore('\n')
        val subTitle = title.substringAfter('\n', "").takeIf { it.isNotBlank() }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
                marginEnd = dp(8)
            }
        }
        titleCol.addView(TextView(this).apply {
            text = mainTitle
            textSize = 20f
            letterSpacing = -0.01f
            setTextColor(p.textPrimary)
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        if (subTitle != null) {
            titleCol.addView(TextView(this).apply {
                text = subTitle
                textSize = 13f
                setTextColor(p.textSecondary)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
        }
        appBar.addView(titleCol)
        if (rightAction != null) appBar.addView(rightAction)
        outer.addView(appBar)

        outer.addView(DesignSystem.createHairlineDivider(this, p))

        if (scrollable) {
            val scroll = ScrollView(this).apply {
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            }
            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(28))
            }
            scroll.addView(body)
            outer.addView(scroll)
            return outer to body
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        outer.addView(body)
        return outer to body
    }

    internal fun buildBookmarksAndTracksPage(): View =
        bookmarksPageController.buildBookmarksAndTracksPage()

    private fun handleImportUri(uri: Uri) {
        if (::folderActionsController.isInitialized) folderActionsController.handleImportUri(uri)
    }

    internal fun buildLocalDeviceAliasMap(): Map<String, String> = repository.buildLocalDeviceAliasMap()

    internal fun isLayerOwner(layer: LayerItem?): Boolean = repository.isLayerOwner(layer)

    private fun notifySyncError(err: String) {
        runOnUiThread {
            if (isFinishing || isDestroyed) return@runOnUiThread
            AppToast.show(this, "Sync failed: $err", long = true)
        }
    }

    internal fun deletePinHistoryEntryUnified(pin: PinItem, idx: Int): PinItem {
        return repository.deletePinHistoryEntry(pin, idx, ::notifySyncError)
    }

    internal fun restorePinStatusSnapshotUnified(previousPin: PinItem) {
        repository.restorePinStatusSnapshot(previousPin, ::notifySyncError)
    }

    /** The Lasso button sits next to the location button; it is hidden only while navigating. */
    internal fun applyLassoButtonVisibility() {
        if (!::btnLasso.isInitialized) return
        val show = activeNavRoute == null
        if (btnLasso.isAttachedToWindow) {
            UiAnimations.animateSpeedBadgeVisibility(btnLasso, show)
        } else {
            btnLasso.visibility = if (show) View.VISIBLE else View.GONE
        }
    }

    internal fun applyZoomButtonsVisibility() {
        if (!::zoomPillContainer.isInitialized) return
        val show = DevicePrefs.isShowZoomButtons(this)
        if (zoomPillContainer.isAttachedToWindow) {
            UiAnimations.animateSpeedBadgeVisibility(zoomPillContainer, show)
        } else {
            zoomPillContainer.visibility = if (show) View.VISIBLE else View.GONE
        }
    }


    private fun onRepositorySnapshotUpdated(snap: FolderIndexSnapshot) {
        viewModel.updateFolderSnapshot(snap)
        renderMapData()
        liveBookmarksRefresh?.invoke()
        livePinListRefresh?.invoke()
        liveEditHistoryRefresh?.invoke()
        if (isLassoMode) updateLassoUi()
    }


    internal fun refreshJoinedSync() {
        repository.refreshJoinedSync { snap ->
            if (isFinishing || isDestroyed) return@refreshJoinedSync
            if (::mapToolsController.isInitialized) {
                mapToolsController.handleSyncedSnapshotForDeepLinkAndAutoZoom(snap)
            }
        }
    }

    private fun joinShareCode(rawCode: String) {
        if (::folderActionsController.isInitialized) folderActionsController.joinShareCode(rawCode)
    }

    // --- Utilities & Lifecycle ---

    internal fun applyKeepAwakeFlag() {
        if (DevicePrefs.isKeepAwake(this) || activeNavRoute != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    internal fun safeStartActivity(intent: Intent, fallbackMsg: String = "No app available to handle this action") {
        runCatching { startActivity(intent) }
            .onFailure { AppToast.show(this, fallbackMsg) }
    }

    internal fun copyToClipboard(label: String, value: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, value))
        AppToast.show(this, AppStrings.labelCopied(this, label))
    }

    private fun collectLayerLatLngs(layerPins: List<PinItem>, layerTracks: List<TrackItem>): List<LatLng> =
        mapToolsController.collectLayerLatLngs(layerPins, layerTracks)

    private fun zoomToKmlBounds(pts: List<LatLng>, layerIdToReveal: String? = null) =
        mapToolsController.zoomToKmlBounds(pts, layerIdToReveal)

    internal fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onStart() {
        super.onStart()
        isActivityStarted = true
    }
    @Suppress("DEPRECATION")
    internal fun getInstalledVersionName(): String {
        val fallback = BuildConfig.VERSION_NAME.trim().removePrefix("v").removePrefix("V")
        return runCatching {
            val info = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                packageManager.getPackageInfo(packageName, 0)
            }
            (info.versionName ?: fallback).trim().removePrefix("v").removePrefix("V")
        }.getOrDefault(fallback)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyTransparentSystemBars()
    }

    override fun onResume() {
        AppToast.attach(this) { isDarkMapUi() }
        super.onResume()
        AppUpdateChecker.resumePendingInstallIfAllowed(this)
        isActivityResumed = true
        UiAnimations.refreshReducedMotionCache(this)
        backCallback?.isEnabled = true
        mapBackend?.onResume()
        if (hasLocationPermission()) startLiveGpsUpdates()
        if (currentMapDataKey() != lastRenderedDataKey) {
            renderMapData()
        }
        if (::teamLiveController.isInitialized) teamLiveController.onResume()
    }
    override fun onPause() {
        AppToast.detach(this)
        isActivityResumed = false
        if (::performanceTestController.isInitialized) performanceTestController.onPause()
        if (::gpsController.isInitialized) gpsController.pause()
        mapBackend?.onPause()
        super.onPause()
    }
    override fun onStop() {
        isActivityStarted = false
        LocalFolderStore.flushPendingWritesAsync(applicationContext)
        RustCoreBridge.trimNativeMemory(aggressive = false)
        super.onStop()
    }
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ||
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
        ) {
            val aggressive = level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE
            RustCoreBridge.trimNativeMemory(aggressive = aggressive)
        }
    }
    override fun onLowMemory() {
        super.onLowMemory()
        RustCoreBridge.trimNativeMemory(aggressive = true)
    }
    override fun onDestroy() {
        LocalFolderStore.onWriteError = null
        liveBookmarksRefresh = null
        livePinListRefresh = null
        liveEditHistoryRefresh = null
        activePageCleanup?.invoke()
        activePageCleanup = null
        pageOverlayContainer.animate().cancel()
        if (::undoController.isInitialized) undoController.dismiss(animate = false)
        offlineMaps.setStateListener(null)
        regionMaps.setOnInstalledChanged(null)
        mapDownloadCard?.destroy()
        mapDownloadCard = null
        mapUpdateStrip?.destroy()
        mapUpdateStrip = null
        if (::searchController.isInitialized) searchController.destroy()
        if (::mapToolsController.isInitialized) mapToolsController.destroy()
        if (::navigationController.isInitialized) navigationController.destroy()
        if (::teamLiveController.isInitialized) teamLiveController.destroy()
        if (::performanceTestController.isInitialized) performanceTestController.destroy()
        if (::gpsController.isInitialized) gpsController.destroy()
        if (::repository.isInitialized) repository.stop()
        mapBackend?.onDestroy()
        super.onDestroy()
    }
    private fun applyResponsiveChromeSizing() {
        if (!::btnLocate.isInitialized) return
        val compact = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val utilSize = dp(if (compact) 44 else 52)
        val locSize = dp(if (compact) 56 else 66)
        val utilPad = dp(if (compact) 9 else 11)
        val locPad = dp(if (compact) 14 else 17)
        val arcBox = dp(if (compact) 118 else 138)
        val arcCardOffset = dp(if (compact) 66 else 78)
        val arcDiagOffset = dp(if (compact) 50 else 59)

        fun sizeCircle(v: View, size: Int, padPx: Int, marginEndPx: Int? = null, marginBottomPx: Int? = null) {
            val lp = v.layoutParams as? ViewGroup.MarginLayoutParams ?: return
            lp.width = size
            lp.height = size
            if (marginEndPx != null) lp.marginEnd = marginEndPx
            if (marginBottomPx != null) lp.bottomMargin = marginBottomPx
            v.layoutParams = lp
            v.setPadding(padPx, padPx, padPx, padPx)
        }

        if (::rightArcCluster.isInitialized) {
            rightArcCluster.layoutParams = rightArcCluster.layoutParams.apply {
                width = arcBox
                height = arcBox
            }
        }
        if (::syncStatusContainer.isInitialized) {
            sizeCircle(syncStatusContainer, utilSize, 0)
            btnSyncStatus.setPadding(utilPad, utilPad, utilPad, utilPad)
        } else {
            sizeCircle(btnSyncStatus, utilSize, utilPad)
        }
        if (::btnCompass.isInitialized) sizeCircle(btnCompass, utilSize, dp(if (compact) 8 else 9))
        sizeCircle(btnStyleToggle, utilSize, utilPad, marginEndPx = 0, marginBottomPx = arcCardOffset)
        sizeCircle(btnRuler, utilSize, utilPad, marginEndPx = arcDiagOffset, marginBottomPx = arcDiagOffset)
        sizeCircle(btnLasso, utilSize, utilPad, marginEndPx = arcCardOffset, marginBottomPx = 0)
        sizeCircle(btnLocate, locSize, locPad, marginEndPx = 0, marginBottomPx = 0)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        applyResponsiveChromeSizing()
        updateScaleBar()
        if (::sheetBehavior.isInitialized && sheetBehavior.state != BottomSheetBehavior.STATE_HIDDEN) {
            val maxSheetH = (resources.displayMetrics.heightPixels - statusBarInsetTop - dp(12)).coerceAtLeast(dp(240))
            sheetBehavior.maxHeight = maxSheetH
            val maxPeek = (resources.displayMetrics.heightPixels * 0.62f).toInt().coerceAtLeast(dp(180))
            sheetBehavior.peekHeight = minOf(dp(activeSheetPeekDp) + navBarInsetBottom, maxPeek)
        }
        if (DevicePrefs.getThemeMode(this) == "auto") {
            applyMapChromeTheme()
            if (mapStyleMode == MapStyleMode.VECTOR) loadMapStyle()
            if (::pageOverlayContainer.isInitialized && pageOverlayContainer.visibility == View.VISIBLE) {
                pageOverlayContainer.setBackgroundColor(currentPalette().pageBackdrop)
            }
            val curPinId = selectedPinId
            val curTapped = viewModel.tappedLocation
            if (sheetBehavior.state != BottomSheetBehavior.STATE_HIDDEN) {
                if (curPinId != null) {
                    pinById[curPinId]?.let { showPinCard(it, animateSwap = false) }
                } else if (curTapped != null) {
                    showTappedPlaceCard(curTapped.title, curTapped.subtitle, curTapped.lat, curTapped.lng)
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState) }
}
