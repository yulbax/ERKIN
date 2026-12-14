package io.github.yulbax.erkin.cli.screens.profiles

import io.github.yulbax.erkin.cli.screens.KeyHint
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.Page
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.screens.NAME_COLUMN_MAX
import io.github.yulbax.erkin.cli.screens.apps.label
import io.github.yulbax.erkin.cli.screens.fitted
import io.github.yulbax.erkin.cli.screens.serverName
import io.github.yulbax.erkin.cli.screens.wholeGroupName
import io.github.yulbax.erkin.cli.text.Plural
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Cell
import io.github.yulbax.erkin.cli.tui.Column
import io.github.yulbax.erkin.cli.tui.ColumnWidth
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.PageHeader
import io.github.yulbax.erkin.cli.tui.TableItem
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.TuiInput
import io.github.yulbax.erkin.cli.tui.inset
import io.github.yulbax.erkin.cli.tui.insetWidth
import io.github.yulbax.erkin.cli.tui.sectionHeader
import io.github.yulbax.erkin.cli.tui.selectionSpans
import io.github.yulbax.erkin.cli.tui.table
import io.github.yulbax.erkin.cli.tui.textWidth
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.server.MainServer
import kotlinx.coroutines.flow.Flow

private val theme get() = Theme.current

private enum class ProfilesPageKey(val char: Char, val label: Text, val act: ProfilesSession.() -> Unit) {
    NEW('a', Text.profile_new, ProfilesSession::create);

    fun hint() = KeyHint(char.toString(), Tr(label))

    companion object {
        fun of(char: Char?): ProfilesPageKey? = entries.firstOrNull { it.char == char }
    }
}

private enum class ProfileRowKey(val char: Char, val label: Text, val act: ProfilesSession.(Profile) -> Unit) {
    RENAME('r', Text.rename, ProfilesSession::rename),
    DELETE('d', Text.delete, ProfilesSession::delete);

    fun hint() = KeyHint(char.toString(), Tr(label))

    companion object {
        fun of(char: Char?): ProfileRowKey? = entries.firstOrNull { it.char == char }
    }
}

internal class ProfilesPage(private val models: TuiModels, navigator: Navigator) : Page {
    private val session = ProfilesSession(models, navigator)

    override val header: PageHeader
        get() = session.view().let { PageHeader(if (it.loaded) Tr(Text.profiles_frame, it.profiles.size) else Tr(Text.profiles_title)) }

    override val changes: Flow<Any?> = models.profiles.uiState

    override val hints: List<KeyHint>
        get() = listOf(KeyHint("Enter", Tr(Text.tui_key_select))) + ProfilesPageKey.entries.map { it.hint() } + ProfileRowKey.entries.map { it.hint() }

    override fun TuiFrame.content() {
        val view = session.view()
        if (!view.loaded) return
        inset { paragraph(Tr(Text.profile_new_hint), Look.Foreground(theme.onSurfaceVariant)) }
        table(LIST_KEY, COLUMNS, view.profiles.map { profileRow(it, view.nameOf(it)) }, Look.Flex)
        view.active?.let { contents(it, view.nameOf(it), view.main) }
    }

    override fun onKey(input: TuiInput): Boolean {
        val key = ProfilesPageKey.of((input as? TuiInput.Typed)?.shortcut) ?: return false
        key.act(session)
        return true
    }

    private fun profileRow(profile: Profile, name: String) = TableItem.Row(
        "profile.${profile.id.value}",
        listOf(Cell(selectionSpans(profile.active)), Cell(name), Cell(summaryOf(profile), Look.Foreground(theme.onSurfaceVariant))),
        onActivate = { session.activate(profile) },
        onInput = { input ->
            val key = ProfileRowKey.of((input as? TuiInput.Typed)?.shortcut)
            key?.act(session, profile)
            key != null
        }
    )

    private fun TuiFrame.contents(profile: Profile, name: String, main: MainServer) {
        row { sectionHeader(Tr(Text.profile_contents, name)) }
        val facts = listOf(
            Tr(Text.profile_fact_apps) to profile.ownChannels.size.toString(),
            Tr(Text.new_apps_channel) to Tr(profile.newApps.label),
            Tr(Text.rules_title) to profile.rules.size.toString(),
            Tr(Text.profile_fact_server) to mainServerName(main)
        )
        val width = facts.maxOf { (label, _) -> textWidth(label) } + FACT_GAP
        val room = insetWidth - width
        facts.forEach { (label, value) ->
            inset {
                text(label + " ".repeat(width - textWidth(label)))
                text(if (textWidth(value) > room) value.fitted(room) else value, Look.Foreground(theme.onSurfaceVariant))
            }
        }
        inset { paragraph(Tr(Text.profile_shared_note), Look.Foreground(theme.onSurfaceVariant)) }
    }

    private fun mainServerName(main: MainServer): String = when (main) {
        MainServer.None -> Tr(Text.profile_no_server)
        is MainServer.Single -> serverName(main.server.name)
        is MainServer.Whole -> wholeGroupName(main.group.displayName)
    }

    private fun summaryOf(profile: Profile): String {
        val apps = profile.ownChannels.size
        return Tr(
            Text.profile_summary,
            Tr.plural(Plural.profile_apps, apps, apps),
            Tr.plural(Plural.subscription_rules_count, profile.rules.size, profile.rules.size)
        )
    }

    private companion object {
        const val LIST_KEY = "profiles"
        const val FACT_GAP = 3
        val COLUMNS = listOf(Column(), Column(ColumnWidth.Content(max = NAME_COLUMN_MAX), gap = 2), Column(ColumnWidth.Rest))
    }
}
