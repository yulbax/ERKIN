package io.github.yulbax.erkin.cli.screens.home

import io.github.yulbax.erkin.cli.screens.Snackbar
import io.github.yulbax.erkin.cli.screens.message
import io.github.yulbax.erkin.cli.screens.chains.ChainEditor
import io.github.yulbax.erkin.cli.screens.chains.chainDialog
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.dialog
import io.github.yulbax.erkin.cli.tui.note
import io.github.yulbax.erkin.cli.tui.textField
import io.github.yulbax.erkin.data.server.ExistingSubscription
import io.github.yulbax.erkin.data.server.GroupKind
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.data.server.ServerNode
import io.github.yulbax.erkin.proxy.protocol.OpenVpnLogin
import io.github.yulbax.erkin.ui.viewmodel.LoginRequest
import io.github.yulbax.erkin.ui.viewmodel.ServerEdit

internal sealed interface HomeDialog {
    class Edit(val edit: ServerEdit) : HomeDialog {
        var name: String = edit.server.name
        var link: String = edit.link
        var login: OpenVpnLogin? = edit.login
    }

    class Subscription(val id: Long, var name: String, var link: String) : HomeDialog

    class Chain(val editor: ChainEditor) : HomeDialog

    class Share(val text: String) : HomeDialog
}

internal class LoginForm(val request: LoginRequest) {
    var username: String = (request as? LoginRequest.Existing)?.username.orEmpty()
    var password: String = ""
}

private val theme get() = Theme.current

internal fun TuiFrame.homeOverlays(session: HomeSession) {
    session.dialog?.let { dialog -> sessionDialog(session, dialog) }
    modelDialogs(session)
}

private fun TuiFrame.sessionDialog(session: HomeSession, current: HomeDialog) {
    val close = { session.dialog = null }
    when (current) {
        is HomeDialog.Edit -> {
            val save = {
                session.models.servers.save(current.edit, current.name, current.link, current.login)
                close()
            }
            dialog("edit", Tr(Text.edit_server), close, Tr(Text.save) to save, Tr(Text.cancel) to close) {
                textField("edit.name", current.name, { current.name = it }, label = Tr(Text.name_label), onSubmit = save)
                textField("edit.link", current.link, { current.link = it }, label = Tr(Text.share_link_label), onSubmit = save)
                current.login?.let { login ->
                    textField("edit.username", login.username, { current.login = login.copy(username = it.replace("\n", "")) }, label = Tr(Text.login_username), onSubmit = save)
                    textField("edit.password", login.password, { current.login = login.copy(password = it.replace("\n", "")) }, label = Tr(Text.login_password), masked = true, onSubmit = save)
                }
            }
        }
        is HomeDialog.Subscription -> {
            val save = {
                if (current.link.isNotBlank()) {
                    session.models.servers.editSubscription(current.id, current.name, current.link)
                    close()
                }
            }
            dialog("subscription", Tr(Text.edit_subscription), close, Tr(Text.save) to save, Tr(Text.cancel) to close) {
                textField("subscription.name", current.name, { current.name = it.replace("\n", "") }, label = Tr(Text.name_label), onSubmit = save)
                textField("subscription.link", current.link, { current.link = it.replace("\n", "") }, label = Tr(Text.subscription_link), onSubmit = save)
            }
        }
        is HomeDialog.Chain -> {
            val existing = current.editor.existing
            chainDialog(
                editor = current.editor,
                choices = session.models.servers.uiState.value.choices,
                onDismiss = close,
                onSave = { name, spec ->
                    session.models.chains.save(existing, name, spec) { saved ->
                        if (saved) close() else session.navigator.show(Snackbar(Tr(Text.chain_invalid)))
                    }
                },
                onDelete = existing?.let { chain -> { session.confirmDelete(listOf(chain)) } }
            )
        }
        is HomeDialog.Share -> dialog("share", Tr(Text.share), close, Tr(Text.ok) to close) { note(current.text) }
    }
}

private fun TuiFrame.modelDialogs(session: HomeSession) {
    val servers = session.models.servers
    val login = servers.login.value
    if (login != null) {
        val form = session.loginForm?.takeIf { it.request === login } ?: LoginForm(login).also { session.loginForm = it }
        val hint = when {
            login is LoginRequest.NewServer -> Text.login_openvpn_hint
            else -> Text.login_wrong
        }
        val submit = { if (form.username.isNotBlank() && form.password.isNotEmpty()) servers.submitLogin(form.username, form.password) }
        val confirmLabel = if (login is LoginRequest.NewServer) Text.add else Text.save
        dialog("login", Tr(Text.login_title), servers::cancelLogin, Tr(confirmLabel) to submit, Tr(Text.cancel) to servers::cancelLogin) {
            note(Tr(hint), Look.Foreground(theme.onSurfaceVariant))
            textField("login.username", form.username, { form.username = it.replace("\n", "") }, label = Tr(Text.login_username), onSubmit = submit)
            textField("login.password", form.password, { form.password = it.replace("\n", "") }, label = Tr(Text.login_password), masked = true, onSubmit = submit)
        }
    }
    if (servers.existingSubscription.value != null) {
        dialog(
            "existing",
            Tr(Text.subscription_exists_title),
            servers::cancelExistingSubscription,
            Tr(Text.refresh_subscription) to { servers.addExistingSubscription(ExistingSubscription.REFRESH) },
            Tr(Text.subscription_add_copy) to { servers.addExistingSubscription(ExistingSubscription.COPY) }
        ) { note(Tr(Text.subscription_exists_text)) }
    }
    servers.uiState.value.error?.let { error ->
        dialog("error", Tr(Text.dialog_error), servers::clearError, Tr(Text.ok) to servers::clearError) { note(error.message()) }
    }
}

