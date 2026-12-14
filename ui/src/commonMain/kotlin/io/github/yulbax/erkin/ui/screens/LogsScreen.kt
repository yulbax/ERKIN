package io.github.yulbax.erkin.ui.screens

import io.github.yulbax.erkin.ui.components.DestructiveConfirmDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yulbax.erkin.ui.components.EmptyState
import io.github.yulbax.erkin.ui.components.ScrollableLazyColumn
import io.github.yulbax.erkin.ui.platform.rememberSharer
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.util.DiagnosticsSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import io.github.yulbax.erkin.ui.components.AppDropdownMenu
import io.github.yulbax.erkin.ui.components.AppSearchBar
import io.github.yulbax.erkin.ui.theme.LocalDarkTheme
import io.github.yulbax.erkin.ui.viewmodel.LogColors
import io.github.yulbax.erkin.ui.viewmodel.LogLine
import io.github.yulbax.erkin.ui.viewmodel.LogView
import io.github.yulbax.erkin.util.LogLevel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Composable
fun Logs() {
    val diagnostics = koinInject<DiagnosticsSource>()
    val sharer = rememberSharer()
    val scope = rememberCoroutineScope()
    val shareLabel = stringResource(Res.string.export_logs)

    val entries by diagnostics.feed.entries.collectAsStateWithLifecycle()
    val view = remember { LogView() }
    val visible = remember(entries, view.query, view.minLevel) { view.visible(entries) }
    val colors = if (LocalDarkTheme.current) LogColors.Dark else LogColors.Light
    var opened by remember { mutableStateOf(emptySet<Long>()) }
    var confirmClear by remember { mutableStateOf(false) }
    var following by remember { mutableStateOf(true) }
    val listState = rememberLazyListState()
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }
            .collect { (scrolling, canScrollForward) -> if (scrolling) following = !canScrollForward }
    }
    LaunchedEffect(visible.lastOrNull()?.sequence) {
        if (following && visible.isNotEmpty()) listState.scrollToItem(visible.lastIndex)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AppSearchBar(
            query = view.query,
            onQueryChange = view::search,
            placeholder = stringResource(Res.string.logs_search),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            trailing = { LevelFilter(view.minLevel, view::showFrom) }
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                onClick = {
                    scope.launch {
                        sharer.shareFile(
                            prefix = "erkin-log",
                            extension = "txt",
                            mimeType = "text/plain",
                            content = diagnostics.collect(),
                            title = shareLabel
                        )
                    }
                }
            ) {
                Icon(Icons.Filled.Share, contentDescription = null)
                Text(stringResource(Res.string.share), modifier = Modifier.padding(start = 8.dp))
            }
            Spacer(Modifier.weight(1f))
            OutlinedIconButton(
                onClick = { confirmClear = true },
                colors = IconButtonDefaults.outlinedIconButtonColors(contentColor = MaterialTheme.colorScheme.error),
                border = ButtonDefaults.outlinedButtonBorder()
            ) {
                Icon(Icons.Filled.DeleteSweep, contentDescription = stringResource(Res.string.logs_clear))
            }
        }

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            Box(Modifier.fillMaxSize()) {
                if (visible.isEmpty()) {
                    EmptyState(stringResource(Res.string.logs_empty), Modifier.align(Alignment.Center))
                }
                SelectionContainer {
                    ScrollableLazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 24.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(visible, key = { it.sequence }) { line ->
                            LogRow(line, colors, open = line.sequence in opened) {
                                opened = if (line.sequence in opened) opened - line.sequence else opened + line.sequence
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmClear) {
        DestructiveConfirmDialog(
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                scope.launch { diagnostics.clear() }
            },
            confirmLabel = stringResource(Res.string.logs_clear),
            title = { Text(stringResource(Res.string.logs_clear_title)) },
            text = { Text(stringResource(Res.string.logs_clear_message)) }
        )
    }
}

@Composable
private fun LogRow(line: LogLine, colors: LogColors, open: Boolean, onToggle: () -> Unit) {
    val style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (line.multiline) Modifier.clickable(onClick = onToggle) else Modifier)
    ) {
        Text(line.level.symbol, style = style, fontWeight = FontWeight.Bold, color = rgb(colors.level(line.level)))
        Text(line.time, style = style, color = rgb(colors.time))
        Text(
            text = if (open) line.full else line.summary,
            style = style,
            color = rgb(colors.message(line.level)),
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun LevelFilter(level: LogLevel, onSelect: (LogLevel) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }) {
            Icon(
                Icons.Filled.FilterList,
                contentDescription = stringResource(Res.string.logs_level_cd),
                tint = if (level == LogLevel.INFO) LocalContentColor.current else MaterialTheme.colorScheme.primary
            )
        }
        AppDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            LogLevel.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.filterLabel()) },
                    trailingIcon = { if (option == level) Icon(Icons.Filled.Check, contentDescription = null) },
                    onClick = {
                        menu = false
                        onSelect(option)
                    }
                )
            }
        }
    }
}

@Composable
private fun LogLevel.filterLabel(): String = stringResource(
    when (this) {
        LogLevel.INFO -> Res.string.logs_level_all
        LogLevel.WARN -> Res.string.logs_level_warning
        LogLevel.ERROR -> Res.string.logs_level_error
    }
)

private fun rgb(value: Int): Color = Color(OPAQUE or value.toLong())

private const val OPAQUE = 0xFF000000
