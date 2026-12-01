package com.terrasync.app

import android.graphics.Typeface
import android.location.Location
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton

/** Icons of the place categories (search chips, list header, map markers). */
object PlaceCategoryUi {
    fun iconRes(c: PlacesIndex.Category): Int = when (c) {
        PlacesIndex.Category.RESTAURANT -> R.drawable.ic_cat_restaurant
        PlacesIndex.Category.FUEL -> R.drawable.ic_cat_fuel
        PlacesIndex.Category.MOSQUE -> R.drawable.ic_cat_mosque
        PlacesIndex.Category.HOSPITAL -> R.drawable.ic_cat_hospital
        PlacesIndex.Category.PHARMACY -> R.drawable.ic_cat_pharmacy
        PlacesIndex.Category.PLACE, PlacesIndex.Category.OTHER -> R.drawable.ic_location_pin_glyph
    }

    private val TYPE_NAMES = mapOf(
        "cafe" to arrayOf("Café", "کافێ", "کافێ", "مقهى"),
        "supermarket" to arrayOf("Supermarket", "سوپەرمارکێت", "سوپەرمارکێت", "سوبرماركت"),
        "convenience" to arrayOf("Shop", "دوکان", "دوکان", "متجر"),
        "mall" to arrayOf("Mall", "مۆڵ", "مۆڵ", "مول"),
        "bakery" to arrayOf("Bakery", "نانەواخانە", "نانپێژخانە", "مخبز"),
        "school" to arrayOf("School", "قوتابخانە", "قوتابخانە", "مدرسة"),
        "university" to arrayOf("University", "زانکۆ", "زانکۆ", "جامعة"),
        "college" to arrayOf("College", "پەیمانگا", "پەیمانگە", "كلية"),
        "kindergarten" to arrayOf("Kindergarten", "باخچەی ساوایان", "باخچێ زارۆکان", "روضة"),
        "bank" to arrayOf("Bank", "بانک", "بانک", "مصرف"),
        "hotel" to arrayOf("Hotel", "هوتێل", "هوتێل", "فندق"),
        "park" to arrayOf("Park", "پارک", "پارک", "حديقة"),
        "police" to arrayOf("Police", "پۆلیس", "پۆلیس", "شرطة"),
        "clinic" to arrayOf("Clinic", "نۆرینگە", "نۆرینگەه", "عيادة"),
        "townhall" to arrayOf("Town hall", "شارەوانی", "شارەوانی", "بلدية"),
        "city" to arrayOf("City", "شار", "باژێر", "مدينة"),
        "town" to arrayOf("Town", "شارۆچکە", "باژێرۆک", "بلدة"),
        "village" to arrayOf("Village", "گوند", "گوند", "قرية"),
        "hamlet" to arrayOf("Hamlet", "گوندۆچکە", "گوندۆک", "قرية صغيرة"),
        "suburb" to arrayOf("District", "گەڕەک", "تاخ", "حي"),
        "neighbourhood" to arrayOf("Neighbourhood", "گەڕەک", "تاخ", "حي"),
        "quarter" to arrayOf("Neighbourhood", "گەڕەک", "تاخ", "حي"),
        "building" to arrayOf("Building", "بینا", "ئاڤاهی", "مبنى")
    )

    /** What a place is, in the app language: "Village", "Café", "Fuel station", ... */
    fun typeLabel(ctx: android.content.Context, place: PlacesIndex.Place): String {
        if (place.category.chip) return AppStrings.categorySingle(ctx, place.category)
        val t = place.type.lowercase(java.util.Locale.ROOT)
        TYPE_NAMES[t]?.let { names ->
            return when (DevicePrefs.getAppLanguage(ctx)) {
                AppLanguage.KURDISH_SORANI -> names[1]
                AppLanguage.KURDISH_BADINI -> names[2]
                AppLanguage.ARABIC -> names[3]
                else -> names[0]
            }
        }
        // Anything else: the map's own word, made readable ("car_repair" → "Car repair").
        return t.replace('_', ' ').replaceFirstChar { it.uppercase() }.ifBlank { AppStrings.categorySingle(ctx, place.category) }
    }
}

/**
 * Category search (Search page chips: Restaurants, Fuel, Mosques, Hospitals, Pharmacies):
 * the nearest places of the downloaded maps are marked on the map and listed in a plain
 * bottom sheet (name, distance, Navigate). A row or a marker opens the place card; closing
 * the place card comes back to the list; closing the list removes the markers.
 */
class PlaceSearchController(
    private val activity: AppCompatActivity,
    private val sheetContent: LinearLayout,
    private val dp: (Int) -> Int,
    private val currentPalette: () -> ThemePalette,
    private val getMapBackend: () -> MapBackend?,
    private val getCurrentLocation: () -> Location?,
    private val getTravelMode: () -> TravelMode,
    private val clearSheetStickyHeader: () -> Unit,
    private val showInScreenSheet: (Int, Boolean, Boolean) -> Unit,
    private val hideInScreenSheet: () -> Unit,
    private val openRoutePreview: (Double, Double, String, TravelMode) -> Unit,
    private val selectCoordinateOnMap: (LatLng, String?, String, Double?) -> Unit,
    private val openOfflineMaps: () -> Unit,
    private val isActivityAlive: () -> Boolean
) {
    private companion object {
        const val LIST_TAG = "place-category-list"
        const val LIST_PEEK_DP = 330
    }

    private val store = RegionMapStore.getInstance(activity)
    private var category: PlacesIndex.Category? = null
    private var results: List<PlacesIndex.Found> = emptyList()
    private var names: List<String> = emptyList()
    private var searchSeq = 0

    val isActive: Boolean get() = category != null

    /** Chip tapped: finds the nearest places (off the main thread), marks them and lists them. */
    fun show(cat: PlacesIndex.Category) {
        val seq = ++searchSeq
        category = cat
        val center = getMapBackend()?.getCenterLatLng()
        val gps = getCurrentLocation()
        // Around the map's centre (what the person is looking at), else where they are.
        val lat = center?.first ?: gps?.latitude ?: return
        val lng = center?.second ?: gps?.longitude ?: return
        AppExecutors.uiQueryExecutor.execute {
            val places = PlacesIndex.load(store.placesFiles())
            val found = PlacesIndex.nearest(places, cat, lat, lng)
            AppExecutors.postMain {
                if (!isActivityAlive() || seq != searchSeq || category != cat) return@postMain
                val lang = DevicePrefs.getMapLabelLanguage(activity)
                results = found
                names = found.map { it.place.displayName(lang) }
                getMapBackend()?.setPlaceMarkers(found.map { it.place }, names)
                showList()
                fitCamera()
            }
        }
    }

    /** Removes the markers and leaves category search. */
    fun exit() {
        searchSeq++
        if (category == null) return
        category = null
        results = emptyList()
        names = emptyList()
        getMapBackend()?.setPlaceMarkers(null, null)
    }

    /**
     * The bottom sheet was closed. The list itself closed: leave category search. Something
     * opened from it (place card, pin card) closed: back to the list.
     */
    fun onSheetHidden(navigating: Boolean) {
        if (category == null) return
        if (navigating) {
            exit()
            return
        }
        val listWasShown = sheetContent.getChildAt(0)?.tag == LIST_TAG
        if (listWasShown) {
            exit()
        } else {
            sheetContent.post { if (isActivityAlive() && category != null) showList() }
        }
    }

    /** A marker on the map was tapped. */
    fun onMarkerTapped(place: PlacesIndex.Place) {
        val i = results.indexOfFirst { it.place === place }
        openPlace(place, names.getOrNull(i).orEmpty())
    }

    private fun openPlace(place: PlacesIndex.Place, name: String) {
        val label = PlaceCategoryUi.typeLabel(activity, place)
        selectCoordinateOnMap(LatLng(place.lat, place.lng), name.ifBlank { label }, label, 16.5)
    }

    private fun fitCamera() {
        if (results.isEmpty()) return
        // The nearest few, so the map does not zoom out to the whole region.
        val near = results.take(8).map { it.place }
        val inset = dp(LIST_PEEK_DP) + dp(24)
        getMapBackend()?.fitBoundsAboveInset(
            near.minOf { it.lat }, near.maxOf { it.lat },
            near.minOf { it.lng }, near.maxOf { it.lng },
            inset
        )
    }

    private fun showList() {
        val cat = category ?: return
        val p = currentPalette()
        clearSheetStickyHeader()
        sheetContent.removeAllViews()
        val dir = if (AppStrings.isRtl(activity)) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        sheetContent.layoutDirection = dir

        // Header: dark icon circle, "Fuel", "12 nearby", close.
        val header = LinearLayout(activity).apply {
            tag = LIST_TAG
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        header.addView(DesignSystem.createHeaderBadge(
            activity, PlaceCategoryUi.iconRes(cat), p,
            bgColor = p.actionDark, glyphColor = p.onActionDark, sizeDp = 44
        ).apply { (layoutParams as LinearLayout.LayoutParams).marginEnd = dp(12) })
        val titleCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        }
        titleCol.addView(TextView(activity).apply {
            text = AppStrings.categoryPlural(activity, cat)
            textSize = 19.5f
            letterSpacing = -0.01f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
        })
        titleCol.addView(TextView(activity).apply {
            text = if (results.isEmpty()) "" else AppStrings.placesNearby(activity, results.size)
            visibility = if (results.isEmpty()) View.GONE else View.VISIBLE
            textSize = 13f
            setTextColor(p.textSecondary)
            DesignSystem.applyTabularNumerals(this)
        })
        header.addView(titleCol)
        header.addView(DesignSystem.createSheetCloseButton(activity, p) {
            exit()
            hideInScreenSheet()
        })
        sheetContent.addView(header)

        if (results.isEmpty()) {
            addEmptyState(p)
        } else {
            val gps = getCurrentLocation()
            val unit = DevicePrefs.getSpeedUnit(activity)
            val card = CardKit.detailsCard(activity, p)
            results.forEachIndexed { i, found ->
                if (i > 0) card.addView(DesignSystem.createHairlineDivider(activity, p, insetStartDp = 14, insetEndDp = 14))
                val place = found.place
                val name = names.getOrNull(i).orEmpty()
                val metres = gps?.let { PlacesIndex.metres(it.latitude, it.longitude, place.lat, place.lng) } ?: found.metres
                card.addView(resultRow(p, place, name, formatDistanceShort(metres, unit)))
            }
            sheetContent.addView(card)
        }
        UiAnimations.animateSheetContentReveal(sheetContent)
        showInScreenSheet(LIST_PEEK_DP, false, false)
    }

    private fun resultRow(p: ThemePalette, place: PlacesIndex.Place, name: String, dist: String): LinearLayout {
        val label = AppStrings.categorySingle(activity, place.category)
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(60)
            setPadding(dp(14), dp(8), dp(8), dp(8))
            UiAnimations.applyRowRipple(activity, this, p.isDark)
            setOnClickListener { openPlace(place, name) }
        }
        val col = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        }
        col.addView(TextView(activity).apply {
            text = DesignSystem.isolateBidi(name.ifBlank { label })
            textSize = 15.5f
            setTypeface(null, Typeface.BOLD)
            setTextColor(p.textPrimary)
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        })
        col.addView(TextView(activity).apply {
            text = if (name.isBlank()) dist else "$label · $dist"
            textSize = 13f
            setTextColor(p.textSecondary)
            DesignSystem.applyTabularNumerals(this)
            setPadding(0, dp(2), 0, 0)
        })
        row.addView(col)
        row.addView(ImageButton(activity).apply {
            setImageResource(R.drawable.ic_navigate)
            setColorFilter(p.textPrimary)
            contentDescription = AppStrings.navigate(activity)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(11), dp(11), dp(11), dp(11))
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            UiAnimations.applyRoundedRipple(activity, this, p.surfaceCanvas, 21f, p.isDark)
            UiAnimations.attachSnappyPress(this, 0.9f)
            setOnClickListener { openRoutePreview(place.lat, place.lng, name.ifBlank { label }, getTravelMode()) }
        })
        return row
    }

    private fun addEmptyState(p: ThemePalette) {
        val needMap = store.installed.none { !it.isLegacy }
        val needUpdate = !needMap && store.placesMissing() && store.placesFiles().isEmpty()
        val box = DesignSystem.createGroupedCard(activity, p, radiusDp = 18f, paddingHDp = 16, paddingVDp = 16)
        box.addView(TextView(activity).apply {
            text = when {
                needMap -> AppStrings.placesNeedMap(activity)
                needUpdate -> AppStrings.placesNeedMapUpdate(activity)
                else -> AppStrings.placesNoneFound(activity)
            }
            textSize = 14.5f
            setTextColor(p.textPrimary)
        })
        if (needMap || needUpdate) {
            box.addView(MaterialButton(activity).apply {
                text = AppStrings.openOfflineMaps(activity)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                isAllCaps = false
                insetTop = 0
                insetBottom = 0
                cornerRadius = dp(22)
                DesignSystem.applyPrimaryCtaButton(this, p)
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)).apply { topMargin = dp(12) }
                UiAnimations.attachSnappyPress(this)
                setOnClickListener {
                    exit()
                    hideInScreenSheet()
                    openOfflineMaps()
                }
            })
        }
        sheetContent.addView(box)
    }
}
