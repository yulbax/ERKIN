package io.github.yulbax.erkin.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.yulbax.erkin.ui.res.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun RenameDialog(
    current: String,
    placeholder: String,
    onDismiss: () -> Unit,
    maxLength: Int = Int.MAX_VALUE,
    mayBeBlank: Boolean = true,
    onSave: (String) -> Unit
) {
    var name by remember { mutableStateOf(current) }
    EditorDialog(
        title = stringResource(Res.string.rename),
        onDismiss = onDismiss,
        confirm = DialogAction(stringResource(Res.string.save), enabled = mayBeBlank || name.isNotBlank()) { onSave(name) }
    ) {
        GroupCard(
            itemColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            items = listOf {
                NameField(name, { name = it.take(maxLength) }, placeholder)
            }
        )
    }
}

@Composable
internal fun SubscriptionLinkDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var link by remember { mutableStateOf(current) }
    EditorDialog(
        title = stringResource(Res.string.subscription_link_change),
        onDismiss = onDismiss,
        confirm = DialogAction(stringResource(Res.string.save)) { onSave(link) }
    ) {
        GroupCard(
            itemColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            items = listOf {
                TextField(
                    value = link,
                    onValueChange = { link = it },
                    label = { Text(stringResource(Res.string.subscription_link)) },
                    singleLine = true,
                    colors = transparentFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        )
    }
}

@Composable
fun NameField(value: String, onValueChange: (String) -> Unit, placeholder: String? = null) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(stringResource(Res.string.name_label)) },
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = true,
        colors = transparentFieldColors(),
        modifier = Modifier.fillMaxWidth()
    )
}
