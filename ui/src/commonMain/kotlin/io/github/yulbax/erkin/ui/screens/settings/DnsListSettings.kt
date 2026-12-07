package io.github.yulbax.erkin.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ButtonDefaults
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
import io.github.yulbax.erkin.ui.components.DialogAction
import io.github.yulbax.erkin.ui.components.EditorDialog
import io.github.yulbax.erkin.ui.components.GroupCard
import io.github.yulbax.erkin.ui.components.SwitchRow
import io.github.yulbax.erkin.ui.components.groupItemShape
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.vpn.core.DnsList
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DnsListRow(label: String, summary: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(summary, style = MaterialTheme.typography.bodyLarge)
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun dnsSummary(addresses: List<String>, system: Boolean = false): String {
    val systemLabel = stringResource(Res.string.dns_system)
    val entries = (if (system) listOf(systemLabel) else emptyList()) + addresses
    val first = entries.firstOrNull().orEmpty()
    val rest = entries.size - 1
    return if (rest > 0) stringResource(Res.string.dns_summary_more, first, rest) else first
}

private class DnsDraftRow(val id: Int, val text: String)

@Composable
internal fun DnsListDialog(
    title: String,
    description: String,
    initial: List<String>,
    isValid: (String) -> Boolean,
    system: Boolean?,
    onDismiss: () -> Unit,
    onSave: (addresses: List<String>, system: Boolean) -> Unit
) {
    var nextId by remember { mutableStateOf(initial.size.coerceAtLeast(1)) }
    var rows by remember {
        mutableStateOf((initial.ifEmpty { listOf("") }).mapIndexed { index, text -> DnsDraftRow(index, text) })
    }
    var systemChecked by remember { mutableStateOf(system ?: false) }
    val filled = rows.map { it.text.trim() }.filter { it.isNotEmpty() }
    val canSave = filled.isNotEmpty() && filled.all(isValid)
    val scheme = MaterialTheme.colorScheme

    EditorDialog(
        title = title,
        onDismiss = onDismiss,
        confirm = DialogAction(stringResource(Res.string.save), enabled = canSave) { onSave(filled, systemChecked) }
    ) {
        Text(
            description,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 12.dp)
        )
        if (system != null) {
            GroupCard(
                itemColor = scheme.surfaceContainerHighest,
                items = listOf { SwitchRow(stringResource(Res.string.dns_system), systemChecked) { systemChecked = it } }
            )
            Spacer(Modifier.height(12.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            rows.forEachIndexed { index, row ->
                val invalid = row.text.isNotBlank() && !isValid(row.text.trim())
                Surface(
                    shape = groupItemShape(index, rows.size),
                    color = if (invalid) scheme.error.copy(alpha = 0.12f).compositeOver(scheme.surfaceContainerHighest) else scheme.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextField(
                            value = row.text,
                            onValueChange = { text -> rows = rows.map { if (it.id == row.id) DnsDraftRow(it.id, text) else it } },
                            singleLine = true,
                            isError = invalid,
                            label = if (invalid) ({ Text(stringResource(Res.string.dns_invalid)) }) else null,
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
                        if (rows.size > 1) {
                            IconButton(onClick = { rows = rows.filter { it.id != row.id } }) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(Res.string.delete))
                            }
                        }
                    }
                }
            }
        }
        if (rows.size < DnsList.MAX_SERVERS) {
            TextButton(onClick = { rows = rows + DnsDraftRow(nextId++, "") }) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(Res.string.dns_add))
            }
        }
    }
}
