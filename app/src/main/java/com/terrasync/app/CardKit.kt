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
 * section titles, and detail rows with a copy icon on each row.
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
                ellipsize = TextUtils.TruncateAt.END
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

    /** Rounded card that holds detail rows. */
    fun detailsCard(ctx: Context, p: ThemePalette): LinearLayout =
        DesignSystem.createGroupedCard(ctx, p, radiusDp = 18f, paddingHDp = 0, paddingVDp = 2, bottomMarginDp = 12)

    /**
     * One detail row: label on top, value under it, copy icon on the right.
     * Long values (descriptions) wrap; [onCopy] null hides the copy icon.
     */
    fun addDetailRow(
        card: LinearLayout,
        p: ThemePalette,
        label: String,
        value: String,
        valueColor: Int? = null,
        ltr: Boolean = false,
        onCopy: (() -> Unit)?
    ) {
        val ctx = card.context
        if (card.childCount > 0) {
            card.addView(DesignSystem.createHairlineDivider(ctx, p, insetStartDp = 14, insetEndDp = 14))
        }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ctx, 54)
            setPadding(dp(ctx, 14), dp(ctx, 9), dp(ctx, 6), dp(ctx, 9))
        }
        val col = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(ctx, 6)
            }
        }
        if (label.isNotBlank()) {
            col.addView(TextView(ctx).apply {
                text = label
                textSize = 12f
                setTextColor(p.textSecondary)
                textDirection = View.TEXT_DIRECTION_FIRST_STRONG
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            })
        }
        col.addView(TextView(ctx).apply {
            text = value
            textSize = 14.5f
            setTextColor(valueColor ?: p.textPrimary)
            setLineSpacing(dp(ctx, 2).toFloat(), 1.0f)
            textDirection = if (ltr) View.TEXT_DIRECTION_LTR else View.TEXT_DIRECTION_FIRST_STRONG
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            DesignSystem.applyTabularNumerals(this)
            setPadding(0, dp(ctx, 2), 0, 0)
        })
        row.addView(col)
        if (onCopy != null) {
            row.addView(ImageButton(ctx).apply {
                setImageResource(R.drawable.ic_copy)
                setColorFilter(p.iconMuted)
                contentDescription = "${AppStrings.copyWord(ctx)} ${label.ifBlank { value.take(24) }}"
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(ctx, 10), dp(ctx, 10), dp(ctx, 10), dp(ctx, 10))
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 40), dp(ctx, 40))
                UiAnimations.applyRowRipple(ctx, this, p.isDark)
                UiAnimations.attachSnappyPress(this, 0.9f)
                setOnClickListener {
                    UiAnimations.hapticTick(this)
                    onCopy()
                }
            })
        }
        card.addView(row)
    }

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
