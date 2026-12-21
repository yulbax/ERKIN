package io.github.yulbax.erkin.ui.screens.apps

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.ui.components.AppIcon
import io.github.yulbax.erkin.ui.components.ListHeader
import io.github.yulbax.erkin.ui.components.ScrollableLazyColumn
import io.github.yulbax.erkin.ui.components.rememberNestedFocus
import io.github.yulbax.erkin.ui.platform.HoverHint
import io.github.yulbax.erkin.ui.platform.revealInFolder
import io.github.yulbax.erkin.ui.res.Res
import io.github.yulbax.erkin.ui.res.apps_inherited_from
import io.github.yulbax.erkin.ui.res.apps_other_programs
import io.github.yulbax.erkin.ui.viewmodel.AppInfo
import io.github.yulbax.erkin.ui.viewmodel.AppRowMode
import io.github.yulbax.erkin.ui.viewmodel.AppsMode
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Duration.Companion.milliseconds

@Composable
internal fun AppsList(
    apps: List<AppInfo>,
    programs: List<AppInfo>,
    mode: AppsMode,
    choices: ServerChoices,
    revealing: String?,
    onRevealed: () -> Unit,
    onConnectionTypeChange: (AppInfo, ConnectionType) -> Unit,
    onInherit: ((AppInfo) -> Unit)?,
    onChooseServer: (AppInfo) -> Unit,
    onToggle: (String) -> Unit,
    onStartSelecting: (String) -> Unit
) {
    val listState = rememberLazyListState()
    var highlighted by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(revealing, apps, programs) {
        val index = revealing?.let { rowIndexOf(it, apps, programs) } ?: return@LaunchedEffect
        val height = snapshotFlow { listState.layoutInfo.viewportSize.height }.first { it > 0 }
        listState.scrollToItem(index, scrollOffset = -height / REVEALED_FROM_TOP)
        highlighted = revealing
        onRevealed()
    }
    LaunchedEffect(highlighted) {
        delay(HIGHLIGHT)
        highlighted = null
    }
    ScrollableLazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        sections = remember(apps) { appSections(apps) }
    ) {
        listOf(apps, programs).forEachIndexed { group, rows ->
            if (group > 0 && rows.isNotEmpty()) {
                item(key = PROGRAMS_HEADER, contentType = PROGRAMS_HEADER) { ProgramsHeader() }
            }
            items(
                count = rows.size,
                key = { rows[it].packageName },
                contentType = { "app_row" }
            ) { index ->
                val app = rows[index]
                AppRow(
                    app = app,
                    mode = mode.rowMode(app.packageName),
                    choices = choices,
                    highlighted = app.packageName == highlighted,
                    onConnectionTypeChange = { type -> onConnectionTypeChange(app, type) },
                    onInherit = onInherit?.let { inherit -> { inherit(app) } },
                    onChooseServer = { onChooseServer(app) },
                    onToggle = { onToggle(app.packageName) },
                    onStartSelecting = { onStartSelecting(app.packageName) }
                )
                if (index < rows.lastIndex) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
            }
        }
    }
}

private fun rowIndexOf(packageName: String, apps: List<AppInfo>, programs: List<AppInfo>): Int? {
    val listed = apps.indexOfFirst { it.packageName == packageName }
    if (listed >= 0) return listed
    return programs.indexOfFirst { it.packageName == packageName }.takeIf { it >= 0 }?.let { apps.size + 1 + it }
}

private const val PROGRAMS_HEADER = "path_programs_header"
private const val REVEALED_FROM_TOP = 3
private val HIGHLIGHT = 1_500.milliseconds
private const val HIGHLIGHT_FADE_MS = 400

@Composable
internal fun ProgramsHeader() {
    ListHeader(stringResource(Res.string.apps_other_programs), Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppRow(
    app: AppInfo,
    mode: AppRowMode,
    choices: ServerChoices,
    highlighted: Boolean,
    onConnectionTypeChange: (ConnectionType) -> Unit,
    onInherit: (() -> Unit)?,
    onChooseServer: () -> Unit,
    onToggle: () -> Unit,
    onStartSelecting: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val focus = rememberNestedFocus()
    val browsing = mode == AppRowMode.Browsing
    val checked = mode == AppRowMode.Selecting(checked = true)
    val highlight by animateFloatAsState(if (highlighted) 1f else 0f, tween(HIGHLIGHT_FADE_MS))

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (checked) 1f else highlight))
            .then(focus.ownerModifier)
            .combinedClickable(
                onClick = if (browsing) ({ menuOpen = true }) else onToggle,
                onLongClick = if (browsing) onStartSelecting else onToggle
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AppLeadingIcon(app, checked)

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f, fill = false)) { AppLocation(app, revealable = browsing) }
                app.inheritedFrom?.let { owner ->
                    Text(
                        text = " · " + stringResource(Res.string.apps_inherited_from, owner),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Box(focus.insideModifier) {
            if (app.inheritsFromLauncher) {
                InheritsButton(enabled = browsing, onClick = { menuOpen = true })
            } else {
                ChannelButton(
                    type = app.connectionType,
                    server = choices.labelFor(app),
                    enabled = browsing,
                    onClick = { menuOpen = true }
                )
            }
            ChannelMenu(
                channels = appChannelChoices,
                expanded = menuOpen && browsing,
                current = app.connectionType.takeUnless { app.inherits },
                vpnEnabled = choices.vpnEnabled,
                server = choices.menuServer(app.connectionType, app.serverId),
                onDismiss = { menuOpen = false },
                onSelect = { type ->
                    menuOpen = false
                    if (type != app.connectionType || app.inherits) onConnectionTypeChange(type)
                },
                inherit = onInherit?.let { inherit ->
                    InheritChoice(selected = app.inherits) {
                        menuOpen = false
                        if (!app.inherits) inherit()
                    }
                },
                onChooseServer = {
                    menuOpen = false
                    onChooseServer()
                }
            )
        }
    }
}

@Composable
private fun AppLeadingIcon(app: AppInfo, checked: Boolean) {
    if (!checked) {
        AppIcon(app.packageName, app.path, app.name, 40.dp, Modifier.padding(end = 12.dp))
        return
    }
    Box(
        modifier = Modifier
            .padding(end = 12.dp)
            .size(40.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Filled.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
    }
}

@Composable
private fun AppLocation(app: AppInfo, revealable: Boolean) {
    val location = app.path ?: app.packageName
    var truncated by remember(location) { mutableStateOf(false) }
    val reveal = revealInFolder?.takeIf { app.path != null && revealable }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    HoverHint(text = location, enabled = truncated) {
        Text(
            text = location,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textDecoration = if (reveal != null && hovered) TextDecoration.Underline else null,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { truncated = it.hasVisualOverflow },
            modifier = if (reveal != null) {
                Modifier.clickable(interactionSource = interaction, indication = null) { reveal(location) }
            } else {
                Modifier
            }
        )
    }
}
