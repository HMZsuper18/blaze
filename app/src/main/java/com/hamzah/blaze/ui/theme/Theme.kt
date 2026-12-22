package com.hamzah.blaze.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.PlatformTextStyle

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BlazeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialExpressiveTheme(
        colorScheme = if (darkTheme) BlazeDarkColorScheme else BlazeLightColorScheme,
        motionScheme = MotionScheme.expressive(),
        shapes = BlazeShapes,
        typography = BlazeTypography,
        content = {
            CompositionLocalProvider(
                LocalTextStyle provides LocalTextStyle.current.copy(
                    fontFamily = BlazeFontFamily,
                    platformStyle = PlatformTextStyle(includeFontPadding = true)
                ),
                content = content
            )
        }
    )
}
