package io.github.yulbax.erkin.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import io.github.yulbax.erkin.data.Palette

internal class PaletteVariant(val scheme: ColorScheme, val connected: ConnectedPaints)

private class Neutrals(
    val base: Color,
    val mantle: Color,
    val crust: Color,
    val surface0: Color,
    val surface1: Color,
    val overlay: Color,
    val subtext: Color,
    val text: Color
)

private class Accents(
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val error: Color,
    val power: Pair<Color, Color>,
    val card: Pair<Color, Color>
)

private class ReadyPalette(val light: PaletteVariant, val dark: PaletteVariant) {
    fun variant(dark: Boolean): PaletteVariant = if (dark) this.dark else light
}

internal fun Palette.variant(dark: Boolean): PaletteVariant? = when (this) {
    Palette.SYSTEM -> null
    Palette.CATPPUCCIN -> ReadyPalettes.catppuccin.variant(dark)
    Palette.TOKYO_NIGHT -> ReadyPalettes.tokyoNight.variant(dark)
    Palette.NORD -> ReadyPalettes.nord.variant(dark)
    Palette.GRUVBOX -> ReadyPalettes.gruvbox.variant(dark)
    Palette.ROSE_PINE -> ReadyPalettes.rosePine.variant(dark)
    Palette.DRACULA -> ReadyPalettes.dracula.variant(dark)
    Palette.NEON_SUNSET -> ReadyPalettes.neonSunset.variant(dark)
}

private object ReadyPalettes {
    val catppuccin by lazy {
        ReadyPalette(
            light = variant(
                dark = false,
                Neutrals(rgb(0xEFF1F5), rgb(0xE6E9EF), rgb(0xDCE0E8), rgb(0xCCD0DA), rgb(0xBCC0CC), rgb(0x8C8FA1), rgb(0x6C6F85), rgb(0x4C4F69)),
                Accents(rgb(0x8839EF), rgb(0xEA76CB), rgb(0x179299), rgb(0xD20F39), rgb(0x8839EF) to rgb(0xEA76CB), rgb(0x1E66F5) to rgb(0x7287FD))
            ),
            dark = variant(
                dark = true,
                Neutrals(rgb(0x1E1E2E), rgb(0x181825), rgb(0x11111B), rgb(0x313244), rgb(0x45475A), rgb(0x7F849C), rgb(0xA6ADC8), rgb(0xCDD6F4)),
                Accents(rgb(0xCBA6F7), rgb(0xF5C2E7), rgb(0x94E2D5), rgb(0xF38BA8), rgb(0xCBA6F7) to rgb(0xF5C2E7), rgb(0x89B4FA) to rgb(0xB4BEFE))
            )
        )
    }

    val tokyoNight by lazy {
        ReadyPalette(
            light = variant(
                dark = false,
                Neutrals(rgb(0xE1E2E7), rgb(0xD9DAE2), rgb(0xD0D5E3), rgb(0xC4C8DA), rgb(0xB6BBD2), rgb(0x848CB5), rgb(0x6172B0), rgb(0x3760BF)),
                Accents(rgb(0x2E7DE9), rgb(0x9854F1), rgb(0x007197), rgb(0xF52A65), rgb(0x9854F1) to rgb(0x7847BD), rgb(0x007197) to rgb(0x2E7DE9))
            ),
            dark = variant(
                dark = true,
                Neutrals(rgb(0x1A1B26), rgb(0x16161E), rgb(0x101014), rgb(0x292E42), rgb(0x3B4261), rgb(0x565F89), rgb(0xA9B1D6), rgb(0xC0CAF5)),
                Accents(rgb(0x7AA2F7), rgb(0xBB9AF7), rgb(0x7DCFFF), rgb(0xF7768E), rgb(0xBB9AF7) to rgb(0x9D7CD8), rgb(0x7DCFFF) to rgb(0x7AA2F7))
            )
        )
    }

    val nord by lazy {
        ReadyPalette(
            light = variant(
                dark = false,
                Neutrals(rgb(0xECEFF4), rgb(0xE5E9F0), rgb(0xD8DEE9), rgb(0xCBD2DE), rgb(0xBAC3D1), rgb(0x7B8698), rgb(0x4C566A), rgb(0x2E3440)),
                Accents(rgb(0x5E81AC), rgb(0x81A1C1), rgb(0x8FBCBB), rgb(0xBF616A), rgb(0x5E81AC) to rgb(0x81A1C1), rgb(0x8FBCBB) to rgb(0x88C0D0))
            ),
            dark = variant(
                dark = true,
                Neutrals(rgb(0x2E3440), rgb(0x2A2F3A), rgb(0x242933), rgb(0x3B4252), rgb(0x434C5E), rgb(0x616E88), rgb(0xD8DEE9), rgb(0xECEFF4)),
                Accents(rgb(0x88C0D0), rgb(0x81A1C1), rgb(0x8FBCBB), rgb(0xBF616A), rgb(0x5E81AC) to rgb(0x81A1C1), rgb(0x8FBCBB) to rgb(0x88C0D0))
            )
        )
    }

    val gruvbox by lazy {
        ReadyPalette(
            light = variant(
                dark = false,
                Neutrals(rgb(0xFBF1C7), rgb(0xF2E5BC), rgb(0xEBDBB2), rgb(0xD5C4A1), rgb(0xBDAE93), rgb(0x928374), rgb(0x665C54), rgb(0x3C3836)),
                Accents(rgb(0xAF3A03), rgb(0xB57614), rgb(0x427B58), rgb(0x9D0006), rgb(0x427B58) to rgb(0x076678), rgb(0xB57614) to rgb(0xAF3A03))
            ),
            dark = variant(
                dark = true,
                Neutrals(rgb(0x282828), rgb(0x1D2021), rgb(0x141617), rgb(0x3C3836), rgb(0x504945), rgb(0x928374), rgb(0xBDAE93), rgb(0xEBDBB2)),
                Accents(rgb(0xFE8019), rgb(0xFABD2F), rgb(0x8EC07C), rgb(0xFB4934), rgb(0x8EC07C) to rgb(0x83A598), rgb(0xFABD2F) to rgb(0xFE8019))
            )
        )
    }

    val rosePine by lazy {
        ReadyPalette(
            light = variant(
                dark = false,
                Neutrals(rgb(0xFAF4ED), rgb(0xF4EDE8), rgb(0xF2E9E1), rgb(0xDFDAD9), rgb(0xCECACD), rgb(0x9893A5), rgb(0x797593), rgb(0x575279)),
                Accents(rgb(0x907AA9), rgb(0xD7827E), rgb(0x56949F), rgb(0xB4637A), rgb(0x907AA9) to rgb(0xD7827E), rgb(0x286983) to rgb(0x56949F))
            ),
            dark = variant(
                dark = true,
                Neutrals(rgb(0x191724), rgb(0x14121D), rgb(0x100E17), rgb(0x26233A), rgb(0x403D52), rgb(0x6E6A86), rgb(0x908CAA), rgb(0xE0DEF4)),
                Accents(rgb(0xC4A7E7), rgb(0xEBBCBA), rgb(0x9CCFD8), rgb(0xEB6F92), rgb(0xC4A7E7) to rgb(0xEBBCBA), rgb(0x31748F) to rgb(0x9CCFD8))
            )
        )
    }

    val dracula by lazy {
        ReadyPalette(
            light = variant(
                dark = false,
                Neutrals(rgb(0xFFFBEB), rgb(0xF6F2DF), rgb(0xEDE8D3), rgb(0xDEDBD0), rgb(0xCFCFDE), rgb(0x635D97), rgb(0x4C4A63), rgb(0x1F1F1F)),
                Accents(rgb(0x644AC9), rgb(0xA3144D), rgb(0x036A96), rgb(0xCB3A2A), rgb(0xA3144D) to rgb(0x644AC9), rgb(0x644AC9) to rgb(0x036A96))
            ),
            dark = variant(
                dark = true,
                Neutrals(rgb(0x282A36), rgb(0x21222C), rgb(0x191A21), rgb(0x343746), rgb(0x44475A), rgb(0x6272A4), rgb(0xBFBFCF), rgb(0xF8F8F2)),
                Accents(rgb(0xBD93F9), rgb(0xFF79C6), rgb(0x8BE9FD), rgb(0xFF5555), rgb(0xFF79C6) to rgb(0xBD93F9), rgb(0xBD93F9) to rgb(0x8BE9FD))
            )
        )
    }

    val neonSunset by lazy {
        ReadyPalette(
            light = variant(
                dark = false,
                Neutrals(rgb(0xFFF5F0), rgb(0xFDEDE8), rgb(0xF9E3E0), rgb(0xF2D6DA), rgb(0xE6C3CF), rgb(0x8E6A9A), rgb(0x5E3E72), rgb(0x2A1040)),
                Accents(rgb(0x7B208F), rgb(0xC9349B), rgb(0xD9651F), rgb(0xC62839), rgb(0xC9349B) to rgb(0xFF9B55), rgb(0x7B208F) to rgb(0xF36A78))
            ),
            dark = variant(
                dark = true,
                Neutrals(rgb(0x1A0B2E), rgb(0x140824), rgb(0x0E051A), rgb(0x2A1446), rgb(0x3B146B), rgb(0x8A6FA8), rgb(0xC9B6DE), rgb(0xF3E9FF)),
                Accents(rgb(0xF36A78), rgb(0xFF9B55), rgb(0xC9349B), rgb(0xFF4D6D), rgb(0xFF9B55) to rgb(0xFFB458), rgb(0x7B208F) to rgb(0xF36A78))
            )
        )
    }
}

private const val CONTAINER_TINT = 0.3f
private const val ON_CONTAINER_TINT = 0.35f

private fun variant(dark: Boolean, n: Neutrals, a: Accents): PaletteVariant {
    val ink = if (dark) n.crust else n.text
    val paper = if (dark) n.text else n.base
    fun on(color: Color) = readableOn(paper, ink, listOf(color))
    fun container(color: Color) = lerp(n.base, color, CONTAINER_TINT)
    fun onContainer(color: Color) = lerp(color, n.text, ON_CONTAINER_TINT)
    fun gradient(stops: Pair<Color, Color>) = Paint(stops.first, stops.second, readableOn(paper, ink, stops.toList()))

    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = a.primary,
        onPrimary = on(a.primary),
        primaryContainer = container(a.primary),
        onPrimaryContainer = onContainer(a.primary),
        inversePrimary = a.primary,
        secondary = a.secondary,
        onSecondary = on(a.secondary),
        secondaryContainer = container(a.secondary),
        onSecondaryContainer = onContainer(a.secondary),
        tertiary = a.tertiary,
        onTertiary = on(a.tertiary),
        tertiaryContainer = container(a.tertiary),
        onTertiaryContainer = onContainer(a.tertiary),
        background = n.base,
        onBackground = n.text,
        surface = n.base,
        onSurface = n.text,
        surfaceVariant = n.surface0,
        onSurfaceVariant = n.subtext,
        surfaceTint = a.primary,
        inverseSurface = n.text,
        inverseOnSurface = n.base,
        error = a.error,
        onError = on(a.error),
        errorContainer = container(a.error),
        onErrorContainer = onContainer(a.error),
        outline = n.overlay,
        outlineVariant = n.surface1,
        surfaceBright = if (dark) n.surface1 else n.base,
        surfaceDim = if (dark) n.crust else n.surface1,
        surfaceContainerLowest = if (dark) n.crust else lerp(n.base, Color.White, 0.6f),
        surfaceContainerLow = if (dark) n.mantle else lerp(n.base, n.mantle, 0.5f),
        surfaceContainer = if (dark) lerp(n.base, n.surface0, 0.5f) else n.mantle,
        surfaceContainerHigh = if (dark) n.surface0 else n.crust,
        surfaceContainerHighest = if (dark) n.surface1 else n.surface0
    )
    return PaletteVariant(scheme, ConnectedPaints(card = gradient(a.card), power = gradient(a.power)))
}

private fun rgb(value: Int): Color = Color(0xFF000000.toInt() or value)
