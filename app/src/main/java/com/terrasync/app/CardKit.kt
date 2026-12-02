package com.terrasync.app

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton

/**
 * Shared parts of the pin card and the place card (the app's design language):
 * a row of pills (dark main action, light grey others, round "more" button),
 * section titles, rounded cards, the coordinates line and note boxes.
 */
object CardKit {

    class Pill(
        val label: String,
        val iconRes: Int,
        val main: Boolean = false,
        val onClick: () -> Unit
    )

    private fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    /** Pills share the row; the round "more" button (if given) sits at the end. */
    fun pillRow(ctx: Context, p: ThemePalette, pills: List<Pill>, onMore: (() -> Unit)? = null): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(ctx, 12) }
        }
        pills.forEachIndexed { idx, pill ->
            row.addView(MaterialButton(ctx).apply {
                text = pill.label
                textSize = 13.5f
                setTypeface(null, Typeface.BOLD)
                isAllCaps = false
                setSingleLine(true)
                insetTop = 0
                insetBottom = 0
                minWidth = 0
                minimumWidth = 0
                minHeight = 0
                minimumHeight = 0
                setPadding(dp(ctx, 8), 0, dp(ctx, 10), 0)
                cornerRadius = dp(ctx, 22)
                icon = androidx.core.content.ContextCompat.getDrawable(ctx, pill.iconRes)
                iconSize = dp(ctx, 17)
                iconPadding = dp(ctx, 5)
                iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                if (pill.main) DesignSystem.applyPrimaryCtaButton(this, p) else DesignSystem.applySecondaryTonalButton(this, p)
                // The main pill gets a bit more room than the others.
                layoutParams = LinearLayout.LayoutParams(0, dp(ctx, 44), if (pill.main) 1.25f else 1f).apply {
                    if (idx < pills.lastIndex || onMore != null) marginEnd = dp(ctx, 8)
                }
                UiAnimations.attachSnappyPress(this)
                setOnClickListener { pill.onClick() }
                // Long Kurdish words ("پشکدارکرن") shrink to fit instead of being cut off.
                fitButtonText(this, maxSp = 13.5f, minSp = 10f)
            })
        }
        if (onMore != null) {
            row.addView(ImageButton(ctx).apply {
                setImageResource(R.drawable.ic_more_vert)
                setColorFilter(p.textPrimary)
                contentDescription = AppStrings.moreActions(ctx)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(ctx, 11), dp(ctx, 11), dp(ctx, 11), dp(ctx, 11))
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 44), dp(ctx, 44))
                UiAnimations.applyRoundedRipple(ctx, this, p.surfaceTonal, 22f, p.isDark)
                UiAnimations.attachSnappyPress(this, 0.92f)
                setOnClickListener { onMore() }
            })
        }
        return row
    }

    /**
     * Shrinks a one-line button label until it fits its width (Kurdish words are long and phones
     * may use a large font size). If it still does not fit at [minSp], the icon is dropped; only
     * then is the text cut with "…". Android's own auto-size did not count MaterialButton's icon,
     * so the words were cut off at the edge.
     */
    fun fitButtonText(b: MaterialButton, maxSp: Float, minSp: Float) {
        val icon = b.icon
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeWithDefaults(
            b, androidx.core.widget.TextViewCompat.AUTO_SIZE_TEXT_TYPE_NONE
        )
        b.maxLines = 1
        b.ellipsize = TextUtils.TruncateAt.END
        b.addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ ->
            if (r - l > 0 && r - l != oldR - oldL) b.post { applyFit(b, icon, maxSp, minSp) }
        }
    }

    private fun applyFit(b: MaterialButton, icon: android.graphics.drawable.Drawable?, maxSp: Float, minSp: Float) {
        val label = b.text?.toString().orEmpty()
        if (b.width <= 0 || label.isEmpty()) return
        val dm = b.resources.displayMetrics
        val slack = dp(b.context, 2)
        val textRoom = b.width - b.paddingStart - b.paddingEnd - slack
        val iconRoom = if (icon != null) b.iconSize + b.iconPadding else 0
        val paint = android.text.TextPaint(b.paint)
        fun px(sp: Float) = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, sp, dm)
        fun fits(sp: Float, room: Int): Boolean { paint.textSize = px(sp); return paint.measureText(label) <= room }
        val sizes = generateSequence(maxSp) { it - 0.5f }.takeWhile { it >= minSp - 0.01f }.toList()
        val withIcon = if (icon != null) sizes.firstOrNull { fits(it, textRoom - iconRoom) } else null
        val keepIcon = withIcon != null
        val size = withIcon ?: sizes.firstOrNull { fits(it, textRoom) } ?: minSp
        if (keepIcon) { if (b.icon == null) b.icon = icon } else if (b.icon != null) b.icon = null
        val target = px(size)
        if (kotlin.math.abs(b.textSize - target) > 0.5f) b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, target)
    }

    /** Small bold section title ("Details", "Edit log"), with an optional link on the right. */
    fun sectionTitle(ctx: Context, p: ThemePalette, title: String, linkText: String? = null, onLink: (() -> Unit)? = null): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 4), dp(ctx, 6), dp(ctx, 2), dp(ctx, 6))
        }
        row.addView(TextView(ctx).apply {
            text = title
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (linkText != null && onLink != null) {
            row.addView(TextView(ctx).apply {
                text = linkText
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(p.textPrimary)
                setPadding(dp(ctx, 12), dp(ctx, 6), dp(ctx, 12), dp(ctx, 6))
                UiAnimations.applyRoundedRipple(ctx, this, p.surfaceTonal, 16f, p.isDark)
                UiAnimations.attachSnappyPress(this)
                setOnClickListener { onLink() }
            })
        }
        return row
    }

    /** Rounded card that holds rows (edit log, search results). */
    fun detailsCard(ctx: Context, p: ThemePalette): LinearLayout =
        DesignSystem.createGroupedCard(ctx, p, radiusDp = 18f, paddingHDp = 0, paddingVDp = 2, bottomMarginDp = 12)

    /** Status-coloured round badge with the pin glyph (the "icon circle" of the cards). */
    fun iconCircle(ctx: Context, p: ThemePalette, bg: Int, glyph: Int, sizeDp: Int = 52): FrameLayout =
        DesignSystem.createHeaderBadge(ctx, R.drawable.ic_location_pin_glyph, p, bgColor = bg, glyphColor = glyph, sizeDp = sizeDp)
            .apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(ctx, 12) }

    /** "36.873241, 42.971309  ⧉" line under a card title: tap copies the coordinates. */
    fun coordinatesLine(ctx: Context, p: ThemePalette, lat: Double, lng: Double, onCopy: () -> Unit): LinearLayout {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(ctx, 3), 0, 0)
            isClickable = true
            isFocusable = true
            contentDescription = AppStrings.copyWord(ctx)
            setOnClickListener {
                UiAnimations.hapticTick(this)
                onCopy()
            }
        }
        row.addView(TextView(ctx).apply {
            text = CoordinateText.format(lat, lng)
            textSize = 13.5f
            textDirection = View.TEXT_DIRECTION_LTR
            setTextColor(p.textSecondary)
            DesignSystem.applyTabularNumerals(this)
        })
        row.addView(ImageView(ctx).apply {
            setImageResource(R.drawable.ic_copy)
            setColorFilter(p.iconMuted)
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 15), dp(ctx, 15)).apply { marginStart = dp(ctx, 6) }
        })
        return row
    }

    /** Soft note box (Issue / Done note) in the status colour. */
    fun noteBox(ctx: Context, text: String, textColor: Int, bgColor: Int): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 13.5f
        setTypeface(null, Typeface.BOLD)
        setTextColor(textColor)
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        setPadding(dp(ctx, 14), dp(ctx, 10), dp(ctx, 14), dp(ctx, 10))
        background = GradientDrawable().apply {
            setColor(bgColor)
            cornerRadius = dp(ctx, 14).toFloat()
        }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(ctx, 10) }
    }

    /** Small round icon button for a card header (star, close sits next to it). */
    fun headerIconButton(ctx: Context, p: ThemePalette, iconRes: Int, tint: Int?, desc: String, onClick: (ImageButton) -> Unit): ImageButton =
        ImageButton(ctx).apply {
            setImageResource(iconRes)
            if (tint != null) setColorFilter(tint) else clearColorFilter()
            contentDescription = desc
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(ctx, 9), dp(ctx, 9), dp(ctx, 9), dp(ctx, 9))
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 40))
            UiAnimations.applyRowRipple(ctx, this, p.isDark)
            UiAnimations.attachSnappyPress(this, 0.9f)
            setOnClickListener { onClick(this) }
        }
}
