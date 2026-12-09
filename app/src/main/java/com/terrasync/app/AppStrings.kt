package com.terrasync.app

import android.content.Context

/**
 * Lightweight, zero-overhead UI localization supporting English, Kurdish (Sorani),
 * Kurdish (Badini), and Arabic with consistent utilitarian Organic Maps phrasing.
 */
object AppStrings {

    fun isRtl(ctx: Context): Boolean = DevicePrefs.getAppLanguage(ctx).isRtl

    fun tr(ctx: Context, en: String, kuSorani: String, kuBadini: String, ar: String): String {
        return when (DevicePrefs.getAppLanguage(ctx)) {
            AppLanguage.KURDISH_SORANI -> kuSorani
            AppLanguage.KURDISH_BADINI -> kuBadini
            AppLanguage.ARABIC -> ar
            AppLanguage.ENGLISH -> en
        }
    }

    // Backwards-compatible 3-arg overload (Badini falls back to Sorani if not explicitly passed)
    fun tr(ctx: Context, en: String, ku: String, ar: String): String = tr(ctx, en, ku, ku, ar)

    fun search(ctx: Context) = tr(ctx, "Search", "گەڕان", "گەڕیان", "بحث")
    fun foldersTitle(ctx: Context) = tr(ctx, "Folders", "فۆڵدەرەکان", "فۆڵدەر", "المجلدات")
    fun filterTab(ctx: Context) = tr(ctx, "Filter", "پاڵاوتن", "فلتەر", "تصفية")
    fun lassoTool(ctx: Context) = tr(ctx, "Lasso", "لاسۆ", "لاسۆ", "لاسو")
    fun settings(ctx: Context) = tr(ctx, "Settings", "ڕێکخستنەکان", "ڕێکخستن", "الإعدادات")
    fun aboutRow(ctx: Context) = tr(ctx, "About", "دەربارە", "دەربارە", "حول التطبيق")

    // Settings Sections
    fun secMapShaders(ctx: Context) = tr(ctx, "Map", "نەخشە", "نەخشە", "الخريطة")
    fun secLanguageLabels(ctx: Context) = tr(ctx, "Language & Labels", "زمان و ناوەکان", "زمان و ناڤ", "اللغة والتسميات")
    fun secNavigationRouting(ctx: Context) = tr(ctx, "Navigation & Routing", "ڕێنمایی و ڕێگا", "ڕێنیشاندان و ڕێک", "الملاحة والتوجيه")
    fun secFieldDataSync(ctx: Context) = tr(ctx, "Field Data & Sync", "داتای مەیدانی و هاوکاتکردن", "داتایێن مەیدانی و هەڤدەمکرن", "البيانات الميدانية والمزامنة")
    fun secOfflineCache(ctx: Context) = tr(ctx, "Offline Maps & Cache", "نەخشەی بێ ئینتەرنێت", "نەخشەیێ بێ ئینتەرنێت و کاش", "الخرائط دون اتصال والذاكرة")

    // Common UI labels
    fun routeTo(ctx: Context) = tr(ctx, "Route To", "ڕێگا بۆ ئێرە", "ڕێک بو ڤێرێ", "المسار إلى هنا")
    fun routeFrom(ctx: Context) = tr(ctx, "Route From", "ڕێگا لە ئێرەوە", "ڕێک ژ ڤێرێ", "المسار من هنا")
    fun startNav(ctx: Context) = tr(ctx, "Start Navigation", "دەستپێکردنی ڕێنمایی", "دەستپێکرنا ڕێنیشاندانێ", "بدء الملاحة")
    fun edit(ctx: Context) = tr(ctx, "Edit", "دەستکاری", "گوهارتن", "تعديل")
    fun external(ctx: Context) = tr(ctx, "External", "دەرەکی", "دەرڤەیی", "خارجي")
    fun savePin(ctx: Context) = tr(ctx, "Save Pin", "پاشەکەوتکردن", "پاشکەفتکرن", "حفظ النقطة")
    fun copyGps(ctx: Context) = tr(ctx, "Copy GPS", "کۆپیکردنی GPS", "کۆپیکرنا GPS", "نسخ الإحداثيات")
    fun pending(ctx: Context) = tr(ctx, "Pending", "چاوەڕوان", "چاڤەڕێ", "قيد الانتظار")
    fun done(ctx: Context) = tr(ctx, "Done", "تەواوبوو", "ب دوماهیک هات", "مكتمل")
    fun issue(ctx: Context) = tr(ctx, "Issue", "کێشە", "ئاریشە", "مشكلة")
    fun showAllBookmarks(ctx: Context) = tr(ctx, "Show all pins on map", "پیشاندانی هەموو نیشانەکان", "نیشاندانا هەمی نیشانان", "إظهار جميع النقاط على الخريطة")
    fun showBookmarkTitles(ctx: Context) = tr(ctx, "Show pin names", "پیشاندانی ناوی نیشانەکان", "نیشاندانا ناڤێن نیشانان", "إظهار أسماء النقاط")
    fun searchMapPlaces(ctx: Context) = tr(ctx, "Search Map Places", "گەڕان لە نەخشە", "ل نەخشەی بگەڕە", "البحث في الخريطة")
    fun nearestPending(ctx: Context) = tr(ctx, "Nearest Pending", "نزیکترین چاوەڕوان", "نێزیکترین چاڤەڕێ", "أقرب نقطة معلقة")
    fun zoom(ctx: Context) = tr(ctx, "Zoom", "نزیککردنەوە", "نێزیککرن", "تكبير")

    // Map Layers
    fun mapLayers(ctx: Context) = tr(ctx, "Map Layers", "چینەکانی نەخشە", "تەبەقێن نەخشەی", "طبقات الخريطة")
    fun mapLayersSubtitle(ctx: Context) = tr(ctx, "Style and visual map overlays", "شێواز و چینە بینراوەکانی نەخشە", "شێواز و تەبەقێن دیتنێ", "نمط وطبقات الخريطة")
    fun vectorStreet(ctx: Context) = tr(ctx, "Vector Street", "نەخشەی شەقام", "نەخشەیا جاددان", "خريطة الشوارع")
    fun vectorStreetSub(ctx: Context) = tr(ctx, "Vector roads & terrain", "ڕێگای ڤێکتەر و بەرزی", "ڕێکێن ڤێکتەر و عەرد", "طرق وتضاريس")
    fun satelliteHybrid(ctx: Context) = tr(ctx, "Satellite Hybrid", "مانگی دەستکرد", "سەتەلایت تێکەڵ", "صور الأقمار الصناعية")
    fun satelliteHybridSub(ctx: Context) = tr(ctx, "Aerial imagery + roads", "وێنەی ئاسمانی + ڕێگا", "وێنێن ئاسمانی + ڕێک", "تصوير جوي + طرق")
    fun visualOverlays(ctx: Context) = tr(ctx, "Visual Overlays", "چینە بینراوەکان", "تەبەقێن زێدە", "طبقات العرض")
    fun mountainHillshading(ctx: Context) = tr(ctx, "Mountain Hillshading", "سێبەری شاخەکان", "سیبەرا چیایان", "تظليل التضاريس")
    fun mountainHillshadingSub(ctx: Context) = tr(ctx, "Shaded hills and mountains", "سێبەری بەرزی و نزمی زەوی", "سیبەرا بلنداهی و نزمیا عەردی", "تظليل طبيعي للتضاريس")
    fun buildings3d(ctx: Context) = tr(ctx, "3D Buildings", "بینای سێ ڕەهەندی", "ئاڤاهیێن 3D", "مباني ثلاثية الأبعاد")
    fun buildings3dSub(ctx: Context) = tr(ctx, "Buildings shown in 3D in towns", "شێوەی سێ ڕەهەندی بیناکان", "ئاڤاهیێن ب شێوازێ 3D ل باژێڕان", "مجسمات المباني في المناطق الحضرية")
    fun elevationContours(ctx: Context) = tr(ctx, "Elevation Contour Lines", "هێڵەکانی بەرزی", "هێلێن بلنداهیێ", "خطوط الكنتور")
    fun elevationContoursSub(ctx: Context) = tr(ctx, "100 m / 500 m / 1000 m contour lines & labels", "هێڵی بەرزی ١٠٠ / ٥٠٠ / ١٠٠٠ م", "هێلێن بلنداهیێ 100 / 500 / 1000 م", "خطوط ارتفاع 100 / 500 / 1000 م")

    // Filter Pins
    fun filterPins(ctx: Context) = tr(ctx, "Filter Pins", "پاڵاوتنی نیشانەکان", "فلتەرکرنا نیشانان", "تصفية النقاط")
    fun pinsInVisibleFolders(ctx: Context, count: Int) = tr(
        ctx,
        "$count pins in visible folders",
        "$count نیشانە لە فۆڵدەرە پیشاندراوەکاندا",
        "$count نیشان ل فۆلدەرێن دیارکری دا",
        "$count نقطة في المجلدات الظاهرة"
    )
    fun reset(ctx: Context) = tr(ctx, "Reset", "ڕێکخستنەوە", "ژ نووی ڤە", "إعادة تعيين")
    fun unsentOnly(ctx: Context) = tr(ctx, "Unsent Only", "تەنها نەنێردراوەکان", "بتنێ یێن نەهاتینە هنارتن", "غير المرسلة فقط")
    fun hideSentPinsSub(ctx: Context, count: Int): String {
        val pluralEn = if (count == 1) "" else "s"
        return tr(
            ctx,
            "Hide $count pin$pluralEn marked sent on this phone",
            "شاردنەوەی $count نیشانەی نێردراو لەم مۆبایلە",
            "ڤەشارتنا $count نیشانێن هنارتی لسەر ڤێ موبایلێ",
            "إخفاء $count نقطة مُعلمة كمُرسلة على هذا الهاتف"
        )
    }
    fun showingAllPins(ctx: Context) = tr(ctx, "Showing all pins", "پیشاندانی هەموو نیشانەکان", "هەمی نیشان دیارن", "عرض جميع النقاط")
    fun allPins(ctx: Context) = tr(ctx, "All Pins", "هەموو نیشانەکان", "هەمی نیشان", "جميع النقاط")

    // Live team positions
    fun liveShareNotifTitle(ctx: Context) = tr(ctx, "Sharing your live location", "شوێنی ڕاستەوخۆت هاوبەش دەکرێت", "جهێ تە یێ ڕاستەوخۆ دهێتە پارڤەکرن", "تتم مشاركة موقعك المباشر")
    fun liveShareNotifBody(ctx: Context, start: String, end: String) = tr(
        ctx,
        "The folder owner sees where you are every minute, $start–$end.",
        "خاوەنی فۆڵدەر هەموو خولەکێک شوێنەکەت دەبینێت، $start–$end.",
        "خودانێ فۆلدەری هەر خولەکەکێ جهێ تە دبینیت، $start–$end.",
        "يرى مالك المجلد موقعك كل دقيقة، $start–$end."
    )
    fun liveShareNotifUntilBody(ctx: Context, untilTime: String) = tr(
        ctx,
        "Sharing until $untilTime",
        "هاوبەشکردن تا کاتژمێر $untilTime",
        "پارڤەکرن هەتا دەمژمێر $untilTime",
        "المشاركة نشطة حتى الساعة $untilTime"
    )
    fun shareAfterHoursTitle(ctx: Context) = tr(
        ctx,
        "Share after work hours?",
        "هاوبەشکردن لە دەرەوەی کاتی کار؟",
        "پارڤەکرن دەرڤەی دەمێ کاری؟",
        "المشاركة خارج ساعات العمل؟"
    )
    fun shareAfterHoursBody(ctx: Context, folder: String) = tr(
        ctx,
        "Work hours have ended. Are you sure you want to share your live location with \"$folder\"? Choose for how long:",
        "کاتی کار کۆتایی هاتووە. دڵنیایت دەتەوێت شوێنی ڕاستەوخۆت لەگەڵ \"$folder\" هاوبەش بکەیت؟ ماوەکە هەڵبژێرە:",
        "دەمێ کاری ب دوماهی هات. تو پشتراستی تە دڤێت جهێ خۆ یێ ڕاستەوخۆ دگەل \"$folder\" پارڤە بکەی؟ ماوەی هەلبژێرە:",
        "انتهت ساعات العمل. هل أنت متأكد من مشاركة موقعك المباشر مع \"$folder\"؟ اختر المدة:"
    )
    fun duration30Min(ctx: Context) = tr(ctx, "30 minutes", "٣٠ خولەک", "٣٠ خولەک", "30 دقيقة")
    fun duration1Hour(ctx: Context) = tr(ctx, "1 hour", "١ کاتژمێر", "١ دەمژمێر", "ساعة واحدة")
    fun duration2Hours(ctx: Context) = tr(ctx, "2 hours", "٢ کاتژمێر", "٢ دەمژمێر", "ساعتان")
    fun duration4Hours(ctx: Context) = tr(ctx, "4 hours", "٤ کاتژمێر", "٤ دەمژمێر", "4 ساعات")
    fun liveSharePausedBody(ctx: Context, start: String) = tr(
        ctx,
        "Outside working hours. Sharing resumes at $start.",
        "دەرەوەی کاتی کارە. لە $start دەست پێدەکاتەوە.",
        "دەرڤەی دەمێ کاری یە. ل $start دێ دەست پێکەتەڤە.",
        "خارج ساعات العمل. تُستأنف المشاركة الساعة $start."
    )
    fun liveShareStop(ctx: Context) = tr(ctx, "Stop sharing", "ڕاگرتنی هاوبەشکردن", "ڕاگرتنا پارڤەکرنێ", "إيقاف المشاركة")
    fun shareMyLiveLocation(ctx: Context) = tr(ctx, "Share my live location", "هاوبەشکردنی شوێنی ڕاستەوخۆم", "پارڤەکرنا جهێ من یێ ڕاستەوخۆ", "مشاركة موقعي المباشر")
    fun stopSharingMyLiveLocation(ctx: Context) = tr(ctx, "Stop sharing my live location", "ڕاگرتنی هاوبەشکردنی شوێنی ڕاستەوخۆم", "ڕاگرتنا پارڤەکرنا جهێ من یێ ڕاستەوخۆ", "إيقاف مشاركة موقعي المباشر")
    fun liveShareOnPrefix(ctx: Context) = tr(ctx, "On", "چالاکە", "چالاکە", "مُفعّل")
    fun shareMyLiveLocationSub(ctx: Context, start: String, end: String) = tr(
        ctx,
        "Owner sees you every minute, $start–$end",
        "خاوەن هەموو خولەکێک دەتبینێت، $start–$end",
        "خودان هەر خولەکەکێ تە دبینیت، $start–$end",
        "يراك المالك كل دقيقة، $start–$end"
    )
    fun shareLiveConfirmTitle(ctx: Context) = tr(ctx, "Share your live location?", "شوێنی ڕاستەوخۆت هاوبەش بکەیت؟", "جهێ خۆ یێ ڕاستەوخۆ پارڤە بکەی؟", "مشاركة موقعك المباشر؟")
    fun shareLiveConfirmBody(ctx: Context, folder: String, start: String, end: String) = tr(
        ctx,
        "The owner of \"$folder\" will see where you are every minute during working hours ($start–$end), even when the app is closed. Sharing turns off automatically at $end, and you can stop at any time.",
        "خاوەنی \"$folder\" لە کاتی کاردا ($start–$end) هەموو خولەکێک شوێنەکەت دەبینێت، تەنانەت کاتێک ئەپەکە داخراوە. لە کاتژمێر $end بە شێوەی خۆکار دەوەستێت و هەر کاتێک بتەوێت دەتوانیت ڕایبگریت.",
        "خودانێ \"$folder\" د دەمێ کاری دا ($start–$end) هەر خولەکەکێ جهێ تە دبینیت، هەتا دەمێ ئەپ گرتی ژی. ل دەمژمێر $end ب شێوەیەکێ خۆکار دێ ڕاوەستیت و تو دشێی هەر دەمەکێ ڕاوەستینی.",
        "سيرى مالك \"$folder\" موقعك كل دقيقة خلال ساعات العمل ($start–$end) حتى عند إغلاق التطبيق. تتوقف المشاركة تلقائيًا الساعة $end ويمكنك الإيقاف في أي وقت."
    )
    fun shareAction(ctx: Context) = tr(ctx, "Share", "هاوبەشکردن", "پارڤەکرن", "مشاركة")
    fun teamLiveLocations(ctx: Context) = tr(ctx, "Team live locations", "شوێنی ڕاستەوخۆی تیم", "جهێ ڕاستەوخۆ یێ تیمی", "مواقع الفريق المباشرة")
    fun teamLiveLocationsSub(ctx: Context) = tr(ctx, "See your crew on the map", "تیمەکەت لەسەر نەخشە ببینە", "تیمێ خۆ ل سەر نەخشەی ببینە", "شاهد فريقك على الخريطة")
    fun showTeamOnMap(ctx: Context) = tr(ctx, "Show team on the map", "پیشاندانی تیم لەسەر نەخشە", "نیشاندانا تیمی ل سەر نەخشەی", "إظهار الفريق على الخريطة")
    fun showTeamOnMapSub(ctx: Context) = tr(ctx, "Positions update about every minute", "شوێنەکان نزیکەی هەموو خولەکێک نوێ دەبنەوە", "جه نێزیکی هەر خولەکەکێ نوی دبن", "تتحدّث المواقع كل دقيقة تقريبًا")
    fun canSeeTeam(ctx: Context) = tr(ctx, "Can see team locations", "دەتوانێت شوێنی تیم ببینێت", "دشێت جهێ تیمی ببینیت", "يمكنه رؤية مواقع الفريق")
    fun teamMembersHeader(ctx: Context) = tr(ctx, "PEOPLE IN THIS FOLDER", "ئەندامانی ئەم فۆڵدەرە", "ئەندامێن ڤی فۆلدەری", "الأشخاص في هذا المجلد")
    fun teamNoMembers(ctx: Context) = tr(
        ctx,
        "Nobody has opened this folder on the new version yet. People appear here once they open the app with this folder.",
        "هێشتا کەس ئەم فۆڵدەرەی لە وەشانی نوێدا نەکردووەتەوە. خەڵک لێرە دەردەکەون کاتێک ئەپەکە بەم فۆڵدەرەوە دەکەنەوە.",
        "هێشتا کەسێ ئەڤ فۆلدەرە د ڤێرژنا نوی دا ڤەنەکریە. خەلک ل ڤێرە دیار دبن دەمێ ئەپێ دگەل ڤی فۆلدەری ڤەدکەن.",
        "لم يفتح أحد هذا المجلد على الإصدار الجديد بعد. يظهر الأشخاص هنا عندما يفتحون التطبيق مع هذا المجلد."
    )
    fun teamOnlyOwnerGrants(ctx: Context) = tr(ctx, "Only the folder owner can change who sees the team.", "تەنها خاوەنی فۆڵدەر دەتوانێت بیگۆڕێت کێ تیم دەبینێت.", "تنێ خودانێ فۆلدەری دشێت بگوهۆڕیت کی تیمی دبینیت.", "فقط مالك المجلد يمكنه تغيير من يرى الفريق.")
    fun teamSharingNow(ctx: Context, ago: String) = tr(ctx, "Sharing · $ago", "هاوبەش دەکات · $ago", "پارڤە دکەت · $ago", "يشارك · $ago")
    fun teamNotSharing(ctx: Context) = tr(ctx, "Not sharing", "هاوبەش ناکات", "پارڤە ناکەت", "لا يشارك")
    fun teamLastSeen(ctx: Context, ago: String) = tr(ctx, "Last seen $ago", "دوایین جار $ago", "دوماهیک جار $ago", "آخر ظهور $ago")

    // Ruler
    fun clear(ctx: Context) = tr(ctx, "Clear", "سڕینەوە", "پاقژکرن", "مسح")
    fun rulerTapPoint1(ctx: Context) = tr(ctx, "Tap map to drop point 1", "دەست بنێ بە نەخشە بۆ خاڵی ١", "دەست ل نەخشەی بدە بو خالا ١", "انقر على الخريطة لوضع النقطة 1")
    fun rulerTapNext(ctx: Context) = tr(ctx, "Tap next point to measure", "دەست بنێ بە خاڵی دواتر", "دەست ل خالا دی بدە بو پیڤانێ", "انقر على النقطة التالية للقياس")
    fun rulerArea(ctx: Context) = tr(ctx, "Area", "ڕووبەر", "ڕووبەر", "المساحة")
    fun rulerDistance(ctx: Context) = tr(ctx, "Distance", "دووری", "دووراتی", "المسافة")
    fun rulerAreaNeeds3(ctx: Context) = tr(ctx, "Tap at least 3 points for an area", "لانیکەم ٣ خاڵ دابنێ بۆ ڕووبەر", "کێمتر ٣ خالان دانە بو ڕووبەری", "انقر على 3 نقاط على الأقل لحساب المساحة")
    fun rulerPerimeter(ctx: Context, perimeter: String, count: Int) = tr(
        ctx,
        "Perimeter $perimeter · $count points",
        "چێوە $perimeter · $count خاڵ",
        "چێوە $perimeter · $count خال",
        "المحيط $perimeter · $count نقاط"
    )
    fun rulerTotalPoints(ctx: Context, count: Int) = tr(
        ctx,
        "Across $count points",
        "دووری نێوان $count خاڵ",
        "دووراتیا $count خالان",
        "المسافة بين $count نقاط"
    )

    // Field Quick-Select & Undo
    fun markAsDone(ctx: Context) = tr(ctx, "Mark as Done", "نیشانکردن وەک تەواوبوو", "وەک ب دوماهیک هاتی نیشان بکە", "تحديد كمكتمل")
    fun reportFieldIssue(ctx: Context) = tr(ctx, "Report Field Issue", "تۆمارکردنی کێشەی مەیدانی", "تۆمارکرنا ئاریشەیا مەیدانی", "الإبلاغ عن مشكلة ميدانية")
    fun saveDone(ctx: Context) = tr(ctx, "Save Done", "پاشەکەوتکردن", "پاشکەفتکرن", "حفظ الإنجاز")
    fun saveIssue(ctx: Context) = tr(ctx, "Save Issue", "پاشەکەوتی کێشە", "پاشکەفتکرنا ئاریشێ", "حفظ المشكلة")
    fun cancel(ctx: Context) = tr(ctx, "Cancel", "هەڵوەشاندنەوە", "هەلوەشاندن", "إلغاء")
    fun tap(ctx: Context) = tr(ctx, "Tap", "داگرتن", "ب هەلبژێرە", "اختر")
    fun customIssueHint(ctx: Context) = tr(ctx, "Type custom issue details...", "وردەکاری کێشە بنووسە...", "هویرکاریێن ئاریشێ بنڤیسە...", "اكتب تفاصيل المشكلة...")
    fun optionalNoteHint(ctx: Context) = tr(ctx, "Optional completion note...", "تێبینی تەواوبوون (ئارەزوومەندانە)...", "تێبینیا ب دوماهیک هاتنێ (ئارەزوومەندانە)...", "ملاحظة الإنجاز (اختياري)...")
    fun enterIssuePrompt(ctx: Context) = tr(ctx, "Please select or enter the issue", "تکایە کێشەیەک هەڵبژێرە یان بنووسە", "هیڤییە ئاریشەکێ هەلبژێرە یان بنڤیسە", "يرجى اختيار أو كتابة المشكلة")
    fun markedDone(ctx: Context) = tr(ctx, "Marked Done", "وەک تەواوبوو دیاریکرا", "هاتە نیشانکرن: ب دوماهیک هات", "تم التحديد كمكتمل")
    fun markedIssue(ctx: Context) = tr(ctx, "Marked Issue", "وەک کێشە دیاریکرا", "هاتە نیشانکرن: ئاریشە", "تم التحديد كمشكلة")
    fun markedPending(ctx: Context) = tr(ctx, "Marked Pending", "وەک چاوەڕوان دیاریکرا", "هاتە نیشانکرن: چاڤەڕێ", "تم التحديد كقيد الانتظار")
    fun undo(ctx: Context) = tr(ctx, "Undo", "گەڕاندنەوە", "زڤڕاندن", "تراجع")
    fun undone(ctx: Context) = tr(ctx, "Action undone", "دەستکارییەکە گەڕێندرایەوە", "کار هاتە زڤڕاندن", "تم التراجع عن التعديل")

    fun presetLabel(ctx: Context, canonical: String): String = when (canonical) {
        "Meter Linked" -> tr(ctx, canonical, "پێوەر بەستراوە", "پێڤەر هاتە لینککرن", "تم ربط العداد")
        "Inaccessible" -> tr(ctx, canonical, "دەستی پێناگات", "دەست پێ ناگەهیت", "يتعذر الوصول")
        "No Bill" -> tr(ctx, canonical, "پسووڵە نییە", "پسوولە نینە", "لا توجد فاتورة")
        "Customer Refused / No Access" -> tr(ctx, canonical, "بەشداربوو ڕەتیکردەوە / ڕێگە نەدرا", "بەشداربوویی ڕەتکر / دەست پێ نەگەهشت", "رفض المشترك / لا يوجد دخول")
        "Need Electricity" -> tr(ctx, canonical, "پێویستی بە کارەبایە", "پێتڤی ب کارەبێ هەیە", "يحتاج إلى كهرباء")
        "Wrong Location / Coordinates" -> tr(ctx, canonical, "شوێن یان کۆردینەیتی هەڵەیە", "جهـ یان کۆردینەیت خەلەتە", "موقع أو إحداثيات خاطئة")
        "Closed / Nobody Home" -> tr(ctx, canonical, "داخراوە / کەس لە ماڵ نییە", "داخستیە / کەس ل مال نینە", "مغلق / لا يوجد أحد")
        "Safety Hazard / Network Fault" -> tr(ctx, canonical, "مەترسی سەلامەتی / کێشەی تۆڕ", "مەترسیا سلامەتی / خەلەتیا تۆڕێ", "خطر سلامة / عطل في الشبكة")
        else -> canonical
    }

    // Daily Field Report & Edit History
    fun dailyFieldReport(ctx: Context) = tr(ctx, "Daily Field Report", "ڕاپۆرتی ڕۆژانەی مەیدانی", "ڕاپورتا ڕۆژانە یا مەیدانی", "التقرير الميداني اليومي")
    fun visitedProgress(ctx: Context) = tr(ctx, "Visited Progress", "ڕێژەی سەردانکراو", "پێشکەفتنا سەرەدانێ", "نسبة الإنجاز الميداني")
    fun copy(ctx: Context) = tr(ctx, "Copy", "کۆپی", "کۆپی", "نسخ")
    fun share(ctx: Context) = tr(ctx, "Share", "هاوبەشکردن", "پشکدارکرن", "مشاركة")
    fun editHistory(ctx: Context) = tr(ctx, "Edit History", "مێژووی دەستکاری", "مێژوویا گوهارتنان", "سجل التعديلات")
    fun workingHours(ctx: Context) = tr(ctx, "Working Hours", "کاتژمێری کارکردن", "دەمژمێرێن کاری", "ساعات العمل")
    fun change(ctx: Context) = tr(ctx, "Change", "گۆڕین", "گوهارتن", "تغيير")
    fun all(ctx: Context) = tr(ctx, "All", "هەموو", "هەمی", "الكل")
    fun afterHours(ctx: Context) = tr(ctx, "After Hours", "دەرەوەی کار", "دەرڤەی دەمێ کاری", "خارج الدوام")
    fun inHours(ctx: Context) = tr(ctx, "In Hours", "لە کاتی کار", "ل دەمێ کاری", "ضمن الدوام")
    fun totalEdits(ctx: Context) = tr(ctx, "Total Edits", "کۆی گۆڕانکاری", "سەرجەمێ گوهارتنان", "إجمالي التعديلات")
    fun allTeams(ctx: Context) = tr(ctx, "All Teams", "هەموو تیمەکان", "هەمی تیم", "كل الفرق")

    // Offline Maps, Sync & Backup
    fun offlineReady(ctx: Context) = tr(ctx, "Offline Ready", "ئامادەی ئۆفلاین", "ئامادەیا ئۆفلاین", "جاهز دون اتصال")
    fun downloading(ctx: Context) = tr(ctx, "Downloading", "دادەبەزێت", "دهێتە داگرتن", "جارٍ التنزيل")
    fun onlineOnly(ctx: Context) = tr(ctx, "Online Only", "تەنها ئۆنلاین", "بتنێ ئۆنلاین", "عبر الإنترنت فقط")
    fun partial(ctx: Context) = tr(ctx, "Partial", "بەشێکی", "پشکەک", "جزئي")
    fun vectorTiles(ctx: Context) = tr(ctx, "Vector Tiles", "نەخشەی ڤێکتەر", "نەخشەیێ ڤێکتەر", "خرائط متجهة")
    fun roadGraph(ctx: Context) = tr(ctx, "Road Graph", "نەخشەی ڕێگا", "تۆڕا ڕێکان", "شبكة الطرق")
    fun downloadMapAndRoads(ctx: Context) = tr(ctx, "Download Map + Roads", "داگرتنی نەخشە + ڕێگا", "داگرتنا نەخشە + ڕێک", "تنزيل الخريطة والطرق")
    fun pause(ctx: Context) = tr(ctx, "Pause", "وەستان", "ڕاگرتن", "إيقاف مؤقت")
    fun resumeDownload(ctx: Context) = tr(ctx, "Resume Download", "بەردەوامبوون", "بەردەوامبوون", "استئناف التنزيل")
    fun delete(ctx: Context) = tr(ctx, "Delete", "سڕینەوە", "ژێبرن", "حذف")
    fun selectBtn(ctx: Context) = tr(ctx, "Select", "هەڵبژاردن", "هەلبژارتن", "تحديد")
    fun selectedCount(ctx: Context, n: Int) = tr(ctx, "$n selected", "$n هەڵبژێردرا", "$n هاتنە هەلبژارتن", "تم تحديد $n")
    fun tapEditsToSelect(ctx: Context) = tr(ctx, "Tap edits to select them", "دەستکارییەکان دابگرە بۆ هەڵبژاردن", "گوهارتنان بکرتێنە بو هەلبژارتنێ", "اضغط على التعديلات لتحديدها")
    fun removeEditsTitle(ctx: Context, n: Int) = tr(
        ctx,
        if (n == 1) "Remove 1 edit?" else "Remove $n edits?",
        "$n دەستکاری لاببرێت؟",
        "$n گوهارتن ژێببن؟",
        "حذف $n من التعديلات؟"
    )
    fun removeEditsMsg(ctx: Context) = tr(
        ctx,
        "Only these edits are removed. The pins stay on the map.",
        "تەنها ئەم دەستکارییانە لادەبرێن. نیشانەکان لەسەر نەخشە دەمێننەوە.",
        "تنێ ئەڤ گوهارتنە دهێنە ژێبرن. نیشان ل سەر نەخشەی دمینن.",
        "تُحذف هذه التعديلات فقط. تبقى النقاط على الخريطة."
    )
    fun editsRemoved(ctx: Context, n: Int) = tr(
        ctx,
        if (n == 1) "1 edit removed" else "$n edits removed",
        "$n دەستکاری لابرا",
        "$n گوهارتن هاتنە ژێبرن",
        "تم حذف $n من التعديلات"
    )
    fun clearTempCache(ctx: Context) = tr(ctx, "Temporary files", "فایلە کاتییەکان", "فایلێن دەمکی", "الملفات المؤقتة")
    fun clearTempCacheSub(ctx: Context) = tr(
        ctx,
        "Satellite pictures and hill shading kept from browsing. Tap to clear; they load again when needed.",
        "وێنەی مانگی دەستکرد و سێبەری چیاکان کە پاشەکەوت کراون. بۆ سڕینەوە دابگرە؛ کاتی پێویست دووبارە بار دەبنەوە.",
        "وێنێن سەتەلایتێ و سیبەرا چیایان یێن هاتینە پاشەکەفتکرن. بو پاقژکرنێ لێ بدە؛ دەمێ پێدڤی دیسا بار دبن.",
        "صور الأقمار الصناعية وتظليل التضاريس المحفوظة. انقر للمسح؛ تُحمَّل مجدداً عند الحاجة."
    )
    fun backupLocalFolders(ctx: Context, count: Int) = tr(
        ctx,
        "Backup Local ($count)",
        "پاڵپشتی ناوخۆیی ($count)",
        "باکئەپا ناڤخویی ($count)",
        "نسخ احتياطي محلي ($count)"
    )
    fun noLocalFoldersBackup(ctx: Context) = tr(ctx, "No local folders to back up", "هیچ فۆڵدەرێکی ناوخۆیی نییە بۆ پاڵپشتی", "چ فۆلدەرێن ناڤخویی بو باکئەپێ نینن", "لا توجد مجلدات محلية للنسخ الاحتياطي")
    fun preparingBackup(ctx: Context) = tr(ctx, "Preparing local folders backup ZIP...", "فایلی پاڵپشتی ZIP ئامادە دەکرێت...", "فایلا باکئەپێ ZIP دهێتە ئامادەکرن...", "جارٍ تجهيز النسخة الاحتياطية ZIP...")

    fun cloudSynced(ctx: Context) = tr(ctx, "Cloud Synced", "هاوکاتکراو لەگەڵ هەور", "لگەل عەوری هاتە هەڤدەمکرن", "متزامن مع السحابة")
    fun offlineCache(ctx: Context) = tr(ctx, "Offline Cache", "کاشی ئۆفلاین", "کاشێ ئۆفلاین", "ذاكرة دون اتصال")
    fun pendingUploadCount(ctx: Context, count: Int) = tr(
        ctx,
        "$count waiting for signal",
        "$count چاوەڕوانی ئینتەرنێتە",
        "$count ل هێڤیا ئینتەرنێتێ نە",
        "$count بانتظار الإشارة"
    )
    fun allSynced(ctx: Context) = tr(ctx, "All edits synced", "هەموو گۆڕانکارییەکان نێردران", "هەمی گوهارتن هاتنە هنارتن", "تمت مزامنة جميع التعديلات")
    fun appLanguageTitle(ctx: Context) = tr(ctx, "App Language", "زمانی بەرنامە", "زمانێ ئەپی", "لغة التطبيق")
    fun appLanguageSub(ctx: Context) = tr(ctx, "Interface labels with RTL layout for Kurdish (Sorani/Badini) & Arabic", "ڕووکاری ڕاست-بۆ-چەپ بۆ کوردی (سۆرانی/بادینی) و عەرەبی", "ڕوویێ ڕاست-بو-چەپ بو کوردی (سۆرانی/بادینی) و عەرەبی", "واجهة من اليمين لليسار للكردية (السورانية/البادينية) والعربية")

    // Pin Card, Search & Stacked Localization (#REC-01, #REC-04)
    fun stackedSummary(ctx: Context, count: Int, currentIdx: Int, total: Int) = tr(
        ctx,
        "$count stacked • $currentIdx/$total",
        "$count لەسەریەک • $currentIdx/$total",
        "$count لسەرهەڤ • $currentIdx/$total",
        "$count متراكبة • $currentIdx/$total"
    )
    fun nextShort(ctx: Context) = tr(ctx, "Next →", "دواتر ←", "یێ دی ←", "التالي ←")
    fun distanceAway(ctx: Context, distText: String) = tr(
        ctx,
        "$distText away",
        "$distText دوورە",
        "$distText دوورە",
        "يبعد $distText"
    )
    fun bookmarksCount(ctx: Context, count: Int) = tr(
        ctx,
        "Pins ($count)",
        "نیشانەکان ($count)",
        "نیشان ($count)",
        "النقاط ($count)"
    )
    fun searching(ctx: Context) = tr(ctx, "Searching...", "دەگەڕێت...", "گەڕیان...", "جارٍ البحث...")
    fun noPlacesFound(ctx: Context) = tr(ctx, "No places found", "هیچ شوێنێک نەدۆزرایەوە", "چ جهـ نەهاتنە دیتن", "لم يتم العثور على أماكن")
    fun mapPlacesCount(ctx: Context, count: Int) = tr(
        ctx,
        "Map Places ($count)",
        "شوێنەکانی نەخشە ($count)",
        "جهێن نەخشەی ($count)",
        "أماكن الخريطة ($count)"
    )
    fun goToCoordinates(ctx: Context) = tr(ctx, "Go to coordinates", "بڕۆ بۆ کۆردینەیت", "هەرە بو کۆردینەیتان", "الانتقال إلى الإحداثيات")
    fun coordinatesWord(ctx: Context) = tr(ctx, "Coordinates", "کۆردینەیت", "کۆردینەیت", "الإحداثيات")
    // Pin card & place card (Build 3)
    fun navigate(ctx: Context) = tr(ctx, "Navigate", "ڕێنمایی", "ڕێنیشاندان", "التوجيه")
    fun moreActions(ctx: Context) = tr(ctx, "More", "زیاتر", "پتر", "المزيد")
    fun copyWord(ctx: Context) = tr(ctx, "Copy", "کۆپی", "کۆپی", "نسخ")
    fun editLogTitle(ctx: Context) = tr(ctx, "Edit log", "تۆماری دەستکاری", "تۆمارا گوهارتنان", "سجل التعديلات")
    fun seeAll(ctx: Context) = tr(ctx, "See all", "هەمووی", "هەمی", "عرض الكل")
    fun nameLabel(ctx: Context) = tr(ctx, "Name", "ناو", "ناڤ", "الاسم")
    fun descriptionLabel(ctx: Context) = tr(ctx, "Description", "وەسف", "وەسف", "الوصف")
    fun routeFromHere(ctx: Context) = tr(ctx, "Start route from here", "ڕێگا لێرەوە دەست پێبکە", "ڕێکێ ژ ڤێرێ دەستپێبکە", "ابدأ المسار من هنا")
    fun openInOtherMaps(ctx: Context) = tr(ctx, "Open in another maps app", "کردنەوە لە ئەپێکی تری نەخشە", "ڤەکرن د ئەپەکێ دی یێ نەخشێ دا", "فتح في تطبيق خرائط آخر")
    fun markAsSent(ctx: Context) = tr(ctx, "Mark as sent", "وەک نێردراو نیشان بکە", "وەک هنارتی نیشان بکە", "تحديد كمرسل")
    fun markedAsSent(ctx: Context) = tr(ctx, "Marked as sent", "وەک نێردراو نیشانکرا", "وەک هنارتی هاتە نیشانکرن", "تم التحديد كمرسل")
    fun onlyOnThisPhone(ctx: Context) = tr(ctx, "Only on this phone · tap to change", "تەنها لەم مۆبایلە · بۆ گۆڕین دابگرە", "تنێ ل ڤی مۆبایلی · بو گوهارتنێ بکرتێنە", "على هذا الهاتف فقط · اضغط للتغيير")
    fun sentBadge(ctx: Context) = tr(ctx, "Sent", "نێردرا", "هنارتی", "مُرسل")
    fun resetToPending(ctx: Context) = tr(ctx, "Reset to Pending", "گەڕاندنەوە بۆ چاوەڕوان", "زڤڕاندن بو چاڤەڕێ", "إعادة إلى قيد الانتظار")
    fun resetToPendingSub(ctx: Context) = tr(ctx, "Clears the status and note, keeps the pin", "دۆخ و تێبینی لادەبات، نیشانە دەمێنێت", "بارودۆخ و تێبینیێ ژێدبەت، نیشان دمینیت", "يمسح الحالة والملاحظة ويُبقي النقطة")
    fun deletePin(ctx: Context) = tr(ctx, "Delete pin", "سڕینەوەی نیشانە", "ژێبرنا نیشانێ", "حذف النقطة")
    fun saveShort(ctx: Context) = tr(ctx, "Save", "پاشەکەوت", "پاشکەفت", "حفظ")
    // Category search (Build 5)
    fun categoryPlural(ctx: Context, c: PlacesIndex.Category) = when (c) {
        PlacesIndex.Category.RESTAURANT -> tr(ctx, "Restaurants", "چێشتخانەکان", "خوارنگەه", "مطاعم")
        PlacesIndex.Category.FUEL -> tr(ctx, "Fuel", "بەنزینخانە", "بەنزینخانە", "وقود")
        PlacesIndex.Category.MOSQUE -> tr(ctx, "Mosques", "مزگەوتەکان", "مزگەفت", "مساجد")
        PlacesIndex.Category.HOSPITAL -> tr(ctx, "Hospitals", "نەخۆشخانەکان", "نەخۆشخانە", "مستشفيات")
        PlacesIndex.Category.PHARMACY -> tr(ctx, "Pharmacies", "دەرمانخانەکان", "دەرمانخانە", "صيدليات")
        PlacesIndex.Category.PLACE -> tr(ctx, "Towns & villages", "شار و گوندەکان", "باژێر و گوند", "مدن وقرى")
        PlacesIndex.Category.OTHER -> tr(ctx, "Places", "شوێنەکان", "جه", "أماكن")
    }
    fun categorySingle(ctx: Context, c: PlacesIndex.Category) = when (c) {
        PlacesIndex.Category.RESTAURANT -> tr(ctx, "Restaurant", "چێشتخانە", "خوارنگەه", "مطعم")
        PlacesIndex.Category.FUEL -> tr(ctx, "Fuel station", "بەنزینخانە", "بەنزینخانە", "محطة وقود")
        PlacesIndex.Category.MOSQUE -> tr(ctx, "Mosque", "مزگەوت", "مزگەفت", "مسجد")
        PlacesIndex.Category.HOSPITAL -> tr(ctx, "Hospital", "نەخۆشخانە", "نەخۆشخانە", "مستشفى")
        PlacesIndex.Category.PHARMACY -> tr(ctx, "Pharmacy", "دەرمانخانە", "دەرمانخانە", "صيدلية")
        PlacesIndex.Category.PLACE -> tr(ctx, "Town or village", "شار یان گوند", "باژێر یان گوند", "مدينة أو قرية")
        PlacesIndex.Category.OTHER -> tr(ctx, "Place", "شوێن", "جه", "مكان")
    }
    fun offlinePlacesCount(ctx: Context, n: Int) = tr(ctx, "Places on your maps ($n)", "شوێنەکان لە نەخشەکانت ($n)", "جه ل نەخشێن تە ($n)", "أماكن في خرائطك ($n)")
    fun placesNearby(ctx: Context, n: Int) = tr(ctx, "$n nearby", "$n لە نزیکەوە", "$n ل نێزیک", "$n بالقرب")
    fun placesNoneFound(ctx: Context) = tr(ctx, "None found on the downloaded maps", "هیچ شتێک لە نەخشە دابەزێنراوەکاندا نەدۆزرایەوە", "چ د نەخشێن داگرتی دا نەهاتە دیتن", "لم يُعثر على شيء في الخرائط المنزّلة")
    fun placesNeedMapUpdate(ctx: Context) = tr(ctx, "Update the map to search places", "نەخشەکە نوێ بکەرەوە بۆ گەڕان بە شوێنەکاندا", "نەخشێ نوی بکە بو گەڕیانا جهان", "حدّث الخريطة للبحث عن الأماكن")
    fun placesNeedMap(ctx: Context) = tr(ctx, "Download a map to search places", "نەخشەیەک دابەزێنە بۆ گەڕان بە شوێنەکاندا", "نەخشەکێ داگرە بو گەڕیانا جهان", "نزّل خريطة للبحث عن الأماكن")
    fun openOfflineMaps(ctx: Context) = tr(ctx, "Open offline maps", "کردنەوەی نەخشە ئۆفلاینەکان", "ڤەکرنا نەخشێن ئۆفلاین", "فتح الخرائط دون اتصال")
    fun starPin(ctx: Context) = tr(ctx, "Star", "ئەستێرە", "ستێر", "تمييز بنجمة")
    fun otherNoteOption(ctx: Context) = tr(ctx, "Other (write a note)", "هیتر (تێبینی بنووسە)", "یێ دی (تێبینیێ بنڤیسە)", "أخرى (اكتب ملاحظة)")
    fun noNoteOption(ctx: Context) = tr(ctx, "No note", "بێ تێبینی", "بێ تێبینی", "بدون ملاحظة")
    fun searchPlaceholder(ctx: Context) = tr(ctx, "Search places or coordinates...", "گەڕان بۆ شوێن یان کۆردینەیت...", "ل جهـ یان کۆردینەیتان بگەڕە...", "ابحث عن أماكن أو إحداثيات...")
    fun searchHintPrompt(ctx: Context) = tr(
        ctx,
        "Type a place or a village, or lat, lng coordinates. Places on your maps are found offline; Search Map Places looks online. Your pins are in Folders.",
        "شوێن یان گوندێک، یان کۆردینەیت بنووسە. شوێنەکانی نەخشەکانت بێ ئینتەرنێت دەدۆزرێنەوە؛ گەڕان لە نەخشە ئۆنلاین دەگەڕێت. نیشانەکانت لە فۆڵدەرەکاندان.",
        "جهەکێ یان گوندەکێ، یان کۆردینەیتان بنڤیسە. جهێن نەخشێن تە بێ ئینتەرنێت دهێنە دیتن؛ گەڕیان ل نەخشەی ئۆنلاین دگەڕیت. نیشانێن تە د فۆڵدەران دانە.",
        "اكتب مكانًا أو قرية أو إحداثيات. أماكن خرائطك تُوجد دون إنترنت؛ البحث في الخريطة يبحث عبر الإنترنت. نقاطك موجودة في المجلدات."
    )
    fun retry(ctx: Context) = tr(ctx, "Retry", "هەوڵدانەوە", "دووبارە هەولبدە", "إعادة المحاولة")
    fun loadingBookmarks(ctx: Context) = tr(ctx, "Loading pins...", "نیشانەکان بار دەکرێن...", "نیشان دهێنە بارکرن...", "جارٍ تحميل النقاط...")
    fun loadingEditHistory(ctx: Context) = tr(ctx, "Loading edit history...", "مێژووی دەستکاری بار دەکرێت...", "مێژوویا گوهارتنان دهێتە بارکرن...", "جارٍ تحميل سجل التعديلات...")
    fun noBookmarksMatchFilter(ctx: Context) = tr(ctx, "No pins match this filter.", "هیچ نیشانەیەک لەگەڵ ئەم پاڵاوتنە ناگونجێت.", "چ نیشان لگەل ڤێ فلتەرێ ناگونجن.", "لا توجد نقاط تطابق هذا التصفية.")

    // Settings Map & Shaders Localization (#REC-01)
    fun mapStyleTitle(ctx: Context) = tr(ctx, "Map Style", "شێوازی نەخشە", "شێوازێ نەخشەی", "نمط الخريطة")
    fun mapStyleSub(ctx: Context) = tr(ctx, "Crisp vector street grid or satellite hybrid imagery", "تۆڕی شەقامی ڤێکتەر یان وێنەی مانگی دەستکرد", "تۆڕا جاددێن ڤێکتەر یان وێنێن سەتەلایت", "شبكة شوارع متجهة أو صور أقمار صناعية")
    fun appearanceThemeTitle(ctx: Context) = tr(ctx, "Appearance Theme", "ڕووکاری ڕەنگ", "ڕوویێ ڕەنگی", "مظهر التطبيق")
    fun appearanceThemeSub(ctx: Context) = tr(ctx, "Automatically adapts map canvas and system bars", "بە شێوەی خۆکار نەخشە و شریتەکان دەگونجێنێت", "ب شێوەیێ ئۆتۆماتیکی نەخشەی دگونجینیت", "يتكيف تلقائياً مع الخريطة وأشرطة النظام")
    fun themeDay(ctx: Context) = tr(ctx, "Day", "ڕۆژ", "ڕۆژ", "نهار")
    fun themeNight(ctx: Context) = tr(ctx, "Night", "شەو", "شەڤ", "ليل")
    fun themeAuto(ctx: Context) = tr(ctx, "Auto", "خۆکار", "ئۆتۆ", "تلقائي")
    fun hillshadeIntensityTitle(ctx: Context) = tr(ctx, "Hillshading Intensity", "بڕی سێبەری شاخەکان", "ڕێژەیا سیبەرا چیایان", "شدة تظليل التضاريس")
    fun hillshadeIntensitySub(ctx: Context) = tr(ctx, "Adjust relief depth for sunlight readability", "ڕێکخستنی قووڵی بەرزی و نزمی بۆ خوێندنەوە لە تیشکی خۆردا", "ڕێکخستنا کووراتیا عەردی بو خویندنا ب ڕۆژ", "اضبط عمق التضاريس لوضوح القراءة تحت الشمس")
    fun mapPinStyleTitle(ctx: Context) = tr(ctx, "Map Pin Style", "شێوازی نیشانەکانی نەخشە", "شێوازێ نیشانێن نەخشەی", "نمط دبابيس الخريطة")
    fun mapPinStyleSub(ctx: Context) = tr(ctx, "How pins look on the map", "شێوەی نیشانەکان لەسەر نەخشە", "شێوەیێ نیشانان لسەر نەخشەی", "شكل النقاط على الخريطة")
    fun showZoomButtonsTitle(ctx: Context) = tr(ctx, "Show Zoom Buttons", "پیشاندانی دوگمەی نزیککردنەوە", "نیشاندانا دوگمێن نێزیککرنێ", "إظهار أزرار التكبير")
    fun showZoomButtonsSub(ctx: Context) = tr(ctx, "Show + and − buttons on the map (two-finger zoom always works)", "پیشاندانی دوگمەی باریکی + / − لەسەر نەخشە (نزیککردنەوە بە دوو پەنجە هەمیشە چالاکە)", "نیشاندانا + / − لسەر نەخشەی (نێزیککرن ب دوو تبلان هەردەم کارا یە)", "إظهار زرّي + و − على الخريطة (التكبير بإصبعين يعمل دائماً)")
    fun mapScaleBarTitle(ctx: Context) = tr(ctx, "Map Scale Bar", "پێوەری دووری نەخشە", "پیڤەرێ دووراتیا نەخشەی", "شريط مقياس الخريطة")
    fun mapScaleBarSub(ctx: Context) = tr(ctx, "Metric (m / km) or imperial distance reference on canvas", "پێوانەی دووری مەتری (م / کم) یان ئیمپریال لەسەر نەخشە", "پیڤەرێ دووراتیا مەتری (م / کم) یان ئیمپریال لسەر نەخشەی", "مرجع المسافة المتري (م / كم) أو الإمبراطوري")
    fun clusterDensePinsTitle(ctx: Context) = tr(ctx, "Cluster Dense Pins", "کۆکردنەوەی نیشانە چڕەکان", "کومکرنا نیشانێن چڕ", "تجميع النقاط المتقاربة")
    fun clusterDensePinsSub(ctx: Context) = tr(ctx, "When zoomed out, show nearby pins as one circle with a number", "کۆکردنەوەی نیشانە نزیکەکان لە کاتی دوورخستنەوەی نەخشە بۆ بینینێکی ڕوونتر", "کومکرنا نیشانێن نێزیک دەمێ دوورخستنێ بو دیتنەکا پاقژتر", "تجميع النقاط المتقاربة في شارات عدد عند التصغير")

    // About & Sync Status Localization (#REC-24)
    fun aboutTagline(ctx: Context) = tr(
        ctx,
        "Field mapping that works offline: downloaded maps with their roads, turn-by-turn navigation, pins with Pending / Done / Issue, KML/KMZ and Excel import and export, cloud folders shared with your team, and Android Auto.",
        "نەخشەکێشانی مەیدانی سادە و خێرا: سێبەری شاخەکان، هێڵەکانی بەرزی، ناوی فرەزمانی کوردی/عەرەبی/ئینگلیزی، ڕێنمایی ئۆفلاین و ئۆنلاین، هاوردە و هەناردەی KML/KMZ، هاوکاتکردنی هەور و پشتگیری Android Auto.",
        "نەخشەکێشانا مەیدانی یا سادە و بلەز: سیبەرا چیایان، هێلێن بلنداهیێ، ناڤێن فرەزمان، ڕێنیشاندانا ئۆفلاین و ئۆنلاین، KML/KMZ، هەڤدەمکرنا عەوری و Android Auto.",
        "خرائط ميدانية خفيفة بدقة عالية: تظليل التضاريس، خطوط الكنتور، تسميات متعددة اللغات، توجيه دون اتصال، استيراد وتصدير KML/KMZ، مزامنة سحابية ودعم Android Auto."
    )
    fun aboutDeveloperHeader(ctx: Context) = tr(ctx, "DEVELOPER & DIAGNOSTICS", "گەشەپێدەر و زانیاری", "گەشەپێدەر و زانیاری", "المطور والتشخيص")
    fun aboutCloudLive(ctx: Context) = tr(ctx, "Cloud live", "هەور چالاکە", "عەور کارایە", "السحابة متصلة")
    fun aboutOfflineCache(ctx: Context) = tr(ctx, "Offline cache", "کاشی ئۆفلاین", "کاشێ ئۆفلاین", "ذاكرة دون اتصال")
    fun aboutGithubProfile(ctx: Context) = tr(ctx, "GitHub Profile", "هەژماری GitHub", "هەژمارا GitHub", "ملف GitHub")
    fun aboutRepoTitle(ctx: Context) = tr(ctx, "TerraSync Repository", "کۆگای سەرچاوەی TerraSync", "کۆگەها کۆدێ TerraSync", "مستودع TerraSync")
    fun aboutRepoSub(ctx: Context) = tr(ctx, "Source code & issue tracker", "کۆدی سەرچاوە و تۆماری کێشەکان", "کۆدێ ژێدەری و کێشە", "الكود المصدري ومتتبع المشكلات")
    fun aboutReleasesTitle(ctx: Context) = tr(ctx, "Releases & Updates", "وەشان و نوێکارییەکان", "وەشان و نویکرن", "الإصدارات والتحديثات")
    fun aboutReleasesSub(ctx: Context) = tr(ctx, "Latest signed APK builds", "نوێترین وەشانە واژووکراوەکانی APK", "نویترین وەشانێن APK یێن ئیمزاکری", "أحدث ملفات APK الموقعة")

    // v3.20.0 — Lasso, Folder Sheet, Dispatch Teams & Settings Subpages
    fun lassoTeams(ctx: Context) = tr(ctx, "Teams", "تیمەکان", "تیم", "الفرق")
    fun lassoMarkSent(ctx: Context) = tr(ctx, "Mark Sent", "ناردراو", "ناردن", "تم الإرسال")
    fun lassoSentCount(ctx: Context, n: Int) = tr(ctx, "Sent ($n)", "ناردراو ($n)", "ناردن ($n)", "إرسال ($n)")
    fun lassoRedraw(ctx: Context) = tr(ctx, "Redraw", "دووبارە", "دووبارە", "إعادة")
    fun lassoUndo(ctx: Context) = tr(ctx, "Undo", "گەڕانەوە", "زڤڕین", "تراجع")
    fun lassoReset(ctx: Context) = tr(ctx, "Reset", "سڕینەوە", "ژێبرن", "تصفير")
    fun lassoMoveMap(ctx: Context) = tr(ctx, "Move Map", "جووڵاندن", "لڤاندن", "تحريك")
    fun lassoDraw(ctx: Context) = tr(ctx, "Draw", "وێنەکێشان", "کێشان", "رسم")
    fun lassoMoveTitle(ctx: Context) = tr(ctx, "Move or zoom the map", "نەخشە بجووڵێنە یان نزیکبکەرەوە", "نەخشەی بلڤینە یان نێزیکبکە", "حرّك أو كبّر الخريطة")
    fun lassoMoveSub(ctx: Context) = tr(ctx, "Tap Draw when ready to circle pins", "کرتە لە وێنەکێشان بکە بۆ هەڵبژاردن", "کرتێ ل کێشان بکە بو هەلبژارتنا نیشانان", "اضغط رسم عند الاستعداد للتحديد")
    fun lassoSelectedTitle(ctx: Context, n: Int) = tr(ctx, "$n pin${if (n == 1) "" else "s"} selected", "$n نیشانە هەڵبژێردرا", "$n نیشان هاتنە هەلبژارتن", "تم تحديد $n نقطة")
    fun lassoSelectedSub(ctx: Context, totalSent: Int) = tr(ctx, "Tap Mark Sent or Teams ($totalSent sent)", "کرتە لە ناردراو یان تیم بکە ($totalSent ناردراو)", "کرتێ ل ناردن یان تیم بکە ($totalSent ناردن)", "اختر تم الإرسال أو الفرق ($totalSent مرسل)")
    fun lassoDrawTitle(ctx: Context) = tr(ctx, "Draw circle around pins", "بازنە بکێشە بە دەوری نیشانەکاندا", "بازنەکێ ل دور نیشانان بکێشە", "ارسم دائرة حول النقاط")
    fun lassoDrawSub(ctx: Context, totalSent: Int) = if (totalSent > 0) {
        tr(ctx, "$totalSent marked sent • Draw to mark or dispatch", "$totalSent ناردراو • بکێشە بۆ ناردن یان دابەشکردن", "$totalSent ناردن • بکێشە بو ناردنێ یان تیمان", "$totalSent مرسل • ارسم للتحديد أو التوزيع")
    } else {
        tr(ctx, "Circle pins to mark sent or assign teams", "بازنە بکێشە بۆ ناردن یان دابەشکردن بەسەر تیمەکان", "بازنێ بکێشە بو ناردنێ یان دابەشکرنا تیمان", "حدد النقاط للإرسال أو التوزيع على الفرق")
    }
    fun lassoDrawFirst(ctx: Context) = tr(ctx, "Draw a circle around pins first", "سەرەتا بازنە بکێشە بە دەوری نیشانەکاندا", "پێشی بازنەکێ ل دور نیشانان بکێشە", "ارسم دائرة حول النقاط أولاً")
    fun lassoNothingToReset(ctx: Context) = tr(ctx, "Nothing to reset in this circle", "هیچ شتێک لەم بازنەیەدا نییە بۆ سڕینەوە", "چ تشت د ڤێ بازنێ دا نینە بو ژێبرنێ", "لا شيء لتصفيره في هذه الدائرة")
    fun lassoResetTitle(ctx: Context, n: Int) = tr(ctx, "Reset $n circled pin${if (n == 1) "" else "s"}?", "$n نیشانەی ناو بازنە بسڕدرێتەوە؟", "$n نیشانێن د ناڤ بازنێ دا بهێنە ژێبرن؟", "تصفير $n نقطة داخل الدائرة؟")
    fun lassoResetMsg(ctx: Context, sent: Int, teamed: Int) = tr(
        ctx,
        "Removes $sent sent mark${if (sent == 1) "" else "s"} and $teamed team assignment${if (teamed == 1) "" else "s"}. The pins stay in their folders.",
        "$sent نیشانەی ناردراو و $teamed دیاریکردنی تیم لادەبرێن. نیشانەکان لە فۆڵدەرەکانیاندا دەمێننەوە.",
        "$sent نیشانێن هنارتی و $teamed دیارکرنێن تیمی دێ هێنە لابرن. نیشان د فۆلدەرێن خو دا دمینن.",
        "ستتم إزالة $sent علامة إرسال و$teamed تعيين فريق. تبقى النقاط في مجلداتها."
    )
    fun lassoResetDone(ctx: Context, n: Int) = tr(ctx, "Reset $n circled pin${if (n == 1) "" else "s"}", "$n نیشانەی ناو بازنە سڕدرانەوە", "$n نیشانێن د ناڤ بازنێ دا هاتنە ژێبرن", "تم تصفير $n نقطة")
    fun lassoZoneTitle(ctx: Context, n: Int) = tr(ctx, "Selected Zone ($n pins)", "ناوچەی هەڵبژێردراو ($n نیشانە)", "دەڤەرا هەلبژارتی ($n نیشان)", "المنطقة المحددة ($n نقطة)")
    fun lassoZoneSub(ctx: Context) = tr(ctx, "Choose action for circled pins", "کردار هەڵبژێرە بۆ نیشانەکان", "کریارەکێ بو نیشانان هەلبژێرە", "اختر إجراءً للنقاط المحددة")
    fun lassoAssignTeams(ctx: Context, n: Int) = tr(ctx, "Assign / Split Into Teams ($n pins)", "دابەشکردن بەسەر تیمەکان ($n نیشانە)", "دابەشکرن لسەر تیمان ($n نیشان)", "توزيع / تقسيم على الفرق ($n نقطة)")
    fun lassoSmartRoute(ctx: Context, n: Int) = tr(ctx, "Smart Multi-Stop Route ($n pins)", "ڕێگای زیرەک ($n نیشانە)", "ڕێکا زیرەک ($n نیشان)", "مسار ذكي متعدد النقاط ($n نقطة)")

    // Folders page & folder action sheet
    fun uploadCloud(ctx: Context) = tr(ctx, "Upload Cloud", "بارکردن بۆ هەور", "بلندکرن بو عەوری", "رفع للسحابة")
    fun shareCodeBtn(ctx: Context, code: String) = tr(ctx, "Share ($code)", "هاوبەش ($code)", "هەڤپشک ($code)", "مشاركة ($code)")
    fun zoomMap(ctx: Context) = tr(ctx, "Zoom Map", "نزیککردنەوە", "نێزیککرنا نەخشەی", "تكبير الخريطة")
    fun teamReport(ctx: Context) = tr(ctx, "Team Report", "ڕاپۆرتی تیم", "ڕاپۆرتا تیمێ", "تقرير الفريق")
    fun shiftPace(ctx: Context) = tr(ctx, "Shift Pace", "خێرایی شەفت", "لەزاتیا شەفتێ", "وتيرة الوردية")
    fun auditBtn(ctx: Context) = tr(ctx, "Audit", "پشکنین", "پشکنین", "تدقيق")
    fun smartRouteBtn(ctx: Context) = tr(ctx, "Smart Route", "ڕێگای زیرەک", "ڕێکا زیرەک", "مسار ذكي")
    fun splitTeamsBtn(ctx: Context) = tr(ctx, "Split Teams", "دابەشکردنی تیم", "دابەشکرنا تیمان", "تقسيم الفرق")
    fun exportKmlBtn(ctx: Context) = tr(ctx, "Export KML", "هەناردەی KML", "هنارتنا KML", "تصدير KML")
    fun exportCsvBtn(ctx: Context) = tr(ctx, "Export CSV", "هەناردەی CSV", "هنارتنا CSV", "تصدير CSV")
    fun pinProtectFolder(ctx: Context) = tr(ctx, "Pin & Protect Folder", "جێگیرکردن و پاراستنی فۆڵدەر", "جێگیرکرن و پاراستنا فۆڵدەری", "تثبيت وحماية المجلد")
    fun unpinFolder(ctx: Context) = tr(ctx, "Unpin Folder (Unlock)", "لابردنی پاراستنی فۆڵدەر", "ڕاکرنا پاراستنا فۆڵدەری", "إلغاء تثبيت المجلد")
    fun protectedSub(ctx: Context) = tr(ctx, "Currently protected against accidental deletion", "پارێزراوە لە سڕینەوەی بە هەڵە", "پاراستیە ژ ژێبرنا ب شاشی", "محمي حالياً من الحذف غير المقصود")
    fun renameFolder(ctx: Context) = tr(ctx, "Rename Folder", "ناونانەوەی فۆڵدەر", "گوهارتنا ناڤێ فۆڵدەری", "إعادة تسمية المجلد")
    fun deleteLocalFolder(ctx: Context) = tr(ctx, "Delete Local Folder", "سڕینەوەی فۆڵدەری ناوخۆیی", "ژێبرنا فۆڵدەرێ ناڤخۆیی", "حذف المجلد المحلي")
    fun removesFromPhoneSub(ctx: Context) = tr(ctx, "Removes folder from this phone", "فۆڵدەرەکە لەم مۆبایلە دەسڕێتەوە", "فۆڵدەری ژ ڤێ مۆبایلێ ژێدبەت", "يزيل المجلد من هذا الهاتف")
    fun unpinFirstDeleteSub(ctx: Context) = tr(ctx, "Unpin folder first to delete", "سەرەتا پاراستنی فۆڵدەر لاببە بۆ سڕینەوە", "دەستپێکێ پاراستنێ ڕاکە بو ژێبرنێ", "ألغِ التثبيت أولاً للحذف")
    fun leaveFolderPhone(ctx: Context) = tr(ctx, "Leave Folder (This Phone)", "جێهێشتنی فۆڵدەر (ئەم مۆبایلە)", "دەرکەفتن ژ فۆڵدەری (ئەڤ مۆبایلە)", "مغادرة المجلد (هذا الهاتف)")
    fun unpinFirstLeaveSub(ctx: Context) = tr(ctx, "Unpin folder first to leave", "سەرەتا پاراستن لاببە بۆ جێهێشتن", "دەستپێکێ پاراستنێ ڕاکە", "ألغِ التثبيت أولاً للمغادرة")
    fun deleteFromCloudAll(ctx: Context) = tr(ctx, "Delete from Cloud (All Users)", "سڕینەوە لە هەور (هەموو بەکارهێنەران)", "ژێبرن ژ عەوری (هەمی بکارهێنەر)", "حذف من السحابة (الجميع)")
    fun permDeleteAllSub(ctx: Context) = tr(ctx, "Permanently deletes for everyone", "بە یەکجاری بۆ هەمووان دەیسڕێتەوە", "ب ئێکجاری بو هەمیان ژێدبەت", "يحذف نهائياً للجميع")
    fun importSheetOrKmlTitle(ctx: Context) = tr(ctx, "Import KML / KMZ / Excel", "هاوردەکردنی KML / KMZ / Excel", "ئینانا KML / KMZ / Excel", "استيراد KML / KMZ / Excel")
    fun importSheetOrKmlSub(ctx: Context) = tr(ctx, "Load field map or spreadsheet from this phone", "بارکردنی فایلی نەخشە یان ئێکسڵ لە مۆبایل", "بارکرنا فایلێ نەخشەی یان ئێکسڵ ژ مۆبایلێ", "تحميل ملف خريطة أو جدول بيانات من الهاتف")
    fun joinByCodeTitle(ctx: Context) = tr(ctx, "Join Folder by Share Code", "پەیوەستبوون بە فۆڵدەر بە کۆد", "بەشداربوون ب کۆدێ هەڤپشک", "الانضمام لمجلد برمز المشاركة")
    fun joinByCodeSub(ctx: Context) = tr(ctx, "Sync a live shared team folder", "هاوکاتکردنی فۆڵدەرێکی هاوبەشی تیم", "هەڤدەمکرنا فۆڵدەرەکێ هەڤپشکێ تیمێ", "مزامنة مجلد فريق مشترك مباشر")
    fun combineFoldersTitle(ctx: Context) = tr(ctx, "Combine Folders into One", "تێکەڵکردنی فۆڵدەرەکان", "تێکەلکرنا فۆڵدەران د ئێکێ دا", "دمج المجلدات في مجلد واحد")
    fun combineFoldersSub(ctx: Context) = tr(ctx, "Merge several folders into one, without duplicates", "تێکەڵکردنی چەند فۆڵدەرێک بێ دووبارەبوون", "تێکەلکرنا چەند فۆڵدەران بێ دووبارەبوون", "دمج عدة مجلدات مع إزالة التكرار")
    fun dailyReportTitle(ctx: Context) = tr(ctx, "Daily Report (Visible Folders)", "ڕاپۆرتی ڕۆژانە (فۆڵدەرە دیارەکان)", "ڕاپۆرتا ڕۆژانە (فۆڵدەرێن دیار)", "التقرير اليومي (المجلدات الظاهرة)")
    fun dailyReportSub(ctx: Context) = tr(ctx, "Generate WhatsApp / Telegram field summary", "دروستکردنی پوختەی ڕۆژانە بۆ واتسئەپ و تێلیگرام", "دروستکرنا کورتیا ڕۆژانە بو واتسئەپ و تێلیگرام", "إنشاء ملخص ميداني لواتساب وتيليجرام")
    fun nearestPendingTitle(ctx: Context) = tr(ctx, "Nearest Pending Pin", "نزیکترین نیشانەی چاوەڕوانکراو", "نێزیکترین نیشانا چاڤەڕێکری", "أقرب نقطة معلقة")
    fun nearestPendingSub(ctx: Context) = tr(ctx, "Jump to closest unvisited location", "چوون بۆ نزیکترین شوێنی سەردان نەکراو", "چوون بو نێزیکترین جهێ سەرەدان نەکری", "الانتقال لأقرب موقع غير مكتمل")
    fun searchAllFoldersHint(ctx: Context) = tr(ctx, "Search across all folders...", "گەڕان لە هەموو فۆڵدەرەکاندا...", "گەڕیان د هەمی فۆڵدەران دا...", "ابحث في جميع المجلدات...")
    fun localBadge(ctx: Context) = tr(ctx, "LOCAL", "ناوخۆیی", "ناڤخۆیی", "محلي")
    fun pinnedBadge(ctx: Context) = tr(ctx, "\uD83D\uDCCC PINNED", "\uD83D\uDCCC پارێزراو", "\uD83D\uDCCC پاراستی", "\uD83D\uDCCC مثبت")
    fun pinsWord(ctx: Context) = tr(ctx, "pins", "نیشانە", "نیشان", "نقطة")
    fun foldersWord(ctx: Context) = tr(ctx, "folders", "فۆڵدەر", "فۆڵدەر", "مجلدات")
    fun tracksWord(ctx: Context) = tr(ctx, "tracks", "ڕێڕەو", "ڕێک", "مسارات")
    fun localWord(ctx: Context) = tr(ctx, "local", "ناوخۆیی", "ناڤخۆیی", "محلي")
    fun cloudWord(ctx: Context) = tr(ctx, "cloud", "هەور", "عەور", "سحابي")
    fun deviceWord(ctx: Context) = tr(ctx, "Device", "ئامێر", "ئامیر", "جهاز")

    // Settings Subpages & Summaries
    fun hillshadeWord(ctx: Context) = tr(ctx, "Hillshade", "سێبەری شاخ", "سیبەرا چیایان", "تظليل")
    fun contoursWord(ctx: Context) = tr(ctx, "Contours", "هێڵی بەرزی", "هێلێن بلنداهیێ", "كنتور")
    fun speedHudWord(ctx: Context) = tr(ctx, "Speed HUD", "خێرایی", "لەزاتی", "السرعة")
    fun voiceWord(ctx: Context) = tr(ctx, "Voice", "دەنگ", "دەنگ", "صوت")
    fun regionsDownloadedSummary(ctx: Context, done: Int, total: Int) = tr(
        ctx,
        "$done of $total regions downloaded",
        "$done لە $total هەرێم داگیراوە",
        "$done ژ $total دەڤەران هاتینە داگرتن",
        "تم تنزيل $done من $total مناطق"
    )
    fun defaultOfflineSummary(ctx: Context) = tr(
        ctx,
        "Kurdistan & Southern Iraq • Embedded roads",
        "کوردستان و باشووری عێراق • ڕێگای ئۆفلاین",
        "کوردستان و باشوورێ عێراقێ • ڕێکێن ئۆفلاین",
        "كردستان وجنوب العراق • طرق دون اتصال"
    )
    fun mapStyleOptionLabel(ctx: Context, id: Int, fallback: String): String = when (id) {
        1 -> tr(ctx, "Vector Street", "شەقامی ڤێکتەر", "جاددێن ڤێکتەر", "شوارع متجهة")
        2 -> tr(ctx, "Satellite Hybrid", "مانگی دەستکرد", "سەتەلایت", "أقمار صناعية")
        else -> fallback
    }
    fun hillshadeOptionLabel(ctx: Context, id: String, fallback: String): String = when (id.lowercase()) {
        "strong", "high" -> tr(ctx, "Strong", "بەهێز", "بهێز", "قوي")
        "medium", "normal" -> tr(ctx, "Medium", "مامناوەند", "ناڤنجی", "متوسط")
        "light", "low", "subtle" -> tr(ctx, "Light", "سووک", "سڤک", "خفيف")
        else -> fallback
    }
    fun pinStyleOptionLabel(ctx: Context, id: String, fallback: String): String = when {
        "concept" in id.lowercase() || "droplet" in id.lowercase() -> tr(ctx, "Concept Droplet", "دڵۆپی سپی", "دلۆپێ سپی", "قطرة بيضاء")
        else -> tr(ctx, "Classic Teardrop", "نیشانەی کلاسیک", "نیشانا کلاسیک", "دبوس كلاسيكي")
    }
    fun travelModeOptionLabel(ctx: Context, id: String, fallback: String): String = when (id.lowercase()) {
        "car" -> tr(ctx, "Car", "ئۆتۆمبێل", "ترومبێل", "سيارة")
        "walk" -> tr(ctx, "Walk", "پیاسە", "پیاسە", "مشي")
        "bike" -> tr(ctx, "Bicycle", "پاسکیل", "پاسکیل", "دراجة")
        else -> fallback
    }
    fun mapLabelLangTitle(ctx: Context) = tr(ctx, "Map Label Language & Script", "زمانی ناوەکانی سەر نەخشە", "زمانێ ناڤێن لسەر نەخشەی", "لغة وتسميات الخريطة")
    fun poiIconLabelsTitle(ctx: Context) = tr(ctx, "POI & Icon Labels", "ناوی شوێن و ئایکۆنەکان", "ناڤێن جهان و ئایکۆنان", "تسميات الأماكن والأيقونات")
    fun poiIconLabelsSub(ctx: Context) = tr(ctx, "Control text labels shown beneath map POI badges", "کۆنتڕۆڵکردنی ناوی شوێنەکان لەسەر نەخشە", "کۆنتڕۆلکرنا ناڤێن جهان لسەر نەخشەی", "التحكم في النصوص الظاهرة تحت رموز الأماكن")
    fun defaultRoutingModeTitle(ctx: Context) = tr(ctx, "Default Routing Mode", "شێوازی ڕێگای سەرەکی", "شێوازێ ڕێکا سەرەکی", "وضع التوجيه الافتراضي")
    fun defaultRoutingModeSub(ctx: Context) = tr(ctx, "Used for Route To previews and turn-by-turn navigation", "بۆ پێشبینینی ڕێگا و ڕێنمایی بەکاردێت", "بو پێشبینینا ڕێکێ و ڕێنیشاندانێ دهێتە بکارئینان", "يستخدم لمعاينة المسار والملاحة خطوة بخطوة")
    fun speedUnitsTitle(ctx: Context) = tr(ctx, "Speed & Distance Units", "یەکەی خێرایی و دووری", "یەکەیا لەزاتی و دووراتیێ", "وحدات السرعة والمسافة")
    fun speedUnitsSub(ctx: Context) = tr(ctx, "Applies to Speed HUD, scale bar, ruler, and distances", "بۆ پێوەری خێرایی، ڕاستە و دوورییەکان", "بو پیڤەرێ لەزاتیێ و دووراتیان", "ينطبق على عداد السرعة والمقياس والمسافات")
    fun liveSpeedHudTitle(ctx: Context) = tr(ctx, "Live Speed HUD", "پیشاندانی خێرایی ڕاستەوخۆ", "نیشاندانا لەزاتیا ڕاستەوخۆ", "عداد السرعة المباشر")
    fun liveSpeedHudSub(ctx: Context) = tr(ctx, "Show your speed while driving or navigating", "پیشاندانی خێرایی لە کاتی لێخوڕیندا", "نیشاندانا لەزاتیێ دەمێ شۆفێریێ", "عرض السرعة أثناء القيادة أو الملاحة")
    fun autoFollowGpsTitle(ctx: Context) = tr(ctx, "Auto-Follow Live GPS", "شوێنکەوتنی خۆکاری GPS", "دویڤچوونا ئۆتۆماتیکیا GPS", "التتبع التلقائي للموقع")
    fun autoFollowGpsSub(ctx: Context) = tr(ctx, "Keep map centered on GPS arrow while moving", "نەخشە لەسەر شوێنەکەت بهێڵەرەوە لە کاتی جووڵەدا", "نەخشەی لسەر جهێ تە بهێلە دەمێ لڤینێ", "إبقاء الخريطة متمركزة على موقعك أثناء الحركة")
    fun voicePromptsTitle(ctx: Context) = tr(ctx, "Turn-by-Turn Voice Prompts", "ڕێنمایی دەنگی ڕێگا", "ڕێنیشاندانا دەنگی یا ڕێکێ", "التوجيه الصوتي خطوة بخطوة")
    fun voicePromptsSub(ctx: Context) = tr(ctx, "Spoken maneuver guidance during active navigation", "ڕێنمایی دەنگی لە کاتی چالاکبوونی ڕێنمایی", "ڕێنیشاندانا دەنگی دەمێ ڕێنیشاندانا کارا", "إرشادات صوتية أثناء الملاحة النشطة")
    fun keepScreenAwakeTitle(ctx: Context) = tr(ctx, "Keep Screen Awake", "شاشە بە کراوەیی بهێڵەرەوە", "شاشەی ڤەکری بهێلە", "إبقاء الشاشة مضاءة")
    fun keepScreenAwakeSub(ctx: Context) = tr(ctx, "Prevent display sleep during field surveys", "ڕێگرتن لە کوژانەوەی شاشە لە کاتی کاری مەیدانیدا", "ڕێگریکرن ژ ڤەمراندنا شاشەی دەمێ کارێ مەیدانی", "منع انطفاء الشاشة أثناء العمل الميداني")
    fun firebaseSyncTitle(ctx: Context) = tr(ctx, "Cloud sync", "هاوکاتکردنی هەور", "هەڤدەمکرنا عەوری", "مزامنة السحابة")
    fun cloudLiveConnected(ctx: Context) = tr(ctx, "Cloud live connected", "هەور ڕاستەوخۆ پەیوەستە", "عەور ڕاستەوخۆ گرێدایە", "السحابة متصلة مباشرة")
    fun offlineCacheActive(ctx: Context) = tr(ctx, "Offline cache active", "کاشی ئۆفلاین چالاکە", "کاشێ ئۆفلاین کارایە", "الذاكرة المحلية نشطة")
    fun importKmlBtn(ctx: Context) = tr(ctx, "Import File", "هاوردەکردن", "ئینان", "استيراد")
    fun syncBtn(ctx: Context) = tr(ctx, "Sync", "هاوکاتکردن", "هەڤدەمکرن", "مزامنة")
    fun syncingFoldersToast(ctx: Context) = tr(ctx, "Syncing folders...", "هاوکاتکردنی فۆڵدەرەکان...", "هەڤدەمکرنا فۆڵدەران...", "جاري مزامنة المجلدات...")
    fun afterHoursFlag(ctx: Context) = tr(ctx, "Flags after-hours pin edits", "گۆڕانکاری دەرەوەی کاتی کار نیشان دەکات", "گوهارتنێن دەرڤەی دەمێ کاری نیشان ددەت", "تمييز التعديلات خارج ساعات العمل")
    fun fieldOperatorStampTitle(ctx: Context) = tr(ctx, "Field Operator Stamp", "ناوی کارمەندی مەیدانی", "ناڤێ کارمەندێ مەیدانی", "توقيع المشغّل الميداني")
    fun displayNameHint(ctx: Context) = tr(ctx, "Display name (e.g. Team 4 / Supervisor)", "ناوی پیشاندراو (بۆ نموونە تیمی ٤)", "ناڤێ دیارکری (بۆ نموونە تیما ٤)", "الاسم الظاهر (مثل فريق 4 / مشرف)")
    fun saveBtn(ctx: Context) = tr(ctx, "Save", "پاشەکەوت", "تۆمارکرن", "حفظ")
    fun reduceMotionTitle(ctx: Context) = tr(ctx, "Reduce Motion", "کەمکردنەوەی جووڵە", "کێمکرنا لڤینان", "تقليل الحركة")
    fun reduceMotionSub(ctx: Context) = tr(ctx, "Disable slide transitions for instant screen swaps", "ناچالاککردنی جووڵەی پەڕەکان بۆ خێرایی زیاتر", "ڕاوەستاندنا لڤینا پەڕان بو لەزاتیا پتر", "تعطيل حركات الانتقال لتبديل فوري")
    fun backupRestoreTitle(ctx: Context) = tr(ctx, "Backup & Restore (.tsbackup)", "پاشەکەوت و گەڕاندنەوە (.tsbackup)", "پاشەکەفت و زڤڕاندن (.tsbackup)", "النسخ الاحتياطي والاستعادة (.tsbackup)")
    fun backupRestoreSub(ctx: Context) = tr(ctx, "Save or restore all local folders, pins, tracks, sent flags, and app settings in one file.", "پاشەکەوتکردن یان گەڕاندنەوەی هەموو فۆڵدەر و نیشانە و ڕێکخستنەکان لە یەک فایلدا.", "تۆمارکرن یان زڤڕاندنا هەمی فۆڵدەر و نیشان و ڕێکخستنان د ئێک فایل دا.", "حفظ أو استعادة جميع المجلدات والنقاط والإعدادات في ملف واحد.")
    fun exportBackupBtn(ctx: Context) = tr(ctx, "Export Backup", "هەناردەی پاشەکەوت", "هنارتنا پاشەکەفتێ", "تصدير نسخة")
    fun restoreBackupBtn(ctx: Context) = tr(ctx, "Restore Backup", "گەڕاندنەوە", "زڤڕاندن", "استعادة نسخة")

    // Offline region maps (download card, offline maps page, update question)
    fun regionName(ctx: Context, id: String, fallback: String): String = when (id) {
        "kurdistan" -> tr(ctx, "Kurdistan", "کوردستان", "کوردستان", "كردستان")
        "iraq", "legacy-iraq" -> tr(ctx, "Iraq", "عێراق", "عێراق", "العراق")
        else -> fallback
    }
    fun mapDownloadBtn(ctx: Context) = tr(ctx, "Download", "داگرتن", "داگرتن", "تنزيل")
    fun mapResumeBtn(ctx: Context) = tr(ctx, "Resume", "بەردەوامبوون", "بەردەوامبوون", "استئناف")
    fun mapTryAgainBtn(ctx: Context) = tr(ctx, "Try again", "دووبارە هەوڵبدەرەوە", "دیسا هەول بدە", "حاول مجدداً")
    fun mapUpdateBtn(ctx: Context) = tr(ctx, "Update", "نوێکردنەوە", "نویکرن", "تحديث")
    fun mapLaterBtn(ctx: Context) = tr(ctx, "Later", "دواتر", "پاشان", "لاحقاً")
    fun mapWholeCountry(ctx: Context) = tr(ctx, "Whole country", "هەموو وڵات", "هەمی وەلات", "البلد كاملاً")
    fun mapAlsoHere(ctx: Context, name: String, size: String) = tr(
        ctx, "Also here: $name · $size", "هەروەها لێرە: $name · $size", "هەروەسا ل ڤێرە: $name · $size", "أيضاً هنا: $name · $size"
    )
    fun mapNoListTitle(ctx: Context) = tr(ctx, "No map downloaded here", "هیچ نەخشەیەک لێرە دانەگیراوە", "چ نەخشە ل ڤێرە نەهاتینە داگرتن", "لا توجد خريطة محمّلة هنا")
    fun mapNoListSub(ctx: Context) = tr(
        ctx,
        "Connect to the internet to see the maps you can download.",
        "پەیوەندی بە ئینتەرنێتەوە بکە بۆ بینینی ئەو نەخشانەی دەتوانیت دایانبگریت.",
        "خۆ ب ئینتەرنێتێ ڤە گرێ بدە دا نەخشێن دشێی داگری ببینی.",
        "اتصل بالإنترنت لعرض الخرائط المتاحة للتنزيل."
    )
    fun mapDownloadingPct(ctx: Context, pct: Int, done: String, total: String) = tr(
        ctx, "Downloading $pct% · $done of $total", "دادەگیرێت $pct% · $done لە $total", "دهێتە داگرتن $pct% · $done ژ $total", "جارٍ التنزيل $pct% · $done من $total"
    )
    fun mapPausedPct(ctx: Context, pct: Int) = tr(ctx, "Paused at $pct%", "وەستێنرا لە $pct%", "هاتە ڕاگرتن ل $pct%", "متوقف عند $pct%")
    fun mapChecking(ctx: Context) = tr(ctx, "Checking the file…", "پشکنینی فایل…", "پشکنینا فایلی…", "جارٍ التحقق من الملف…")
    fun mapUpdatesTitle(ctx: Context) = tr(ctx, "Map updates available", "نوێکردنەوەی نەخشە بەردەستە", "نویکرنا نەخشێ بەردەستە", "تحديثات الخرائط متوفرة")
    fun mapUpdatesMsg(ctx: Context, lines: String) = tr(
        ctx,
        "Newer maps are ready:\n$lines\n\nDownload them now? Your current maps keep working until the new ones are complete.",
        "نەخشەی نوێتر ئامادەیە:\n$lines\n\nئێستا دایانبگرە؟ نەخشەکانی ئێستات کار دەکەن تا نوێکان تەواو دەبن.",
        "نەخشێن نویتر ئامادەنە:\n$lines\n\nنوکە داگری؟ نەخشێن تە یێن نوکە کار دکەن هەتا یێن نوی تەمام دبن.",
        "خرائط أحدث جاهزة:\n$lines\n\nهل تريد تنزيلها الآن؟ تبقى خرائطك الحالية تعمل حتى اكتمال الجديدة."
    )
    fun mapsSectionTitle(ctx: Context) = tr(ctx, "Maps", "نەخشەکان", "نەخشە", "الخرائط")
    fun mapsSectionSub(ctx: Context) = tr(
        ctx,
        "Each map comes with its roads for navigation. New versions every month, downloaded only when you agree.",
        "هەر نەخشەیەک ڕێگاکانی بۆ ڕێنمایی لەگەڵدایە. وەشانی نوێ هەموو مانگێک، تەنها بە ڕەزامەندی تۆ دادەگیرێت.",
        "هەر نەخشەیەک ڕێکێن خۆ بو ڕێنیشاندانێ دگەلدایە. وەشانا نوی هەر هەیڤەکێ، تەنێ ب ڕازیبوونا تە دهێتە داگرتن.",
        "تأتي كل خريطة مع طرقها للملاحة. نسخ جديدة كل شهر، لا تُنزَّل إلا بموافقتك."
    )
    fun mapWithRoads(ctx: Context, size: String) = tr(
        ctx, "Map + roads · $size", "نەخشە + ڕێگاکان · $size", "نەخشە + ڕێک · $size", "خريطة + طرق · $size"
    )
    fun oldRoadsName(ctx: Context, name: String) = tr(
        ctx, "$name roads (old download)", "ڕێگاکانی $name (داگرتنی کۆن)", "ڕێکێن $name (داگرتنا کەڤن)", "طرق $name (تنزيل قديم)"
    )
    fun oldRoadsDeleteTitle(ctx: Context) = tr(ctx, "Delete the old roads?", "ڕێگا کۆنەکان بسڕدرێنەوە؟", "ڕێکێن کەڤن ژێببەی؟", "حذف الطرق القديمة؟")
    fun mapUpdatingStrip(ctx: Context, name: String, pct: Int) = tr(
        ctx, "Updating $name · $pct%", "نوێکردنەوەی $name · $pct%", "نویکرنا $name · $pct%", "تحديث $name · $pct%"
    )
    fun mapDownloadingStrip(ctx: Context, name: String, pct: Int) = tr(
        ctx, "Downloading $name · $pct%", "داگرتنی $name · $pct%", "داگرتنا $name · $pct%", "تنزيل $name · $pct%"
    )
    fun mapUpdatedStrip(ctx: Context, name: String, date: String) = tr(
        ctx, "$name map updated · $date", "نەخشەی $name نوێکرایەوە · $date", "نەخشەیا $name هاتە نویکرن · $date", "تم تحديث خريطة $name · $date"
    )
    fun mapReadyStrip(ctx: Context, name: String) = tr(
        ctx, "$name map ready", "نەخشەی $name ئامادەیە", "نەخشەیا $name ئامادەیە", "خريطة $name جاهزة"
    )
    fun mapInstalledOn(ctx: Context, date: String, size: String) = tr(
        ctx, "Downloaded · $date · $size", "داگیراوە · \u200E$date\u200E · $size", "هاتیە داگرتن · \u200E$date\u200E · $size", "محمّلة · \u200E$date\u200E · $size"
    )
    fun mapUpdateAvailable(ctx: Context, date: String, size: String) = tr(
        ctx, "Update available · $date · $size", "نوێکردنەوە بەردەستە · $date · $size", "نویکرن بەردەستە · $date · $size", "تحديث متوفر · $date · $size"
    )
    fun mapLegacyNote(ctx: Context) = tr(
        ctx,
        "Older map. Download the new Kurdistan and Iraq maps to replace it.",
        "نەخشەی کۆن. نەخشە نوێکانی کوردستان و عێراق دابگرە بۆ گۆڕینی.",
        "نەخشەیا کەڤن. نەخشێن نوی یێن کوردستان و عێراقێ داگرە بو گوهۆڕینێ.",
        "خريطة قديمة. نزّل خرائط كردستان والعراق الجديدة لاستبدالها."
    )
    fun mapDeleteTitle(ctx: Context, name: String) = tr(ctx, "Delete the $name map?", "نەخشەی $name بسڕدرێتەوە؟", "نەخشەیا $name ژێببەی؟", "حذف خريطة $name؟")
    fun mapDeleteMsg(ctx: Context) = tr(
        ctx,
        "The map disappears from this area until you download it again. Your pins and folders are not touched.",
        "نەخشە لەم ناوچەیە نامێنێت تا دووبارە دایدەگریتەوە. نیشانە و فۆڵدەرەکانت دەستیان لێ نادرێت.",
        "نەخشە ژ ڤێ دەڤەرێ نامینیت هەتا تو دیسا داگری. نیشان و فۆڵدەرێن تە نائێنە گوهارتن.",
        "تختفي الخريطة من هذه المنطقة حتى تنزّلها مجدداً. لا تتأثر نقاطك ومجلداتك."
    )
    fun mapsDownloadedSummary(ctx: Context, n: Int) = tr(
        ctx, if (n == 1) "1 map downloaded" else "$n maps downloaded", "$n نەخشە داگیراوە", "$n نەخشە هاتینە داگرتن", "تم تنزيل $n خرائط"
    )
    fun noMapsSummary(ctx: Context) = tr(ctx, "No map downloaded yet", "هێشتا هیچ نەخشەیەک دانەگیراوە", "هێشتا چ نەخشە نەهاتینە داگرتن", "لم يتم تنزيل أي خريطة بعد")

    fun alreadyThere(ctx: Context) = tr(
        ctx, "You're already there", "تۆ لەوێیت", "تو یێ ل وێرێ", "أنت هناك بالفعل"
    )

    // Big downloads and the first start
    fun mapBigDownloadTitle(ctx: Context, name: String, size: String) = tr(
        ctx, "Download $name ($size)?", "داگرتنی $name ($size)؟", "داگرتنا $name ($size)؟", "تنزيل $name ($size)؟"
    )
    fun mapNotOnWifi(ctx: Context) = tr(
        ctx,
        "You are not on Wi-Fi. This download uses mobile data.",
        "تۆ لەسەر Wi-Fi نیت. ئەم داگرتنە داتای مۆبایل بەکاردەهێنێت.",
        "تو ل سەر Wi-Fi نینی. ئەڤ داگرتنە داتایێن مۆبایلێ ب کار دئینیت.",
        "أنت غير متصل بشبكة Wi-Fi. سيستخدم هذا التنزيل بيانات الهاتف."
    )
    fun firstLocationTitle(ctx: Context) = tr(ctx, "Your location", "شوێنی تۆ", "جهێ تە", "موقعك")
    fun firstLocationMsg(ctx: Context) = tr(
        ctx,
        "TerraSync uses your location to show the map where you are and offer the right map to download.",
        "TerraSync شوێنی تۆ بەکاردەهێنێت بۆ پیشاندانی نەخشە لەو شوێنەی تێیدایت و پێشنیارکردنی نەخشەی گونجاو بۆ داگرتن.",
        "TerraSync جهێ تە ب کار دئینیت دا نەخشێ ل وی جهێ تو لێ نیشان بدەت و نەخشەیا دروست بو داگرتنێ پێشنیار بکەت.",
        "يستخدم TerraSync موقعك لعرض الخريطة حيث أنت واقتراح الخريطة المناسبة للتنزيل."
    )
    fun continueBtn(ctx: Context) = tr(ctx, "Continue", "بەردەوامبوون", "بەردەوامبوون", "متابعة")

    // Dispatch Teams Dialog
    fun dispatchTitle(ctx: Context, scope: String) = tr(ctx, "Dispatch Teams • $scope", "دابەشکردنی تیمەکان • $scope", "دابەشکرنا تیمان • $scope", "توزيع الفرق • $scope")
    fun dispatchFilterLabel(ctx: Context) = tr(ctx, "Filter by Name / ID / Subfolder (optional, comma-separated)", "فلتەرکردن بە ناو یان کۆد (ئارەزوومەندانە)", "فلتەرکرن ب ناڤ یان کۆد (ئارەزوومەندانە)", "تصفية بالاسم أو المعرّف (اختياري، مفصولة بفاصلة)")
    fun dispatchFilterHint(ctx: Context) = tr(ctx, "e.g. Zone1 or Zone1, F04 (blank = all)", "نموونە: Zone1 یان Zone1, F04", "نموونە: Zone1 یان Zone1, F04", "مثال: Zone1 أو Zone1, F04")
    fun dispatchOnlyPending(ctx: Context) = tr(ctx, "Only Pending pins (skip Done & Issues)", "تەنها نیشانە چاوەڕوانکراوەکان", "تەنێ نیشانێن چاڤەڕێکری", "النقاط المعلقة فقط (تخطي المكتمل والمشاكل)")
    fun dispatchQuickCount(ctx: Context) = tr(ctx, "Quick team count (auto-fills editable names below)", "ژمارەی تیمەکان (ناوەکان لە خوارەوە پڕدەکاتەوە)", "هەژمارا تیمان (ناڤان ل خوارێ پڕدکەت)", "عدد الفرق السريع (يملأ الأسماء أدناه)")
    fun dispatchTeamChip(ctx: Context, n: Int) = tr(ctx, if (n == 1) "1 Team" else "$n Teams", "$n تیم", "$n تیم", if (n == 1) "فريق واحد" else "$n فرق")
    fun dispatchTeamNamesLabel(ctx: Context) = tr(ctx, "Team names (comma-separated — 1 name assigns all directly)", "ناوی تیمەکان (بە کۆما جیاکراوە)", "ناڤێن تیمان (ب کۆما ژێکجودا)", "أسماء الفرق (مفصولة بفاصلة)")
    fun dispatchExportKml(ctx: Context) = tr(ctx, "Also export KML", "هەناردەی KML ـیش بکە", "KML ژی هنارتە بکە", "تصدير KML أيضاً")
    fun dispatchMatchedSummary(ctx: Context, matched: Int, total: Int, assigned: Int) = tr(
        ctx,
        "Matched: $matched / $total pins ($assigned already assigned)",
        "گونجاو: $matched / $total نیشانە ($assigned پێشتر دابەشکراوە)",
        "گونجای: $matched / $total نیشان ($assigned بەری نوکە دابەشکری)",
        "المطابق: $matched / $total نقطة ($assigned موزّعة مسبقاً)"
    )
    fun dispatchAssignBtn(ctx: Context) = tr(ctx, "Assign Teams", "دابەشکردن", "دابەشکرن", "توزيع الفرق")

    // ---- Build 7: text that was still English ----

    /** Arabic count words: 1, 2, 3–10, 11+. */
    private fun arCount(n: Int, one: String, two: String, few: String, many: String) = when {
        n == 1 -> one
        n == 2 -> two
        n in 3..10 -> "$n $few"
        else -> "$n $many"
    }

    fun pinsCount(ctx: Context, n: Int) = tr(ctx, if (n == 1) "1 pin" else "$n pins", "$n نیشانە", "$n نیشان", arCount(n, "نقطة واحدة", "نقطتان", "نقاط", "نقطة"))
    fun foldersCount(ctx: Context, n: Int) = tr(ctx, if (n == 1) "1 folder" else "$n folders", "$n فۆڵدەر", "$n فۆڵدەر", arCount(n, "مجلد واحد", "مجلدان", "مجلدات", "مجلدًا"))
    fun tracksCount(ctx: Context, n: Int) = tr(ctx, if (n == 1) "1 track" else "$n tracks", "$n ڕێڕەو", "$n ڕێک", arCount(n, "مسار واحد", "مساران", "مسارات", "مسارًا"))
    fun sheetsCount(ctx: Context, n: Int) = tr(ctx, if (n == 1) "1 sheet" else "$n sheets", "$n شیت", "$n شیت", arCount(n, "ورقة واحدة", "ورقتان", "أوراق", "ورقة"))

    // Search tab
    fun paste(ctx: Context) = tr(ctx, "Paste", "لکاندن", "زەلقاندن", "لصق")
    fun clipboardEmpty(ctx: Context) = tr(ctx, "Clipboard is empty", "کلیپبۆرد بەتاڵە", "کلیپبۆرد ڤالایە", "الحافظة فارغة")
    fun noPlacesMatch(ctx: Context) = tr(ctx, "No places found on your maps. Try Search Map Places.", "هیچ شوێنێک لە نەخشەکانت نەدۆزرایەوە. گەڕان لە نەخشە تاقی بکەرەوە.", "چ جه ل نەخشێن تە نەهاتنە دیتن. گەڕیان ل نەخشەی تاقی بکە.", "لم يتم العثور على أماكن في خرائطك. جرّب البحث في الخريطة.")

    // Route preview & navigation
    fun myLocation(ctx: Context) = tr(ctx, "My Location", "شوێنی من", "جهێ من", "موقعي")
    fun routeFromLabel(ctx: Context, name: String) = tr(ctx, "From: $name", "لە: $name", "ژ: $name", "من: $name")
    fun waitingGpsForRoute(ctx: Context) = tr(ctx, "Getting a GPS fix — the route builds by itself...", "چاوەڕێی GPS — ڕێگاکە خۆی دروست دەبێت...", "چاڤەڕێیا GPS — ڕێک ب خۆ دێ هێتە دروستکرن...", "جارٍ تحديد الموقع — سيُبنى المسار تلقائيًا...")
    fun buildingRoute(ctx: Context) = tr(ctx, "Building route...", "ڕێگا دروست دەکرێت...", "ڕێک دهێتە دروستکرن...", "جارٍ إنشاء المسار...")
    fun routeFailed(ctx: Context) = tr(ctx, "Route failed", "ڕێگا نەدۆزرایەوە", "ڕێک نەهاتە دیتن", "تعذّر إيجاد المسار")
    fun startNavigation(ctx: Context) = tr(ctx, "Start Navigation", "دەستپێکردنی ڕێنمایی", "دەستپێکرنا ڕێنیشاندانێ", "بدء الملاحة")
    fun navigateFromGps(ctx: Context) = tr(ctx, "Navigate from GPS", "ڕێنمایی لە GPS ەوە", "ڕێنیشاندان ژ GPS", "الملاحة من GPS")
    fun waitingGpsForNav(ctx: Context) = tr(ctx, "Waiting for a GPS fix before starting...", "چاوەڕێی GPS پێش دەستپێکردن...", "چاڤەڕێیا GPS بەری دەستپێکرنێ...", "بانتظار تحديد الموقع قبل البدء...")
    fun offlineRoads(ctx: Context) = tr(ctx, "Offline Roads", "ڕێگای ئۆفلاین", "ڕێکێن ئۆفلاین", "طرق دون اتصال")
    fun onlineWord(ctx: Context) = tr(ctx, "Online", "ئۆنلاین", "ئۆنلاین", "متصل")
    fun offlineWord(ctx: Context) = tr(ctx, "Offline", "ئۆفلاین", "ئۆفلاین", "دون اتصال")
    fun rerouting(ctx: Context) = tr(ctx, "Rerouting", "ڕێگای نوێ", "ڕێکا نوی", "إعادة التوجيه")
    fun recalculatingRoute(ctx: Context) = tr(ctx, "Recalculating route...", "ڕێگا دووبارە هەژمار دەکرێتەوە...", "ڕێک دووبارە دهێتە هەژمارتن...", "جارٍ إعادة حساب المسار...")
    fun arrivedAt(ctx: Context, title: String) = tr(ctx, "Arrived at $title", "گەیشتیت بە $title", "گەهشتییە $title", "وصلت إلى $title")

    // Pin dialogs & place card
    fun editPinTitle(ctx: Context) = tr(ctx, "Edit Pin", "دەستکاریی نیشانە", "گوهارتنا نیشانێ", "تعديل النقطة")
    fun pinNameHint(ctx: Context) = tr(ctx, "Pin name", "ناوی نیشانە", "ناڤێ نیشانێ", "اسم النقطة")
    fun descriptionNotesHint(ctx: Context) = tr(ctx, "Description / notes", "وەسف / تێبینی", "وەسف / تێبینی", "الوصف / ملاحظات")
    fun descriptionOptionalHint(ctx: Context) = tr(ctx, "Description (optional)", "وەسف (ئارەزوومەندانە)", "وەسف (ئارەزوومەندانە)", "الوصف (اختياري)")
    fun savedStamped(ctx: Context) = tr(ctx, "Saved", "پاشەکەوت کرا", "هاتە پاشکەفتکرن", "تم الحفظ")
    fun savedLocally(ctx: Context, name: String) = tr(ctx, "Saved \"$name\" on this phone", "\"$name\" لەم مۆبایلە پاشەکەوت کرا", "\"$name\" ل ڤێ مۆبایلێ هاتە پاشکەفتکرن", "تم حفظ \"$name\" على هذا الهاتف")
    fun elevationValue(ctx: Context, value: String) = tr(ctx, "Elevation $value", "بەرزی $value", "بلنداهی $value", "الارتفاع $value")
    fun selectedLocation(ctx: Context) = tr(ctx, "Selected Location", "شوێنی هەڵبژێردراو", "جهێ هەلبژارتی", "الموقع المحدد")
    fun findingAddress(ctx: Context) = tr(ctx, "Finding address…", "ناونیشان دەدۆزرێتەوە…", "ناڤ و نیشان دهێتە دیتن…", "جارٍ إيجاد العنوان…")

    // Status words
    fun statusWord(ctx: Context, st: PinStatus) = when (st) {
        PinStatus.DONE -> done(ctx)
        PinStatus.ISSUE -> issue(ctx)
        PinStatus.PENDING -> pending(ctx)
    }
    fun editedText(ctx: Context) = tr(ctx, "Edited text", "دەقی دەستکاری کرد", "نڤیسین گوهارت", "عدّل النص")
    fun updatedWord(ctx: Context) = tr(ctx, "Updated", "نوێکرایەوە", "هاتە نووکرن", "تم التحديث")
    fun unknownOperator(ctx: Context) = tr(ctx, "Unknown", "نەزانراو", "نەدیار", "غير معروف")
    fun editedBy(ctx: Context, name: String) = tr(ctx, "Edited by $name", "دەستکاری: $name", "گوهارتن: $name", "عدّلها $name")

    /** "Done: Meter Linked" from the history line, in the app language (the note stays as written). */
    fun historyAction(ctx: Context, status: String, summary: String): String {
        val head = summary.substringBefore(':').trim()
        val note = if (summary.contains(':')) summary.substringAfter(':').trim() else ""
        return when {
            status == "text" || head.equals("Edited text", ignoreCase = true) -> editedText(ctx)
            head.equals("Updated", ignoreCase = true) -> updatedWord(ctx)
            head.equals("Done", ignoreCase = true) || head.equals("Issue", ignoreCase = true) || head.equals("Pending", ignoreCase = true) ->
                statusWord(ctx, PinStatus.fromRaw(head.lowercase())) + if (note.isNotEmpty()) ": $note" else ""
            else -> summary
        }
    }

    /** Operator name for the history rows ("Unknown ..." in the app language). */
    fun operatorName(ctx: Context, op: String): String =
        if (op.isBlank() || op.equals("Unknown", true) || op.equals("Unknown operator", true)) unknownOperator(ctx) else op

    // Pins list
    fun historyBtn(ctx: Context) = tr(ctx, "History", "مێژوو", "مێژوو", "السجل")
    fun autoDuplicates(ctx: Context) = tr(ctx, "Auto: Duplicates", "خۆکار: دووبارەکان", "خۆکار: دووبارە", "تلقائي: المكرر")
    fun autoSameSpot(ctx: Context) = tr(ctx, "Auto: Same Spot", "خۆکار: هەمان شوێن", "خۆکار: هەمان جه", "تلقائي: نفس الموقع")
    fun duplicatesCount(ctx: Context, n: Int) = tr(ctx, "Duplicates ($n)", "دووبارەکان ($n)", "دووبارە ($n)", "المكرر ($n)")
    fun sameSpotCount(ctx: Context, n: Int) = tr(ctx, "Same Spot ($n)", "هەمان شوێن ($n)", "هەمان جه ($n)", "نفس الموقع ($n)")
    fun clearBtn(ctx: Context) = tr(ctx, "Clear", "پاککردنەوە", "پاقژکرن", "مسح")
    fun selectAll(ctx: Context) = tr(ctx, "Select All", "هەمووی هەڵبژێرە", "هەمی هەلبژێرە", "تحديد الكل")
    fun doneBtn(ctx: Context) = tr(ctx, "Done", "تەواو", "تمام", "تم")
    fun exportBtn(ctx: Context) = tr(ctx, "Export", "هەناردە", "هنارتن", "تصدير")
    fun statusBtn(ctx: Context) = tr(ctx, "Status", "دۆخ", "ڕەوش", "الحالة")
    fun deleteBtn(ctx: Context) = tr(ctx, "Delete", "سڕینەوە", "ژێبرن", "حذف")
    fun tapPinsOrAutoSelect(ctx: Context) = tr(ctx, "Tap pins or use Auto above", "دەست لە نیشانەکان بدە یان خۆکار بەکاربهێنە", "دەست ل نیشانان بدە یان خۆکار بکاربینە", "اضغط على النقاط أو استخدم التحديد التلقائي")
    fun pinsSelected(ctx: Context, n: Int) = tr(ctx, if (n == 1) "1 pin selected" else "$n pins selected", "$n نیشانە هەڵبژێردران", "$n نیشان هاتنە هەلبژارتن", "تم تحديد $n")
    fun sortNearest(ctx: Context) = tr(ctx, "Nearest ↓", "نزیکترین ↓", "نێزیکترین ↓", "الأقرب ↓")
    fun sortAz(ctx: Context) = tr(ctx, "A–Z ↓", "ئ–ی ↓", "ئ–ی ↓", "أ–ي ↓")
    fun noDuplicates(ctx: Context) = tr(ctx, "No duplicate pins in this folder", "هیچ نیشانەیەکی دووبارە لەم فۆڵدەرەدا نییە", "چ نیشانێن دووبارە د ڤی فۆڵدەری دا نینن", "لا توجد نقاط مكررة في هذا المجلد")
    fun autoSelectedDuplicates(ctx: Context, n: Int) = tr(ctx, "Selected $n duplicate${if (n == 1) "" else "s"} (1 kept per group)", "$n دووبارە هەڵبژێردران (یەک لە هەر گرووپێک دەمێنێت)", "$n دووبارە هاتنە هەلبژارتن (ئێک ژ هەر گرووپەکێ دمینیت)", "تم تحديد $n مكرر (تبقى واحدة لكل مجموعة)")
    fun noSameSpot(ctx: Context) = tr(ctx, "No pins share the same spot", "هیچ نیشانەیەک لە هەمان شوێندا نییە", "چ نیشان ل هەمان جهـ نینن", "لا توجد نقاط في نفس الموقع")
    fun selectedSameSpot(ctx: Context, n: Int) = tr(ctx, "Selected $n extra pin${if (n == 1) "" else "s"} at the same spot (1 kept per spot)", "$n نیشانەی زیادە لە هەمان شوێن هەڵبژێردران (یەک دەمێنێت)", "$n نیشانێن زێدە ل هەمان جهـ هاتنە هەلبژارتن (ئێک دمینیت)", "تم تحديد $n نقطة زائدة في نفس الموقع (تبقى واحدة)")
    fun updatedPins(ctx: Context, n: Int) = tr(ctx, if (n == 1) "Updated 1 pin" else "Updated $n pins", "$n نیشانە نوێکرانەوە", "$n نیشان هاتنە نووکرن", "تم تحديث $n")
    fun updateSelected(ctx: Context, n: Int) = tr(ctx, "Update $n Selected", "نوێکردنەوەی $n هەڵبژێردراو", "نووکرنا $n هەلبژارتی", "تحديث $n محدد")
    fun setStatusSelected(ctx: Context) = tr(ctx, "Set the status of the selected pins", "دۆخی نیشانە هەڵبژێردراوەکان دیاری بکە", "ڕەوشا نیشانێن هەلبژارتی دیار بکە", "حدد حالة النقاط المحددة")
    fun markPending(ctx: Context) = tr(ctx, "Mark Pending", "بیکە چاوەڕوان", "بکە چاڤەڕێ", "تعيين قيد الانتظار")
    fun markDone(ctx: Context) = tr(ctx, "Mark Done", "بیکە تەواوبوو", "بکە ب دوماهیک هات", "تعيين مكتمل")
    fun markIssue(ctx: Context) = tr(ctx, "Mark Issue", "بیکە کێشە", "بکە ئاریشە", "تعيين مشكلة")
    fun markSentThisPhone(ctx: Context) = tr(ctx, "Mark Sent (This Phone)", "نیشانکردن وەک نێردراو (ئەم مۆبایلە)", "نیشانکرن وەک هنارتی (ڤێ مۆبایلێ)", "تعيين كمرسل (هذا الهاتف)")
    fun onlyOwnerDeletes(ctx: Context) = tr(ctx, "Only the folder owner can delete cloud pins", "تەنها خاوەنی فۆڵدەر دەتوانێت نیشانەکانی هەور بسڕێتەوە", "تەنێ خودانێ فۆڵدەری دشێت نیشانێن عەوری ژێببەت", "فقط مالك المجلد يمكنه حذف النقاط السحابية")
    fun deletePinsTitle(ctx: Context, n: Int) = tr(ctx, if (n == 1) "Delete 1 pin?" else "Delete $n pins?", "$n نیشانە بسڕدرێتەوە؟", "$n نیشان بهێنە ژێبرن؟", "حذف $n؟")
    fun deletePinsCloudQ(ctx: Context, n: Int) = tr(ctx, "Delete $n pin${if (n == 1) "" else "s"} from this cloud folder for the whole team?", "$n نیشانە لەم فۆڵدەری هەورە بۆ هەموو تیمەکە بسڕدرێتەوە؟", "$n نیشان ژ ڤی فۆڵدەرێ عەوری بو هەمی تیمی بهێنە ژێبرن؟", "حذف $n من هذا المجلد السحابي لكل الفريق؟")
    fun deletePinsLocalQ(ctx: Context, n: Int) = tr(ctx, "Delete $n pin${if (n == 1) "" else "s"} from this phone?", "$n نیشانە لەم مۆبایلە بسڕدرێتەوە؟", "$n نیشان ژ ڤێ مۆبایلێ بهێنە ژێبرن؟", "حذف $n من هذا الهاتف؟")
    fun deletedPins(ctx: Context, n: Int) = tr(ctx, if (n == 1) "Deleted 1 pin" else "Deleted $n pins", "$n نیشانە سڕانەوە", "$n نیشان هاتنە ژێبرن", "تم حذف $n")
    fun shareCodeLabel(ctx: Context, code: String) = tr(ctx, "Share Code: $code", "کۆدی هاوبەشکردن: $code", "کۆدێ پشکدارکرنێ: $code", "رمز المشاركة: $code")

    // Edit History & working hours
    fun afterHoursBadge(ctx: Context) = tr(ctx, "AFTER HOURS", "دەرەوەی کات", "دەرڤەی دەم", "خارج الدوام")
    fun afterHoursCount(ctx: Context, n: Int) = tr(ctx, "$n after hours", "$n دەرەوەی کات", "$n دەرڤەی دەم", "$n خارج الدوام")
    fun editsCount(ctx: Context, n: Int) = tr(ctx, if (n == 1) "1 edit" else "$n edits", "$n گۆڕانکاری", "$n گوهارتن", "$n تعديل")
    fun cloudBadge(ctx: Context) = tr(ctx, "CLOUD", "هەور", "عەور", "سحابي")
    fun cloudOwnerBadge(ctx: Context) = tr(ctx, "CLOUD OWNER", "خاوەنی هەور", "خودانێ عەوری", "مالك سحابي")
    fun noEditsYet(ctx: Context) = tr(ctx, "No edits yet in this folder. Each change a team member makes to a pin appears here with its time.", "هێشتا هیچ گۆڕانکارییەک لەم فۆڵدەرەدا نییە. هەر گۆڕانکارییەکی تیم لەسەر نیشانەیەک لێرە بە کاتەکەیەوە دەردەکەوێت.", "هێشتا چ گوهارتن د ڤی فۆڵدەری دا نینن. هەر گوهارتنەکا تیمێ ل سەر نیشانەکێ ل ڤێرێ دگەل دەمێ خۆ دیار دبیت.", "لا توجد تعديلات بعد في هذا المجلد. كل تغيير يجريه الفريق على نقطة يظهر هنا مع وقته.")
    fun noAfterHoursEdits(ctx: Context, window: String) = tr(ctx, "✓ No edits outside working hours ($window).", "✓ هیچ گۆڕانکارییەک لە دەرەوەی کاتی کار نییە ($window).", "✓ چ گوهارتن ل دەرڤەی دەمێ کاری نینن ($window).", "✓ لا توجد تعديلات خارج ساعات العمل ($window).")
    fun noEditsMatch(ctx: Context) = tr(ctx, "No edits match this filter.", "هیچ گۆڕانکارییەک لەگەڵ ئەم فلتەرە ناگونجێت.", "چ گوهارتن دگەل ڤی فلتەری ناگونجن.", "لا توجد تعديلات تطابق هذا التصفية.")
    fun shareEditHistory(ctx: Context) = tr(ctx, "Share Edit History", "هاوبەشکردنی مێژووی دەستکاری", "پشکدارکرنا مێژوویا گوهارتنان", "مشاركة سجل التعديلات")
    fun workHoursTitle(ctx: Context) = tr(ctx, "Working Hours", "کاتژمێری کارکردن", "دەمژمێرێن کاری", "ساعات العمل")
    fun workHoursExplain(ctx: Context) = tr(ctx, "Edits made outside these hours are marked After Hours.", "ئەو گۆڕانکارییانەی لە دەرەوەی ئەم کاتانە دەکرێن، وەک دەرەوەی کات نیشان دەکرێن.", "ئەو گوهارتنێن ل دەرڤەی ڤان دەمان دهێنە کرن، وەک دەرڤەی دەم دهێنە نیشانکرن.", "التعديلات خارج هذه الساعات تُعلَّم كخارج الدوام.")
    fun startTime(ctx: Context) = tr(ctx, "Start Time", "کاتی دەستپێک", "دەمێ دەستپێکێ", "وقت البدء")
    fun endTime(ctx: Context) = tr(ctx, "End Time", "کاتی کۆتایی", "دەمێ دوماهیێ", "وقت الانتهاء")
    fun quickPresets(ctx: Context) = tr(ctx, "Quick presets (tap to use, hold to delete):", "دانراوە خێراکان (دەست لێدان بۆ بەکارهێنان، ڕاگرتن بۆ سڕینەوە):", "ئامادەکرییێن بلەز (دەست لێدان بو بکارئینانێ، ڕاگرتن بو ژێبرنێ):", "إعدادات سريعة (اضغط للاستخدام، اضغط مطولًا للحذف):")
    fun startEndSame(ctx: Context) = tr(ctx, "Start and end times cannot be the same", "کاتی دەستپێک و کۆتایی نابێت وەک یەک بن", "دەمێ دەستپێکێ و دوماهیێ نابیت وەک ئێک بن", "لا يمكن أن يتطابق وقت البدء والانتهاء")
    fun savedPreset(ctx: Context, lbl: String) = tr(ctx, "Saved $lbl", "$lbl پاشەکەوت کرا", "$lbl هاتە پاشکەفتکرن", "تم حفظ $lbl")
    fun workHoursSet(ctx: Context, lbl: String) = tr(ctx, "Working hours: $lbl", "کاتژمێری کارکردن: $lbl", "دەمژمێرێن کاری: $lbl", "ساعات العمل: $lbl")
    fun keepOnePreset(ctx: Context) = tr(ctx, "Keep at least 1 preset", "لانیکەم یەک دانراو بهێڵەرەوە", "کێمترین ئێک ئامادەکری بهێلە", "أبقِ إعدادًا واحدًا على الأقل")
    fun removedPreset(ctx: Context, lbl: String) = tr(ctx, "Removed $lbl", "$lbl لابرا", "$lbl هاتە ژێبرن", "تمت إزالة $lbl")
    fun resetPresets(ctx: Context) = tr(ctx, "Reset Presets", "گەڕاندنەوەی دانراوەکان", "زڤڕاندنا ئامادەکرییان", "استعادة الإعدادات")
    fun presetsRestored(ctx: Context) = tr(ctx, "Default presets restored", "دانراوە بنەڕەتییەکان گەڕێندرانەوە", "ئامادەکرییێن بنەڕەت هاتنە زڤڕاندن", "تمت استعادة الإعدادات الافتراضية")

    // Filter sheet (teams)
    fun assignedTeam(ctx: Context) = tr(ctx, "Assigned Team", "تیمی دیاریکراو", "تیمێ دیارکری", "الفريق المكلّف")
    fun assignedTeamSub(ctx: Context) = tr(ctx, "Show only one team's pins on the map", "تەنها نیشانەکانی یەک تیم لەسەر نەخشە پیشان بدە", "تەنێ نیشانێن ئێک تیمێ ل سەر نەخشەی نیشان بدە", "إظهار نقاط فريق واحد فقط على الخريطة")
    fun unassignedCount(ctx: Context, n: Int) = tr(ctx, "Unassigned ($n)", "بێ تیم ($n)", "بێ تیم ($n)", "غير مكلّف ($n)")

    // Folders page
    fun noFoldersYet(ctx: Context) = tr(ctx, "No folders yet", "هێشتا هیچ فۆڵدەرێک نییە", "هێشتا چ فۆڵدەر نینن", "لا توجد مجلدات بعد")
    fun noFoldersHelp(ctx: Context) = tr(ctx, "Import a KML / KMZ or a sheet from your phone, or join a team folder with its 6-character share code.", "فایلێکی KML / KMZ یان شیتێک لە مۆبایلەکەتەوە هاوردە بکە، یان بە کۆدی ٦ پیتی بچۆ ناو فۆڵدەری تیم.", "فایلەکێ KML / KMZ یان شیتەکێ ژ مۆبایلا خۆ بینە، یان ب کۆدێ ٦ پیتی بچە د فۆڵدەرێ تیمێ دا.", "استورد ملف KML / KMZ أو جدولًا من هاتفك، أو انضم إلى مجلد فريق برمز من 6 أحرف.")
    fun importKmlKmz(ctx: Context) = tr(ctx, "Import KML/KMZ", "هاوردەکردنی KML/KMZ", "ئینانا KML/KMZ", "استيراد KML/KMZ")
    fun joinByCode(ctx: Context) = tr(ctx, "Join by Code", "بەشداری بە کۆد", "بەشداری ب کۆد", "الانضمام برمز")
    fun starred(ctx: Context) = tr(ctx, "Starred", "ئەستێرەدار", "ستێرکدار", "المميزة")
    fun matchesAcrossFolders(ctx: Context, n: Int) = tr(ctx, "$n match${if (n == 1) "" else "es"} across all folders", "$n ئەنجام لە هەموو فۆڵدەرەکاندا", "$n ئەنجام د هەمی فۆڵدەران دا", "$n نتيجة في كل المجلدات")
    fun noPinsMatched(ctx: Context, q: String) = tr(ctx, "No pins matched \"$q\".", "هیچ نیشانەیەک لەگەڵ \"$q\" نەگونجا.", "چ نیشان دگەل \"$q\" نەگونجان.", "لا توجد نقاط تطابق \"$q\".")
    fun combineSelected(ctx: Context) = tr(ctx, "Combine Selected", "تێکەڵکردنی هەڵبژێردراوەکان", "تێکەلکرنا هەلبژارتییان", "دمج المحدد")
    fun deleteSelected(ctx: Context) = tr(ctx, "Delete Selected", "سڕینەوەی هەڵبژێردراوەکان", "ژێبرنا هەلبژارتییان", "حذف المحدد")
    fun combineCount(ctx: Context, n: Int) = tr(ctx, "Combine ($n)", "تێکەڵکردن ($n)", "تێکەلکرن ($n)", "دمج ($n)")
    // Folder "Filter on map" (one folder, column values combined with OR)
    fun filterOnMap(ctx: Context) = tr(ctx, "Filter on map", "فلتەر لەسەر نەخشە", "فلتەر ل سەر نەخشێ", "تصفية على الخريطة")
    fun filterOnMapActive(ctx: Context, col: String, n: Int) = tr(ctx, "Filter on map: $col ($n)", "فلتەر لەسەر نەخشە: $col ($n)", "فلتەر ل سەر نەخشێ: $col ($n)", "تصفية على الخريطة: $col ($n)")
    fun chooseFilterColumn(ctx: Context) = tr(ctx, "Choose a column", "ستوونێک هەڵبژێرە", "ستوینەکێ هەلبژێرە", "اختر عموداً")
    fun chooseFilterValues(ctx: Context, col: String) = tr(ctx, "Show pins where $col is any of", "ئەو نیشانانە پیشان بدە کە $col یەکێکە لەمانە", "وان نیشانان نیشان بدە یێن $col ئێک ژ ڤانە", "اعرض النقاط التي يكون فيها $col أياً من")
    fun showOnMapBtn(ctx: Context) = tr(ctx, "Show on map", "پیشاندان لەسەر نەخشە", "نیشاندان ل سەر نەخشێ", "عرض على الخريطة")
    fun clearFilterBtn(ctx: Context) = tr(ctx, "Clear filter", "لابردنی فلتەر", "لابرنا فلتەری", "مسح التصفية")
    fun noColumnsToFilter(ctx: Context) = tr(ctx, "This folder has no columns to filter", "ئەم فۆڵدەرە هیچ ستوونێکی نییە بۆ فلتەرکردن", "ئەڤ فۆلدەرە چ ستوین نینن بو فلتەرکرنێ", "لا توجد أعمدة للتصفية في هذا المجلد")
    fun tickAtLeastOneValue(ctx: Context) = tr(ctx, "Tick at least one value", "لانیکەم یەک بەها دیاری بکە", "لانیکێم ئێک بها دیار بکە", "اختر قيمة واحدة على الأقل")
    fun folderFilterShowing(ctx: Context, n: Int) = tr(ctx, "Showing $n matching pins", "$n نیشانەی گونجاو پیشان دەدرێن", "$n نیشانێن گونجای دهێنە نیشاندان", "عرض $n نقطة مطابقة")
    fun folderFilterCleared(ctx: Context) = tr(ctx, "Folder filter cleared", "فلتەری فۆڵدەر لابرا", "فلتەرێ فۆلدەری هاتە لابرن", "تم مسح تصفية المجلد")
    fun folderFilterClearedToShowPin(ctx: Context) = tr(ctx, "Cleared folder filter to show pin", "فلتەری فۆڵدەر لابرا بۆ پیشاندانی نیشانە", "فلتەرێ فۆلدەری هاتە لابرن بو نیشاندانا نیشانێ", "تم مسح تصفية المجلد لعرض النقطة")
    fun shareKmlCount(ctx: Context, n: Int) = tr(ctx, "Share KML ($n)", "هاوبەشکردنی KML ($n)", "هەڤپشککرنا KML ($n)", "مشاركة KML ($n)")
    fun shareFoldersKmlTitle(ctx: Context) = tr(ctx, "Share folder KML", "هاوبەشکردنی KMLی فۆڵدەرەکان", "هەڤپشککرنا KML یێن فۆلدەران", "مشاركة KML للمجلدات")
    fun deleteCount(ctx: Context, n: Int) = tr(ctx, "Delete ($n)", "سڕینەوە ($n)", "ژێبرن ($n)", "حذف ($n)")
    fun selectTwoFolders(ctx: Context) = tr(ctx, "Select at least 2 folders to combine", "لانیکەم ٢ فۆڵدەر هەڵبژێرە بۆ تێکەڵکردن", "کێمترین ٢ فۆڵدەران هەلبژێرە بو تێکەلکرنێ", "حدد مجلدين على الأقل للدمج")
    fun supervisorToolsLabel(ctx: Context) = tr(ctx, "SUPERVISOR TOOLS", "ئامرازەکانی سەرپەرشتیار", "ئامیرێن سەرپەرشتیاری", "أدوات المشرف")
    fun exportLabel(ctx: Context) = tr(ctx, "EXPORT", "هەناردە", "هنارتن", "تصدير")
    fun folderLabel(ctx: Context) = tr(ctx, "FOLDER", "فۆڵدەر", "فۆڵدەر", "المجلد")

    // Daily report
    fun allFolderPins(ctx: Context, n: Int) = tr(ctx, "All Folder Pins ($n)", "هەموو نیشانەکانی فۆڵدەر ($n)", "هەمی نیشانێن فۆڵدەری ($n)", "كل نقاط المجلد ($n)")
    fun mapFiltered(ctx: Context, n: Int) = tr(ctx, "Map Filtered ($n)", "فلتەری نەخشە ($n)", "فلتەرێ نەخشەی ($n)", "حسب تصفية الخريطة ($n)")
    fun generatingReport(ctx: Context) = tr(ctx, "Building the report...", "ڕاپۆرت ئامادە دەکرێت...", "ڕاپۆرت دهێتە ئامادەکرن...", "جارٍ إعداد التقرير...")
    fun scopeFiltered(ctx: Context, shown: Int, total: Int) = tr(ctx, "Only the pins your map filters show ($shown of $total).", "تەنها ئەو نیشانانەی فلتەری نەخشە پیشانیان دەدات ($shown لە $total).", "تەنێ ئەو نیشانێن فلتەرێ نەخشەی نیشان ددەت ($shown ژ $total).", "النقاط التي تظهرها تصفية الخريطة فقط ($shown من $total).")
    fun scopeFull(ctx: Context, total: Int, hidden: Int) = tr(ctx, "All $total pins of the folder (your map filters hide $hidden).", "هەموو $total نیشانەی فۆڵدەر (فلتەری نەخشە $hidden دەشارێتەوە).", "هەمی $total نیشانێن فۆڵدەری (فلتەرێ نەخشەی $hidden ڤەدشێریت).", "كل نقاط المجلد $total (تصفية الخريطة تخفي $hidden).")
    fun filteredWord(ctx: Context) = tr(ctx, "Filtered", "فلتەرکراو", "فلتەرکری", "مصفّى")
    fun shareDailyReport(ctx: Context) = tr(ctx, "Share Daily Report", "هاوبەشکردنی ڕاپۆرتی ڕۆژانە", "پشکدارکرنا ڕاپۆرتا ڕۆژانە", "مشاركة التقرير اليومي")

    /** The daily report's words in the app language (the order is the Rust report's). */
    fun reportText(ctx: Context): ReportText = when (DevicePrefs.getAppLanguage(ctx)) {
        AppLanguage.ENGLISH -> ReportText.ENGLISH
        AppLanguage.KURDISH_SORANI -> ReportText(
            reportWords = listOf(
                "ڕاپۆرتی ڕۆژانەی مەیدانی", "هیچ نیشانەیەک لەم بەشەدا نییە.", "پوختە", "کۆی نیشانەکان",
                "{n} دووبارە لابرا", "{n} دووبارە لابران", "ڕێژەی سەردانکراو", "تەواوبوو / چارەسەرکراو",
                "تەواوبوو", "کێشە", "چاوەڕوان", "{u} دەستی لێنەدراو، {t} دەستی لێدراو",
                "وردەکاری تەواوبوو", "وردەکاری کێشەکان", "چالاکی هەر تیمێک", "{n} کارکراو",
                "تێبینییەکانی مەیدان / دووبارە کار", "+{n} تێبینی تر", "+{n} تێبینی تر", "تەواوکراو",
                "کێشەی تر", "دووبارە کار ({s})", "دوای تەواوبوون گەڕێندرایەوە"
            ),
            local = "ناوخۆیی",
            liveCloud = "هەوری ڕاستەوخۆ",
            failed = "ڕاپۆرتەکە دروست نەکرا. دووبارە هەوڵ بدەرەوە.",
            outsideHours = { window, n -> "• ⏰ دەرەوەی کاتی کار ($window): *$n* گۆڕانکاری" }
        )
        AppLanguage.KURDISH_BADINI -> ReportText(
            reportWords = listOf(
                "ڕاپۆرتا ڕۆژانە یا مەیدانی", "چ نیشان د ڤی بەشی دا نینن.", "کورتی", "هەمی نیشان",
                "{n} دووبارە هاتە لابرن", "{n} دووبارە هاتنە لابرن", "ڕێژا سەرەدانکری", "ب دوماهیک هات / چارەسەرکری",
                "ب دوماهیک هات", "ئاریشە", "چاڤەڕێ", "{u} دەست لێ نەدای، {t} دەست لێ دای",
                "هویرکاریێن ب دوماهیک هاتی", "هویرکاریێن ئاریشان", "چالاکیا هەر تیمەکێ", "{n} کار لێ هاتیە کرن",
                "تێبینیێن مەیدانی / دووبارە کار", "+{n} تێبینیێن دی", "+{n} تێبینیێن دی", "ب دوماهیک هاتی",
                "ئاریشێن دی", "دووبارە کار ({s})", "پشتی ب دوماهیک هاتنێ هاتە زڤڕاندن"
            ),
            local = "ناڤخۆیی",
            liveCloud = "عەورێ ڕاستەوخۆ",
            failed = "ڕاپۆرت نەهاتە دروستکرن. دووبارە هەولبدە.",
            outsideHours = { window, n -> "• ⏰ دەرڤەی دەمێ کاری ($window): *$n* گوهارتن" }
        )
        AppLanguage.ARABIC -> ReportText(
            reportWords = listOf(
                "التقرير الميداني اليومي", "لا توجد نقاط في هذا النطاق.", "الملخص", "إجمالي النقاط",
                "تم تخطي {n} مكرر", "تم تخطي {n} مكررات", "نسبة الزيارة", "مكتمل / محلول",
                "مكتمل", "مشكلة", "قيد الانتظار", "{u} لم تُلمس، {t} تم العمل عليها",
                "تفاصيل المكتمل", "تفاصيل المشاكل", "نشاط كل فريق", "{n} تم العمل عليها",
                "ملاحظات ميدانية / إعادة عمل", "+{n} ملاحظة أخرى", "+{n} ملاحظات أخرى", "مكتمل",
                "مشكلة أخرى", "إعادة عمل ({s})", "أعيدت بعد الإكمال"
            ),
            local = "محلي",
            liveCloud = "سحابي مباشر",
            failed = "تعذّر إعداد التقرير. حاول مرة أخرى.",
            outsideHours = { window, n -> "• ⏰ خارج ساعات العمل ($window): *$n* تعديل" }
        )
    }

    // Sheet import
    fun selectSheetsTitle(ctx: Context, n: Int) = tr(ctx, "Select Sheets ($n)", "هەڵبژاردنی شیتەکان ($n)", "هەلبژارتنا شیتان ($n)", "اختيار الأوراق ($n)")
    fun importSheetsTitle(ctx: Context, n: Int) = tr(ctx, "Import $n Sheets", "هاوردەکردنی $n شیت", "ئینانا $n شیتان", "استيراد $n أوراق")
    fun folderFileName(ctx: Context) = tr(ctx, "FOLDER / FILE NAME", "ناوی فۆڵدەر / فایل", "ناڤێ فۆڵدەری / فایلی", "اسم المجلد / الملف")
    fun folderNamesPerSheet(ctx: Context) = tr(ctx, "FOLDER NAMES (ONE PER SHEET)", "ناوی فۆڵدەرەکان (یەک بۆ هەر شیتێک)", "ناڤێن فۆڵدەران (ئێک بو هەر شیتەکێ)", "أسماء المجلدات (واحد لكل ورقة)")
    fun loadingSheet(ctx: Context, label: String) = tr(ctx, "Loading $label...", "$label بار دەکرێت...", "$label دهێتە بارکرن...", "جارٍ تحميل $label...")
    fun sheetNoRows(ctx: Context) = tr(ctx, "The sheet has no rows", "شیتەکە هیچ ڕیزێکی تێدا نییە", "چ ڕیز د شیتێ دا نینن", "لا توجد صفوف في الورقة")
    fun someSheetsEmpty(ctx: Context, n: Int) = tr(ctx, if (n == 1) "1 sheet had no rows and was left out" else "$n sheets had no rows and were left out", "$n شیت بەتاڵ بوون و لابران", "$n شیت ڤالا بوون و هاتنە لابرن", "تم تجاهل $n ورقة فارغة")
    // Sheet import wizard (column mapping, preview, filter, teams)
    fun importedSheet(ctx: Context) = tr(ctx, "Imported Sheet", "شیتی هاوردەکراو", "شیتێ هاتیە ئینان", "ورقة مستوردة")
    fun readingSheet(ctx: Context) = tr(ctx, "Reading spreadsheet...", "شیتەکە دەخوێندرێتەوە...", "شیت دهێتە خواندن...", "جارٍ قراءة الجدول...")
    fun couldNotReadFile(ctx: Context) = tr(ctx, "Could not read selected file", "نەتوانرا فایلەکە بخوێندرێتەوە", "فایل نەهاتە خواندن", "تعذّرت قراءة الملف")
    fun noReadableSheets(ctx: Context) = tr(ctx, "No readable sheets found in file", "هیچ شیتێکی خوێندراو لە فایلەکەدا نییە", "چ شیتێن دهێنە خواندن د فایلی دا نینن", "لا توجد أوراق قابلة للقراءة في الملف")
    fun importOneSheetTitle(ctx: Context, name: String) = tr(ctx, "Import Sheet • $name", "هاوردەکردنی شیت • $name", "ئینانا شیتی • $name", "استيراد ورقة • $name")
    fun previewFirstPin(ctx: Context) = tr(ctx, "PREVIEW • PIN #1", "پێشبینین • نیشانەی \u200E#1\u200E", "پێشدیتن • نیشانا \u200E#1\u200E", "معاينة • النقطة \u200E#1\u200E")
    fun noneWord(ctx: Context) = tr(ctx, "None", "هیچ", "نینە", "لا شيء")
    fun combinedColumnValue(ctx: Context, col: String) = tr(ctx, "Combined: $col", "تێکەڵ: $col", "تێکەل: $col", "مدمج: $col")
    fun latLngColumnsValue(ctx: Context, lat: String, lng: String) = tr(ctx, "Lat: $lat • Lng: $lng", "پانی: $lat • درێژی: $lng", "پانی: $lat • درێژی: $lng", "العرض: $lat • الطول: $lng")
    fun autoPinNumber(ctx: Context) = tr(ctx, "Auto (Pin #)", "خۆکار (ژمارەی نیشانە)", "خۆکار (ژمارا نیشانێ)", "تلقائي (رقم النقطة)")
    fun allRowsTapToFilter(ctx: Context) = tr(ctx, "All rows (tap to filter)", "هەموو ڕیزەکان (دەست لێبدە بۆ فلتەر)", "هەمی ڕیز (دەست لێ بدە بو فلتەری)", "كل الصفوف (اضغط للتصفية)")
    fun valuesCount(ctx: Context, n: Int) = tr(ctx, if (n == 1) "1 value" else "$n values", "$n بەها", "$n بها", "$n قيمة")
    fun groupTeamStatusValue(ctx: Context, g: String, t: String, st: String) = tr(ctx,
        "Group: $g • Team: $t • Status: $st", "گرووپ: $g • تیم: $t • دۆخ: $st", "گرووپ: $g • تیم: $t • ڕەوش: $st", "المجموعة: $g • الفريق: $t • الحالة: $st")
    fun dispatchOffValue(ctx: Context) = tr(ctx, "Off (tap to split & assign teams)", "کوژاوە (دەست لێبدە بۆ دابەشکردن بەسەر تیمەکاندا)", "ڤەمرای (دەست لێ بدە بو دابەشکرنێ ل سەر تیمان)", "متوقف (اضغط للتقسيم على الفرق)")
    fun teamsCountShort(ctx: Context, n: Int) = tr(ctx, "$n teams", "$n تیم", "$n تیم", "$n فرق")
    fun separateFolders(ctx: Context) = tr(ctx, "separate folders", "فۆڵدەری جیا", "فۆڵدەرێن جودا", "مجلدات منفصلة")
    fun folderValue(ctx: Context, v: String) = tr(ctx, "Folder: $v", "فۆڵدەر: $v", "فۆڵدەر: $v", "المجلد: $v")
    fun teamValue(ctx: Context, v: String) = tr(ctx, "Team: $v", "تیم: $v", "تیم: $v", "الفريق: $v")
    fun validCount(ctx: Context, n: Int) = tr(ctx, "$n valid", "$n دروست", "$n دروست", "$n صالحة")
    fun rowsMatched(ctx: Context, m: Int, total: Int) = tr(ctx, "$m/$total rows", "$m/$total ڕیز", "$m/$total ڕیز", "$m/$total صف")
    fun skippedCount(ctx: Context, n: Int) = tr(ctx, "$n skipped", "$n لابرا", "$n هاتنە لابرن", "تم تخطي $n")
    fun noValidCoords(ctx: Context) = tr(ctx, "No valid coordinates matched yet", "هێشتا هیچ کۆردینەیتێکی دروست نەدۆزرایەوە", "هێشتا چ کۆردینەیتێن دروست نەهاتنە دیتن", "لم يتم العثور على إحداثيات صالحة بعد")
    fun checkLatLngColumns(ctx: Context) = tr(ctx, "Check Latitude / Longitude columns below.", "ستوونەکانی پانی / درێژی لە خوارەوە بپشکنە.", "ستوونێن پانی / درێژی ل خوارێ تاقی بکە.", "تحقق من أعمدة خط العرض / خط الطول أدناه.")
    fun columnMappingTitle(ctx: Context) = tr(ctx, "COLUMN MAPPING", "ڕێکخستنی ستوونەکان", "ڕێکخستنا ستوونان", "ربط الأعمدة")
    fun loadPreset(ctx: Context) = tr(ctx, "Load Preset", "بارکردنی دانراو", "بارکرنا ئامادەکری", "تحميل إعداد")
    fun noSavedPresets(ctx: Context) = tr(ctx, "No saved presets yet", "هێشتا هیچ دانراوێک پاشەکەوت نەکراوە", "هێشتا چ ئامادەکری نەهاتینە پاشکەفتکرن", "لا توجد إعدادات محفوظة بعد")
    fun loadColumnPreset(ctx: Context) = tr(ctx, "Load Column Preset", "بارکردنی دانراوی ستوونەکان", "بارکرنا ئامادەکرییا ستوونان", "تحميل إعداد الأعمدة")
    fun loadedPreset(ctx: Context, name: String) = tr(ctx, "Loaded preset \"$name\"", "دانراوی \"$name\" بارکرا", "ئامادەکرییا \"$name\" هاتە بارکرن", "تم تحميل الإعداد \"$name\"")
    fun savePreset(ctx: Context) = tr(ctx, "Save Preset", "پاشەکەوتکردنی دانراو", "پاشکەفتکرنا ئامادەکری", "حفظ الإعداد")
    fun presetNameHint(ctx: Context) = tr(ctx, "Preset name (e.g. BIM Feeder)", "ناوی دانراو (بۆ نموونە BIM Feeder)", "ناڤێ ئامادەکری (بو نموونە BIM Feeder)", "اسم الإعداد (مثال: BIM Feeder)")
    fun saveColumnPreset(ctx: Context) = tr(ctx, "Save Column Preset", "پاشەکەوتکردنی دانراوی ستوونەکان", "پاشکەفتکرنا ئامادەکرییا ستوونان", "حفظ إعداد الأعمدة")
    fun savedColumnPreset(ctx: Context, name: String) = tr(ctx, "Saved preset \"$name\"", "دانراوی \"$name\" پاشەکەوت کرا", "ئامادەکرییا \"$name\" هاتە پاشکەفتکرن", "تم حفظ الإعداد \"$name\"")
    fun coordinatesMappingRow(ctx: Context) = tr(ctx, "Coordinates (Auto-fixes swapped Lat/Lng & UTM 38N)", "کۆردینەیت (پانی/درێژیی ئاڵوگۆڕکراو و UTM 38N خۆکار چاک دەکات)", "کۆردینەیت (پانی/درێژیا گوهۆڕی و UTM 38N ب خۆ چاک دکەت)", "الإحداثيات (تصحيح تلقائي لتبديل العرض/الطول و UTM 38N)")
    fun pickLatColumn(ctx: Context) = tr(ctx, "Pick Latitude Column", "هەڵبژاردنی ستوونی پانی", "هەلبژارتنا ستوونا پانیێ", "اختيار عمود خط العرض")
    fun pickLngColumn(ctx: Context) = tr(ctx, "Pick Longitude Column", "هەڵبژاردنی ستوونی درێژی", "هەلبژارتنا ستوونا درێژیێ", "اختيار عمود خط الطول")
    fun useCombinedColumn(ctx: Context) = tr(ctx, "Use Combined Lat/Lng Column (e.g. Kobo _geolocation)", "بەکارهێنانی ستوونی تێکەڵی پانی/درێژی (بۆ نموونە Kobo _geolocation)", "بکارئینانا ستوونا تێکەلا پانی/درێژی (بو نموونە Kobo _geolocation)", "استخدام عمود مدمج للعرض/الطول (مثل Kobo _geolocation)")
    fun coordinateColumns(ctx: Context) = tr(ctx, "Coordinate Columns", "ستوونەکانی کۆردینەیت", "ستوونێن کۆردینەیتان", "أعمدة الإحداثيات")
    fun latColumnTitle(ctx: Context) = tr(ctx, "Latitude / Northing Column", "ستوونی پانی / Northing", "ستوونا پانیێ / Northing", "عمود خط العرض / Northing")
    fun lngColumnTitle(ctx: Context) = tr(ctx, "Longitude / Easting Column", "ستوونی درێژی / Easting", "ستوونا درێژیێ / Easting", "عمود خط الطول / Easting")
    fun combinedColumnTitle(ctx: Context) = tr(ctx, "Combined Lat,Lng Column", "ستوونی تێکەڵی پانی،درێژی", "ستوونا تێکەلا پانی،درێژی", "عمود العرض،الطول المدمج")
    fun pinNameColumnsRow(ctx: Context) = tr(ctx, "Pin Name Columns (multi-select)", "ستوونەکانی ناوی نیشانە (چەند دانەیەک)", "ستوونێن ناڤێ نیشانێ (پتر ژ ئێکێ)", "أعمدة اسم النقطة (تحديد متعدد)")
    fun selectPinNameColumns(ctx: Context) = tr(ctx, "Select Pin Name Columns", "ستوونەکانی ناوی نیشانە هەڵبژێرە", "ستوونێن ناڤێ نیشانێ هەلبژێرە", "اختر أعمدة اسم النقطة")
    fun pinDescColumnsRow(ctx: Context) = tr(ctx, "Pin Description Columns (multi-select)", "ستوونەکانی وەسفی نیشانە (چەند دانەیەک)", "ستوونێن وەسفا نیشانێ (پتر ژ ئێکێ)", "أعمدة وصف النقطة (تحديد متعدد)")
    fun selectDescColumns(ctx: Context) = tr(ctx, "Select Description Columns", "ستوونەکانی وەسف هەڵبژێرە", "ستوونێن وەسفێ هەلبژێرە", "اختر أعمدة الوصف")
    fun filterAndTeamsTitle(ctx: Context) = tr(ctx, "FILTER & TEAMS", "فلتەر و تیمەکان", "فلتەر و تیم", "التصفية والفرق")
    fun filterRowsRow(ctx: Context) = tr(ctx, "Filter Rows Before Import / Convert", "فلتەرکردنی ڕیزەکان پێش هاوردەکردن / گۆڕین", "فلتەرکرنا ڕیزان بەری ئینانێ / گوهۆڕینێ", "تصفية الصفوف قبل الاستيراد / التحويل")
    fun noFilterAllRows(ctx: Context) = tr(ctx, "No Filter (All Rows)", "بێ فلتەر (هەموو ڕیزەکان)", "بێ فلتەر (هەمی ڕیز)", "بدون تصفية (كل الصفوف)")
    fun filterByColumn(ctx: Context) = tr(ctx, "Filter By Column", "فلتەر بەپێی ستوون", "فلتەر ل دویف ستوونێ", "تصفية حسب العمود")
    fun filterOnColumn(ctx: Context, col: String) = tr(ctx, "Filter: $col", "فلتەر: $col", "فلتەر: $col", "تصفية: $col")
    fun applyFilter(ctx: Context) = tr(ctx, "Apply Filter", "جێبەجێکردنی فلتەر", "جێبەجێکرنا فلتەری", "تطبيق التصفية")
    fun keywordBtn(ctx: Context) = tr(ctx, "Keyword", "وشەی گەڕان", "پەیڤا گەڕیانێ", "كلمة مفتاحية")
    fun keywordHint(ctx: Context) = tr(ctx, "Type text to match (e.g. AKRE)", "دەقێک بنووسە بۆ گونجاندن (بۆ نموونە AKRE)", "نڤیسینەکێ بنڤیسە بو گونجاندنێ (بو نموونە AKRE)", "اكتب نصًا للمطابقة (مثل AKRE)")
    fun keywordFilterTitle(ctx: Context, col: String) = tr(ctx, "Keyword Filter • $col", "فلتەری وشە • $col", "فلتەرێ پەیڤێ • $col", "تصفية بالكلمة • $col")
    fun applyBtn(ctx: Context) = tr(ctx, "Apply", "جێبەجێکردن", "جێبەجێکرن", "تطبيق")
    fun subfolderTeamStatusRow(ctx: Context) = tr(ctx, "Subfolder Group, Team & Status", "گرووپی ژێرفۆڵدەر، تیم و دۆخ", "گرووپا ژێرفۆڵدەری، تیم و ڕەوش", "مجموعة المجلد الفرعي والفريق والحالة")
    fun splitIntoFoldersOpt(ctx: Context, col: String) = tr(ctx, "Split Into Separate Folders ($col)", "دابەشکردن بۆ فۆڵدەری جیا ($col)", "دابەشکرن بو فۆڵدەرێن جودا ($col)", "التقسيم إلى مجلدات منفصلة ($col)")
    fun assignedTeamColumnOpt(ctx: Context, col: String) = tr(ctx, "Assigned Team Column ($col)", "ستوونی تیمی دیاریکراو ($col)", "ستوونا تیمێ دیارکری ($col)", "عمود الفريق المعيّن ($col)")
    fun statusColumnOpt(ctx: Context, col: String) = tr(ctx, "Status Column ($col)", "ستوونی دۆخ ($col)", "ستوونا ڕەوشێ ($col)", "عمود الحالة ($col)")
    fun optionalFieldMapping(ctx: Context) = tr(ctx, "Optional Field Mapping", "ڕێکخستنی خانە ئارەزوومەندانەکان", "ڕێکخستنا خانێن ب دلێ خۆ", "ربط الحقول الاختيارية")
    fun splitFoldersBy(ctx: Context) = tr(ctx, "Split Into Separate Folders By", "دابەشکردن بۆ فۆڵدەری جیا بەپێی", "دابەشکرن بو فۆڵدەرێن جودا ل دویف", "التقسيم إلى مجلدات منفصلة حسب")
    fun assignedTeamColumnTitle(ctx: Context) = tr(ctx, "Assigned Team Column", "ستوونی تیمی دیاریکراو", "ستوونا تیمێ دیارکری", "عمود الفريق المعيّن")
    fun statusColumnTitle(ctx: Context) = tr(ctx, "Status Column", "ستوونی دۆخ", "ستوونا ڕەوشێ", "عمود الحالة")
    fun dispatchTitle(ctx: Context) = tr(ctx, "Dispatch / Split Into Teams", "ناردن / دابەشکردن بەسەر تیمەکاندا", "هنارتن / دابەشکرن ل سەر تیمان", "التوزيع / التقسيم على الفرق")
    fun teamNamesHint(ctx: Context) = tr(ctx, "e.g. Ali, Barzan, Team 3", "بۆ نموونە Ali, Barzan, Team 3", "بو نموونە Ali, Barzan, Team 3", "مثال: Ali, Barzan, Team 3")
    fun folderPerTeam(ctx: Context) = tr(ctx, "Create separate folder per team", "فۆڵدەرێکی جیا بۆ هەر تیمێک دروست بکە", "فۆڵدەرەکێ جودا بو هەر تیمەکێ دروست بکە", "إنشاء مجلد منفصل لكل فريق")
    fun enterTeamName(ctx: Context) = tr(ctx, "Enter at least one team name", "لانیکەم ناوی یەک تیم بنووسە", "کێمترین ناڤێ ئێک تیمێ بنڤیسە", "أدخل اسم فريق واحد على الأقل")
    fun offBtn(ctx: Context) = tr(ctx, "Off", "کوژاندنەوە", "ڤەمراندن", "إيقاف")
    fun skipDuplicatePins(ctx: Context) = tr(ctx, "Skip duplicate pins", "نیشانە دووبارەکان لاببە", "نیشانێن دووبارە لابە", "تخطي النقاط المكررة")
    fun sameCoordsWithin2m(ctx: Context) = tr(ctx, "Same coords within ~2m", "هەمان کۆردینەیت (~2m)", "هەمان کۆردینەیت (~2m)", "نفس الإحداثيات (~2m)")
    fun otherGroupName(ctx: Context, base: String) = tr(ctx, "$base (Other)", "$base (هی تر)", "$base (یێن دی)", "$base (أخرى)")
    fun exportDotKmlBtn(ctx: Context) = tr(ctx, "Export .KML", "هەناردەکردنی \u200E.KML\u200E", "هنارتنا \u200E.KML\u200E", "تصدير \u200E.KML\u200E")
    fun noValidPinsExport(ctx: Context) = tr(ctx, "No valid pins to export", "هیچ نیشانەیەکی دروست نییە بۆ هەناردە", "چ نیشانێن دروست نینن بو هنارتنێ", "لا توجد نقاط صالحة للتصدير")
    fun splittingPins(ctx: Context, total: Int, teams: Int) = tr(ctx, "Splitting $total pins across $teams team(s)...", "دابەشکردنی $total نیشانە بەسەر $teams تیمدا...", "دابەشکرنا $total نیشانان ل سەر $teams تیمان...", "جارٍ تقسيم $total نقطة على $teams فرق...")
    fun couldNotBuildKmlFiles(ctx: Context) = tr(ctx, "Could not build the KML files", "نەتوانرا فایلەکانی KML دروست بکرێن", "فایلێن KML نەهاتنە دروستکرن", "تعذّر إنشاء ملفات KML")
    fun couldNotBuildKml(ctx: Context) = tr(ctx, "Could not build the KML file", "نەتوانرا فایلی KML دروست بکرێت", "فایلێ KML نەهاتە دروستکرن", "تعذّر إنشاء ملف KML")
    fun importToAppBtn(ctx: Context) = tr(ctx, "Import to App", "هاوردەکردن بۆ ئەپ", "ئینان بو ئەپی", "استيراد إلى التطبيق")
    fun noValidPinsImport(ctx: Context) = tr(ctx, "No valid pins to import", "هیچ نیشانەیەکی دروست نییە بۆ هاوردەکردن", "چ نیشانێن دروست نینن بو ئینانێ", "لا توجد نقاط صالحة للاستيراد")
    fun dispatchingPins(ctx: Context, total: Int, teams: Int) = tr(ctx, "Dispatching $total pins across $teams team(s)...", "ناردنی $total نیشانە بۆ $teams تیم...", "هنارتنا $total نیشانان بو $teams تیمان...", "جارٍ توزيع $total نقطة على $teams فرق...")
    fun dispatchedPins(ctx: Context, total: Int, summary: String) = tr(ctx, "Dispatched $total pins: $summary", "$total نیشانە نێردران: $summary", "$total نیشان هاتنە هنارتن: $summary", "تم توزيع $total نقطة: $summary")
    fun dispatchShareText(ctx: Context, scope: String, pins: Int, lines: String) = tr(ctx,
        "$scope dispatch ($pins pins):\n$lines", "ناردنی $scope ($pins نیشانە):\n$lines", "هنارتنا $scope ($pins نیشان):\n$lines", "توزيع $scope ($pins نقطة):\n$lines")
    fun shareTeamKml(ctx: Context) = tr(ctx, "Share Team KML", "هاوبەشکردنی KMLی تیمەکان", "پشکدارکرنا KML یێن تیمان", "مشاركة ملفات KML للفرق")
    fun shareConvertedKml(ctx: Context) = tr(ctx, "Share Converted KML", "هاوبەشکردنی KMLی گۆڕدراو", "پشکدارکرنا KML یا گوهۆڕی", "مشاركة KML المحوّل")
    fun noAppToShare(ctx: Context) = tr(ctx, "No app available to share", "هیچ ئەپێک نییە بۆ هاوبەشکردن", "چ ئەپ نینن بو پشکدارکرنێ", "لا يوجد تطبيق للمشاركة")
    fun buildingKmlFor(ctx: Context, n: Int) = tr(ctx, "Building KML for $n pins...", "دروستکردنی KML بۆ $n نیشانە...", "دروستکرنا KML بو $n نیشانان...", "جارٍ إنشاء KML لـ $n نقطة...")

    // Cloud Upload Password Gate
    fun cloudUploadPasswordHint(ctx: Context) = tr(ctx, "Enter cloud upload password", "وشەی نهێنی بارکردن بۆ هەور بنووسە", "پەیڤا نهێنی یا بارکرنێ بو عەوران بنڤیسە", "أدخل كلمة مرور الرفع إلى السحابة")
    fun cloudUploadPasswordRequired(ctx: Context) = tr(ctx, "Password is required", "وشەی نهێنی پێویستە", "پەیڤا نهێنی پێدڤییە", "كلمة المرور مطلوبة")
    fun cloudUploadPasswordWrong(ctx: Context) = tr(ctx, "Incorrect password", "وشەی نهێنی هەڵەیە", "پەیڤا نهێنی خەلەتە", "كلمة المرور غير صحيحة")

    // Background Live Location & Battery Exemption
    fun bgLiveLocationTitle(ctx: Context) = tr(ctx,
        "Keep Live Location Running",
        "هێشتنەوەی شوێنی ڕاستەوخۆ بە کارایی",
        "هێلانا جهێ ڕاستەوخۆ ب کارایی",
        "إبقاء الموقع المباشر قيد التشغيل"
    )
    fun bgLiveLocationBodyBoth(ctx: Context) = tr(ctx,
        "To keep sharing your live location when the screen is off or the app is in the background, allow \"All the time\" location access and disable battery optimization for TerraSync.",
        "بۆ ئەوەی هاوبەشکردنی شوێنی ڕاستەوخۆت بەردەوام بێت کاتێک شاشە کوژاوەتەوە یان ئەپ لە پاشبنەمایە، ڕێگە بە شوێنی \"هەموو کات\" بدە و پاراستنی باتری بۆ TerraSync ناچالاک بکە.",
        "بو وێ چەندێ پشکدارکرنا جهێ تە یێ ڕاستەوخۆ بەردەوام بیت دەمێ شاشە ڤەمرای یان ئەپ ل پاشبنەمایێ یە، ڕێکێ ب جهێ \"هەمی دەمان\" بدە و کێمکرنا باتریێ بو TerraSync بگرە.",
        "للاستمرار في مشاركة موقعك المباشر عند إطفاء الشاشة أو وجود التطبيق في الخلفية، اسمح بالوصول إلى الموقع \"طوال الوقت\" وألغِ تحسين البطارية لتطبيق TerraSync."
    )
    fun bgLiveLocationBodyBgOnly(ctx: Context) = tr(ctx,
        "To keep sharing your live location when the screen is off or the app is in the background, set location permission to \"Allow all the time\".",
        "بۆ ئەوەی هاوبەشکردنی شوێنی ڕاستەوخۆت بەردەوام بێت کاتێک شاشە کوژاوەتەوە، مۆڵەتی شوێن بخە سەر \"هەموو کات\".",
        "بو وێ چەندێ پشکدارکرنا جهێ تە یێ ڕاستەوخۆ بەردەوام بیت دەمێ شاشە ڤەمرای، مۆلەتا جهی بدانە سەر \"هەمی دەمان\".",
        "للاستمرار في مشاركة موقعك المباشر عند إطفاء الشاشة، اضبط إذن الموقع على \"السماح طوال الوقت\"."
    )
    fun bgLiveLocationBodyBatteryOnly(ctx: Context) = tr(ctx,
        "To prevent Android from pausing live location in the background, exempt TerraSync from battery optimization.",
        "بۆ ئەوەی ئەندرۆید شوێنی ڕاستەوخۆ لە پاشبنەما ڕانەگرێت، TerraSync لە سنووردارکردنی باتری ببەخشە.",
        "بو وێ چەندێ ئەندرۆید جهێ ڕاستەوخۆ ل پاشبنەمایێ نەڕاوەستینیت، TerraSync ژ سنووردارکرنا باتریێ ببەخشە.",
        "لمنع أندرويد من إيقاف الموقع المباشر في الخلفية، استثنِ TerraSync من تحسين البطارية."
    )
    fun allowOrOpenSettingsBtn(ctx: Context) = tr(ctx, "Allow", "ڕێگەپێدان", "ڕێکپێدان", "سماح")
    fun notNowBtn(ctx: Context) = tr(ctx, "Not Now", "ئێستا نا", "نوکە نە", "ليس الآن")

    // Multi-Sheet Combine Toggle
    fun combineIntoOneFolder(ctx: Context) = tr(ctx,
        "Combine into one folder",
        "تێکەڵکردن لە یەک فۆڵدەردا",
        "تێکەلکرن د ئێک فۆڵدەری دا",
        "دمج في مجلد واحد"
    )
    fun combineIntoOneFolderSub(ctx: Context) = tr(ctx,
        "Merge all selected sheets into a single folder or KML",
        "هەموو شیتە هەڵبژێردراوەکان لە یەک فۆڵدەر یان KML کۆبکەرەوە",
        "هەمی شیتێن هەلبژارتی د ئێک فۆڵدەری یان KML دا کۆم بکە",
        "دمج جميع الأوراق المحددة في مجلد واحد أو ملف KML واحد"
    )

    // Selective In-App Updater
    fun appUpdateAvailableTitle(ctx: Context) = tr(ctx,
        "Update Available",
        "نوێکردنەوە بەردەستە",
        "نویبوون بەردەستە",
        "يتوفر تحديث جديد"
    )
    fun appUpdateVersionLabel(ctx: Context, versionName: String) = tr(ctx,
        "Version $versionName",
        "وەشانی $versionName",
        "وەشان $versionName",
        "الإصدار $versionName"
    )
    fun updateNowBtn(ctx: Context) = tr(ctx, "Update", "نوێکردنەوە", "نویکرن", "تحديث")
    fun laterBtn(ctx: Context) = tr(ctx, "Later", "دواتر", "پاشی", "لاحقًا")
    fun downloadingUpdateTitle(ctx: Context) = tr(ctx,
        "Downloading Update",
        "داگرتنی نوێکردنەوە",
        "داگرتنا نویبوونێ",
        "جارٍ تنزيل التحديث"
    )
    fun downloadingUpdateProgress(ctx: Context, pct: Int, mbDone: String, mbTotal: String) = tr(ctx,
        "Downloading... $pct% ($mbDone / $mbTotal MB)",
        "دادەگیرێت... $pct% ($mbDone / $mbTotal MB)",
        "دهێتە داگرتن... $pct% ($mbDone / $mbTotal MB)",
        "جارٍ التنزيل... $pct% ($mbDone / $mbTotal MB)"
    )
    fun downloadingUpdateIndeterminate(ctx: Context, mbDone: String) = tr(ctx,
        "Downloading... $mbDone MB",
        "دادەگیرێت... $mbDone MB",
        "دهێتە داگرتن... $mbDone MB",
        "جارٍ التنزيل... $mbDone MB"
    )
    fun allowUnknownAppInstallsHint(ctx: Context) = tr(ctx,
        "Allow app installs from this source, then tap Update again",
        "ڕێگە بە دامەزراندنی ئەپ لەم سەرچاوەیە بدە، پاشان دووبارە نوێکردنەوە دابگرە",
        "ڕێکێ ب دامەزراندنا ئەپی ژ ڤێ ژێدەری بدە، پاشی دیسا ل نویکرنێ بدە",
        "اسمح بتثبيت التطبيقات من هذا المصدر، ثم اضغط تحديث مجددًا"
    )
    fun updateDownloadFailed(ctx: Context) = tr(ctx,
        "Could not download update",
        "نەتوانرا نوێکردنەوە دابگیرێت",
        "نویبوون نەهاتە داگرتن",
        "تعذّر تنزيل التحديث"
    )
    fun checkForUpdateTitle(ctx: Context) = tr(
        ctx,
        "Check for Update",
        "پشکنین بۆ نوێکردنەوە",
        "پشکنین بۆ نویبوونێ",
        "التحقق من وجود تحديثات"
    )
    fun checkForUpdateSub(ctx: Context) = tr(
        ctx,
        "Download the latest release if available",
        "داگرتنی دوایین وەشان ئەگەر بەردەست بێت",
        "داگرتنا دوماهی وەشانێ ئەگەر بەردەست بیت",
        "تنزيل أحدث إصدار إن توفر"
    )
    fun checkingForUpdates(ctx: Context) = tr(
        ctx,
        "Checking for updates...",
        "پشکنین بۆ نوێکردنەوە...",
        "پشکنین بۆ نویبوونێ...",
        "جارٍ التحقق من التحديثات..."
    )
    fun alreadyOnLatestVersion(ctx: Context) = tr(
        ctx,
        "You are already on the latest version",
        "تۆ لەسەر دوایین وەشانیت",
        "تو ل سەر دوماهی وەشانێ یی",
        "أنت تستخدم أحدث إصدار بالفعل"
    )
    fun noInternetConnection(ctx: Context) = tr(
        ctx,
        "No internet connection",
        "هێڵی ئینتەرنێت نییە",
        "ئینتەرنێت نینە",
        "لا يوجد اتصال بالإنترنت"
    )

    // Batch 6: Core dialogs, toasts, and services (4-language)
    fun folderNameHint(ctx: Context) = tr(ctx, "Folder name", "ناوی فۆڵدەر", "ناڤێ فۆلدەری", "اسم المجلد")
    fun folderNameEmpty(ctx: Context) = tr(
        ctx,
        "Folder name cannot be empty",
        "ناوی فۆڵدەر نابێت بەتاڵ بێت",
        "ناڤێ فۆلدەری نابیت ڤاڵا بیت",
        "لا يمكن أن يكون اسم المجلد فارغًا"
    )
    fun renamedTo(ctx: Context, name: String) = tr(
        ctx,
        "Renamed to \"$name\"",
        "ناوی گۆڕدرا بۆ \"$name\"",
        "ناڤ هاتە گوهارتن بو \"$name\"",
        "تمت إعادة التسمية إلى \"$name\""
    )
    fun deleteCloudFolderTitle(ctx: Context, name: String) = tr(
        ctx,
        "Delete \"$name\" from Cloud?",
        "سڕینەوەی \"$name\" لە هەور؟",
        "ژێبرنا \"$name\" ژ عەوری؟",
        "حذف \"$name\" من السحابة؟"
    )
    fun deleteCloudFolderMsg(ctx: Context, count: Int) = tr(
        ctx,
        "This removes all $count pins for the whole team.",
        "ئەمە هەموو $count نیشانە بۆ هەموو تیمەکە دەسڕێتەوە.",
        "ئەڤە هەمی $count نیشانان بو هەمی تیمی ژێدبەت.",
        "سيؤدي هذا إلى حذف جميع النقاط ($count) للفريق بالكامل."
    )
    fun deleteCloudBtn(ctx: Context) = tr(ctx, "Delete Cloud", "سڕینەوە لە هەور", "ژێبرن ژ عەوری", "حذف من السحابة")
    fun deletedFromCloud(ctx: Context, name: String) = tr(
        ctx,
        "Deleted \"$name\" from cloud",
        "\"$name\" لە هەور سڕایەوە",
        "\"$name\" ژ عەوری هاتە ژێبرن",
        "تم حذف \"$name\" من السحابة"
    )
    fun deleteLocalFolderTitle(ctx: Context, name: String) = tr(
        ctx,
        "Delete Local Folder \"$name\"?",
        "سڕینەوەی فۆڵدەری ناوخۆیی \"$name\"؟",
        "ژێبرنا فۆلدەرێ ناڤخۆیی \"$name\"؟",
        "حذف المجلد المحلي \"$name\"؟"
    )
    fun deleteLocalFolderMsg(ctx: Context, count: Int) = tr(
        ctx,
        "Removes all $count pins stored locally on this phone.",
        "هەموو $count نیشانە پاشەکەوتکراوەکانی سەر ئەم مۆبایلە دەسڕێتەوە.",
        "هەمی $count نیشانێن پاشکەفتکری لسەر ڤێ موبایلێ ژێدبەت.",
        "يحذف جميع النقاط ($count) المحفوظة محليًا على هذا الهاتف."
    )
    fun deletedLocalFolder(ctx: Context, name: String) = tr(
        ctx,
        "Deleted local folder \"$name\"",
        "فۆڵدەری ناوخۆیی \"$name\" سڕایەوە",
        "فۆلدەرێ ناڤخۆیی \"$name\" هاتە ژێبرن",
        "تم حذف المجلد المحلي \"$name\""
    )
    fun shareFolderTitle(ctx: Context) = tr(ctx, "Share Folder", "هاوبەشکردنی فۆڵدەر", "پارڤەکرنا فۆلدەری", "مشاركة المجلد")
    fun noAppAvailable(ctx: Context) = tr(
        ctx,
        "No app available to handle this action",
        "هیچ ئەپێک نییە بۆ جێبەجێکردنی ئەم کارە",
        "چو ئەپ نینن بو جێبەجێکرنا ڤی کاری",
        "لا يوجد تطبيق متاح لتنفيذ هذا الإجراء"
    )
    fun joinSharedFolderTitle(ctx: Context) = tr(ctx, "Join Shared Folder", "بەشداربوون لە فۆڵدەری هاوبەش", "پشکداربوون د فۆلدەرێ هەڤپشک دا", "الانضمام إلى مجلد مشترك")
    fun joinCodeHint(ctx: Context) = tr(
        ctx,
        "Enter 6-character code (e.g. AKR742)",
        "کۆدی ٦ پیتی بنووسە (نموونە: AKR742)",
        "کۆدێ ٦ پیتی بنڤیسە (نموونە: AKR742)",
        "أدخل الرمز المكون من 6 أحرف (مثل AKR742)"
    )
    fun joinBtn(ctx: Context) = tr(ctx, "Join", "بەشداربوون", "پشکداربوون", "انضمام")
    fun alreadyUploadingFolder(ctx: Context, name: String) = tr(
        ctx,
        "Already uploading \"$name\"...",
        "ئێستا \"$name\" باردەکرێت...",
        "نوکە \"$name\" دهێتە بلندکرن...",
        "جارٍ رفع \"$name\" بالفعل..."
    )
    fun largeFolderPlanTitle(ctx: Context) = tr(
        ctx,
        "Large folder: paid Firebase plan needed",
        "فۆڵدەری گەورە: پلانی پارەیی Firebase پێویستە",
        "فۆلدەرێ مەزن: پلانێ پارەیی یێ Firebase پێدڤی یە",
        "مجلد كبير: يتطلب خطة Firebase مدفوعة"
    )
    fun uploadFolderToCloudTitle(ctx: Context, name: String) = tr(
        ctx,
        "Upload \"$name\" to Cloud?",
        "بارکردنی \"$name\" بۆ هەور؟",
        "بلندکرنا \"$name\" بو عەوری؟",
        "رفع \"$name\" إلى السحابة؟"
    )
    fun largeFolderPlanMsg(ctx: Context, name: String, formattedCount: String) = tr(
        ctx,
        "\"$name\" has $formattedCount pins. The free Firebase plan allows 20,000 cloud writes a day (each pin is one), and every phone that opens the folder downloads all of its pins. A folder this big needs the paid plan (Blaze) on your Firebase project.\n\nKeep it as a local folder, or upload anyway if your project is on the paid plan.",
        "\"$name\" $formattedCount نیشانەی تێدایە. پلانی خۆڕایی Firebase ڕێگە بە ٢٠,٠٠٠ نووسینی ڕۆژانە دەدات (هەر نیشانەیەک یەکێکە)، و هەر مۆبایلێک فۆڵدەرەکە بکاتەوە هەموو نیشانەکان دادەگرێت. فۆڵدەرێکی ئاوا گەورە پێویستی بە پلانی پارەیی (Blaze) هەیە.\n\nوەک فۆڵدەری ناوخۆیی بیهێڵەرەوە، یان بەهەرحاڵ باری بکە ئەگەر پڕۆژەکەت لەسەر پلانی پارەییە.",
        "\"$name\" $formattedCount نیشان تێدانە. پلانێ بێ بەرامبەر یێ Firebase ڕێکێ ب ٢٠,٠٠٠ نڤیسینێن ڕۆژانە ددەت (هەر نیشانەک ئێکە)، و هەر موبایلەکا فۆلدەری ڤەکەت هەمی نیشانان دادگریت. فۆلدەرەکێ هوسا مەزن پێدڤی ب پلانێ پارەیی (Blaze) هەیە.\n\nوەک فۆلدەرێ ناڤخۆیی بهێلە، یان بلند بکە ئەگەر پڕۆژێ تە لسەر پلانێ پارەیی بیت.",
        "يحتوي \"$name\" على $formattedCount نقطة. تسمح خطة Firebase المجانية بـ 20,000 عملية كتابة يوميًا (كل نقطة تُحسب عملية)، وكل هاتف يفتح المجلد ينزّل جميع نقاطه. يحتاج مجلد بهذا الحجم إلى الخطة المدفوعة (Blaze).\n\nأبقه كمجلد محلي، أو ارفعه على أي حال إذا كان مشروعك على الخطة المدفوعة."
    )
    fun uploadFolderToCloudMsg(ctx: Context) = tr(
        ctx,
        "Creates a live shared folder with a 6-character code for your teams and replaces the local-only copy.",
        "فۆڵدەرێکی هاوبەشی ڕاستەوخۆ بە کۆدی ٦ پیتی بۆ تیمەکانت دروست دەکات و کۆپییە ناوخۆییەکە دەگۆڕێتەوە.",
        "فۆلدەرەکێ هەڤپشک یێ ڕاستەوخۆ ب کۆدێ ٦ پیتی بو تیمێن تە دروست دکەت و کۆپییا ناڤخۆیی دگوهۆڕیت.",
        "ينشئ مجلدًا مشتركًا مباشرًا برمز من 6 أحرف لفرقك ويستبدل النسخة المحلية."
    )
    fun uploadAnywayBtn(ctx: Context) = tr(ctx, "Upload anyway", "بەهەرحاڵ باری بکە", "هەر بلند بکە", "الرفع على أي حال")
    fun keepLocalBtn(ctx: Context) = tr(ctx, "Keep local", "ناوخۆیی بیهێڵەرەوە", "ناڤخۆیی بهێلە", "الإبقاء محليًا")
    fun uploadBtn(ctx: Context) = tr(ctx, "Upload", "بارکردن", "بلندکرن", "رفع")
    fun uploadingToCloud(ctx: Context, name: String) = tr(
        ctx,
        "Uploading \"$name\" to cloud...",
        "بارکردنی \"$name\" بۆ هەور...",
        "بلندکرنا \"$name\" بو عەوری...",
        "جارٍ رفع \"$name\" إلى السحابة..."
    )

    // Supervisor column filter dialog
    fun noFilterableColumns(ctx: Context) = tr(
        ctx,
        "No filterable columns found",
        "هیچ ستوونێکی پاڵاوتن نەدۆزرایەوە",
        "چو ستوونێن فلتەرکرنێ نەهاتنە دیتن",
        "لم يتم العثور على أعمدة قابلة للتصفية"
    )
    fun selectColumnToFilter(ctx: Context) = tr(
        ctx,
        "Select Column to Filter",
        "ستوونێک بۆ پاڵاوتن هەڵبژێرە",
        "ستوونەکێ بو فلتەرکرنێ هەلبژێرە",
        "اختر عمودًا للتصفية"
    )
    fun filterColumnTitle(ctx: Context, col: String) = tr(
        ctx,
        "Filter: $col",
        "پاڵاوتن: $col",
        "فلتەر: $col",
        "تصفية: $col"
    )
    fun keywordFilterHint(ctx: Context) = tr(
        ctx,
        "Type text to match (e.g. AKRE)",
        "دەق بنووسە بۆ گونجاندن (نموونە: AKRE)",
        "دەقی بنڤیسە بو گونجاندنێ (نموونە: AKRE)",
        "اكتب نصًا للمطابقة (مثل AKRE)"
    )

    // GPS Location service prompt
    fun locationOffTitle(ctx: Context) = tr(
        ctx,
        "Location is turned off",
        "شوێنپێهەڵگرتن کوژاوەتەوە",
        "جهێ GPS یێ ڤەمری یە",
        "خدمة الموقع متوقفة"
    )
    fun locationOffMsg(ctx: Context) = tr(
        ctx,
        "Turn on your phone's Location / GPS to find your position, measure speed, and start navigation.",
        "شوێن / GPSـی مۆبایلەکەت هەڵبکە بۆ دۆزینەوەی شوێنەکەت، پێوانەی خێرایی، و دەستپێکردنی ڕێنمایی.",
        "جهێ / GPSـێ موبایلا خۆ هەلکە بو دیتنا جهێ خۆ، پیڤانا لەزاتیێ، و دەستپێکرنا ڕێنیشاندانێ.",
        "شغّل الموقع / GPS في هاتفك لتحديد موقعك وقياس السرعة وبدء الملاحة."
    )
    fun turnOnBtn(ctx: Context) = tr(ctx, "Turn On", "هەڵکردن", "هەلکرن", "تشغيل")

    // Sent marks reset & undo
    fun noSentPinsToReset(ctx: Context) = tr(
        ctx,
        "No sent pins to reset",
        "هیچ نیشانەیەکی نێردراو نییە بۆ ڕێکخستنەوە",
        "چو نیشانێن هنارتی نینن بو ژ نووی ڤەکرنێ",
        "لا توجد نقاط مرسلة لإعادة تعيينها"
    )
    fun clearedOldSentMarks(ctx: Context) = tr(
        ctx,
        "Cleared old sent marks",
        "نیشانە نێردراوە کۆنەکان پاککرانەوە",
        "نیشانێن هنارتی یێن کەڤن هاتنە پاقژکرن",
        "تم مسح علامات الإرسال القديمة"
    )
    fun resetSentMarksTitle(ctx: Context) = tr(
        ctx,
        "Reset Sent Marks?",
        "نیشانە نێردراوەکان پاکبکرێنەوە؟",
        "نیشانێن هنارتی بهێنە پاقژکرن؟",
        "إعادة تعيين علامات الإرسال؟"
    )
    fun resetSentMarksMsg(ctx: Context, count: Int) = tr(
        ctx,
        "Clear all $count local sent marks on this phone? All pins remain safely in your folders.",
        "هەموو $count نیشانەی نێردراوی ناوخۆیی لەم مۆبایلە پاکبکرێنەوە؟ هەموو نیشانەکان بە سەلامەتی لە فۆڵدەرەکانتدا دەمێننەوە.",
        "هەمی $count نیشانێن هنارتی یێن ناڤخۆیی لسەر ڤێ موبایلێ بهێنە پاقژکرن؟ هەمی نیشان ب سەلامەتی د فۆلدەرێن تە دا دمینن.",
        "مسح جميع علامات الإرسال المحلية ($count) على هذا الهاتف؟ ستبقى جميع النقاط بأمان في مجلداتك."
    )
    fun clearedAllLocalSentMarks(ctx: Context) = tr(
        ctx,
        "Cleared all local sent marks",
        "هەموو نیشانە نێردراوە ناوخۆییەکان پاککرانەوە",
        "هەمی نیشانێن هنارتی یێن ناڤخۆیی هاتنە پاقژکرن",
        "تم مسح جميع علامات الإرسال المحلية"
    )
    fun undidSentPins(ctx: Context, count: Int) = tr(
        ctx,
        "Undid $count sent pin${if (count == 1) "" else "s"}",
        "پاشگەزبوونەوە لە $count نیشانەی نێردراو",
        "پاشگەزبوون ژ $count نیشانێن هنارتی",
        "تم التراجع عن $count نقطة مرسلة"
    )

    // Pin card actions & dialogs
    fun openInChooser(ctx: Context) = tr(ctx, "Open in", "کردنەوە لە", "ڤەکرن د", "فتح في")
    fun noExternalMapApp(ctx: Context) = tr(
        ctx,
        "No external map app installed",
        "هیچ ئەپێکی دەرەکی نەخشە دانەمەزراوە",
        "چو ئەپێن دەرڤەیی یێن نەخشەی نەهاتینە دامەزراندن",
        "لا يوجد تطبيق خرائط خارجي مثبّت"
    )
    fun markedSentLocalOnly(ctx: Context) = tr(
        ctx,
        "Marked sent (local only)",
        "وەک نێردراو نیشانەکرا (تەنها ناوخۆیی)",
        "وەک هنارتی هاتە نیشانکرن (بتنێ ناڤخۆیی)",
        "تم التعليم كمُرسل (محليًا فقط)"
    )
    fun removedSentMark(ctx: Context) = tr(
        ctx,
        "Removed sent mark",
        "نیشانەی نێردراو لابرا",
        "نیشانا هنارتی هاتە لادان",
        "تمت إزالة علامة الإرسال"
    )
    fun resetPinToPendingMsg(ctx: Context, name: String) = tr(
        ctx,
        "Clears the current status and note while keeping \"$name\" on the map.",
        "دۆخ و تێبینیی ئێستا دەسڕێتەوە و \"$name\" لەسەر نەخشەکە دەهێڵێتەوە.",
        "بارودۆخ و تێبینییا نوکە ژێدبەت و \"$name\" لسەر نەخشەی دهێلیت.",
        "يمسح الحالة والملاحظة الحالية مع إبقاء \"$name\" على الخريطة."
    )
    fun statusResetToPending(ctx: Context) = tr(
        ctx,
        "Status reset to Pending",
        "دۆخ گەڕێندرایەوە بۆ چاوەڕوان",
        "بارودۆخ هاتە زڤڕاندن بو چاڤەڕێ",
        "تمت إعادة الحالة إلى قيد الانتظار"
    )
    fun deletePinLocalMsg(ctx: Context) = tr(
        ctx,
        "This removes the pin from this phone.",
        "ئەمە نیشانەکە لەم مۆبایلە دەسڕێتەوە.",
        "ئەڤە نیشانێ ژ ڤێ موبایلێ ژێدبەت.",
        "سيؤدي هذا إلى حذف النقطة من هذا الهاتف."
    )
    fun deletePinCloudMsg(ctx: Context) = tr(
        ctx,
        "This removes the pin for everyone in this folder.",
        "ئەمە نیشانەکە بۆ هەموو کەس لەم فۆڵدەرە دەسڕێتەوە.",
        "ئەڤە نیشانێ بو هەمی کەسان د ڤی فۆلدەری دا ژێدبەت.",
        "سيؤدي هذا إلى حذف النقطة للجميع في هذا المجلد."
    )
    fun deleteNamedItemTitle(ctx: Context, name: String) = tr(
        ctx,
        "Delete \"$name\"?",
        "سڕینەوەی \"$name\"؟",
        "ژێبرنا \"$name\"؟",
        "حذف \"$name\"؟"
    )
    fun unstarredToast(ctx: Context) = tr(ctx, "Unstarred", "ئەستێرە لابرا", "ستێرک هاتە لادان", "تمت إزالة التمييز")

    // MainActivity backup & general toasts
    fun invalidBackupFile(ctx: Context) = tr(
        ctx,
        "Invalid backup file",
        "فایلی پاشەکەوت نادروستە",
        "فایلێ پاشکەفتێ نەدروستە",
        "ملف النسخة الاحتياطية غير صالح"
    )
    fun unknownDate(ctx: Context) = tr(ctx, "Unknown date", "بەرواری نەناسراو", "مێژوویا نەدیار", "تاريخ غير معروف")
    fun backupCountsSummary(ctx: Context, layers: Int, pins: Int) = tr(
        ctx,
        "$layers local folders • $pins pins",
        "$layers فۆڵدەری ناوخۆیی • $pins نیشانە",
        "$layers فۆلدەرێن ناڤخۆیی • $pins نیشان",
        "$layers مجلد محلي • $pins نقطة"
    )
    fun localFoldersAndSettings(ctx: Context) = tr(
        ctx,
        "Local folders & settings",
        "فۆڵدەرە ناوخۆییەکان و ڕێکخستنەکان",
        "فۆلدەرێن ناڤخۆیی و ڕێکخستن",
        "المجلدات المحلية والإعدادات"
    )
    fun restoreBackupTitle(ctx: Context) = tr(
        ctx,
        "Restore TerraSync Backup?",
        "گەڕاندنەوەی پاشەکەوتی TerraSync؟",
        "زڤڕاندنا پاشکەفتێ TerraSync؟",
        "استعادة نسخة TerraSync الاحتياطية؟"
    )
    fun restoreBackupMsg(ctx: Context, dateStr: String, appVersion: String, counts: String) = tr(
        ctx,
        "Backup from $dateStr (v$appVersion)\n$counts\n\nThis will replace current local folders and settings.",
        "پاشەکەوت لە $dateStr (v$appVersion)\n$counts\n\nئەمە فۆڵدەرە ناوخۆییەکان و ڕێکخستنەکانی ئێستا دەگۆڕێتەوە.",
        "پاشکەفت ژ $dateStr (v$appVersion)\n$counts\n\nئەڤە فۆلدەرێن ناڤخۆیی و ڕێکخستنێن نوکە دگوهۆڕیت.",
        "نسخة احتياطية بتاريخ $dateStr (v$appVersion)\n$counts\n\nسيؤدي هذا إلى استبدال المجلدات المحلية والإعدادات الحالية."
    )
    fun restoreBtn(ctx: Context) = tr(ctx, "Restore", "گەڕاندنەوە", "زڤڕاندن", "استعادة")
    fun restoringBackup(ctx: Context) = tr(
        ctx,
        "Restoring backup...",
        "گەڕاندنەوەی پاشەکەوت...",
        "زڤڕاندنا پاشکەفتێ...",
        "جارٍ استعادة النسخة الاحتياطية..."
    )
    fun localSaveFailed(ctx: Context, err: String) = tr(
        ctx,
        "Local save failed: $err",
        "پاشەکەوتی ناوخۆیی سەرکەوتوو نەبوو: $err",
        "پاشکەفتکرنا ناڤخۆیی سەرنەکەفت: $err",
        "فشل الحفظ المحلي: $err"
    )
    fun labelCopied(ctx: Context, label: String) = tr(
        ctx,
        "$label copied",
        "$label کۆپیکرا",
        "$label هاتە کۆپیکرن",
        "تم نسخ $label"
    )

    // Navigation foreground service
    fun navServiceTitle(ctx: Context) = tr(
        ctx,
        "TerraSync Navigation",
        "ڕێنمایی TerraSync",
        "ڕێنیشاندانا TerraSync",
        "ملاحة TerraSync"
    )
    fun navServiceBody(ctx: Context) = tr(
        ctx,
        "Turn-by-turn guidance active",
        "ڕێنمایی هەنگاو بە هەنگاو چالاکە",
        "ڕێنیشاندانا پێنگاڤ ب پێنگاڤ چالاکە",
        "التوجيه خطوة بخطوة نشط"
    )
    fun stopBtn(ctx: Context) = tr(ctx, "Stop", "وەستاندن", "ڕاوەستاندن", "إيقاف")

    // Batch 7: Sync Queue Sheet, Next Nearest Pending Jump, and Daily Progress Summary (4-language)
    fun syncStatusTitle(ctx: Context) = tr(
        ctx,
        "Sync Status",
        "دۆخی هاوکاتکردن",
        "بارودۆخێ هەڤدەمکرنێ",
        "حالة المزامنة"
    )
    fun syncStateSyncing(ctx: Context) = tr(
        ctx,
        "Syncing",
        "هاوکاتدەکرێت",
        "دهێتە هەڤدەمکرن",
        "جارٍ المزامنة"
    )
    fun syncFoldersSummary(ctx: Context, cloudCount: Int, localCount: Int, pinCount: Int) = tr(
        ctx,
        "$cloudCount cloud • $localCount local • $pinCount pins",
        "$cloudCount هەور • $localCount ناوخۆیی • $pinCount نیشانە",
        "$cloudCount عەور • $localCount ناڤخۆیی • $pinCount نیشان",
        "$cloudCount سحابي • $localCount محلي • $pinCount نقطة"
    )
    fun pendingQueueHeader(ctx: Context, count: Int) = tr(
        ctx,
        "Pending Uploads ($count)",
        "بارکردنە چاوەڕوانکراوەکان ($count)",
        "بلندکرنێن چاڤەڕێکری ($count)",
        "عمليات الرفع المعلقة ($count)"
    )
    fun plusMoreItems(ctx: Context, extra: Int) = tr(
        ctx,
        "+$extra more",
        "+$extra زیاتر",
        "+$extra زێدەتر",
        "+$extra أخرى"
    )
    fun retrySyncNowBtn(ctx: Context) = tr(
        ctx,
        "Retry Sync Now",
        "دووبارە هەوڵدانی هاوکاتکردن",
        "دیسا هەڤدەمکرنێ تاقی بکە",
        "إعادة المزامنة الآن"
    )
    fun syncingNow(ctx: Context) = tr(
        ctx,
        "Syncing...",
        "هاوکاتدەکرێت...",
        "دهێتە هەڤدەمکرن...",
        "جارٍ المزامنة..."
    )
    fun syncFlushedToast(ctx: Context) = tr(
        ctx,
        "Sync refreshed",
        "هاوکاتکردن نوێکرایەوە",
        "هەڤدەمکرن هاتە نویکرن",
        "تم تحديث المزامنة"
    )
    fun nextNearestPending(ctx: Context) = tr(
        ctx,
        "Next Nearest",
        "نزیکترین داهاتوو",
        "نێزیکترین یێ بهێت",
        "أقرب نقطة تالية"
    )
    fun noPendingPinsInVisible(ctx: Context) = tr(
        ctx,
        "No pending pins in visible folders",
        "هیچ نیشانەیەکی چاوەڕوان لە فۆڵدەرە پیشاندراوەکاندا نییە",
        "چو نیشانێن چاڤەڕێ د فۆلدەرێن دیارکری دا نینن",
        "لا توجد نقاط معلقة في المجلدات الظاهرة"
    )
    fun jumpedToNearestPending(ctx: Context, name: String, dist: String) = tr(
        ctx,
        "Next: $name ($dist)",
        "داهاتوو: $name ($dist)",
        "یێ بهێت: $name ($dist)",
        "التالي: $name ($dist)"
    )
    fun dailySummaryTitle(ctx: Context) = tr(
        ctx,
        "Daily Summary",
        "پوختەی ڕۆژانە",
        "پوختەیا ڕۆژانە",
        "الملخص اليومي"
    )
    fun dailySummarySub(ctx: Context) = tr(
        ctx,
        "Copyable WhatsApp progress report",
        "ڕاپۆرتی پێشکەوتن بۆ کۆپیکردن لە واتساپ",
        "ڕاپۆرتا پێشکەفتنێ بو کۆپیکرنێ د واتساپ دا",
        "تقرير تقدم قابل للنسخ ومشاركته عبر واتساب"
    )
    fun copyReportBtn(ctx: Context) = tr(
        ctx,
        "Copy Report",
        "کۆپیکردنی ڕاپۆرت",
        "کۆپیکرنا ڕاپۆرتێ",
        "نسخ التقرير"
    )
    fun reportCopied(ctx: Context) = tr(
        ctx,
        "Daily summary copied",
        "پوختەی ڕۆژانە کۆپیکرا",
        "پوختەیا ڕۆژانە هاتە کۆپیکرن",
        "تم نسخ الملخص اليومي"
    )
    fun noVisibleFoldersForSummary(ctx: Context) = tr(
        ctx,
        "No visible folders for summary",
        "هیچ فۆڵدەرێکی پیشاندراو نییە بۆ پوختە",
        "چو فۆلدەرێن دیارکری نینن بو پوختەی",
        "لا توجد مجلدات ظاهرة لإعداد الملخص"
    )
    fun closeWord(ctx: Context) = tr(ctx, "Close", "داخستن", "دائێخستن", "إغلاق")
}
