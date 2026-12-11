package com.leilei.vocabulary.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object LeileiColors {
    val LightPage = Color(0xFFFAF9FC)
    val LightSidebar = Color(0xFFF1EDF5)
    val LightSurface = Color(0xFFFFFFFF)
    val LightInk = Color(0xFF26202D)
    val LightMuted = Color(0xFF60576B)
    val LightLine = Color(0xFFE4DDEB)
    val LightAccent = Color(0xFF61457B)
    val LightAccentInk = Color(0xFFFFFFFF)
    val LightSelected = Color(0xFFE8DEF2)
    val LightFamiliar = Color(0xFF276146)
    val LightUnfamiliar = Color(0xFF855024)

    val DarkPage = Color(0xFF201B25)
    val DarkSidebar = Color(0xFF2B2333)
    val DarkSurface = Color(0xFF2B2531)
    val DarkInk = Color(0xFFF6EEF9)
    val DarkMuted = Color(0xFFC2B6CD)
    val DarkLine = Color(0xFF40364A)
    val DarkAccent = Color(0xFFDDC3F5)
    val DarkAccentInk = Color(0xFF271533)
    val DarkSelected = Color(0xFF443251)
    val DarkFamiliar = Color(0xFF9AD7B3)
    val DarkUnfamiliar = Color(0xFFF1C38C)
}

private val LightScheme = lightColorScheme(
    primary = LeileiColors.LightAccent,
    onPrimary = LeileiColors.LightAccentInk,
    primaryContainer = LeileiColors.LightSelected,
    onPrimaryContainer = LeileiColors.LightInk,
    background = LeileiColors.LightPage,
    onBackground = LeileiColors.LightInk,
    surface = LeileiColors.LightSurface,
    onSurface = LeileiColors.LightInk,
    surfaceVariant = LeileiColors.LightSidebar,
    onSurfaceVariant = LeileiColors.LightMuted,
    outline = LeileiColors.LightLine
)

private val DarkScheme = darkColorScheme(
    primary = LeileiColors.DarkAccent,
    onPrimary = LeileiColors.DarkAccentInk,
    primaryContainer = LeileiColors.DarkSelected,
    onPrimaryContainer = LeileiColors.DarkInk,
    background = LeileiColors.DarkPage,
    onBackground = LeileiColors.DarkInk,
    surface = LeileiColors.DarkSurface,
    onSurface = LeileiColors.DarkInk,
    surfaceVariant = LeileiColors.DarkSidebar,
    onSurfaceVariant = LeileiColors.DarkMuted,
    outline = LeileiColors.DarkLine
)

@Composable
fun LeileiVocabularyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
        content = content
    )
}
