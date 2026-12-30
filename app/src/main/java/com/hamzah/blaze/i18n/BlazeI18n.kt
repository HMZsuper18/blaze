package com.hamzah.blaze.i18n

import android.content.Context
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * App-level language preference. Blaze ships with a full Arabic UI and switches
 * the entire Compose tree to RTL when Arabic is active. The default is Arabic;
 * the three-dot menu toggles between Arabic and English and the choice persists.
 */
object BlazeLanguage {
    private const val PREFS = "blaze_language"
    private const val KEY_ARABIC = "arabic"

    private val _arabic = MutableStateFlow(true)
    val arabic: StateFlow<Boolean> = _arabic.asStateFlow()

    @Volatile
    private var loaded = false

    @Synchronized
    private fun ensureLoaded(context: Context) {
        if (loaded) return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        _arabic.value = prefs.getBoolean(KEY_ARABIC, true)
        loaded = true
    }

    fun init(context: Context) = ensureLoaded(context)

    fun isArabic(context: Context): Boolean {
        ensureLoaded(context)
        return _arabic.value
    }

    fun setArabic(context: Context, arabic: Boolean) {
        ensureLoaded(context)
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ARABIC, arabic)
            .apply()
        _arabic.value = arabic
    }

    fun toggle(context: Context) {
        setArabic(context, !isArabic(context))
    }
}

val LocalBlazeArabic = staticCompositionLocalOf { true }

@Composable
fun BlazeLocale(content: @Composable () -> Unit) {
    val arabic by BlazeLanguage.arabic.collectAsState()
    val base = LocalConfiguration.current
    val config = remember(base, arabic) {
        Configuration(base).apply {
            setLocale(if (arabic) Locale("ar", "EG") else Locale.US)
        }
    }
    CompositionLocalProvider(
        LocalBlazeArabic provides arabic,
        LocalLayoutDirection provides if (arabic) LayoutDirection.Rtl else LayoutDirection.Ltr,
        LocalConfiguration provides config,
        content = content
    )
}

@Composable
fun tr(english: String): String =
    if (LocalBlazeArabic.current) BlazeStrings.arabic(english) else english

@Composable
fun trf(english: String, vararg args: Any?): String =
    format(if (LocalBlazeArabic.current) BlazeStrings.arabic(english) else english, args)

fun t(context: Context, english: String): String =
    if (BlazeLanguage.isArabic(context)) BlazeStrings.arabic(english) else english

fun tf(context: Context, english: String, vararg args: Any?): String =
    format(t(context, english), args)

private fun format(template: String, args: Array<out Any?>): String =
    if (args.isEmpty()) template else String.format(Locale.US, template, *args)

@Composable
fun trItems(count: Int): String {
    if (!LocalBlazeArabic.current) return if (count == 1) "1 item" else "$count items"
    return arabicItems(count)
}

fun itemsText(context: Context, count: Int): String =
    if (BlazeLanguage.isArabic(context)) arabicItems(count) else if (count == 1) "1 item" else "$count items"

private fun arabicItems(count: Int): String = when {
    count == 1 -> "عنصر واحد"
    count == 2 -> "عنصران"
    count in 3..10 -> "$count عناصر"
    else -> "$count عنصرًا"
}

@Composable
fun collectionName(name: String, kind: String): String {
    if (!LocalBlazeArabic.current) return name
    return BlazeStrings.arabicCollectionName(name, kind)
}

fun collectionNameText(context: Context, name: String, kind: String): String =
    if (BlazeLanguage.isArabic(context)) BlazeStrings.arabicCollectionName(name, kind) else name

object BlazeStrings {
    fun arabic(english: String): String {
        arabicStrings[english]?.let { return it }
        val captionsWarning = "Media downloaded, but captions were unavailable: "
        if (english.startsWith(captionsWarning)) {
            return "تم تنزيل الوسائط، لكن الترجمات لم تكن متاحة: " +
                arabic(english.removePrefix(captionsWarning))
        }
        val onlyPhotos = Regex("^Only (\\d+) of (\\d+) photos could be downloaded\\.$").matchEntire(english)
        if (onlyPhotos != null) {
            return "تم تنزيل ${onlyPhotos.groupValues[1]} من أصل ${onlyPhotos.groupValues[2]} صور فقط."
        }
        return english
    }

    fun arabicCollectionName(name: String, kind: String): String {
        val canonical = when (kind) {
            "SNAPTUBE" -> "Snaptube"
            "VIDEOS" -> "Videos"
            "PHOTOS" -> "Photos"
            "MUSIC" -> "Music"
            "UNCOMPLETED" -> "Uncompleted"
            "UNWATCHED" -> "Unwatched"
            "TRANSFERRED" -> "Transferred files"
            else -> return name
        }
        if (name != canonical) return name
        return arabicStrings[canonical] ?: name
    }

    private val arabicStrings: Map<String, String> = mapOf(
        // Navigation, tabs and common actions
        "Media" to "الوسائط",
        "Collections" to "المجموعات",
        "Videos" to "فيديوهات",
        "Photos" to "صور",
        "Music" to "الموسيقى",
        "Snaptube" to "Snaptube",
        "Uncompleted" to "غير مكتملة",
        "Unwatched" to "غير مشاهد",
        "Cancel" to "إلغاء",
        "Delete" to "حذف",
        "Done" to "تم",
        "Close" to "إغلاق",
        "Save" to "حفظ",
        "Create" to "إنشاء",
        "Continue" to "متابعة",
        "Name" to "الاسم",
        "New" to "جديد",
        "All" to "الكل",
        "Video" to "فيديو",
        "Audio" to "صوت",
        "Lyrics" to "الكلمات",
        "Volume" to "الصوت",
        "Quality" to "الجودة",
        "Captions" to "الترجمة",
        "Download" to "تنزيل",
        "Play" to "تشغيل",
        "Pause" to "إيقاف مؤقت",
        "Retry" to "إعادة المحاولة",
        "Back" to "رجوع",
        "More" to "المزيد",
        "List" to "قائمة",
        "Grid" to "شبكة",
        "Link" to "الرابط",
        "Add a link" to "إضافة رابط",
        "Add link" to "إضافة رابط",
        "Try again" to "إعادة المحاولة",
        "Update now" to "تحديث الآن",

        // Download states and metadata
        "Queued" to "في الانتظار",
        "Completed" to "اكتمل",
        "Failed" to "فشل",
        "Canceled" to "ملغي",
        "Downloading" to "جاري التنزيل",
        "Downloaded" to "تم تنزيلها",
        "Connecting…" to "جاري الاتصال…",
        "Finishing…" to "جاري الإنهاء…",
        "Queued…" to "في الانتظار…",
        "Reading video…" to "جاري قراءة الفيديو…",
        "Reading video… %ds" to "جاري قراءة الفيديو… %d ث",
        "Preparing video…" to "جاري تحضير الفيديو…",
        "Preparing photos…" to "جاري تحضير الصور…",
        "Preparing download…" to "جاري تجهيز التنزيل…",
        "Preparing downloader…" to "جاري تجهيز أداة التنزيل…",
        "Downloading…" to "جاري التنزيل…",
        "Downloading… %d%%" to "جاري التنزيل… %d%%",
        "Downloading photos… %d%%" to "جاري تنزيل الصور… %d%%",
        "Download complete." to "اكتمل التنزيل.",
        "Preparing…" to "جاري التحضير…",
        "Preparing the bundled downloader." to "جاري تجهيز أداة التنزيل المدمجة.",
        "Still working on the video information." to "ما زلنا نجلب معلومات الفيديو.",
        "Downloading update" to "جاري تنزيل التحديث",
        "Added to Blaze downloads" to "تمت الإضافة إلى تنزيلات Blaze",
        "Downloads" to "التنزيلات",
        "Finished downloads" to "التنزيلات المكتملة",
        "Background download progress" to "تقدّم التنزيل في الخلفية",
        "Download results and warnings" to "نتائج التنزيل والتنبيهات",
        "%s • done" to "%s • تم",
        "%s • failed" to "%s • فشل",
        "%s • canceled" to "%s • أُلغي",
        "Arabic SRT" to "ترجمة عربية SRT",
        "English SRT" to "ترجمة إنجليزية SRT",
        " photos" to " صورة",
        "Cancel download" to "إلغاء التنزيل",
        "Open folder" to "فتح المجلد",
        "Remove from list" to "إزالة من القائمة",
        "Delete video" to "حذف الفيديو",

        // Permission and setup screen
        "Set up Blaze" to "إعداد Blaze",
        "Blaze needs two permissions before it can download anything." to "يحتاج Blaze إلى إذنين قبل أن يتمكن من تنزيل أي شيء.",
        "Storage access" to "الوصول إلى التخزين",
        "Storage access needed" to "مطلوب وصول إلى التخزين",
        "Allows Blaze to save videos and captions in its own folder." to "يسمح لـ Blaze بحفظ الفيديوهات والترجمات في مجلده الخاص.",
        "Grant storage" to "منح الوصول إلى التخزين",
        "Grant access" to "منح الوصول",
        "Notifications" to "الإشعارات",
        "Shows download progress and keeps background downloads alive." to "يعرض تقدم التنزيل ويحافظ على استمرار التنزيلات في الخلفية.",
        "Allow notifications" to "السماح بالإشعارات",
        "App settings" to "إعدادات التطبيق",
        "The app stays locked until both permissions are granted." to "سيبقى التطبيق مقفلًا حتى يتم منح الإذنين.",
        "Granted" to "ممنوح",
        "Required" to "مطلوب",
        "Storage access is required. Grant All files access in Blaze settings." to "مطلوب وصول إلى التخزين. امنح الوصول إلى جميع الملفات في إعدادات Blaze.",
        "Open app settings and allow all files access" to "افتح إعدادات التطبيق وامنح الوصول إلى جميع الملفات",
        "Blaze writes downloads to its own folder on your storage. Android needs “All files access” for that folder." to "يكتب Blaze التنزيلات في مجلده الخاص على مساحة التخزين. يحتاج Android إلى «الوصول إلى جميع الملفات» لهذا المجلد.",

        // Library list, empty states and dialogs
        "Folder not available" to "المجلد غير متاح",
        "Could not delete that item" to "تعذر حذف هذا العنصر",
        "Nothing downloaded yet" to "لم يتم تنزيل أي شيء بعد",
        "Share a link to Blaze or add one here.\nPick video or audio, quality and captions, then download." to "شارك رابطًا مع Blaze أو أضف رابطًا هنا.\nاختر فيديو أو صوتًا والجودة والترجمات ثم نزّل.",
        "Paste a URL" to "الصق رابطًا",
        "Supports YouTube, TikTok and Instagram links." to "يدعم روابط YouTube وTikTok وInstagram.",
        "Paste from clipboard" to "لصق من الحافظة",
        "That is not a supported link." to "هذا الرابط غير مدعوم.",
        "No media in this collection." to "لا توجد وسائط في هذه المجموعة.",
        "No collection" to "بدون مجموعة",
        "New collection…" to "مجموعة جديدة…",
        "New collection" to "مجموعة جديدة",
        "That name is already used." to "هذا الاسم مستخدم بالفعل.",
        "Create and move" to "إنشاء ونقل",
        "Move %d item(s)" to "نقل العناصر المحددة (%d)",
        "Delete this item?" to "حذف هذا العنصر؟",
        "Delete %d items?" to "حذف %d عنصر؟",
        "This permanently deletes the selected media. %d SnapTube item(s) will also delete their original file and captions. This cannot be undone." to "سيؤدي هذا إلى حذف الوسائط المحددة نهائيًا. كما سيتم حذف الملف الأصلي والترجمات لـ %d عنصر من SnapTube. لا يمكن التراجع عن هذا الإجراء.",
        "This permanently deletes the selected media and captions. This cannot be undone." to "سيؤدي هذا إلى حذف الوسائط والترجمات المحددة نهائيًا. لا يمكن التراجع عن هذا الإجراء.",
        "Deleted %d item(s)" to "تم حذف %d عنصر",
        "Deleted %d of %d item(s)" to "تم حذف %d من أصل %d عنصر",
        "Delete this SnapTube item?" to "حذف عنصر SnapTube هذا؟",
        "Delete this video?" to "حذف هذا الفيديو؟",
        "This permanently deletes the original SnapTube file and its captions. This cannot be undone." to "سيؤدي هذا إلى حذف ملف SnapTube الأصلي وترجماته نهائيًا. لا يمكن التراجع عن هذا الإجراء.",
        "This permanently deletes the video, audio and captions in this item. This cannot be undone." to "سيؤدي هذا إلى حذف الفيديو والصوت والترجمات في هذا العنصر نهائيًا. لا يمكن التراجع عن هذا الإجراء.",

        // Selection bar icons' accessibility descriptions
        "Cancel selection" to "إلغاء التحديد",
        "%d selected" to "تم تحديد %d",

        // Compression and decompression UI
        "Compressing videos" to "جاري ضغط الفيديوهات",
        "Compressing videos…" to "جاري ضغط الفيديوهات…",
        "Compressing videos in the background" to "جاري ضغط الفيديوهات في الخلفية",
        "Compressing %d video in the background" to "جاري ضغط فيديو واحد في الخلفية",
        "Compressing %d videos in the background" to "جاري ضغط %d فيديو في الخلفية",
        "Videos are already queued" to "الفيديوهات في قائمة الانتظار بالفعل",
        "Making videos compatible" to "جاري تجهيز الفيديوهات للتوافق",
        "Making 1 video compatible in the background" to "جاري تجهيز فيديو واحد للتوافق في الخلفية",
        "Making %d videos compatible in the background" to "جاري تجهيز %d فيديو للتوافق في الخلفية",
        "Only compressed videos can be decompressed" to "الفيديوهات المضغوطة من Blaze بس هي اللي تقدر تفك ضغطها",
        "Compressing videos to HEVC" to "جاري ضغط الفيديوهات إلى HEVC",
        "Compress all videos to HEVC (%d)" to "ضغط كل الفيديوهات إلى HEVC (%d)",
        "Video compression" to "ضغط الفيديو",
        "Video compression finished" to "اكتمل ضغط الفيديو",
        "Videos ready for other apps" to "الفيديوهات جاهزة للتطبيقات الأخرى",
        "Background HEVC compression progress" to "تقدّم ضغط HEVC في الخلفية",
        "%d of %d" to "%d من %d",
        "%d of %d • %s" to "%d من %d • %s",
        "saved %s" to "تم توفير %s",
        "Preparing %d videos…" to "جاري تحضير %d فيديو…",
        "Compressed %d video • saved %s" to "تم ضغط فيديو واحد • تم توفير %s",
        "Compressed %d videos • saved %s" to "تم ضغط %d فيديو • تم توفير %s",
        "%d already efficient and skipped" to "تم تخطي %d لأنه فعّال بالفعل",
        "%d could not be compressed" to "تعذر ضغط %d",
        "%d video ready for other apps" to "فيديو واحد جاهز للتطبيقات الأخرى",
        "%d videos ready for other apps" to "%d فيديو جاهز للتطبيقات الأخرى",
        "%d could not be changed" to "تعذر تجهيز %d",
        "1 video" to "فيديو واحد",
        "%d videos" to "%d فيديو",

        // Collections screen
        "Organize your media" to "نظّم وسائطك",
        "Default for Snaptube" to "الافتراضية لـ Snaptube",
        "Default for videos" to "الافتراضية للفيديوهات",
        "Default for photos" to "الافتراضية للصور",
        "Default for audio" to "الافتراضية للمقاطع الصوتية",
        "Custom collection" to "مجموعة مخصصة",
        "Continue watching" to "متابعة المشاهدة",
        "Not watched yet" to "لم تُشاهد بعد",
        "Rename" to "إعادة تسمية",
        "Long-press a media card to select it, then move selected items to a collection." to "اضغط مطولًا على بطاقة وسائط لتحديدها، ثم انقل العناصر المحددة إلى مجموعة.",
        "Rename collection" to "إعادة تسمية المجموعة",
        "Delete “%s”?" to "حذف «%s»؟",
        "The collection is removed. Its media stays in Blaze and moves to its default collection or All." to "ستتم إزالة المجموعة. ستبقى وسائطها في Blaze وتنتقل إلى مجموعتها الافتراضية أو الكل.",

        // Top bar menu
        "Show SnapTube library" to "إظهار مكتبة SnapTube",
        "Open Blaze folder" to "فتح مجلد Blaze",
        "Update available (v%s)" to "يتوفر تحديث (v%s)",
        "Check for updates" to "التحقق من التحديثات",
        "Version %s" to "الإصدار %s",

        // Player controls
        "Picture in picture" to "صورة داخل صورة",
        "%d seconds" to "%d ثانية",
        "0–100% follows the system volume. 100–500% uses the app loudness boost and may distort." to "0–100% يتبع صوت النظام. 100–500% يستخدم تعزيز صوت التطبيق وقد يسبب تشويشًا.",
        "Now playing" to "جاري التشغيل",
        "Minimize player" to "تصغير المشغّل",
        "Share song" to "مشاركة الأغنية",
        "Unlike" to "إلغاء الإعجاب",
        "Like" to "إعجاب",
        "Shuffle on" to "التشغيل العشوائي مفعّل",
        "Shuffle off" to "التشغيل العشوائي متوقف",
        "Previous" to "السابق",
        "Next" to "التالي",
        "Repeat one" to "تكرار أغنية واحدة",
        "Repeat all" to "تكرار الكل",
        "Repeat off" to "إيقاف التكرار",
        "Album art" to "غلاف الألبوم",
        "No lyrics available" to "لا توجد كلمات متاحة",
        "Download captions with this song to see lyrics here." to "نزّل ترجمة هذه الأغنية لعرض الكلمات هنا.",

        // Update dialog and updater messages
        "Improvements and bug fixes." to "تحسينات وإصلاحات للأخطاء.",
        "Ready to install" to "جاهز للتثبيت",
        "What's new" to "الجديد",
        "Close update screen" to "إغلاق شاشة التحديث",
        "The update has been downloaded and verified. Tap Install update to finish." to "تم تنزيل التحديث والتحقق منه. اضغط على تثبيت التحديث للإنهاء.",
        "Google Play may scan the update" to "قد يظهر فحص من Google Play",
        "Because Blaze is not from the Play Store, Android may show a Play Protect scan or warning before installing." to "لأن Blaze مش متثبت من متجر Google Play، ممكن أندرويد يعرض شاشة فحص أو تحذير من Play Protect قبل التثبيت.",
        "Blaze checks that the update is signed with the same key as your installed app. If asked, tap Scan app; if the install option is hidden, open More details and choose Install anyway. You do not need to turn off Play Protect." to "Blaze بيتأكد إن التحديث موقّع بنفس مفتاح النسخة المثبتة عندك. لو ظهرت شاشة فحص اضغط على زر الفحص وكمّل. ولو خيار التثبيت مش ظاهر، افتح «مزيد من التفاصيل» واختار «التثبيت على أي حال». مش محتاج تقفل حماية Play Protect. ولو ظهرت رسالة إن التطبيق ضار، متكمّلش التثبيت.",
        "Download size: %s" to "حجم التنزيل: %s",
        "Install update" to "تثبيت التحديث",
        "Could not check for updates. Check your internet connection." to "تعذر التحقق من التحديثات. تحقق من اتصالك بالإنترنت.",
        "Blaze is up to date" to "Blaze محدّث بالفعل",
        "Downloads are unavailable on this device. Try again." to "التنزيلات غير متاحة على هذا الجهاز. حاول مرة أخرى.",
        "Could not start the download. Check your connection and try again." to "تعذر بدء التنزيل. تحقق من اتصالك وحاول مرة أخرى.",
        "Download interrupted. Check your connection and try again." to "انقطع التنزيل. تحقق من اتصالك وحاول مرة أخرى.",
        "The downloaded file failed verification. Tap Try again." to "فشل التحقق من الملف الذي تم تنزيله. اضغط على إعادة المحاولة.",
        "Not enough storage space for the update." to "لا توجد مساحة تخزين كافية للتحديث.",
        "Storage is unavailable. Free up space and try again." to "التخزين غير متاح. حرّر مساحة وحاول مرة أخرى.",
        "Could not save the update. Tap Try again." to "تعذر حفظ التحديث. اضغط على إعادة المحاولة.",
        "Download failed. Tap Try again." to "فشل التنزيل. اضغط على إعادة المحاولة.",
        "Could not open the update. Open Downloads and tap the Blaze update file." to "تعذر فتح التحديث. افتح التنزيلات واضغط على ملف تحديث Blaze.",

        // Share sheet
        "No supported YouTube, TikTok or Instagram link was shared." to "لم يتم مشاركة رابط مدعوم من YouTube أو TikTok أو Instagram.",
        "No Arabic or English captions were available. The download will continue without captions." to "لم تتوفر ترجمات عربية أو إنجليزية. سيستمر التنزيل بدون ترجمات.",
        "No Arabic or English captions are available. The download will continue without captions." to "لا تتوفر ترجمات عربية أو إنجليزية. سيستمر التنزيل بدون ترجمات.",
        "Download photo" to "تنزيل الصورة",
        "Download %d photos" to "تنزيل %d صورة",
        "Download video" to "تنزيل فيديو",
        "Download audio" to "تنزيل الصوت",
        "Download 720p" to "تنزيل بجودة 720p",
        "Could not read this link" to "تعذر قراءة هذا الرابط",
        "1 photo will be saved to Blaze." to "سيتم حفظ صورة واحدة في Blaze.",
        "%d photos will be saved to Blaze." to "سيتم حفظ %d صورة في Blaze.",
        "Best available audio • M4A" to "أفضل صوت متاح • M4A",
        "Not available for this video" to "غير متاحة لهذا الفيديو",
        "Arabic and English only • used as lyrics" to "العربية والإنجليزية فقط • تُستخدم ككلمات",
        "Arabic and English only" to "العربية والإنجليزية فقط",
        "Arabic" to "العربية",
        "English" to "الإنجليزية",

        // Downloader and compression error details
        "Reading the video timed out. Try again." to "انتهت مهلة قراءة الفيديو. حاول مرة أخرى.",
        "Could not create the Blaze folder" to "تعذر إنشاء مجلد Blaze",
        "Could not create temporary folder" to "تعذر إنشاء المجلد المؤقت",
        "This Instagram post has no downloadable photos" to "لا تحتوي منشورة Instagram هذه على صور قابلة للتنزيل",
        "Download finished but no video file was produced" to "اكتمل التنزيل لكن لم يتم إنتاج ملف فيديو",
        "Download finished but no audio file was produced" to "اكتمل التنزيل لكن لم يتم إنتاج ملف صوتي",
        "Captions could not be downloaded" to "تعذر تنزيل الترجمات",
        "No Arabic or English SRT track was returned" to "لم يتم إرجاع أي مسار ترجمة SRT عربي أو إنجليزي",
        "Download failed" to "فشل التنزيل",
        "the Blaze folder" to "مجلد Blaze",

        // Nearby media transfer
        "Media transfer" to "نقل الميديا",
        "Nearby transfer" to "النقل القريب",
        "Transfer results" to "نتائج النقل",
        "Nearby transfer and receive progress" to "تقدّم النقل والاستقبال القريب",
        "Completed nearby transfers" to "عمليات النقل القريب المكتملة",
        "Transferred files" to "الملفات المنقولة",
        "Received from nearby devices" to "مستلمة من الأجهزة القريبة",
        "Send" to "إرسال",
        "Receive" to "استقبال",
        "Choose from your collections" to "اختر من مجموعاتك",
        "Choose media" to "اختر الوسائط",
        "No media to send" to "لا توجد وسائط للإرسال",
        "%d files selected" to "تم تحديد %d ملف",
        "Select files" to "اختر الملفات",
        "Selected: %d files • %s" to "المحدد: %d ملف • %s",
        "Choose a nearby device" to "اختر جهازًا قريبًا",
        "Searching for nearby devices…" to "جاري البحث عن أجهزة قريبة…",
        "Make sure both phones are on the same Wi-Fi or hotspot." to "تأكد أن الجهازين على نفس شبكة الواي فاي أو الهوتسبوت.",
        "Nearby devices will appear here." to "ستظهر الأجهزة القريبة هنا.",
        "Scan QR code" to "مسح رمز QR",
        "Scan the receiver's QR code" to "امسح رمز QR الظاهر على جهاز الاستقبال",
        "Invalid Blaze QR code" to "رمز QR الخاص بـ Blaze غير صالح",
        "Camera permission is needed to scan the QR code" to "يلزم إذن الكاميرا لمسح رمز QR",
        "Trusted device" to "جهاز موثوق",
        "Tap to send" to "اضغط للإرسال",
        "Edit selection" to "تعديل الاختيار",
        "Back to selection" to "الرجوع للاختيار",
        "Change selection" to "تغيير الاختيار",
        "Local network access" to "الوصول للشبكة المحلية",
        "Android needs local network access to find nearby Blaze devices and receive media. Nothing leaves your Wi-Fi or hotspot." to "يحتاج أندرويد إلى إذن الشبكة المحلية للعثور على أجهزة Blaze القريبة واستقبال الوسائط. لا شيء يخرج خارج شبكة الواي فاي أو الهوتسبوت.",
        "Grant local network access" to "السماح بالشبكة المحلية",
        "Open app settings" to "فتح إعدادات التطبيق",
        "Local network permission is required for nearby transfer." to "إذن الشبكة المحلية مطلوب للنقل القريب.",
        "Ready to receive" to "جاهز للاستقبال",
        "Waiting for a nearby device to send media." to "بانتظار جهاز قريب لإرسال الوسائط.",
        "Keep this screen open while the other device finds you." to "اترك هذه الشاشة مفتوحة لحد ما الجهاز التاني يلاقيك.",
        "Or let the sender scan this QR code." to "أو خلّي جهاز المرسل يمسح رمز QR ده.",
        "Receive QR code" to "رمز QR للاستقبال",
        "Starting receive…" to "جاري تشغيل الاستقبال…",
        "Connect to the same Wi-Fi or hotspot" to "اتصل بنفس شبكة الواي فاي أو الهوتسبوت",
        "Could not start receiving" to "تعذر تشغيل الاستقبال",
        "Incoming transfer request" to "طلب نقل وارد",
        "%s wants to send %d files" to "%s عايز يبعت %d ملف",
        "Match this code on both devices" to "طابق الكود ده على الجهازين",
        "The sender should show the same code." to "لازم يظهر نفس الكود عند المرسل.",
        "Sender code" to "كود المرسل",
        "Accept" to "قبول",
        "Reject" to "رفض",
        "Incoming transfers" to "عمليات النقل الواردة",
        "Waiting for approval" to "بانتظار الموافقة",
        "Waiting for the other device to accept…" to "بانتظار موافقة الجهاز الآخر…",
        "Show this code on the other device" to "اعرض الكود ده على الجهاز الآخر",
        "Preparing transfer…" to "جاري تجهيز النقل…",
        "Paused" to "متوقف مؤقتًا",
        "Reconnecting…" to "جاري إعادة الاتصال…",
        "Verifying files…" to "جاري التحقق من الملفات…",
        "Transfer complete" to "اكتمل النقل",
        "Transfer failed" to "فشل النقل",
        "Canceled" to "ملغي",
        "Receiving from %s" to "الاستقبال من %s",
        "Sending to %s" to "الإرسال إلى %s",
        "%d%%" to "%d%%",
        "%d%% • %s/s" to "%d%% • %s/ث",
        "%d%% • %s of %s" to "%d%% • %s من %s",
        "%d of %d files" to "%d من %d ملف",
        "Cancel transfer" to "إلغاء النقل",
        "Resume" to "استئناف",
        "Dismiss" to "إغلاق",
        "Incoming files" to "ملفات واردة",
        "Sent files" to "ملفات مرسلة",
        "Open collection" to "فتح المجموعة",
        "%d files" to "%d ملف",
        "1 file" to "ملف واحد",
        "Files received from %s" to "تم استلام ملفات من %s",
        "Files sent to %s" to "تم إرسال ملفات إلى %s",
        "File" to "ملف",
        "No files selected" to "لم يتم اختيار ملفات",
        "Too many files" to "عدد الملفات كبير جدًا",
        "Invalid file" to "ملف غير صالح",
        "Invalid transfer request" to "طلب نقل غير صالح",
        "Protocol version not supported" to "إصدار البروتوكول غير مدعوم",
        "Identity mismatch" to "تعذر التحقق من هوية الجهاز",
        "Not enough storage space" to "لا توجد مساحة تخزين كافية",
        "Receiver is not available" to "جهاز الاستقبال غير متاح",
        "Connection interrupted" to "انقطع الاتصال",
        "Could not connect" to "تعذر الاتصال بالجهاز",
        "Connection lost" to "انقطع الاتصال",
        "Invalid response" to "رد غير صالح من الجهاز",
        "Receiver declined" to "تم رفض النقل",
        "Superseded" to "تم استبدال الطلب بطلب أحدث",
        "Canceled by sender" to "تم إلغاء النقل من المرسل",
        "Canceled by receiver" to "تم إلغاء النقل من جهاز الاستقبال",
        "Incomplete transfer" to "النقل غير مكتمل",
        "File verification failed" to "فشل التحقق من الملف",
        "Could not save files" to "تعذر حفظ الملفات",
        "File changed" to "تم تغيير الملف أثناء النقل",
        "File not found" to "الملف غير موجود",
        "Request timed out" to "انتهت مهلة الطلب",
        "Unknown message" to "رسالة غير معروفة",
        "Session not available" to "الجلسة غير متاحة",
        "Transferring…" to "جاري النقل…",
        "%s/s" to "%s/ث",
        "Files saved to Transferred files" to "تم حفظ الملفات في «الملفات المنقولة»",
        "+%d more" to "+%d أخرى",
        "Point the camera at the receiver's QR code." to "وجّه الكاميرا ناحية رمز QR الظاهر على جهاز الاستقبال.",
        "Selected files" to "الملفات المحددة",
        "Add more" to "إضافة المزيد",
        "Nothing selected" to "لم يتم تحديد شيء",
        "Remove" to "إزالة",
        "Drag the frame to move it. Drag a corner to resize." to "اسحب الإطار لتحريكه، واسحب أي زاوية لتغيير حجمه.",
        "Camera unavailable" to "الكاميرا غير متاحة",
        "Grant camera access" to "السماح بالكاميرا"
    )
}
