package io.github.yulbax.erkin.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.Alignment
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import io.github.yulbax.erkin.ui.res.Res
import io.github.yulbax.erkin.ui.res.back
import org.jetbrains.compose.resources.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.animation.core.animate
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Velocity
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.zIndex

@Composable
fun PickerSheet(
    title: String,
    subtitle: String?,
    searchPlaceholder: String,
    query: String,
    onQueryChange: (String) -> Unit,
    onDismiss: () -> Unit,
    content: LazyListScope.(close: (then: () -> Unit) -> Unit) -> Unit
) {
    PickerSheet(
        title = title,
        subtitle = subtitle,
        searchPlaceholder = searchPlaceholder,
        query = query,
        onQueryChange = onQueryChange,
        onDismiss = onDismiss,
        page = Unit,
        pageKey = { it },
        onBack = null
    ) { _, close -> PickerList { content(close) } }
}

@Composable
fun PickerList(state: LazyListState = rememberLazyListState(), spacing: Dp = ROW_SPACING, content: LazyListScope.() -> Unit) {
    ScrollableLazyColumn(
        state = state,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <P> PickerSheet(
    title: String,
    subtitle: String?,
    searchPlaceholder: String,
    query: String,
    onQueryChange: (String) -> Unit,
    onDismiss: () -> Unit,
    page: P,
    pageKey: (P) -> Any?,
    onBack: (() -> Unit)?,
    action: (@Composable () -> Unit)? = null,
    extra: (@Composable () -> Unit)? = null,
    searchable: Boolean = true,
    content: @Composable (page: P, close: (then: () -> Unit) -> Unit) -> Unit
) {
    val sheetState = expandedSheetState()
    val scope = rememberCoroutineScope()
    val close: (() -> Unit) -> Unit = { then ->
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            onDismiss()
            then()
        }
    }
    val nested = onBack != null
    val header = remember(pageKey(page)) { CollapsingHeader() }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.zIndex(-1f).nestedScroll(header)) {
            NavigationBackHandler(
                state = rememberNavigationEventState(NavigationEventInfo.None),
                isBackEnabled = nested,
                onBackCompleted = { onBack?.invoke() }
            )
            Row(
                modifier = Modifier
                    .zIndex(1f)
                    .padding(start = if (nested) 12.dp else 24.dp, end = if (action != null) 12.dp else 24.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back))
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (subtitle != null) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                action?.invoke()
            }
            extra?.let { CollapsingBox(header, it) }
            if (searchable) {
                AppSearchBar(
                    query = query,
                    onQueryChange = onQueryChange,
                    placeholder = searchPlaceholder,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(SEARCH_HEIGHT)
                )
                Spacer(Modifier.height(SEARCH_GAP))
            }
            AnimatedContent(
                targetState = page,
                contentKey = pageKey,
                transitionSpec = {
                    val towards = if (nested) 1 else -1
                    (slideInHorizontally { width -> towards * width } togetherWith slideOutHorizontally { width -> -towards * width })
                        .using(SizeTransform(clip = true))
                }
            ) { shown -> Box(Modifier.fillMaxWidth()) { content(shown, close) } }
        }
    }
}

@Composable
private fun CollapsingBox(header: CollapsingHeader, content: @Composable () -> Unit) {
    val collapsed by remember(header) { derivedStateOf { header.hidden > 0f } }
    Box(
        Modifier
            .layout { measurable, constraints ->
                val room = if (constraints.hasBoundedHeight) {
                    (constraints.maxHeight - (SEARCH_HEIGHT + SEARCH_GAP + MIN_LIST_HEIGHT).roundToPx()).coerceAtLeast(0)
                } else {
                    constraints.maxHeight
                }
                val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = room))
                header.height = placeable.height
                val hidden = header.hidden.roundToInt()
                layout(placeable.width, (placeable.height - hidden).coerceAtLeast(0)) { placeable.place(0, -hidden) }
            }
    ) {
        Box(
            Modifier.graphicsLayer {
                alpha = 1f - header.fraction
                val radius = header.fraction * COLLAPSE_BLUR.toPx()
                renderEffect = if (radius > 0f) BlurEffect(radius, radius, TileMode.Decal) else null
            }
        ) {
            content()
            if (collapsed) Box(Modifier.matchParentSize().pointerInput(Unit) {})
        }
    }
}

private val COLLAPSE_BLUR = 8.dp
internal val ROW_SPACING = 2.dp
private val SEARCH_HEIGHT = 48.dp
private val SEARCH_GAP = 8.dp
private val MIN_LIST_HEIGHT = 180.dp

private class CollapsingHeader : NestedScrollConnection {
    var height by mutableIntStateOf(0)
    var hidden by mutableFloatStateOf(0f)
    val fraction: Float get() = if (height == 0) 0f else hidden / height

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (available.y >= 0) return Offset.Zero
        val next = (hidden - available.y).coerceAtMost(height.toFloat())
        return Offset(0f, -(next - hidden)).also { hidden = next }
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (available.y <= 0) return Offset.Zero
        val next = (hidden - available.y).coerceAtLeast(0f)
        return Offset(0f, hidden - next).also { hidden = next }
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        if (hidden > 0f && hidden < height) {
            val target = if (fraction > HALF) height.toFloat() else 0f
            animate(hidden, target) { value, _ -> hidden = value }
        }
        return Velocity.Zero
    }

    private companion object {
        const val HALF = 0.5f
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun expandedSheetState(): SheetState = rememberBottomSheetState(
    initialValue = SheetValue.Hidden,
    enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
)
