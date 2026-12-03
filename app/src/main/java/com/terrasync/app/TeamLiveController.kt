package com.terrasync.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.firebase.firestore.ListenerRegistration

/**
 * Live team positions.
 *
 * Crew: the "Share my live location" switch per cloud folder (opt-in, with a confirmation and an
 * ongoing notification from [LiveLocationService]).
 * Owner, and users the owner allowed: crew markers on the map (one Firestore listener per folder)
 * and the "Team live locations" page, where the owner chooses who else may see the team.
 */
class TeamLiveController(
    private val activity: AppCompatActivity,
    private val repository: TerraSyncRepository,
    private val getBackend: () -> MapBackend?,
    private val dp: (Int) -> Int,
    private val currentPalette: () -> ThemePalette,
    private val makePageFrame: (String, () -> Unit, View?, Boolean) -> Pair<LinearLayout, LinearLayout>,
    private val themedDialogBuilder: (String) -> AlertDialog.Builder,
    private val showThemedDialog: (AlertDialog, Boolean) -> AlertDialog,
    private val hasLocationPermission: () -> Boolean,
    private val requestLocationPermission: () -> Unit,
    private val requestBackgroundLocationPermission: (thenAskBattery: Boolean) -> Unit,
    private val requestBatteryExemption: () -> Unit,
    private val ensureNotificationPermission: () -> Unit,
    private val focusOnMap: (Double, Double) -> Unit,
    private val isActivityAlive: () -> Boolean
) {
    private val listeners = HashMap<String, ListenerRegistration>()
    private val positionsByLayer = HashMap<String, List<TeamMemberPosition>>()
    private val handler = Handler(Looper.getMainLooper())
    private var lastSnapshot: FolderIndexSnapshot? = null
    private var lastErrorToastMs = 0L
    private var promptedBgOrBatteryThisSession = false

    /** Re-draws the markers once a minute so the "2m" ages and colours stay current. */
    private val ageTick = object : Runnable {
        override fun run() {
            pushToMap()
            if (listeners.isNotEmpty()) handler.postDelayed(this, 60_000L)
        }
    }

    private val memberChecked = HashSet<String>()

    /** May be called from any thread; work happens on the main thread. */
    fun onSnapshot(snap: FolderIndexSnapshot) {
        if (!AppExecutors.isMainThread()) {
            AppExecutors.postMain { if (isActivityAlive()) onSnapshot(snap) }
            return
        }
        lastSnapshot = snap
        if (LiveTeam.currentUid() != null) {
            for (layer in snap.layers) {
                if (LocalFolderStore.isLocalLayerId(layer.id) || !memberChecked.add(layer.id)) continue
                if (!repository.isLayerOwner(layer)) {
                    LiveTeam.registerMember(activity.applicationContext, layer.id)
                } else if (layer.creatorUid.isBlank()) {
                    repository.syncRepo.claimLayerOwnerIfBlank(layer.id)
                }
            }
        }
        refreshListeners()
    }

    fun onResume() {
        LiveLocationService.sync(activity)
    }

    private fun refreshListeners() {
        val snap = lastSnapshot ?: return
        val want = snap.layers
            .filter { repository.canViewTeam(it) && DevicePrefs.isTeamShownOnMap(activity, it.id) }
            .map { it.id }
            .toSet()
        val wasEmpty = listeners.isEmpty()
        for (id in listeners.keys.toList()) {
            if (id !in want) {
                listeners.remove(id)?.remove()
                positionsByLayer.remove(id)
            }
        }
        for (id in want) {
            if (id in listeners) continue
            val reg = LiveTeam.listenPositions(
                id,
                onUpdate = { list ->
                    if (!isActivityAlive()) return@listenPositions
                    positionsByLayer[id] = list
                    pushToMap()
                },
                onError = { msg -> onListenError(id, msg) }
            ) ?: continue
            listeners[id] = reg
        }
        if (listeners.isEmpty()) {
            handler.removeCallbacks(ageTick)
        } else if (wasEmpty) {
            handler.removeCallbacks(ageTick)
            handler.postDelayed(ageTick, 60_000L)
        }
        pushToMap()
    }

    private fun onListenError(layerId: String, msg: String) {
        listeners.remove(layerId)?.remove()
        positionsByLayer.remove(layerId)
        pushToMap()
        val now = System.currentTimeMillis()
        if (isActivityAlive() && now - lastErrorToastMs > 60_000L) {
            lastErrorToastMs = now
            AppToast.show(activity, "Team locations: $msg", long = true)
        }
    }

    /** One marker per person (newest position across folders), hiding myself and positions older than a day. */
    private fun pushToMap() {
        val me = repository.currentUid()
        val cutoff = System.currentTimeMillis() - 24L * 3600_000L
        val newest = HashMap<String, TeamMemberPosition>()
        for (list in positionsByLayer.values) {
            for (pos in list) {
                if (pos.uid == me || pos.updatedAtMs < cutoff || !pos.sharing) continue
                val cur = newest[pos.uid]
                if (cur == null || pos.updatedAtMs > cur.updatedAtMs) newest[pos.uid] = pos
            }
        }
        getBackend()?.setTeamPositions(newest.values.sortedBy { it.updatedAtMs })
    }

    // --- Crew opt-in ---------------------------------------------------------------------

    fun isSharing(layerId: String): Boolean = layerId in DevicePrefs.getLiveShareLayerIds(activity)

    /** Turns sharing on (after a confirmation) or off for one folder. */
    fun toggleSharing(layer: LayerItem, onChanged: () -> Unit) {
        if (isSharing(layer.id)) {
            DevicePrefs.setLiveShare(activity, layer.id, false)
            LiveTeam.markStopped(listOf(layer.id))
            LiveLocationService.sync(activity)
            onChanged()
            return
        }
        if (!hasLocationPermission()) {
            requestLocationPermission()
            AppToast.show(activity, "Allow location first, then switch sharing on", long = true)
            return
        }
        if (LiveTeam.isWithinWorkHours(activity)) {
            val start = PinEditHistoryAudit.formatMinutes(DevicePrefs.getWorkStartMinutes(activity))
            val end = PinEditHistoryAudit.formatMinutes(DevicePrefs.getWorkEndMinutes(activity))
            showThemedDialog(
                themedDialogBuilder(AppStrings.shareLiveConfirmTitle(activity))
                    .setMessage(AppStrings.shareLiveConfirmBody(activity, layer.name, start, end))
                    .setPositiveButton(AppStrings.shareAction(activity)) { _, _ ->
                        ensureNotificationPermission()
                        val expiresAt = LiveTeam.nextWorkEndEpochMs(activity)
                        DevicePrefs.setLiveShare(activity, layer.id, true, expiresAt)
                        LiveLocationService.sync(activity)
                        onChanged()
                        maybePromptBackgroundAndBattery()
                    }
                    .setNegativeButton(AppStrings.cancel(activity), null)
                    .create(),
                false
            )
            return
        }

        val p = currentPalette()
        val durationMinutes = intArrayOf(30, 60, 120, 240)
        val durationLabels = arrayOf(
            AppStrings.duration30Min(activity),
            AppStrings.duration1Hour(activity),
            AppStrings.duration2Hours(activity),
            AppStrings.duration4Hours(activity)
        )
        var selectedIdx = 1 // Default to 1 hour
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        body.addView(TextView(activity).apply {
            text = AppStrings.shareAfterHoursBody(activity, layer.name)
            textSize = 14f
            setTextColor(p.textSecondary)
            setPadding(0, 0, 0, dp(10))
        })
        val radioGroup = RadioGroup(activity).apply {
            orientation = RadioGroup.VERTICAL
        }
        val tintList = ColorStateList.valueOf(p.accentPrimary)
        durationLabels.forEachIndexed { idx, label ->
            val rb = RadioButton(activity).apply {
                id = View.generateViewId()
                text = label
                textSize = 15f
                setTextColor(p.textPrimary)
                buttonTintList = tintList
                isChecked = idx == selectedIdx
                setPadding(dp(6), dp(6), dp(6), dp(6))
            }
            radioGroup.addView(rb)
            if (idx == selectedIdx) radioGroup.check(rb.id)
        }
        radioGroup.setOnCheckedChangeListener { group, checkedId ->
            for (i in 0 until group.childCount) {
                if (group.getChildAt(i).id == checkedId) {
                    selectedIdx = i
                    break
                }
            }
        }
        body.addView(radioGroup)

        showThemedDialog(
            themedDialogBuilder(AppStrings.shareAfterHoursTitle(activity))
                .setView(body)
                .setPositiveButton(AppStrings.shareAction(activity)) { _, _ ->
                    ensureNotificationPermission()
                    val chosenMinutes = durationMinutes[selectedIdx]
                    val expiresAt = System.currentTimeMillis() + chosenMinutes * 60_000L
                    DevicePrefs.setLiveShare(activity, layer.id, true, expiresAt)
                    LiveLocationService.sync(activity)
                    onChanged()
                    maybePromptBackgroundAndBattery()
                }
                .setNegativeButton(AppStrings.cancel(activity), null)
                .create(),
            false
        )
    }

    private fun maybePromptBackgroundAndBattery() {
        if (!isActivityAlive() || promptedBgOrBatteryThisSession) return
        val needsBgLocation = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED
        val pm = activity.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val needsBatteryExemption = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            pm != null && !pm.isIgnoringBatteryOptimizations(activity.packageName)
        if (!needsBgLocation && !needsBatteryExemption) return

        promptedBgOrBatteryThisSession = true
        val body = when {
            needsBgLocation && needsBatteryExemption -> AppStrings.bgLiveLocationBodyBoth(activity)
            needsBgLocation -> AppStrings.bgLiveLocationBodyBgOnly(activity)
            else -> AppStrings.bgLiveLocationBodyBatteryOnly(activity)
        }
        showThemedDialog(
            themedDialogBuilder(AppStrings.bgLiveLocationTitle(activity))
                .setMessage(body)
                .setPositiveButton(AppStrings.allowOrOpenSettingsBtn(activity)) { _, _ ->
                    if (needsBgLocation) {
                        requestBackgroundLocationPermission(needsBatteryExemption)
                    } else {
                        requestBatteryExemption()
                    }
                }
                .setNegativeButton(AppStrings.notNowBtn(activity), null)
                .create(),
            false
        )
    }

    // --- Owner page ----------------------------------------------------------------------

    fun buildTeamPage(layer: LayerItem, onBack: () -> Unit): View {
        val p = currentPalette()
        val (outer, body) = makePageFrame(pageTitle(AppStrings.teamLiveLocations(activity), layer.name), onBack, null, true)
        val isOwner = repository.isLayerOwner(layer)

        val mapCard = DesignSystem.createGroupedCard(activity, p, radiusDp = 16f, paddingHDp = 14, paddingVDp = 4)
        mapCard.addView(
            DesignSystem.createSettingsSwitchRow(
                activity,
                AppStrings.showTeamOnMap(activity),
                AppStrings.showTeamOnMapSub(activity),
                DevicePrefs.isTeamShownOnMap(activity, layer.id),
                p
            ) { on ->
                DevicePrefs.setTeamShownOnMap(activity, layer.id, on)
                refreshListeners()
            }
        )
        body.addView(mapCard)

        body.addView(TextView(activity).apply {
            text = AppStrings.teamMembersHeader(activity)
            textSize = 11.5f
            letterSpacing = 0.06f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textMuted)
            setPadding(dp(6), dp(6), dp(6), dp(6))
        })
        val listCard = DesignSystem.createGroupedCard(activity, p, radiusDp = 16f, paddingHDp = 14, paddingVDp = 6)
        val loading = TextView(activity).apply {
            text = "…"
            textSize = 13f
            setTextColor(p.textSecondary)
            setPadding(0, dp(10), 0, dp(10))
        }
        listCard.addView(loading)
        body.addView(listCard)
        if (!isOwner) {
            body.addView(TextView(activity).apply {
                text = AppStrings.teamOnlyOwnerGrants(activity)
                textSize = 12f
                setTextColor(p.textMuted)
                setPadding(dp(6), 0, dp(6), dp(8))
            })
        }

        val viewers = layer.liveViewers.toMutableSet()
        LiveTeam.loadMembers(layer.id) { members, err ->
            if (!isActivityAlive()) return@loadMembers
            listCard.removeAllViews()
            if (members == null) {
                listCard.addView(TextView(activity).apply {
                    text = err ?: "Could not load members"
                    textSize = 13f
                    setTextColor(p.textSecondary)
                    setPadding(0, dp(10), 0, dp(10))
                })
                return@loadMembers
            }
            val me = repository.currentUid()
            val positions = positionsByLayer[layer.id].orEmpty().associateBy { it.uid }
            val people = LinkedHashMap<String, String>()
            members.sortedBy { it.name.lowercase() }.forEach { people[it.uid] = it.name }
            positions.values.forEach { if (it.uid !in people) people[it.uid] = it.name }
            people.remove(me)
            people.remove(layer.creatorUid)
            if (people.isEmpty()) {
                listCard.addView(TextView(activity).apply {
                    text = AppStrings.teamNoMembers(activity)
                    textSize = 13f
                    setTextColor(p.textSecondary)
                    setPadding(0, dp(10), 0, dp(10))
                })
                return@loadMembers
            }
            var first = true
            for ((uid, name) in people) {
                if (!first) listCard.addView(DesignSystem.createHairlineDivider(activity, p))
                first = false
                listCard.addView(buildMemberRow(layer, uid, name, positions[uid], isOwner, viewers))
            }
        }
        return outer
    }

    private fun buildMemberRow(
        layer: LayerItem,
        uid: String,
        name: String,
        pos: TeamMemberPosition?,
        isOwner: Boolean,
        viewers: MutableSet<String>
    ): View {
        val p = currentPalette()
        val now = System.currentTimeMillis()
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val head = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val textCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(TextView(activity).apply {
            text = name
            textSize = 14.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        val ago = pos?.let {
            DateUtils.getRelativeTimeSpanString(it.updatedAtMs, now, DateUtils.MINUTE_IN_MILLIS).toString()
        }
        val live = pos != null && pos.sharing && now - pos.updatedAtMs < 15 * 60_000L
        textCol.addView(TextView(activity).apply {
            text = when {
                pos == null -> AppStrings.teamNotSharing(activity)
                live -> AppStrings.teamSharingNow(activity, ago.orEmpty())
                else -> AppStrings.teamLastSeen(activity, ago.orEmpty())
            }
            textSize = 12.5f
            setTextColor(if (live) p.accentPrimary else p.textSecondary)
            setPadding(0, dp(2), 0, 0)
        })
        head.addView(textCol)
        if (pos != null) {
            head.setOnClickListener { focusOnMap(pos.lat, pos.lng) }
            UiAnimations.applyRowRipple(activity, head, p.isDark)
        }
        row.addView(head)

        if (isOwner) {
            val sw = MaterialSwitch(activity).apply {
                isChecked = uid in viewers
                DesignSystem.styleMaterialSwitch(this, p)
            }
            val grantRow = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, 0)
            }
            grantRow.addView(TextView(activity).apply {
                text = AppStrings.canSeeTeam(activity)
                textSize = 13f
                setTextColor(p.textSecondary)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            grantRow.addView(sw)
            var reverting = false
            sw.setOnCheckedChangeListener { btn, checked ->
                if (reverting) return@setOnCheckedChangeListener
                btn.isEnabled = false
                LiveTeam.setViewer(layer.id, uid, checked) { ok, err ->
                    if (!isActivityAlive()) return@setViewer
                    btn.isEnabled = true
                    if (ok) {
                        if (checked) viewers.add(uid) else viewers.remove(uid)
                    } else {
                        reverting = true
                        btn.isChecked = !checked
                        reverting = false
                        AppToast.show(activity, err ?: "Could not save", long = true)
                    }
                }
            }
            row.addView(grantRow)
        }
        return row
    }

    fun destroy() {
        handler.removeCallbacks(ageTick)
        listeners.values.forEach { runCatching { it.remove() } }
        listeners.clear()
        positionsByLayer.clear()
    }
}
