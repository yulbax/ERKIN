package io.github.yulbax.erkin.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

val Purple80 = Color(0xFFD0BCFF)
val PurpleGrey80 = Color(0xFFCCC2DC)
val Pink80 = Color(0xFFEFB8C8)

val Purple40 = Color(0xFF6650a4)
val PurpleGrey40 = Color(0xFF625b71)
val Pink40 = Color(0xFF7D5260)

val StatusGreen = Color(0xFF4CAF50)
val StatusAmber = Color(0xFFFFC107)
val StatusOrange = Color(0xFFF9A825)

fun readableOn(light: Color, dark: Color, backgrounds: List<Color>): Color {
    fun worst(text: Color) = backgrounds.minOf { contrast(text, it) }
    return if (worst(dark) >= worst(light)) dark else light
}

private fun contrast(a: Color, b: Color): Float {
    val hi = maxOf(a.luminance(), b.luminance())
    val lo = minOf(a.luminance(), b.luminance())
    return (hi + 0.05f) / (lo + 0.05f)
}
