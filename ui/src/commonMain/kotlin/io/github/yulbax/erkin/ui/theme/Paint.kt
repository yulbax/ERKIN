package io.github.yulbax.erkin.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class Paint(val start: Color, val end: Color, val content: Color) {
    companion object {
        fun solid(color: Color, content: Color): Paint = Paint(color, color, content)
    }
}

@Immutable
class ConnectedPaints(val card: Paint, val power: Paint)

val LocalConnectedPaints = staticCompositionLocalOf<ConnectedPaints?> { null }
