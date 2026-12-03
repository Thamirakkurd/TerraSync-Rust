package com.terrasync.app

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.lang.ref.WeakReference

/**
 * Short messages ("Marked Done", "Building bicycle route…"), shown as a small pill at the top
 * of the screen instead of Android's toast, which sits at the bottom right over the buttons of
 * open sheets and the bottom bar. Without the app on screen it falls back to Android's toast.
 */
object AppToast {
    private val main = Handler(Looper.getMainLooper())
    private var activityRef: WeakReference<Activity>? = null
    private var isDark: () -> Boolean = { false }
    private var pillDark: Boolean? = null
    private var pillRef: WeakReference<TextView>? = null
    private val hide = Runnable { hideNow() }

    /** The app's screen is in front (MainActivity.onResume) / not any more (onPause). */
    fun attach(activity: Activity, isDark: () -> Boolean) {
        activityRef = WeakReference(activity)
        this.isDark = isDark
    }

    fun detach(activity: Activity) {
        if (activityRef?.get() === activity) activityRef = null
        main.removeCallbacks(hide)
        pillRef?.get()?.visibility = View.GONE
    }

    fun show(context: Context, text: CharSequence, long: Boolean = false) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { show(context, text, long) }
            return
        }
        val activity = activityRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
        val content = activity?.findViewById<ViewGroup>(android.R.id.content)
        if (activity == null || content == null) {
            Toast.makeText(context.applicationContext, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
            return
        }
        val dark = runCatching { isDark() }.getOrDefault(false)
        val pill = pillRef?.get()?.takeIf { it.parent === content && pillDark == dark } ?: run {
            pillRef?.get()?.let { (it.parent as? ViewGroup)?.removeView(it) }
            pillDark = dark
            makePill(activity, content, dark)
        }
        pill.text = text
        val dp = activity.resources.displayMetrics.density
        val top = ViewCompat.getRootWindowInsets(content)?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
        (pill.layoutParams as? FrameLayout.LayoutParams)?.let {
            it.topMargin = top + (12 * dp).toInt()
            pill.layoutParams = it
        }
        pill.bringToFront()
        pill.animate().cancel()
        if (pill.visibility != View.VISIBLE) {
            pill.alpha = 0f
            pill.translationY = -8 * dp
            pill.visibility = View.VISIBLE
        }
        pill.animate().alpha(1f).translationY(0f).setDuration(if (UiAnimations.isReducedMotion(activity)) 0L else 160L).start()
        main.removeCallbacks(hide)
        main.postDelayed(hide, if (long) 4_000L else 2_500L)
    }

    /** Hides the message now (e.g. "Building route…" once the route is there). */
    fun hideNow() {
        main.removeCallbacks(hide)
        val pill = pillRef?.get() ?: return
        pill.animate().cancel()
        if (UiAnimations.isReducedMotion(pill.context)) {
            pill.alpha = 0f
            pill.visibility = View.GONE
            return
        }
        pill.animate()
            .alpha(0f)
            .translationY(-8f * pill.resources.displayMetrics.density)
            .setDuration(160L)
            .withEndAction { pill.visibility = View.GONE }
            .start()
    }

    private fun makePill(activity: Activity, content: ViewGroup, dark: Boolean): TextView {
        val dp = activity.resources.displayMetrics.density
        val pill = TextView(activity).apply {
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(if (dark) Color.parseColor("#161715") else Color.WHITE)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            setPadding((18 * dp).toInt(), (11 * dp).toInt(), (18 * dp).toInt(), (11 * dp).toInt())
            background = GradientDrawable().apply {
                setColor(if (dark) Color.parseColor("#F4F4F0") else Color.parseColor("#2A2C28"))
                cornerRadius = 22 * dp
            }
            elevation = 12 * dp
            visibility = View.GONE
            // Tap to close early.
            setOnClickListener { main.removeCallbacks(hide); hideNow() }
        }
        val maxW = activity.resources.displayMetrics.widthPixels - (32 * dp).toInt()
        pill.maxWidth = maxW
        content.addView(pill, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        ))
        pillRef = WeakReference(pill)
        return pill
    }
}
