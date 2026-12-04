package com.terrasync.app

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Floating 5-second Undo controller for accidental field status changes (Pending / Done / Issue).
 */
class StatusUndoController(
    private val banner: LinearLayout,
    private val tvMessage: TextView,
    private val btnAction: TextView
) {
    companion object {
        /** Dedicated neutral charcoal pill; never derived from the primary CTA color. */
        internal fun bannerFillColor(isDark: Boolean): Int =
            Color.parseColor(if (isDark) "#242724" else "#2E292B")
    }

    private val handler = Handler(Looper.getMainLooper())
    private var dismissRunnable: Runnable? = null
    private var countdownStartRunnable: Runnable? = null
    private var countdownBar: View? = null

    private fun ensureCountdownBar(ctx: Context): View {
        countdownBar?.let { return it }
        val d = ctx.resources.displayMetrics.density
        val padStart = banner.paddingStart
        val padTop = banner.paddingTop
        val padEnd = banner.paddingEnd
        val padBottom = banner.paddingBottom

        val existing = ArrayList<View>(banner.childCount)
        for (i in 0 until banner.childCount) {
            existing.add(banner.getChildAt(i))
        }
        banner.removeAllViews()

        val contentRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(padStart, padTop, padEnd, padBottom)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        for (child in existing) {
            contentRow.addView(child)
        }

        val bar = View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (2f * d).toInt().coerceAtLeast(1)
            )
            visibility = View.GONE
        }

        banner.orientation = LinearLayout.VERTICAL
        banner.setPadding(0, 0, 0, 0)
        banner.addView(contentRow)
        banner.addView(bar)
        countdownBar = bar
        return bar
    }

    private fun cancelCountdown() {
        countdownStartRunnable?.let { countdownBar?.removeCallbacks(it) }
        countdownStartRunnable = null
        countdownBar?.animate()?.cancel()
    }

    fun applyTheme(ctx: Context, p: ThemePalette) {
        val d = ctx.resources.displayMetrics.density
        val radiusPx = 22f * d
        ensureCountdownBar(ctx).setBackgroundColor(p.accentWarm)
        banner.background = DesignSystem.buildOpaqueDrawable(
            ctx = ctx,
            fillColor = bannerFillColor(p.isDark),
            radiusDp = 22f,
            strokeColor = p.borderSubtle,
            strokeDp = if (p.isDark) 1f else 0f
        )
        banner.elevation = 8f * d
        banner.clipToOutline = true
        DesignSystem.applyDirectionalShadow(banner, p)
        tvMessage.setTextColor(Color.WHITE)
        btnAction.setTextColor(p.accentWarm)
        UiAnimations.applyRoundedRipple(
            ctx,
            btnAction,
            android.graphics.Color.argb(44, 240, 101, 31),
            14f,
            isDark = true
        )
        UiAnimations.attachSnappyPress(btnAction, 0.94f)
        banner.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        banner.tag = radiusPx
    }

    fun show(
        ctx: Context,
        previousPin: PinItem,
        message: String,
        onUndo: (PinItem) -> Unit
    ) {
        dismissRunnable?.let { handler.removeCallbacks(it) }
        cancelCountdown()
        val isRtl = AppStrings.isRtl(ctx)
        banner.layoutDirection = if (isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        tvMessage.text = message
        btnAction.text = AppStrings.undo(ctx)
        btnAction.setOnClickListener {
            dismissRunnable?.let { handler.removeCallbacks(it) }
            dismissRunnable = null
            cancelCountdown()
            UiAnimations.hapticConfirm(btnAction)
            UiAnimations.hideSlideBottom(banner, 140L)
            onUndo(previousPin)
        }
        val bar = ensureCountdownBar(ctx)
        if (UiAnimations.isReducedMotion(ctx)) {
            bar.visibility = View.GONE
        } else {
            bar.visibility = View.VISIBLE
            bar.scaleX = 1f
            val startAnim = Runnable {
                countdownStartRunnable = null
                bar.pivotX = if (isRtl) bar.width.toFloat() else 0f
                bar.animate().cancel()
                bar.scaleX = 1f
                bar.animate()
                    .scaleX(0f)
                    .setDuration(5200L)
                    .setInterpolator(LinearInterpolator())
                    .start()
            }
            countdownStartRunnable = startAnim
            bar.post(startAnim)
        }
        UiAnimations.showSlideBottom(banner, 175L)
        val r = Runnable {
            dismissRunnable = null
            cancelCountdown()
            UiAnimations.hideSlideBottom(banner, 140L)
        }
        dismissRunnable = r
        handler.postDelayed(r, 5200L)
    }

    fun dismiss(animate: Boolean = true) {
        dismissRunnable?.let { handler.removeCallbacks(it) }
        dismissRunnable = null
        cancelCountdown()
        if (animate) {
            UiAnimations.hideSlideBottom(banner, 140L)
        } else {
            banner.animate().cancel()
            banner.visibility = View.GONE
            banner.alpha = 1f
            banner.translationY = 0f
        }
    }
}
