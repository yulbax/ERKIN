package io.github.yulbax.erkin.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.yulbax.erkin.proxy.protocol.OpenVpnLogin
import io.github.yulbax.erkin.ui.res.*
import org.jetbrains.compose.resources.stringResource

@Composable
fun LoginDialog(
    hint: String,
    confirmLabel: String,
    initialUsername: String,
    onDismiss: () -> Unit,
    onSubmit: (username: String, password: String) -> Unit
) {
    var login by remember { mutableStateOf(OpenVpnLogin(initialUsername, "")) }
    EditorDialog(
        title = stringResource(Res.string.login_title),
        onDismiss = onDismiss,
        confirm = DialogAction(confirmLabel, enabled = login.username.isNotBlank() && login.password.isNotEmpty()) {
            onSubmit(login.username, login.password)
        }
    ) {
        Text(
            hint,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 12.dp)
        )
        LoginFields(login, { login = it })
    }
}

@Composable
fun LoginFields(login: OpenVpnLogin, onChange: (OpenVpnLogin) -> Unit) {
    var shown by remember { mutableStateOf(false) }
    GroupCard(
        itemColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        items = listOf(
            {
                TextField(
                    value = login.username,
                    onValueChange = { onChange(login.copy(username = it.replace("\n", ""))) },
                    label = { Text(stringResource(Res.string.login_username)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    colors = transparentFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            {
                FieldWithButtons(
                    buttons = {
                        IconButton(onClick = { shown = !shown }) {
                            Icon(
                                if (shown) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = stringResource(if (shown) Res.string.login_hide_password else Res.string.login_show_password)
                            )
                        }
                    }
                ) { fieldModifier ->
                    TextField(
                        value = login.password,
                        onValueChange = { onChange(login.copy(password = it.replace("\n", ""))) },
                        label = { Text(stringResource(Res.string.login_password)) },
                        singleLine = true,
                        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        colors = transparentFieldColors(),
                        modifier = fieldModifier
                    )
                }
            }
        )
    )
}
