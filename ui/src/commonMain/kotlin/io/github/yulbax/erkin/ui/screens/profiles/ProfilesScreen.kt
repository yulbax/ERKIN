package io.github.yulbax.erkin.ui.screens.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.data.server.MainServer
import io.github.yulbax.erkin.ui.components.AppDropdownMenu
import io.github.yulbax.erkin.ui.components.DestructiveConfirmDialog
import io.github.yulbax.erkin.ui.components.DialogAction
import io.github.yulbax.erkin.ui.components.EditorDialog
import io.github.yulbax.erkin.ui.components.FloatingToolbar
import io.github.yulbax.erkin.ui.components.FloatingToolbarButton
import io.github.yulbax.erkin.ui.components.GroupCard
import io.github.yulbax.erkin.ui.components.IconMenuItem
import io.github.yulbax.erkin.ui.components.IconSource
import io.github.yulbax.erkin.ui.components.LabeledFrame
import io.github.yulbax.erkin.ui.components.NameField
import io.github.yulbax.erkin.ui.components.RenameDialog
import io.github.yulbax.erkin.ui.components.ScrollableColumn
import io.github.yulbax.erkin.ui.components.SourceIcon
import io.github.yulbax.erkin.ui.components.label
import io.github.yulbax.erkin.ui.components.serverName
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.screens.erkin.FilledRowButton
import io.github.yulbax.erkin.ui.screens.erkin.RowMode
import io.github.yulbax.erkin.ui.screens.erkin.ServerRowLayout
import io.github.yulbax.erkin.ui.screens.erkin.wholeGroupName
import io.github.yulbax.erkin.ui.viewmodel.ProfilesUiState
import io.github.yulbax.erkin.ui.viewmodel.ProfilesViewModel
import io.github.yulbax.erkin.ui.viewmodel.displayNames
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

private class ProfileActions(
    val onActivate: (ProfileId) -> Unit,
    val onRename: (Profile) -> Unit,
    val onDelete: (Profile) -> Unit,
    val onAdd: () -> Unit
)

@Composable
fun Profiles(viewModel: ProfilesViewModel = koinViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Profile?>(null) }
    var deleting by remember { mutableStateOf<Profile?>(null) }
    val active = state.active ?: return
    val names = state.profiles.displayNames(stringResource(Res.string.profile_default_name))
    val actions = ProfileActions(
        onActivate = viewModel::activate,
        onRename = { renaming = it },
        onDelete = { deleting = it },
        onAdd = { creating = true }
    )

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val contentsMax = maxHeight * CONTENTS_SHARE
        if (maxWidth >= TWO_PANES) {
            Row(Modifier.fillMaxSize().padding(PAGE_PADDING), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                ProfileList(state, names, actions, Modifier.weight(1f).fillMaxHeight())
                ProfileContents(active, names.getValue(active.id), state.main, Modifier.weight(1f).fillMaxHeight(), fills = true)
            }
        } else {
            Column(Modifier.fillMaxSize().padding(PAGE_PADDING), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ProfileList(state, names, actions, Modifier.fillMaxWidth().weight(1f))
                ProfileContents(active, names.getValue(active.id), state.main, Modifier.fillMaxWidth().heightIn(max = contentsMax), fills = false)
            }
        }
    }

    if (creating) {
        NewProfileDialog(
            onDismiss = { creating = false },
            onCreate = { name ->
                viewModel.create(active.id, name)
                creating = false
            }
        )
    }

    renaming?.let { profile ->
        RenameDialog(
            current = profile.name,
            placeholder = stringResource(Res.string.profile_default_name),
            onDismiss = { renaming = null },
            maxLength = Profile.MAX_NAME_LENGTH,
            mayBeBlank = false
        ) { name ->
            viewModel.rename(profile.id, name)
            renaming = null
        }
    }

    deleting?.let { profile ->
        DestructiveConfirmDialog(
            onDismiss = { deleting = null },
            onConfirm = {
                viewModel.delete(profile.id)
                deleting = null
            },
            title = { Text(stringResource(Res.string.profile_delete_title)) },
            text = { Text(stringResource(Res.string.profile_delete_message, names[profile.id].orEmpty())) }
        )
    }
}

@Composable
private fun ProfileList(state: ProfilesUiState, names: Map<ProfileId, String>, actions: ProfileActions, modifier: Modifier) {
    LabeledFrame(label = stringResource(Res.string.profiles_frame, state.profiles.size), modifier = modifier) {
        ScrollableColumn(Modifier.fillMaxSize(), contentModifier = Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            state.profiles.forEach { profile -> ProfileRow(profile, names.getValue(profile.id), actions) }
            Spacer(Modifier.height(TOOLBAR_ROOM))
        }
        FloatingToolbar(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)) {
            FloatingToolbarButton(Icons.Default.Add, stringResource(Res.string.profile_new), actions.onAdd)
        }
    }
}

@Composable
private fun ProfileRow(profile: Profile, name: String, actions: ProfileActions) {
    val apps = profile.ownChannels.size
    ServerRowLayout(
        title = name,
        subtitle = stringResource(
            Res.string.profile_summary,
            pluralStringResource(Res.plurals.profile_apps, apps, apps),
            pluralStringResource(Res.plurals.subscription_rules_count, profile.rules.size, profile.rules.size)
        ),
        isSelected = profile.active,
        mode = RowMode.Normal,
        result = null,
        testing = false,
        isBest = false,
        onClick = { actions.onActivate(profile.id) },
        onLongClick = {},
        menu = { ProfileMenu(profile, actions) }
    )
}

@Composable
private fun ProfileMenu(profile: Profile, actions: ProfileActions) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilledRowButton(onClick = { expanded = true }, modifier = Modifier.padding(horizontal = 4.dp)) {
            Icon(Icons.Default.MoreVert, contentDescription = stringResource(Res.string.more_options_cd))
        }
        AppDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            IconMenuItem(Res.string.rename, Icons.Default.DriveFileRenameOutline) {
                expanded = false
                actions.onRename(profile)
            }
            if (!profile.active) {
                IconMenuItem(Res.string.delete, Icons.Default.Delete) {
                    expanded = false
                    actions.onDelete(profile)
                }
            }
        }
    }
}

@Composable
private fun ProfileContents(profile: Profile, name: String, main: MainServer, modifier: Modifier, fills: Boolean) {
    LabeledFrame(label = stringResource(Res.string.profile_contents, name), modifier = modifier) {
        val facts: @Composable ColumnScope.() -> Unit = {
            Fact(IconSource.Vector(Icons.AutoMirrored.Filled.List), stringResource(Res.string.profile_fact_apps), profile.ownChannels.size.toString())
            Fact(IconSource.Vector(Icons.Filled.NewReleases), stringResource(Res.string.new_apps_channel), profile.newApps.label())
            Fact(IconSource.Vector(Icons.AutoMirrored.Filled.AltRoute), stringResource(Res.string.rules_title), profile.rules.size.toString())
            Fact(IconSource.Vector(Icons.Filled.Public), stringResource(Res.string.profile_fact_server), mainServerName(main))
            Text(
                text = stringResource(Res.string.profile_shared_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp)
            )
        }
        ScrollableColumn(if (fills) Modifier.fillMaxSize() else Modifier.fillMaxWidth(), contentModifier = Modifier.padding(CONTENTS_PADDING), content = facts)
    }
}

@Composable
private fun mainServerName(main: MainServer): String = when (main) {
    MainServer.None -> stringResource(Res.string.profile_no_server)
    is MainServer.Single -> serverName(main.server.name)
    is MainServer.Whole -> wholeGroupName(main.group.displayName)
}

@Composable
private fun Fact(icon: IconSource, label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
            SourceIcon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(14.dp))
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(end = 12.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
        }
    }
}

@Composable
private fun NewProfileDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    EditorDialog(
        title = stringResource(Res.string.profile_new),
        onDismiss = onDismiss,
        confirm = DialogAction(stringResource(Res.string.save), enabled = name.isNotBlank()) { onCreate(name) }
    ) {
        Text(
            text = stringResource(Res.string.profile_new_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 12.dp)
        )
        GroupCard(
            itemColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            items = listOf { NameField(name, { name = it.take(Profile.MAX_NAME_LENGTH) }) }
        )
    }
}

private val TWO_PANES = 600.dp
private val TOOLBAR_ROOM = 64.dp
private const val CONTENTS_SHARE = 0.5f
private val PAGE_PADDING = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp)
private val CONTENTS_PADDING = PaddingValues(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 12.dp)
