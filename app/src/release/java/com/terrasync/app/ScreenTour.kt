package com.terrasync.app

import android.content.Intent

/** The screen tour exists only in debug builds (see src/debug). Release builds ignore it. */
internal class ScreenTour(@Suppress("UNUSED_PARAMETER") activity: MainActivity) {
    fun handle(@Suppress("UNUSED_PARAMETER") intent: Intent?): Boolean = false
}
