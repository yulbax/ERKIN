package io.github.yulbax.erkin.cli.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.tui.Keys
import io.github.yulbax.erkin.cli.tui.KeyColumn
import io.github.yulbax.erkin.cli.tui.Key
import io.github.yulbax.erkin.cli.tui.Button
import io.github.yulbax.erkin.cli.screens.apps.AppsPage
import io.github.yulbax.erkin.cli.screens.byedpi.ByeDpiPage
import io.github.yulbax.erkin.cli.screens.profiles.ProfilesPage
import io.github.yulbax.erkin.cli.screens.chains.ChainsPage
import io.github.yulbax.erkin.cli.screens.connections.ConnectionsPage
import io.github.yulbax.erkin.cli.screens.home.HomePage
import io.github.yulbax.erkin.cli.screens.logs.LogsPage
import io.github.yulbax.erkin.cli.screens.rules.RulesPage
import io.github.yulbax.erkin.cli.screens.settings.SettingsPage
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.HeaderNote
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Marquee
import io.github.yulbax.erkin.cli.tui.PageHeader
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.TuiInput
import io.github.yulbax.erkin.cli.tui.TuiKey
import io.github.yulbax.erkin.cli.tui.TuiScreen
import io.github.yulbax.erkin.cli.tui.sectionPage
import io.github.yulbax.erkin.ui.viewmodel.AppsViewModel
import io.github.yulbax.erkin.ui.viewmodel.ByeDpiViewModel
import io.github.yulbax.erkin.ui.viewmodel.ProfilesViewModel
import io.github.yulbax.erkin.ui.viewmodel.ChainsViewModel
import io.github.yulbax.erkin.ui.viewmodel.ConnectionViewModel
import io.github.yulbax.erkin.ui.viewmodel.ConnectionsViewModel
import io.github.yulbax.erkin.ui.viewmodel.ServersViewModel
import io.github.yulbax.erkin.ui.viewmodel.RuleSetsViewModel
import io.github.yulbax.erkin.ui.viewmodel.RulesViewModel
import io.github.yulbax.erkin.ui.viewmodel.SettingsViewModel
import io.github.yulbax.erkin.ui.viewmodel.SiteListsViewModel
import io.github.yulbax.erkin.util.DiagnosticsSource
import io.github.yulbax.erkin.cli.update.TerminalUpdate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.merge

class TuiModels(
    val connection: ConnectionViewModel,
    val servers: ServersViewModel,
    val apps: AppsViewModel,
    val connections: ConnectionsViewModel,
    val rules: RulesViewModel,
    val ruleSets: RuleSetsViewModel,
    val chains: ChainsViewModel,
    val byeDpi: ByeDpiViewModel,
    val profiles: ProfilesViewModel,
    val siteLists: SiteListsViewModel,
    val settings: SettingsViewModel,
    val diagnostics: DiagnosticsSource,
    val update: StateFlow<TerminalUpdate?>
) {
    val changes: Flow<Any?> = merge(connection.state, connection.stats, connection.uiState, servers.uiState, update)
}

enum class Tab(val title: Text) {
    HOME(Text.tui_tab_home),
    APPS(Text.applications),
    CONNECTIONS(Text.connections_title),
    RULES(Text.rules_title),
    BYEDPI(Text.byedpi_title),
    PROFILES(Text.profiles_title),
    CHAINS(Text.chains_title),
    LOGS(Text.logs_title),
    SETTINGS(Text.settings);

    val digit: Char get() = '1' + ordinal

    companion object {
        fun ofDigit(char: Char?): Tab? = entries.firstOrNull { it.digit == char }
    }
}

interface Page {
    val header: PageHeader get() = PageHeader()
    val keys: Keys get() = Keys.NONE
    val search: PageSearch? get() = null
    val changes: Flow<Any?> get() = emptyFlow()
    fun TuiFrame.content()
    fun onBack(): Boolean = false
}

class PageSearch(val query: String, val onQuery: (String) -> Unit)

private enum class FooterMode { BROWSE, SEARCH }

class SnackAction(val label: String, val run: () -> Unit)

class Snackbar(val message: String, val action: SnackAction? = null)

interface Navigator {
    fun open(page: Page)
    fun close()
    fun show(message: Snackbar)
    fun ask(question: Ask)
    fun switchTo(tab: Tab)
    val tabs: Button
    val back: Button
    val search: Button
    val power: KeyColumn
}

class ErkinApp(private val models: TuiModels, private val onQuit: () -> Unit) : TuiScreen {
    private var tab = Tab.HOME
    private val subPages = ArrayDeque<Page>()
    private var snackbar: Snackbar? by mutableStateOf(null)
    private var asking: Ask? by mutableStateOf(null)
    private var focusOnOpen: String? = null
    private var footerMode = FooterMode.BROWSE
    private val connection = ConnectionStatus(models)
    private val marquee = Marquee()
    private val theme get() = Theme.current

    val navigator = object : Navigator {
        override fun open(page: Page) {
            snackbar = null
            footerMode = FooterMode.BROWSE
            subPages.addLast(page)
        }

        override fun close() {
            snackbar = null
            footerMode = FooterMode.BROWSE
            subPages.removeLastOrNull()
        }

        override fun show(message: Snackbar) {
            snackbar = message
        }

        override fun ask(question: Ask) {
            asking = question
            focusOnOpen = question.initialFocus
        }

        override fun switchTo(tab: Tab) = this@ErkinApp.switchTo(tab)

        override val tabs get() = Button(Key.TAB, Text.tui_key_tabs) { step -> switchTo(neighbour(step)) }

        override val back get() = Button(Key.ESCAPE, Text.tui_key_back) { onBack() }

        override val search get() = Button(Key.F, Text.tui_key_search) { footerMode = FooterMode.SEARCH }

        override val power get() = Button(Key.C, Text.tui_key_power) { togglePower() } over Button(Key.Q, Text.tui_key_quit) { quit() }
    }

    private val pages: Map<Tab, Page> = Tab.entries.associateWith { tab ->
        when (tab) {
            Tab.HOME -> HomePage(models, navigator)
            Tab.APPS -> AppsPage(models, navigator)
            Tab.CONNECTIONS -> ConnectionsPage(models, navigator)
            Tab.RULES -> RulesPage(models, navigator)
            Tab.BYEDPI -> ByeDpiPage(models, navigator)
            Tab.PROFILES -> ProfilesPage(models, navigator)
            Tab.CHAINS -> ChainsPage(models, navigator)
            Tab.LOGS -> LogsPage(models, navigator)
            Tab.SETTINGS -> SettingsPage(models, navigator)
        }
    }
    private val shown = MutableStateFlow(page())

    @OptIn(ExperimentalCoroutinesApi::class)
    val changes: Flow<Any?> = merge(models.changes, shown.flatMapLatest { it.changes }, marquee.ticks)

    private fun page(): Page = subPages.lastOrNull() ?: pages.getValue(tab)

    override fun TuiFrame.render() {
        val current = page()
        shown.value = current
        val throughput = models.throughput()
        val speedLayout = if (roomyTabsWidth() + RATE_BLOCK_WIDTH <= size.columns) SpeedLayout.COLUMN else SpeedLayout.LINE
        statusLine(models, throughput, speedLayout)
        tabBar(throughput?.takeIf { speedLayout == SpeedLayout.COLUMN })
        separator(Look.Foreground(theme.outlineVariant))
        sectionPage(headerOf(current), navigator::close.takeIf { subPages.isNotEmpty() }) { with(current) { content() } }
        separator(Look.Foreground(theme.outlineVariant))
        updateLine()
        infoLine()
        footer(current)
        asking?.let { question -> askOverlay(question) { if (asking === question) asking = null } }
        focusOnOpen?.let {
            requestFocus(it)
            focusOnOpen = null
        }
    }

    private fun TuiFrame.tabBar(downlink: Throughput?) {
        val strip = tabStrip(tab)
        val selected = arrayOf(Look.Background(theme.secondaryContainer), Look.Foreground(theme.onSecondaryContainer), Look.Bold)
        row(Look.Background(theme.surfaceContainer)) {
            Tab.entries.forEach { entry ->
                val label = strip.labels.getValue(entry)
                when {
                    entry == tab -> text(" $label ", *selected, Look.Click { switchTo(entry) })
                    strip.roomy -> text(" $label ", Look.Foreground(theme.onSurfaceVariant), Look.Click { switchTo(entry) })
                    else -> text(if (entry.ordinal == tab.ordinal + 1) label else " $label", Look.Foreground(theme.onSurfaceVariant), Look.Click { switchTo(entry) })
                }
                if (strip.roomy) text(" ")
            }
            filler()
            downlink?.let { downlinkBlock(it) }
        }
    }

    private fun headerOf(current: Page): PageHeader {
        val header = current.header.takeUnless { it.isEmpty } ?: PageHeader(Tr(tab.title))
        val typing = footerMode == FooterMode.SEARCH
        val search = current.search?.takeIf { typing || it.query.isNotEmpty() } ?: return header
        return PageHeader(header.lead, listOf(HeaderNote("${Tr(Text.tui_search_prompt)} › ${search.query}", typing = typing)) + header.notes)
    }

    private fun TuiFrame.updateLine() {
        val update = models.update.value ?: return
        val text = when (update) {
            is TerminalUpdate.Downloaded -> Tr(Text.tui_update_downloaded, update.version.toString())
            is TerminalUpdate.Available -> Tr(Text.tui_update_available, update.version.toString())
        }
        row {
            text(INFO_INDENT)
            text(text.fitted(size.columns - 2 * INFO_INDENT.length).trimEnd(), Look.Foreground(theme.primary))
        }
    }

    private fun TuiFrame.infoLine() {
        val room = size.columns - 2 * INFO_INDENT.length
        val details = marquee.frame(focusedDetails.takeIf { snackbar == null }.orEmpty(), room)
        if (!describesRows && focusedDetails == null && snackbar == null) return
        row {
            text(INFO_INDENT)
            snackbar?.let { message(it, room) } ?: text(details, Look.Foreground(theme.onSurfaceVariant))
        }
    }

    private fun TuiFrame.message(bar: Snackbar, room: Int) {
        val action = bar.action?.let { "$ACTION_GAP${Key.Z.sign}" to " ${it.label}" }
        text(bar.message.fitted(room - (action?.let { it.first.length + it.second.length } ?: 0)).trimEnd(), Look.Foreground(theme.onSurface))
        action?.let { (key, label) ->
            text(key, Look.Foreground(theme.primary), Look.Bold)
            text(label, Look.Foreground(theme.primary))
        }
    }

    private fun typeInto(search: PageSearch, input: TuiInput): Boolean = when (input) {
        is TuiInput.Typed -> {
            search.onQuery(search.query + input.text.filterNot { it == '\n' || it == '\r' })
            true
        }
        is TuiInput.Key -> when (input.key) {
            TuiKey.BACKSPACE -> {
                search.onQuery(search.query.dropLast(1))
                true
            }
            else -> searchKeys().press(input) && input.key != TuiKey.ENTER
        }
    }

    private fun TuiFrame.footer(current: Page) {
        if (footerMode == FooterMode.SEARCH && current.search != null) textInput { input -> page().search?.let { typeInto(it, input) } == true }
        keyBarRows(if (footerMode == FooterMode.SEARCH) searchKeys() else focusedKeys ?: current.keys)
    }

    private fun searchKeys() = Keys(
        Button(Key.ENTER, Text.tui_key_select) { footerMode = FooterMode.BROWSE } over Button(Key.ESCAPE, Text.tui_key_done) { footerMode = FooterMode.BROWSE }
    )

    private fun togglePower() {
        connection.toggle()?.let { snackbar = Snackbar(it) }
    }

    private fun quit() {
        if (connection.isOn) navigator.ask(Ask.Confirm(Tr(Text.tui_quit_message), onQuit)) else onQuit()
    }

    private fun switchTo(target: Tab) {
        tab = target
        footerMode = FooterMode.BROWSE
        snackbar = null
        subPages.clear()
    }

    override fun onCommand(key: TuiKey): Boolean {
        if (key != TuiKey.F10) return false
        quit()
        return true
    }

    override fun onInput(input: TuiInput): Boolean {
        snackbar?.action?.takeIf { Key.Z.stepOf(input) != null }?.let { action ->
            snackbar = null
            action.run()
            return true
        }
        (Tab.ofDigit((input as? TuiInput.Typed)?.shortcut) ?: Key.TAB.stepOf(input)?.let(::neighbour))?.let {
            switchTo(it)
            return true
        }
        return page().keys.press(input) || Keys(navigator.power).press(input)
    }

    private fun neighbour(step: Int): Tab = Tab.entries[(tab.ordinal + step).mod(Tab.entries.size)]

    override fun onBack(): Boolean {
        if (page().onBack()) return true
        page().search?.takeIf { it.query.isNotEmpty() }?.let {
            it.onQuery("")
            return true
        }
        if (subPages.isNotEmpty()) {
            navigator.close()
            return true
        }
        if (snackbar != null) {
            snackbar = null
            return true
        }
        return false
    }

    private companion object {
        const val INFO_INDENT = " "
        const val ACTION_GAP = "   "
    }
}
