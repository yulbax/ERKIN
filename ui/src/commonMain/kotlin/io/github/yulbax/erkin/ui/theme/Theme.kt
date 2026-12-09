package io.github.yulbax.erkin.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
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

@Composable
fun ERKINTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    palette: Palette = Palette.DEFAULT,
    content: @Composable () -> Unit
) {
    val ready = palette.variant(darkTheme)
    val scheme = ready?.scheme ?: platformColorScheme(darkTheme) ?: if (darkTheme) DarkColorScheme else LightColorScheme

    CompositionLocalProvider(LocalDarkTheme provides darkTheme, LocalConnectedPaints provides ready?.connected) {
        MaterialTheme(
            colorScheme = scheme,
            typography = erkinTypography(),
            content = content
        )
    }
}
