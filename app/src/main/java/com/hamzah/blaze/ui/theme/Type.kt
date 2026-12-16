package com.hamzah.blaze.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.hamzah.blaze.R

val BlazeFontFamily = FontFamily(
    Font(R.font.tajawal_regular, FontWeight.Normal),
    Font(R.font.tajawal_medium, FontWeight.Medium),
    Font(R.font.tajawal_bold, FontWeight.SemiBold),
    Font(R.font.tajawal_bold, FontWeight.Bold),
    Font(R.font.tajawal_extrabold, FontWeight.ExtraBold)
)

private fun TextStyle.tajawal() = copy(fontFamily = BlazeFontFamily)

private val Default = Typography()

val BlazeTypography = Typography(
    displayLarge = Default.displayLarge.tajawal(),
    displayMedium = Default.displayMedium.tajawal(),
    displaySmall = Default.displaySmall.tajawal(),
    headlineLarge = Default.headlineLarge.tajawal(),
    headlineMedium = Default.headlineMedium.tajawal(),
    headlineSmall = Default.headlineSmall.copy(
        fontWeight = FontWeight.SemiBold,
        fontFamily = BlazeFontFamily
    ),
    titleLarge = Default.titleLarge.copy(
        fontWeight = FontWeight.SemiBold,
        fontFamily = BlazeFontFamily
    ),
    titleMedium = Default.titleMedium.copy(
        fontWeight = FontWeight.SemiBold,
        fontFamily = BlazeFontFamily
    ),
    titleSmall = Default.titleSmall.copy(
        fontWeight = FontWeight.SemiBold,
        fontFamily = BlazeFontFamily
    ),
    bodyLarge = Default.bodyLarge.tajawal(),
    bodyMedium = Default.bodyMedium.tajawal(),
    bodySmall = Default.bodySmall.tajawal(),
    labelLarge = Default.labelLarge.tajawal(),
    labelMedium = Default.labelMedium.tajawal(),
    labelSmall = Default.labelSmall.tajawal()
)
