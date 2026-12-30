package com.hamzah.blaze.i18n

import org.junit.Assert.assertEquals
import org.junit.Test

class BlazeI18nTest {
    @Test
    fun coreScreensHaveArabicTranslations() {
        assertEquals("الوسائط", BlazeStrings.arabic("Media"))
        assertEquals("المجموعات", BlazeStrings.arabic("Collections"))
        assertEquals("إلغاء", BlazeStrings.arabic("Cancel"))
        assertEquals("حذف", BlazeStrings.arabic("Delete"))
        assertEquals("الإصدار %s", BlazeStrings.arabic("Version %s"))
        assertEquals("التحقق من التحديثات", BlazeStrings.arabic("Check for updates"))
        assertEquals("لا توجد كلمات متاحة", BlazeStrings.arabic("No lyrics available"))
        assertEquals("جاري التشغيل", BlazeStrings.arabic("Now playing"))
        assertEquals(
            "قد يظهر فحص من Google Play",
            BlazeStrings.arabic("Google Play may scan the update")
        )
        assertEquals(
            "Blaze بيتأكد إن التحديث موقّع بنفس مفتاح النسخة المثبتة عندك. لو ظهرت شاشة فحص اضغط على زر الفحص وكمّل. ولو خيار التثبيت مش ظاهر، افتح «مزيد من التفاصيل» واختار «التثبيت على أي حال». مش محتاج تقفل حماية Play Protect. ولو ظهرت رسالة إن التطبيق ضار، متكمّلش التثبيت.",
            BlazeStrings.arabic(
                "Blaze checks that the update is signed with the same key as your installed app. " +
                    "If asked, tap Scan app; if the install option is hidden, open More details and " +
                    "choose Install anyway. You do not need to turn off Play Protect."
            )
        )
    }

    @Test
    fun dynamicMessagesKeepTheirPlaceholders() {
        assertEquals("تم تحديد %d", BlazeStrings.arabic("%d selected"))
        assertEquals("نقل العناصر المحددة (%d)", BlazeStrings.arabic("Move %d item(s)"))
        assertEquals("حذف «%s»؟", BlazeStrings.arabic("Delete “%s”?"))
        assertEquals("غير مترجم", BlazeStrings.arabic("غير مترجم"))
    }

    @Test
    fun enginePrefixesAreTranslated() {
        assertEquals(
            "تم تنزيل الوسائط، لكن الترجمات لم تكن متاحة: سبب",
            BlazeStrings.arabic("Media downloaded, but captions were unavailable: سبب")
        )
        assertEquals(
            "تم تنزيل 2 من أصل 4 صور فقط.",
            BlazeStrings.arabic("Only 2 of 4 photos could be downloaded.")
        )
    }
}
