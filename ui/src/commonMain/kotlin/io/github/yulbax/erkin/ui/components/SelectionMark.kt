package io.github.yulbax.erkin.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

@Composable
internal fun BoxScope.SelectionMark() {
    Box(Modifier.matchParentSize().padding(start = SELECTION_MARK_START, top = MARK_SHORTER_BY, bottom = MARK_SHORTER_BY)) {
        Box(
            Modifier
                .width(SELECTION_MARK_WIDTH)
                .fillMaxHeight()
                .clip(RoundedCornerShape(SELECTION_MARK_WIDTH / 2))
                .background(MaterialTheme.colorScheme.primary)
        )
    }
}

internal val SELECTION_MARK_START = 8.dp
internal val SELECTION_MARK_WIDTH = 4.dp
private val MARK_SHORTER_BY = 12.dp
