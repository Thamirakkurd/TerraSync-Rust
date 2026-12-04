package com.terrasync.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Crew side of live team positions: while the member has sharing switched on for at least one
 * cloud folder, this foreground service sends the phone's position to those folders about once a
 * minute, only inside the working hours from Settings. Outside working hours GPS is switched off
 * and the notification says when sharing resumes. The ongoing notification is the visible
 * indicator, and its Stop button turns sharing off for every folder.
 */
class LiveLocationService : Service(), LocationListener {

    companion object {
        private const val CHANNEL_ID = "terrasync_live_share"
        private const val NOTIF_ID = 39207
        private const val ACTION_SYNC = "com.terrasync.app.action.LIVE_SYNC"
        private const val ACTION_STOP_ALL = "com.terrasync.app.action.LIVE_STOP_ALL"
        private const val PUBLISH_EVERY_MS = 60_000L
        private const val MAX_FIX_AGE_MS = 3 * 60_000L

        @Volatile var isRunning = false
            private set

        private fun hasLocationPerm(ctx: Context): Boolean =
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        /** Folders this phone shares with, limited to folders it still has. */
        fun activeLayerIds(ctx: Context): Set<String> {
            val joined = DevicePrefs.getJoinedLayerIds(ctx)
            return DevicePrefs.getLiveShareLayerIds(ctx).filterTo(LinkedHashSet()) { it in joined }
        }

        /**
         * Starts, refreshes or stops the service to match the sharing switches. Call it from the
         * foreground (app open), because Android does not let a location service start from the background.
         */
        fun sync(context: Context) {
            if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true)) return
            val appCtx = context.applicationContext
            if (activeLayerIds(appCtx).isEmpty() || !hasLocationPerm(appCtx)) {
                if (isRunning) runCatching { appCtx.stopService(Intent(appCtx, LiveLocationService::class.java)) }
                return
            }
            val intent = Intent(appCtx, LiveLocationService::class.java).apply { action = ACTION_SYNC }
            runCatching { ContextCompat.startForegroundService(appCtx, intent) }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var locationManager: LocationManager? = null
    private var updatesOn = false
    private var lastFix: Location? = null
    private var lastPublishMs = 0L
    private var layerIds: Set<String> = emptySet()
    private var lastNotifUntil: String? = null

    private val tick = object : Runnable {
        override fun run() {
            evaluate()
            handler.postDelayed(this, PUBLISH_EVERY_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        if (intent?.action == ACTION_STOP_ALL) {
            if (!isRunning && hasLocationPerm(this)) {
                runCatching {
                    val stopUntil = TimeFormatters.hourMinute(System.currentTimeMillis())
                    ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(stopUntil), type)
                }
            }
            val ids = activeLayerIds(this)
            DevicePrefs.clearLiveShare(this)
            LiveTeam.markStopped(ids)
            shutdown()
            return START_NOT_STICKY
        }
        // startForegroundService() requires startForeground() even when we are about to stop.
        layerIds = activeLayerIds(this)
        val untilStr = TimeFormatters.hourMinute(maxActiveExpiryMs(layerIds))
        val started = hasLocationPerm(this) && runCatching {
            ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(untilStr), type)
            true
        }.getOrDefault(false)
        if (!started || layerIds.isEmpty()) {
            shutdown()
            return START_NOT_STICKY
        }
        lastNotifUntil = untilStr
        isRunning = true
        handler.removeCallbacks(tick)
        handler.post(tick)
        return START_STICKY
    }

    private fun maxActiveExpiryMs(ids: Collection<String>, now: Long = System.currentTimeMillis()): Long {
        var maxExp = 0L
        for (id in ids) {
            val exp = DevicePrefs.getLiveShareExpiresAt(this, id)
            if (exp > maxExp) maxExp = exp
        }
        return if (maxExp > 0L) maxExp else LiveTeam.nextWorkEndEpochMs(this, now)
    }

    /** Runs every minute: expires finished layers, stops service when none remain, and publishes fixes. */
    private fun evaluate() {
        val now = System.currentTimeMillis()
        val current = activeLayerIds(this)
        if (current.isEmpty()) {
            shutdown()
            return
        }
        val expiredIds = current.filter { id ->
            val expiresAt = DevicePrefs.getLiveShareExpiresAt(this, id)
            (expiresAt > 0L && now >= expiresAt) ||
                (expiresAt <= 0L && !LiveTeam.isWithinWorkHours(this, now))
        }
        if (expiredIds.isNotEmpty()) {
            for (id in expiredIds) {
                DevicePrefs.setLiveShare(this, id, false)
            }
            LiveTeam.markStopped(expiredIds)
        }
        layerIds = activeLayerIds(this)
        if (layerIds.isEmpty()) {
            shutdown()
            return
        }
        startUpdates()
        publishIfDue(force = false)
        val untilStr = TimeFormatters.hourMinute(maxActiveExpiryMs(layerIds, now))
        if (untilStr != lastNotifUntil) {
            lastNotifUntil = untilStr
            runCatching {
                (getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)
                    ?.notify(NOTIF_ID, buildNotification(untilStr))
            }
        }
    }

    private fun publishIfDue(force: Boolean) {
        val fix = lastFix ?: return
        val now = System.currentTimeMillis()
        if (!force && now - lastPublishMs < PUBLISH_EVERY_MS - 5_000L) return
        if (now - fix.time > MAX_FIX_AGE_MS) return
        if (!NetworkState.hasValidatedInternet(this)) return // no queued backlog of stale positions
        lastPublishMs = now
        LiveTeam.publishPosition(this, layerIds, fix.latitude, fix.longitude, fix.accuracy)
    }

    @SuppressLint("MissingPermission")
    private fun startUpdates() {
        if (updatesOn) return
        val lm = locationManager ?: return
        if (!hasLocationPerm(this)) return
        val providers = lm.getProviders(true)
        runCatching {
            if (LocationManager.GPS_PROVIDER in providers) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 30_000L, 5f, this, Looper.getMainLooper())
            }
            if (LocationManager.NETWORK_PROVIDER in providers) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 60_000L, 10f, this, Looper.getMainLooper())
            }
            updatesOn = true
        }
        // Seed with a recent last-known fix so the first position goes out without waiting.
        runCatching {
            providers.mapNotNull { lm.getLastKnownLocation(it) }
                .filter { System.currentTimeMillis() - it.time < MAX_FIX_AGE_MS }
                .maxByOrNull { it.time }
                ?.let { onLocationChanged(it) }
        }
    }

    private fun stopUpdates() {
        if (!updatesOn) return
        runCatching { locationManager?.removeUpdates(this) }
        updatesOn = false
    }

    override fun onLocationChanged(location: Location) {
        val prev = lastFix
        // Keep a GPS fix over a coarser network fix from about the same moment.
        val better = prev == null ||
            location.time - prev.time > 45_000L ||
            (location.hasAccuracy() && (!prev.hasAccuracy() || location.accuracy <= prev.accuracy))
        if (better) lastFix = location
        if (layerIds.isNotEmpty()) publishIfDue(force = false)
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {}

    private fun shutdown() {
        handler.removeCallbacks(tick)
        stopUpdates()
        isRunning = false
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        stopUpdates()
        isRunning = false
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(untilTimeStr: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 31,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 32,
            Intent(this, LiveLocationService::class.java).apply { action = ACTION_STOP_ALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = AppStrings.liveShareNotifTitle(this)
        val body = AppStrings.liveShareNotifUntilBody(this, untilTimeStr)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openIntent)
            .addAction(0, AppStrings.liveShareStop(this), stopIntent)
            .build()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Live location sharing", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while your position is shared with a folder owner"
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
        )
    }
}
