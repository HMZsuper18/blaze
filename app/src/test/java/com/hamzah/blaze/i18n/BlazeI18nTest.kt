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
        assertEquals("نقل", BlazeStrings.arabic("Move"))
        assertEquals("فك الضغط", BlazeStrings.arabic("Decompress"))
        assertEquals("الإصدار %s", BlazeStrings.arabic("Version %s"))
        assertEquals("التحقق من التحديثات", BlazeStrings.arabic("Check for updates"))
        assertEquals("لا توجد كلمات متاحة", BlazeStrings.arabic("No lyrics available"))
        assertEquals("جاري التشغيل", BlazeStrings.arabic("Now playing"))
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
