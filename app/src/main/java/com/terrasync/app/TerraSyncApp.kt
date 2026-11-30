package com.terrasync.app

import android.app.Application
import android.os.Build

class TerraSyncApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val ver = BuildConfig.VERSION_NAME.trim().removePrefix("v").removePrefix("V").ifBlank { "4.0.0" }
        RoutingEngine.userAgent = "TerraSync/$ver (https://github.com/Thamirakkurd/TerraSync)"
        RoutingEngine.appContext = applicationContext
        NetworkState.register(applicationContext)
        if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true)) return
        AppExecutors.batchIoExecutor.execute {
            OfflineRoutingEngine.cleanupOrphanedTempFiles(applicationContext)
        }
    }
}
