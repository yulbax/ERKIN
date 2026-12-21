package io.github.yulbax.erkin.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalRippleThemeConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.yulbax.erkin.data.Palette
import io.github.yulbax.erkin.ui.platform.platformColorScheme

private val DarkColorScheme = darkColorScheme(
    primary = Purple80,
    secondary = PurpleGrey80,
    tertiary = Pink80
)

private val LightColorScheme = lightColorScheme(
    primary = Purple40,
    secondary = PurpleGrey40,
    tertiary = Pink40

    
)

val LocalDarkTheme = staticCompositionLocalOf { false }

internal fun erkinColorScheme(dark: Boolean, palette: Palette, platform: ColorScheme?): ColorScheme =
    palette.variant(dark)?.scheme ?: platform ?: if (dark) DarkColorScheme else LightColorScheme

@Composable
fun ERKINTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    palette: Palette = Palette.DEFAULT,
    content: @Composable () -> Unit
) {
    val scheme = erkinColorScheme(darkTheme, palette, platformColorScheme(darkTheme))

    CompositionLocalProvider(
        LocalDarkTheme provides darkTheme,
        LocalConnectedPaints provides palette.variant(darkTheme)?.connected,
        LocalRippleThemeConfiguration provides RippleDefaults.InsetFocusRingRippleThemeConfiguration
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = erkinTypography(),
            content = content
        )
    }
}
