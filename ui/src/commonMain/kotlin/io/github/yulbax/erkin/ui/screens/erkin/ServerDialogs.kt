package io.github.yulbax.erkin.ui.screens.erkin

import io.github.yulbax.erkin.ui.components.NameField
import io.github.yulbax.erkin.ui.components.EditorDialog
import io.github.yulbax.erkin.ui.components.DialogAction
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import io.github.yulbax.erkin.ui.components.rememberNestedFocus
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.proxy.protocol.OpenVpnLogin
import io.github.yulbax.erkin.ui.components.LoginFields
import io.github.yulbax.erkin.ui.viewmodel.ServerEdit
import io.github.yulbax.erkin.ui.components.GroupCard
import io.github.yulbax.erkin.ui.components.transparentFieldColors
import io.github.yulbax.erkin.ui.platform.PickedFile
import io.github.yulbax.erkin.ui.platform.rememberFilePicker
import io.github.yulbax.erkin.ui.platform.rememberShowMessage
import io.github.yulbax.erkin.ui.platform.rememberQrScan
import io.github.yulbax.erkin.ui.platform.QrFile
import io.github.yulbax.erkin.ui.platform.readQrFile
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import io.github.yulbax.erkin.ui.platform.rememberPaste
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton

@Composable
internal fun EditServerDialog(
    edit: ServerEdit,
    onDismiss: () -> Unit,
    onSave: (name: String, link: String, login: OpenVpnLogin?) -> Unit
) {
    var name by remember { mutableStateOf(edit.server.name) }
    var link by remember { mutableStateOf(edit.link) }
    var login by remember { mutableStateOf(edit.login) }

    EditorDialog(
        title = stringResource(Res.string.edit_server),
        onDismiss = onDismiss,
        confirm = DialogAction(stringResource(Res.string.save)) { onSave(name, link, login) }
    ) {
        GroupCard(
            itemColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            items = listOf(
                {
                    NameField(name, { name = it })
                },
                {
                    TextField(
                        value = link,
                        onValueChange = { link = it },
                        label = { Text(stringResource(Res.string.share_link_label)) },
                        colors = transparentFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            )
        )
        login?.let { current ->
            Spacer(Modifier.height(12.dp))
            LoginFields(current, { login = it })
        }
    }
}

@Composable
internal fun EditSubscriptionDialog(
    name: String,
    placeholder: String,
    link: String,
    onDismiss: () -> Unit,
    onSave: (name: String, link: String) -> Unit
) {
    var edited by remember { mutableStateOf(name) }
    var url by remember { mutableStateOf(link) }

    EditorDialog(
        title = stringResource(Res.string.edit_subscription),
        onDismiss = onDismiss,
        confirm = DialogAction(stringResource(Res.string.save), enabled = url.isNotBlank()) { onSave(edited, url) }
    ) {
        GroupCard(
            itemColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            items = listOf(
                {
                    NameField(edited, { edited = it.replace("\n", "") }, placeholder)
                },
                {
                    TextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text(stringResource(Res.string.subscription_link)) },
                        singleLine = true,
                        colors = transparentFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            )
        )
    }
}

@Composable
internal fun AddServerDialog(
    initialText: String,
    onDismiss: () -> Unit,
    onReadFile: (PickedFile, (String?) -> Unit) -> Unit,
    onAdd: (raw: String, fileName: String?) -> Unit
) {
    var text by remember { mutableStateOf(initialText) }
    val showMessage = rememberShowMessage()
    val invalidFileMessage = stringResource(Res.string.import_invalid_file)
    val qrNotFound = stringResource(Res.string.qr_not_found)
    val onQrRead: (String?) -> Unit = { read -> if (read == null) showMessage(qrNotFound) else text = read }
    val scope = rememberCoroutineScope()
    val pickFile = rememberFilePicker(listOf("text/plain", "*/*")) { file ->
        scope.launch {
            when (val qr = readQrFile(file)) {
                is QrFile.Read -> onQrRead(qr.text)
                QrFile.NotImage -> onReadFile(file) { content ->
                    if (content == null) showMessage(invalidFileMessage) else onAdd(content.trim(), file.name)
                }
            }
        }
    }
    val scanQr = rememberQrScan(onQrRead)
    val focus = rememberNestedFocus()
    val fieldName = stringResource(Res.string.link_or_subscription_url)
    val paste = rememberPaste(onText = { text = it.trim() }, onQrRead = onQrRead)

    EditorDialog(
        title = stringResource(Res.string.add_server),
        onDismiss = onDismiss,
        confirm = DialogAction(stringResource(Res.string.add), enabled = text.isNotBlank()) { onAdd(text, null) },
        startActions = {
            TextButton(onClick = pickFile) { Text(stringResource(Res.string.from_file)) }
        }
    ) {
        Text(
            text = stringResource(Res.string.add_server_instructions),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 12.dp)
        )
        GroupCard(
            itemColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            items = listOf {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextField(
                        value = text,
                        onValueChange = { text = it },
                        placeholder = { Text(LINK_EXAMPLE) },
                        colors = transparentFieldColors(),
                        modifier = Modifier.weight(1f).then(focus.ownerModifier).semantics { contentDescription = fieldName }
                    )
                    Row(focus.insideModifier) {
                        if (text.isEmpty() && paste != null) {
                            IconButton(onClick = paste) {
                                Icon(Icons.Rounded.ContentPaste, stringResource(Res.string.paste))
                            }
                        }
                        IconButton(onClick = scanQr) {
                            Icon(Icons.Rounded.QrCodeScanner, stringResource(Res.string.qr_code))
                        }
                    }
                }
            }
        )
    }
}

private const val LINK_EXAMPLE = "vless://…"
