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
    fun bookmarks(ctx: Context) = tr(ctx, "Bookmarks", "نیشانکراوەکان", "نیشانکری", "الإشارات المرجعية")
    fun settings(ctx: Context) = tr(ctx, "Settings", "ڕێکخستنەکان", "ڕێکخستن", "الإعدادات")
    fun about(ctx: Context) = tr(ctx, "About TerraSync", "دەربارەی TerraSync", "دەربارەی TerraSync", "حول TerraSync")

    // Settings Sections
    fun secMapShaders(ctx: Context) = tr(ctx, "Map & Shaders", "نەخشە و شێدەرەکان", "نەخشە و شێدەر", "الخريطة والتضاريس")
    fun secLanguageLabels(ctx: Context) = tr(ctx, "Language & Labels", "زمان و ناوەکان", "زمان و ناڤ", "اللغة والتسميات")
    fun secNavigationRouting(ctx: Context) = tr(ctx, "Navigation & Routing", "ڕێنمایی و ڕێگا", "ڕێنیشاندان و ڕێک", "الملاحة والتوجيه")
    fun secFieldDataSync(ctx: Context) = tr(ctx, "Field Data & Sync", "داتای مەیدانی و هاوکاتکردن", "داتایێن مەیدانی و هەڤدەمکرن", "البيانات الميدانية والمزامنة")
    fun secOfflineCache(ctx: Context) = tr(ctx, "Offline Maps & Cache", "نەخشەی بێ ئینتەرنێت", "نەخشەیێ بێ ئینتەرنێت و کاش", "الخرائط دون اتصال والذاكرة")
    fun secAboutBuild(ctx: Context) = tr(ctx, "About & Build", "دەربارە و وەشان", "دەربارە و وەشان", "حول التطبيق والبناء")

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
    fun showAllBookmarks(ctx: Context) = tr(ctx, "Show all bookmarks on map", "پیشاندانی هەموو نیشانکراوەکان", "نیشاندانا هەمی نیشانکریان", "إظهار جميع الإشارات على الخريطة")
    fun showBookmarkTitles(ctx: Context) = tr(ctx, "Show bookmark titles", "پیشاندانی ناوی نیشانکراوەکان", "نیشاندانا ناڤێ نیشانکریان", "إظهار أسماء الإشارات")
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
    fun mountainHillshadingSub(ctx: Context) = tr(ctx, "Organic terrain relief shading", "سێبەری بەرزی و نزمی زەوی", "سیبەرا بلنداهی و نزمیا عەردی", "تظليل طبيعي للتضاريس")
    fun buildings3d(ctx: Context) = tr(ctx, "3D Buildings", "بینای سێ ڕەهەندی", "ئاڤاهیێن 3D", "مباني ثلاثية الأبعاد")
    fun buildings3dSub(ctx: Context) = tr(ctx, "Extruded building footprints in urban areas", "شێوەی سێ ڕەهەندی بیناکان", "ئاڤاهیێن ب شێوازێ 3D ل باژێڕان", "مجسمات المباني في المناطق الحضرية")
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
    fun liveSharePausedTitle(ctx: Context) = tr(ctx, "Live location paused", "شوێنی ڕاستەوخۆ ڕاگیراوە", "جهێ ڕاستەوخۆ هاتیە ڕاگرتن", "الموقع المباشر متوقف مؤقتًا")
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
        "The owner of \"$folder\" will see where you are every minute during working hours ($start–$end), even when the app is closed. A notification stays on while you share, and you can stop at any time.",
        "خاوەنی \"$folder\" لە کاتی کاردا ($start–$end) هەموو خولەکێک شوێنەکەت دەبینێت، تەنانەت کاتێک ئەپەکە داخراوە. تا هاوبەشی دەکەیت ئاگادارکردنەوەیەک دەمێنێت و هەر کاتێک بتەوێت دەتوانیت ڕایبگریت.",
        "خودانێ \"$folder\" د دەمێ کاری دا ($start–$end) هەر خولەکەکێ جهێ تە دبینیت، هەتا دەمێ ئەپ گرتی ژی. هەتا تو پارڤە دکەی ئاگەهدارییەک دمینیت و تو دشێی هەر دەمەکێ ڕاوەستینی.",
        "سيرى مالك \"$folder\" موقعك كل دقيقة خلال ساعات العمل ($start–$end) حتى عند إغلاق التطبيق. يبقى إشعار ظاهرًا أثناء المشاركة ويمكنك الإيقاف في أي وقت."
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
        "Meter Linked" -> tr(ctx, canonical, "پێوەر بەستراوە", "پێڤەر هاتە گرێدان", "تم ربط العداد")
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
    fun clearTempCache(ctx: Context) = tr(ctx, "Clear Temporary Map Cache", "سڕینەوەی کاشی کاتی نەخشە", "پاقژکرنا کاشێ بەروەختێ نەخشەی", "مسح ذاكرة الخريطة المؤقتة")
    fun clearTempCacheSub(ctx: Context) = tr(ctx, "Free cached map tiles from online browsing", "بەتاڵکردنی نەخشە کاتییەکانی ئینتەرنێت", "بەتالکرنا نەخشێن کاتی یێن ئینتەرنێتێ", "تفريغ بلاطات الخريطة المخزنة مؤقتاً")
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
        "Bookmarks ($count)",
        "نیشانکراوەکان ($count)",
        "نیشانکری ($count)",
        "الإشارات المرجعية ($count)"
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
    fun searchPlaceholder(ctx: Context) = tr(ctx, "Search pins, places, or coords...", "گەڕان بۆ نیشانە، شوێن یان کۆردینەیت...", "ل نیشان، جهـ یان کۆردینەیتان بگەڕە...", "ابحث عن نقاط أو أماكن أو إحداثيات...")
    fun searchHintPrompt(ctx: Context) = tr(
        ctx,
        "Type a bookmark name, status, or lat, lng coordinates — or tap Search Map Places for online locations.",
        "ناوی نیشانە، دۆخ، یان کۆردینەیت بنووسە — یان گەڕان لە نەخشە داگرە بۆ شوێنە ئۆنلاینەکان.",
        "ناڤێ نیشانێ، بارودۆخ یان کۆردینەیتان بنڤیسە — یان ل نەخشەی بگەڕە بو جهێن ئۆنلاین.",
        "اكتب اسم النقطة أو الحالة أو الإحداثيات — أو اضغط البحث في الخريطة للمواقع عبر الإنترنت."
    )
    fun retry(ctx: Context) = tr(ctx, "Retry", "هەوڵدانەوە", "دووبارە هەولبدە", "إعادة المحاولة")
    fun loadingBookmarks(ctx: Context) = tr(ctx, "Loading bookmarks...", "نیشانکراوەکان بار دەکرێت...", "نیشانکری دهێنە بارکرن...", "جارٍ تحميل الإشارات...")
    fun loadingEditHistory(ctx: Context) = tr(ctx, "Loading edit history...", "مێژووی دەستکاری بار دەکرێت...", "مێژوویا گوهارتنان دهێتە بارکرن...", "جارٍ تحميل سجل التعديلات...")
    fun noBookmarksMatchFilter(ctx: Context) = tr(ctx, "No bookmarks match this filter.", "هیچ نیشانەیەک لەگەڵ ئەم پاڵاوتنە ناگونجێت.", "چ نیشان لگەل ڤێ فلتەرێ ناگونجن.", "لا توجد نقاط تطابق هذا التصفية.")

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
    fun mapPinStyleSub(ctx: Context) = tr(ctx, "Switch instantly between white Concept Droplet rings and Classic Teardrop pins", "گۆڕینی خێرا لە نێوان ئەڵقەی Concept Droplet و نیشانەی کلاسیک", "گوهارتنا بلەز دناڤبەرا Concept Droplet و نیشانێن کلاسیک", "تبديل فوري بين حلقات Concept Droplet والدبابيس الكلاسيكية")
    fun showZoomButtonsTitle(ctx: Context) = tr(ctx, "Show Zoom Buttons", "پیشاندانی دوگمەی نزیککردنەوە", "نیشاندانا دوگمێن نێزیککرنێ", "إظهار أزرار التكبير")
    fun showZoomButtonsSub(ctx: Context) = tr(ctx, "Show slim frosted + / − pill above the right-side map arc (pinch zoom always active)", "پیشاندانی دوگمەی باریکی + / − لەسەر نەخشە (نزیککردنەوە بە دوو پەنجە هەمیشە چالاکە)", "نیشاندانا + / − لسەر نەخشەی (نێزیککرن ب دوو تبلان هەردەم کارا یە)", "إظهار زر + / − فوق قوس الخريطة الأيمن")
    fun mapScaleBarTitle(ctx: Context) = tr(ctx, "Map Scale Bar", "پێوەری دووری نەخشە", "پیڤەرێ دووراتیا نەخشەی", "شريط مقياس الخريطة")
    fun mapScaleBarSub(ctx: Context) = tr(ctx, "Metric (m / km) or imperial distance reference on canvas", "پێوانەی دووری مەتری (م / کم) یان ئیمپریال لەسەر نەخشە", "پیڤەرێ دووراتیا مەتری (م / کم) یان ئیمپریال لسەر نەخشەی", "مرجع المسافة المتري (م / كم) أو الإمبراطوري")
    fun clusterDensePinsTitle(ctx: Context) = tr(ctx, "Cluster Dense Pins", "کۆکردنەوەی نیشانە چڕەکان", "کومکرنا نیشانێن چڕ", "تجميع النقاط المتقاربة")
    fun clusterDensePinsSub(ctx: Context) = tr(ctx, "Group nearby pins into count badges when zoomed out for clearer overview panning", "کۆکردنەوەی نیشانە نزیکەکان لە کاتی دوورخستنەوەی نەخشە بۆ بینینێکی ڕوونتر", "کومکرنا نیشانێن نێزیک دەمێ دوورخستنێ بو دیتنەکا پاقژتر", "تجميع النقاط المتقاربة في شارات عدد عند التصغير")

    // About & Sync Status Localization (#REC-24)
    fun aboutTagline(ctx: Context) = tr(
        ctx,
        "Minimalist field mapping built with Organic Maps-inspired cartography: shaded relief, elevation contours, multilingual English/Kurdish/Arabic labels, Valhalla + embedded offline turn-by-turn routing, status-preserving KML/KMZ round-tripping, Firebase sync, and Android Auto support.",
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
    fun lassoZoneTitle(ctx: Context, n: Int) = tr(ctx, "Selected Zone ($n pins)", "ناوچەی هەڵبژێردراو ($n نیشانە)", "دەڤەرا هەلبژارتی ($n نیشان)", "المنطقة المحددة ($n نقطة)")
    fun lassoZoneSub(ctx: Context) = tr(ctx, "Choose action for circled pins", "کردار هەڵبژێرە بۆ نیشانەکان", "کریارەکێ بو نیشانان هەلبژێرە", "اختر إجراءً للنقاط المحددة")
    fun lassoAssignTeams(ctx: Context, n: Int) = tr(ctx, "Assign / Split Into Teams ($n pins)", "دابەشکردن بەسەر تیمەکان ($n نیشانە)", "دابەشکرن لسەر تیمان ($n نیشان)", "توزيع / تقسيم على الفرق ($n نقطة)")
    fun lassoSmartRoute(ctx: Context, n: Int) = tr(ctx, "Smart Multi-Stop Route ($n pins)", "ڕێگای زیرەک ($n نیشانە)", "ڕێکا زیرەک ($n نیشان)", "مسار ذكي متعدد النقاط ($n نقطة)")

    // Bookmarks & Folder Action Sheet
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
    fun combineFoldersSub(ctx: Context) = tr(ctx, "Merge multiple folders with smart dedup", "تێکەڵکردنی چەند فۆڵدەرێک بێ دووبارەبوون", "تێکەلکرنا چەند فۆڵدەران بێ دووبارەبوون", "دمج عدة مجلدات مع إزالة التكرار")
    fun dailyReportTitle(ctx: Context) = tr(ctx, "Daily Report (Visible Folders)", "ڕاپۆرتی ڕۆژانە (فۆڵدەرە دیارەکان)", "ڕاپۆرتا ڕۆژانە (فۆڵدەرێن دیار)", "التقرير اليومي (المجلدات الظاهرة)")
    fun dailyReportSub(ctx: Context) = tr(ctx, "Generate WhatsApp / Telegram field summary", "دروستکردنی پوختەی ڕۆژانە بۆ واتسئەپ و تێلیگرام", "دروستکرنا کورتیا ڕۆژانە بو واتسئەپ و تێلیگرام", "إنشاء ملخص ميداني لواتساب وتيليجرام")
    fun nearestPendingTitle(ctx: Context) = tr(ctx, "Nearest Pending Pin", "نزیکترین نیشانەی چاوەڕوانکراو", "نێزیکترین نیشانا چاڤەڕێکری", "أقرب نقطة معلقة")
    fun nearestPendingSub(ctx: Context) = tr(ctx, "Jump to closest unvisited location", "چوون بۆ نزیکترین شوێنی سەردان نەکراو", "چوون بو نێزیکترین جهێ سەرەدان نەکری", "الانتقال لأقرب موقع غير مكتمل")
    fun searchAllFoldersHint(ctx: Context) = tr(ctx, "Search across all folders...", "گەڕان لە هەموو فۆڵدەرەکاندا...", "گەڕیان د هەمی فۆڵدەران دا...", "ابحث في جميع المجلدات...")
    fun localBadge(ctx: Context) = tr(ctx, "LOCAL", "ناوخۆیی", "ناڤخۆیی", "محلي")
    fun pinnedBadge(ctx: Context) = tr(ctx, "\uD83D\uDCCC PINNED", "\uD83D\uDCCC پارێزراو", "\uD83D\uDCCC پاراستی", "\uD83D\uDCCC مثبت")
    fun pinsWord(ctx: Context) = tr(ctx, "pins", "نیشانە", "نیشان", "نقطة")
    fun bookmarksWord(ctx: Context) = tr(ctx, "bookmarks", "نیشانە", "نیشان", "علامة")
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
    fun liveSpeedHudSub(ctx: Context) = tr(ctx, "Tabular speedometer readout while driving or navigating", "پیشاندانی خێرایی لە کاتی لێخوڕیندا", "نیشاندانا لەزاتیێ دەمێ شۆفێریێ", "عرض السرعة أثناء القيادة أو الملاحة")
    fun autoFollowGpsTitle(ctx: Context) = tr(ctx, "Auto-Follow Live GPS", "شوێنکەوتنی خۆکاری GPS", "دویڤچوونا ئۆتۆماتیکیا GPS", "التتبع التلقائي للموقع")
    fun autoFollowGpsSub(ctx: Context) = tr(ctx, "Keep map centered on GPS arrow while moving", "نەخشە لەسەر شوێنەکەت بهێڵەرەوە لە کاتی جووڵەدا", "نەخشەی لسەر جهێ تە بهێلە دەمێ لڤینێ", "إبقاء الخريطة متمركزة على موقعك أثناء الحركة")
    fun voicePromptsTitle(ctx: Context) = tr(ctx, "Turn-by-Turn Voice Prompts", "ڕێنمایی دەنگی ڕێگا", "ڕێنیشاندانا دەنگی یا ڕێکێ", "التوجيه الصوتي خطوة بخطوة")
    fun voicePromptsSub(ctx: Context) = tr(ctx, "Spoken maneuver guidance during active navigation", "ڕێنمایی دەنگی لە کاتی چالاکبوونی ڕێنمایی", "ڕێنیشاندانا دەنگی دەمێ ڕێنیشاندانا کارا", "إرشادات صوتية أثناء الملاحة النشطة")
    fun keepScreenAwakeTitle(ctx: Context) = tr(ctx, "Keep Screen Awake", "شاشە بە کراوەیی بهێڵەرەوە", "شاشەی ڤەکری بهێلە", "إبقاء الشاشة مضاءة")
    fun keepScreenAwakeSub(ctx: Context) = tr(ctx, "Prevent display sleep during field surveys", "ڕێگرتن لە کوژانەوەی شاشە لە کاتی کاری مەیدانیدا", "ڕێگریکرن ژ ڤەمراندنا شاشەی دەمێ کارێ مەیدانی", "منع انطفاء الشاشة أثناء العمل الميداني")
    fun showBookmarkTitlesTitle(ctx: Context) = tr(ctx, "Show Bookmark Titles on Map", "پیشاندانی ناوی نیشانەکان لەسەر نەخشە", "نیشاندانا ناڤێن نیشانان لسەر نەخشەی", "إظهار عناوين النقاط على الخريطة")
    fun showBookmarkTitlesSub(ctx: Context) = tr(ctx, "Display non-overlapping pin names beneath teardrop pins", "ناوی نیشانەکان لە ژێر ئایکۆنەکان پیشان دەدات", "ناڤێن نیشانان ل ژێر ئایکۆنان نیشان ددەت", "عرض أسماء النقاط أسفل الدبابيس دون تداخل")
    fun quickMapToolsTitle(ctx: Context) = tr(ctx, "Quick Map Tools", "ئامرازە خێراکانی نەخشە", "ئامرازێن بلەز یێن نەخشەی", "أدوات الخريطة السريعة")
    fun quickMapToolsSub(ctx: Context) = tr(ctx, "Show Lasso circle-select tool on the map", "پیشاندانی ئامرازی بازنەیی لاسۆ لەسەر نەخشە", "نیشاندانا ئامرازێ لاسۆ لسەر نەخشەی", "إظهار أداة التحديد الدائري (لاسو) على الخريطة")
    fun firebaseSyncTitle(ctx: Context) = tr(ctx, "Firebase Sync & KoboToolbox / KML", "هاوکاتکردنی هەور و KML / Excel", "هەڤدەمکرنا عەوری و KML / Excel", "مزامنة السحابة و KML / Excel")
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
    fun openAboutDiag(ctx: Context) = tr(ctx, "Open About & Diagnostics", "کردنەوەی دەربارە و پشکنین", "ڤەکرنا دەربارە و زانیاریان", "فتح حول التطبيق والتشخيص")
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
        "The map works offline only. Download the regions you work in; new versions come every month and are only downloaded when you agree.",
        "نەخشە تەنها بێ ئینتەرنێت کار دەکات. ئەو هەرێمانە دابگرە کە تێیدا کار دەکەیت؛ وەشانی نوێ هەموو مانگێک دێت و تەنها بە ڕەزامەندی تۆ دادەگیرێت.",
        "نەخشە تەنێ بێ ئینتەرنێت کار دکەت. وان دەڤەران داگرە یێن تو تێدا کار دکەی؛ وەشانا نوی هەر هەیڤەکێ دهێت و تەنێ ب ڕازیبوونا تە دهێتە داگرتن.",
        "تعمل الخريطة دون اتصال فقط. نزّل المناطق التي تعمل فيها؛ تصدر نسخ جديدة كل شهر ولا تُنزَّل إلا بموافقتك."
    )
    fun mapsHereTitle(ctx: Context) = tr(ctx, "Maps for the area on screen", "نەخشەکانی ئەو ناوچەیەی لەسەر شاشەیە", "نەخشێن وێ دەڤەرێ یا لسەر شاشێ", "خرائط المنطقة الظاهرة")
    fun mapInstalledOn(ctx: Context, date: String, size: String) = tr(
        ctx, "Downloaded · $date · $size", "داگیراوە · $date · $size", "هاتیە داگرتن · $date · $size", "محمّلة · $date · $size"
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
    fun roadsSectionTitle(ctx: Context) = tr(ctx, "Offline roads", "ڕێگاکانی بێ ئینتەرنێت", "ڕێکێن بێ ئینتەرنێت", "الطرق دون اتصال")
    fun roadsSectionSub(ctx: Context) = tr(
        ctx,
        "Road graphs for turn-by-turn routing without internet.",
        "تۆڕی ڕێگاکان بۆ ڕێنمایی بێ ئینتەرنێت.",
        "تۆڕا ڕێکان بو ڕێنیشاندانێ بێ ئینتەرنێت.",
        "شبكات الطرق للتوجيه خطوة بخطوة دون إنترنت."
    )
    fun downloadRoadsBtn(ctx: Context) = tr(ctx, "Download Roads", "داگرتنی ڕێگاکان", "داگرتنا ڕێکان", "تنزيل الطرق")
    fun mapsDownloadedSummary(ctx: Context, n: Int) = tr(
        ctx, if (n == 1) "1 map downloaded" else "$n maps downloaded", "$n نەخشە داگیراوە", "$n نەخشە هاتینە داگرتن", "تم تنزيل $n خرائط"
    )
    fun noMapsSummary(ctx: Context) = tr(ctx, "No map downloaded yet", "هێشتا هیچ نەخشەیەک دانەگیراوە", "هێشتا چ نەخشە نەهاتینە داگرتن", "لم يتم تنزيل أي خريطة بعد")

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

    // Prepared map test (Settings > Map)
    fun preparedMapTitle(ctx: Context) = tr(ctx, "Prepared map (test)", "نەخشەی ئامادەکراو (تاقیکردنەوە)", "نەخشەیا ئامادەکری (تاقیکرن)", "خريطة مُجهّزة (تجربة)")
    fun preparedMapSub(ctx: Context) = tr(
        ctx,
        "For the speed test only. Uses a lighter copy of the Kurdistan map (simpler shapes when zoomed out) and draws areas in one pass.",
        "تەنها بۆ تاقیکردنەوەی خێرایی. کۆپییەکی سووکتری نەخشەی کوردستان بەکاردەهێنێت (شێوەی سادەتر کاتێک نەخشە دوورە) و ناوچەکان بە یەک جار دەکێشێت.",
        "تەنێ بو تاقیکرنا لەزاتیێ. کۆپیەکا سڤکتر یا نەخشەیا کوردستانێ ب کار دئینیت (شێوەیێن سادەتر دەمێ نەخشە دوورە) و دەڤەران ب ئێک جار دکێشیت.",
        "لاختبار السرعة فقط. تستخدم نسخة أخف من خريطة كردستان (أشكال أبسط عند التصغير) وترسم المساحات دفعة واحدة."
    )
    fun preparedMapNeedsRegion(ctx: Context) = tr(
        ctx, "Needs the Kurdistan map: download it first.", "پێویستی بە نەخشەی کوردستانە: سەرەتا دایبگرە.",
        "پێدڤی ب نەخشەیا کوردستانێ هەیە: پێشی داگرە.", "تحتاج خريطة كردستان: نزّلها أولاً."
    )
    fun preparedMapWillDownload(ctx: Context, size: String) = tr(
        ctx, "Turning it on downloads the test map ($size).", "هەڵکردنی نەخشەی تاقیکردنەوە دادەگرێت ($size).",
        "ڤەکرنا وێ نەخشەیا تاقیکرنێ دادگریت ($size).", "تشغيله ينزّل خريطة الاختبار ($size)."
    )
    fun preparedMapDownloading(ctx: Context, pct: Int) = tr(
        ctx, "Downloading the test map… $pct%", "داگرتنی نەخشەی تاقیکردنەوە… $pct%", "داگرتنا نەخشەیا تاقیکرنێ… $pct%", "جارٍ تنزيل خريطة الاختبار… $pct%"
    )
    fun preparedMapReady(ctx: Context, date: String, size: String) = tr(
        ctx, "Test map ready · $date · $size", "نەخشەی تاقیکردنەوە ئامادەیە · $date · $size",
        "نەخشەیا تاقیکرنێ ئامادەیە · $date · $size", "خريطة الاختبار جاهزة · $date · $size"
    )
    fun preparedMapNoList(ctx: Context) = tr(
        ctx, "Connect to the internet to get the test map.", "پەیوەندی بە ئینتەرنێتەوە بکە بۆ وەرگرتنی نەخشەی تاقیکردنەوە.",
        "خۆ ب ئینتەرنێتێ ڤە گرێ بدە دا نەخشەیا تاقیکرنێ وەرگری.", "اتصل بالإنترنت للحصول على خريطة الاختبار."
    )

    // Dispatch Teams Dialog
    fun dispatchTitle(ctx: Context, scope: String) = tr(ctx, "Dispatch Teams • $scope", "دابەشکردنی تیمەکان • $scope", "دابەشکرنا تیمان • $scope", "توزيع الفرق • $scope")
    fun dispatchFilterLabel(ctx: Context) = tr(ctx, "Filter by Name / ID / Subfolder (optional, comma-separated)", "فلتەرکردن بە ناو یان کۆد (ئارەزوومەندانە)", "فلتەرکرن ب ناڤ یان کۆد (ئارەزوومەندانە)", "تصفية بالاسم أو المعرّف (اختياري، مفصولة بفاصلة)")
    fun dispatchFilterHint(ctx: Context) = tr(ctx, "e.g. Zone1 or Zone1, F04 (blank = all)", "نموونە: Zone1 یان Zone1, F04", "نموونە: Zone1 یان Zone1, F04", "مثال: Zone1 أو Zone1, F04")
    fun dispatchOnlyPending(ctx: Context) = tr(ctx, "Only Pending pins (skip Done & Issues)", "تەنها نیشانە چاوەڕوانکراوەکان", "تەنێ نیشانێن چاڤەڕێکری", "النقاط المعلقة فقط (تخطي المكتمل والمشاكل)")
    fun dispatchQuickCount(ctx: Context) = tr(ctx, "Quick team count (auto-fills editable names below)", "ژمارەی تیمەکان (ناوەکان لە خوارەوە پڕدەکاتەوە)", "هەژمارا تیمان (ناڤان ل خوارێ پڕدکەت)", "عدد الفرق السريع (يملأ الأسماء أدناه)")
    fun dispatchTeamChip(ctx: Context, n: Int) = tr(ctx, if (n == 1) "1 Team" else "$n Teams", "$n تیم", "$n تیم", if (n == 1) "فريق واحد" else "$n فرق")
    fun dispatchTeamNamesLabel(ctx: Context) = tr(ctx, "Team names (comma-separated — 1 name assigns all directly)", "ناوی تیمەکان (بە کۆما جیاکراوە)", "ناڤێن تیمان (ب کۆما ژێکجودا)", "أسماء الفرق (مفصولة بفاصلة)")
    fun dispatchExportZip(ctx: Context) = tr(ctx, "Also export KML ZIP bundle", "هەناردەی فایلی ZIP ی KML لەگەڵیدا", "هنارتنا فایلێ ZIP یێ KML دگەل دا", "تصدير حزمة KML ZIP أيضاً")
    fun dispatchMatchedSummary(ctx: Context, matched: Int, total: Int, assigned: Int) = tr(
        ctx,
        "Matched: $matched / $total pins ($assigned already assigned)",
        "گونجاو: $matched / $total نیشانە ($assigned پێشتر دابەشکراوە)",
        "گونجای: $matched / $total نیشان ($assigned بەری نوکە دابەشکری)",
        "المطابق: $matched / $total نقطة ($assigned موزّعة مسبقاً)"
    )
    fun dispatchAssignBtn(ctx: Context) = tr(ctx, "Assign Teams", "دابەشکردن", "دابەشکرن", "توزيع الفرق")
}
