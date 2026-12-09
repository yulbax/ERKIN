package io.github.yulbax.erkin.ui.screens.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yulbax.erkin.data.profile.DeviceIdentity
import io.github.yulbax.erkin.data.profile.Hwid
import io.github.yulbax.erkin.ui.components.DialogAction
import io.github.yulbax.erkin.ui.components.EditorDialog
import io.github.yulbax.erkin.ui.components.GroupCard
import io.github.yulbax.erkin.ui.components.groupItemShape
import io.github.yulbax.erkin.ui.platform.rememberCopyText
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.viewmodel.SettingsViewModel
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DeviceSection(viewModel: SettingsViewModel) {
    val hwid by viewModel.hwid.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }

    GroupCard(
        title = stringResource(Res.string.device_title),
        items = listOf { DnsListRow(stringResource(Res.string.hwid), hwidSummary(hwid)) { editing = true } }
    )

    if (editing) {
        HwidDialog(
            hwid = hwid,
            systemHwid = viewModel.systemHwid,
            onDismiss = { editing = false },
            onSave = { if (viewModel.setHwid(it)) editing = false }
        )
    }
}

@Composable
private fun hwidSummary(hwid: Hwid): String = when (hwid) {
    is Hwid.System -> stringResource(Res.string.hwid_system_summary, hwid.value)
    is Hwid.Custom -> stringResource(Res.string.hwid_custom_summary, hwid.value)
}

@Composable
private fun HwidDialog(hwid: Hwid, systemHwid: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf((hwid as? Hwid.Custom)?.value.orEmpty()) }
    val entered = text.trim()
    val invalid = entered.isNotEmpty() && !DeviceIdentity.isValidHwid(entered)
    val copy = rememberCopyText(stringResource(Res.string.hwid_copied))
    val scheme = MaterialTheme.colorScheme

    EditorDialog(
        title = stringResource(Res.string.hwid),
        onDismiss = onDismiss,
        confirm = DialogAction(stringResource(Res.string.save), enabled = !invalid) { onSave(text) },
        startActions = {
            TextButton(onClick = { text = "" }, enabled = text.isNotEmpty()) { Text(stringResource(Res.string.hwid_reset)) }
        }
    ) {
        Text(
            stringResource(Res.string.hwid_hint),
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 12.dp)
        )
        Surface(
            shape = groupItemShape(0, 1),
            color = if (invalid) scheme.error.copy(alpha = 0.12f).compositeOver(scheme.surfaceContainerHighest) else scheme.surfaceContainerHighest,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    isError = invalid,
                    label = if (invalid) ({ Text(stringResource(Res.string.hwid_invalid)) }) else null,
                    placeholder = { Text(systemHwid) },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        errorContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                        errorIndicatorColor = Color.Transparent,
                        errorTextColor = scheme.onSurface,
                        errorLabelColor = scheme.error
                    ),
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { copy(entered.ifEmpty { systemHwid }) }, enabled = !invalid) {
                    Icon(Icons.Default.ContentCopy, contentDescription = stringResource(Res.string.hwid_copy))
                }
                IconButton(onClick = { text = DeviceIdentity.randomHwid() }) {
                    Icon(Icons.Default.Refresh, contentDescription = stringResource(Res.string.hwid_generate))
                }
            }
        }
    }
}
