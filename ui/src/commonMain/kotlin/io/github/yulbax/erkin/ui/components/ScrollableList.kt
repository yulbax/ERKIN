package io.github.yulbax.erkin.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.yulbax.erkin.ui.platform.scrollbarAlwaysVisible

@Composable
fun ScrollableLazyColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    sections: List<ScrollbarSection> = emptyList(),
    scrollbarInset: Dp = ScrollbarDefaults.Inset,
    scrollbar: Boolean = true,
    content: LazyListScope.() -> Unit
) {
    Box(modifier, propagateMinConstraints = true) {
        LazyColumn(
            state = state,
            contentPadding = if (scrollbar) contentPadding.plusScrollbarGutter() else contentPadding,
            verticalArrangement = verticalArrangement,
            horizontalAlignment = horizontalAlignment,
            content = content
        )
        if (scrollbar) Box(Modifier.matchParentSize()) {
            VerticalScrollbar(state, Modifier.align(Alignment.CenterEnd).padding(vertical = scrollbarInset), sections)
        }
    }
}

@Composable
fun ScrollableColumn(
    modifier: Modifier = Modifier,
    state: ScrollState = rememberScrollState(),
    contentModifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(modifier, propagateMinConstraints = true) {
        Column(
            modifier = Modifier.verticalScroll(state).then(contentModifier).padding(end = scrollbarGutter),
            verticalArrangement = verticalArrangement,
            horizontalAlignment = horizontalAlignment,
            content = content
        )
        Box(Modifier.matchParentSize()) {
            VerticalScrollbar(state, Modifier.align(Alignment.CenterEnd).padding(vertical = ScrollbarDefaults.Inset))
        }
    }
}

private val scrollbarGutter: Dp get() = if (scrollbarAlwaysVisible) 8.dp else 0.dp

@Composable
private fun PaddingValues.plusScrollbarGutter(): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(direction),
        top = calculateTopPadding(),
        end = calculateEndPadding(direction) + scrollbarGutter,
        bottom = calculateBottomPadding()
    )
}

object ScrollbarDefaults {
    val Inset: Dp = 8.dp
}
