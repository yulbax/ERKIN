package io.github.yulbax.erkin.cli.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.yulbax.erkin.cli.screens.apps.AppsPage
import io.github.yulbax.erkin.cli.screens.byedpi.ByeDpiPage
import io.github.yulbax.erkin.cli.screens.profiles.ProfilesPage
import io.github.yulbax.erkin.cli.screens.connections.ConnectionsPage
import io.github.yulbax.erkin.cli.screens.home.HomePage
import io.github.yulbax.erkin.cli.screens.logs.LogsPage
import io.github.yulbax.erkin.cli.screens.rules.RulesPage
import io.github.yulbax.erkin.cli.screens.settings.SettingsPage
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.cli.tui.Look
import io.github.yulbax.erkin.cli.tui.Marquee
import io.github.yulbax.erkin.cli.tui.PageHeader
import io.github.yulbax.erkin.cli.tui.Theme
import io.github.yulbax.erkin.cli.tui.TuiFrame
import io.github.yulbax.erkin.cli.tui.TuiInput
import io.github.yulbax.erkin.cli.tui.TuiKey
import io.github.yulbax.erkin.cli.tui.TuiScreen
import io.github.yulbax.erkin.cli.tui.dialog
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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
    val diagnostics: DiagnosticsSource
) {
    val changes: Flow<Any?> = merge(connection.state, connection.stats, connection.uiState, servers.uiState)
}

enum class Tab(val title: Text) {
    HOME(Text.tui_tab_home),
    APPS(Text.applications),
    CONNECTIONS(Text.connections_title),
    RULES(Text.rules_title),
    BYEDPI(Text.byedpi_title),
    PROFILES(Text.profiles_title),
    LOGS(Text.logs_title),
    SETTINGS(Text.settings);

    val digit: Char get() = '1' + ordinal

    companion object {
        fun ofDigit(char: Char?): Tab? = entries.firstOrNull { it.digit == char }
    }
}

class KeyHint(val keys: String, val label: String, val brief: Boolean = true) {
    val width: Int get() = keys.length + 1 + label.length + HINT_GAP
}

internal fun keyLabel(char: Char): String = if (char == ' ') SPACE_KEY else char.toString()

interface Page {
    val header: PageHeader get() = PageHeader()
    val hints: List<KeyHint> get() = emptyList()
    val search: PageSearch? get() = null
    val changes: Flow<Any?> get() = emptyFlow()
    fun TuiFrame.content()
    fun onKey(input: TuiInput): Boolean = false
    fun onBack(): Boolean = false
}

class PageSearch(val query: String, val onQuery: (String) -> Unit)

private enum class FooterMode { BROWSE, SEARCH }

class SnackAction(val key: Char, val label: String, val run: () -> Unit)

class Snackbar(val message: String, val action: SnackAction? = null)

interface Navigator {
    fun open(page: Page)
    fun close()
    fun show(message: Snackbar)
    fun ask(question: Ask)
    fun switchTo(tab: Tab)
}

class ErkinApp(private val models: TuiModels, private val onQuit: () -> Unit) : TuiScreen {
    private var tab = Tab.HOME
    private val subPages = ArrayDeque<Page>()
    private var snackbar: Snackbar? by mutableStateOf(null)
    private var asking: Ask? by mutableStateOf(null)
    private var focusOnOpen: String? = null
    private var showingKeys = false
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
    }

    private val pages: Map<Tab, Page> = Tab.entries.associateWith { tab ->
        when (tab) {
            Tab.HOME -> HomePage(models, navigator)
            Tab.APPS -> AppsPage(models, navigator)
            Tab.CONNECTIONS -> ConnectionsPage(models, navigator)
            Tab.RULES -> RulesPage(models, navigator)
            Tab.BYEDPI -> ByeDpiPage(models, navigator)
            Tab.PROFILES -> ProfilesPage(models, navigator)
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
        val speedLayout = if (tabsWidth() + RATE_BLOCK_WIDTH <= size.columns) SpeedLayout.COLUMN else SpeedLayout.LINE
        statusLine(models, throughput, speedLayout)
        tabBar(throughput?.takeIf { speedLayout == SpeedLayout.COLUMN })
        separator(Look.Foreground(theme.outlineVariant))
        sectionPage(current.header, navigator::close.takeIf { subPages.isNotEmpty() }) { with(current) { content() } }
        separator(Look.Foreground(theme.outlineVariant))
        infoLine(current)
        footer(current)
        asking?.let { question -> askOverlay(question) { if (asking === question) asking = null } }
        if (showingKeys) keysDialog(current)
        focusOnOpen?.let {
            requestFocus(it)
            focusOnOpen = null
        }
    }

    private fun tabLabels(): Map<Tab, String> = Tab.entries.associateWith { " ${it.digit} ${Tr(it.title)} " }

    private fun tabsWidth(): Int = tabLabels().values.sumOf { it.length + 1 }

    private fun TuiFrame.tabBar(downlink: Throughput?) {
        val labels = tabLabels()
        val compact = tabsWidth() > size.columns
        row(Look.Background(theme.surfaceContainer)) {
            Tab.entries.forEach { entry ->
                val looks = if (entry == tab) {
                    arrayOf(Look.Background(theme.secondaryContainer), Look.Foreground(theme.onSecondaryContainer), Look.Bold)
                } else {
                    arrayOf(Look.Foreground(theme.onSurfaceVariant))
                }
                val label = if (compact && entry != tab) " ${entry.digit} " else labels.getValue(entry)
                text(label, *looks, Look.Click { switchTo(entry) })
                text(" ")
            }
            filler()
            downlink?.let { downlinkBlock(it) }
        }
    }

    private fun TuiFrame.infoLine(current: Page) {
        val position = focusedList
        val room = size.columns - 2 * INFO_INDENT.length - (position?.let { it.label.length + 2 } ?: 0)
        val details = marquee.frame(focusedDetails.takeIf { footerMode == FooterMode.BROWSE && snackbar == null }.orEmpty(), room)
        val needed = footerMode == FooterMode.SEARCH || snackbar != null || position != null || describesRows
        if (!needed) return
        row {
            text(INFO_INDENT)
            when (footerMode) {
                FooterMode.BROWSE -> snackbar?.let { message(it, room) } ?: text(details, Look.Foreground(theme.onSurfaceVariant))
                FooterMode.SEARCH -> current.search?.let { search ->
                    searchPrompt(search)
                    textInput { input -> page().search?.let { typeInto(it, input) } == true }
                }
            }
            filler()
            position?.let { text(" ${it.label} ", Look.Foreground(theme.onSurfaceVariant)) }
        }
    }

    private fun TuiFrame.searchPrompt(search: PageSearch) {
        text("${Tr(Text.tui_search_prompt)} › ", Look.Foreground(theme.primary), Look.Bold)
        text(search.query)
        text(" ", Look.Inverted)
    }

    private fun TuiFrame.message(bar: Snackbar, room: Int) {
        val action = bar.action?.let { "$ACTION_GAP${it.key}" to " ${it.label}" }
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
            TuiKey.ESCAPE -> {
                footerMode = FooterMode.BROWSE
                true
            }
            TuiKey.ENTER -> {
                footerMode = FooterMode.BROWSE
                false
            }
            else -> false
        }
    }

    private fun TuiFrame.footer(current: Page) {
        val (pageHints, modeHints) = when (footerMode) {
            FooterMode.BROWSE -> current.hints to globalHints(current)
            FooterMode.SEARCH -> emptyList<KeyHint>() to searchHints()
        }
        val globals = modeHints.filter { it.brief }
        var room = size.columns - FOOTER_INDENT - globals.sumOf { it.width }
        val fitting = pageHints.filter { it.brief }.takeWhile { hint ->
            room -= hint.width
            room >= 0
        }
        row {
            text(" ".repeat(FOOTER_INDENT))
            (fitting + globals).forEach { hint ->
                text(hint.keys, Look.Foreground(theme.primary), Look.Bold)
                text(" ${hint.label}${" ".repeat(HINT_GAP)}", Look.Foreground(theme.onSurfaceVariant))
            }
            filler()
        }
    }

    private fun TuiFrame.keysDialog(current: Page) = dialog("keys", Tr(Text.tui_keys_title), onDismiss = { showingKeys = false }) {
        val hints = current.hints + globalHints(current)
        val width = hints.maxOf { it.keys.length } + KEY_GAP
        hints.forEach { hint ->
            row {
                text(hint.keys.padEnd(width), Look.Foreground(theme.primary), Look.Bold)
                text(hint.label)
            }
        }
    }

    private fun globalHints(current: Page): List<KeyHint> = listOfNotNull(
        KeyHint("/", Tr(Text.tui_key_search)).takeIf { current.search != null },
        KeyHint("Esc", Tr(Text.tui_key_back)).takeIf { subPages.isNotEmpty() },
        KeyHint("c", Tr(Text.tui_key_power)),
        KeyHint("1-${Tab.entries.size}", Tr(Text.tui_key_tabs), brief = false),
        KeyHint("?", Tr(Text.tui_key_keys)),
        KeyHint("q", Tr(Text.tui_key_quit))
    )

    private fun searchHints(): List<KeyHint> = listOf(
        KeyHint("Enter", Tr(Text.tui_key_select)),
        KeyHint("Esc", Tr(Text.tui_key_done))
    )

    private fun switchTo(target: Tab) {
        tab = target
        footerMode = FooterMode.BROWSE
        snackbar = null
        subPages.clear()
    }

    override fun onCommand(key: TuiKey): Boolean {
        if (key != TuiKey.F10) return false
        onQuit()
        return true
    }

    override fun onInput(input: TuiInput): Boolean {
        val shortcut = (input as? TuiInput.Typed)?.shortcut
        snackbar?.action?.takeIf { it.key == shortcut }?.let { action ->
            snackbar = null
            action.run()
            return true
        }
        Tab.ofDigit(shortcut)?.let {
            switchTo(it)
            return true
        }
        when (shortcut) {
            '/' -> if (page().search != null) footerMode = FooterMode.SEARCH else return page().onKey(input)
            'c' -> connection.toggle()?.let { snackbar = Snackbar(it) }
            '?' -> showingKeys = true
            'q' -> onQuit()
            else -> return page().onKey(input)
        }
        return true
    }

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
        const val KEY_GAP = 3
        const val FOOTER_INDENT = 1
        const val INFO_INDENT = " "
        const val ACTION_GAP = "   "
    }
}

private const val HINT_GAP = 2
private const val SPACE_KEY = "Space"
