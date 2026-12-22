package com.hamzah.blaze.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.style.TextAlign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class BlazeTypographyTest {
    @Test
    fun everyBlazeTypographyStyleCentersItsText() {
        val defaults = Typography()
        val styles = listOf(
            "displayLarge" to (defaults.displayLarge to BlazeTypography.displayLarge),
            "displayMedium" to (defaults.displayMedium to BlazeTypography.displayMedium),
            "displaySmall" to (defaults.displaySmall to BlazeTypography.displaySmall),
            "headlineLarge" to (defaults.headlineLarge to BlazeTypography.headlineLarge),
            "headlineMedium" to (defaults.headlineMedium to BlazeTypography.headlineMedium),
            "headlineSmall" to (defaults.headlineSmall to BlazeTypography.headlineSmall),
            "titleLarge" to (defaults.titleLarge to BlazeTypography.titleLarge),
            "titleMedium" to (defaults.titleMedium to BlazeTypography.titleMedium),
            "titleSmall" to (defaults.titleSmall to BlazeTypography.titleSmall),
            "bodyLarge" to (defaults.bodyLarge to BlazeTypography.bodyLarge),
            "bodyMedium" to (defaults.bodyMedium to BlazeTypography.bodyMedium),
            "bodySmall" to (defaults.bodySmall to BlazeTypography.bodySmall),
            "labelLarge" to (defaults.labelLarge to BlazeTypography.labelLarge),
            "labelMedium" to (defaults.labelMedium to BlazeTypography.labelMedium),
            "labelSmall" to (defaults.labelSmall to BlazeTypography.labelSmall)
        )
        styles.forEach { (name, pair) ->
            val (defaultStyle, blazeStyle) = pair
            assertEquals("$name must center its text", TextAlign.Center, blazeStyle.textAlign)
            assertEquals("$name must keep the Tajawal font", BlazeFontFamily, blazeStyle.fontFamily)
            assertNotNull("$name must keep a font size", blazeStyle.fontSize)
            assertNotNull("$name must keep a line height", blazeStyle.lineHeight)
            assertEquals(
                "$name should not change the Material size baseline",
                defaultStyle.fontSize,
                blazeStyle.fontSize
            )
        }
    }
}
