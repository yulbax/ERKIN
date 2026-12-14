package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.data.server.ServerFolder
import io.github.yulbax.erkin.data.server.ServerTree

import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.profile.MainRoute
import io.github.yulbax.erkin.data.server.ChainEntry
import io.github.yulbax.erkin.data.server.GroupKind
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ProxyChain
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.vpn.core.ProbeResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppsStateTest {
    private val telegram = AppInfo("org.telegram", "Telegram", isSystemApp = false, connectionType = ConnectionType.VPN)
    private val discord = AppInfo("com.discord", "Discord", isSystemApp = false, connectionType = ConnectionType.BYEDPI)
    private val main = ServerEntity(id = 1, name = "Main")
    private val helsinki = ServerEntity(id = 2, name = "Helsinki")
    private val riga = ServerEntity(id = 3, name = "Riga", groupId = SUBSCRIPTION)
    private val oslo = ServerEntity(id = 4, name = "Oslo", groupId = SUBSCRIPTION)
    private val chain = ServerEntity(
        id = 5,
        name = "ByeDPI → Helsinki",
        type = ProxyChain.TYPE,
        outboundJson = ProxyChain(ChainEntry.ByeDpi, helsinki.id).encode()
    )
    private val choices = ServerChoices(
        ServerTree(
            listOf(main, helsinki, riga, oslo, chain),
            mapOf(SUBSCRIPTION to ServerGroupEntity(id = SUBSCRIPTION, url = "https://sub.example/list")),
            MainRoute.Server(main.id)
        )
    )

    @Test
    fun filtersByChannelAndQueryTogether() {
        val apps = listOf(telegram, discord)

        assertEquals(apps, filterApps(apps, query = " ", scope = AppScope.ALL, filter = null))
        assertEquals(listOf(discord), filterApps(apps, query = "", scope = AppScope.ALL, filter = AppFilter.Channel(ConnectionType.BYEDPI)))
        assertEquals(listOf(telegram), filterApps(apps, query = "org.tele", scope = AppScope.ALL, filter = null))
        assertEquals(emptyList<AppInfo>(), filterApps(apps, query = "telegram", scope = AppScope.ALL, filter = AppFilter.Channel(ConnectionType.BYEDPI)))
    }

    @Test
    fun lettersOfAnAppNameMayBeSkippedAndTheBestMatchComesFirst() {
        val gram = discord.copy(packageName = "org.gram", name = "Gram")

        assertEquals(listOf(gram, telegram), filterApps(listOf(telegram, discord, gram), query = "grm", scope = AppScope.ALL, filter = null))
    }

    @Test
    fun systemAppsLiveInTheirOwnScopeWhereChannelFiltersStillApply() {
        val settings = AppInfo("com.android.settings.intelligence", "Settings Services", isSystemApp = true, isLaunchable = false, connectionType = ConnectionType.DIRECT, listedUnderSystem = true)
        val phone = settings.copy(packageName = "com.android.phone", name = "Phone Services", connectionType = ConnectionType.VPN)
        val apps = listOf(telegram, discord, settings, phone)

        assertEquals(listOf(telegram, discord), filterApps(apps, query = "", scope = AppScope.ALL, filter = null))
        assertEquals(listOf(telegram), filterApps(apps, query = "", scope = AppScope.ALL, filter = AppFilter.Channel(ConnectionType.VPN)))
        assertEquals(listOf(settings, phone), filterApps(apps, query = "", scope = AppScope.SYSTEM, filter = null))
        assertEquals(listOf(phone), filterApps(apps, query = "", scope = AppScope.SYSTEM, filter = AppFilter.Channel(ConnectionType.VPN)))
        assertEquals(listOf(phone), filterApps(apps, query = "phone", scope = AppScope.SYSTEM, filter = null))
    }

    @Test
    fun selectionTogglesPackagesAndDrivesRowModes() {
        val selecting = AppsMode.Selecting().toggled(telegram.packageName)

        assertEquals(AppRowMode.Selecting(checked = true), selecting.rowMode(telegram.packageName))
        assertEquals(AppRowMode.Selecting(checked = false), selecting.rowMode(discord.packageName))
        assertEquals(emptySet<String>(), selecting.toggled(telegram.packageName).packages)
        assertEquals(AppRowMode.Browsing, AppsMode.Browsing.rowMode(telegram.packageName))
    }

    @Test
    fun blockIsAllowedUnlessEveryAppIsSelected() {
        val selecting = AppsMode.Selecting(setOf(telegram.packageName))

        assertTrue(selecting.canBlock(totalApps = 2))
        assertFalse(selecting.canBlock(totalApps = 1))
    }

    @Test
    fun aServerFilterShowsOnlyTheAppsBoundToThatServer() {
        val bound = telegram.copy(packageName = "org.bound", serverId = helsinki.id)
        val alsoBound = telegram.copy(packageName = "org.also", serverId = helsinki.id)
        val onChain = telegram.copy(packageName = "org.chain", serverId = chain.id)
        val apps = listOf(telegram, discord, bound, alsoBound, onChain, discord.copy(packageName = "org.dpi", serverId = helsinki.id))

        assertEquals(listOf(bound, alsoBound), filterApps(apps, query = "", scope = AppScope.ALL, filter = AppFilter.Server(helsinki.id)))
        assertEquals(listOf(helsinki.id to 2, chain.id to 1), choices.boundServers(apps))
    }

    @Test
    fun anAppFollowingTheMainServerHasNoCustomLabel() {
        assertEquals(CurrentServer.Main, choices.current(telegram))
        assertNull(choices.labelFor(telegram))
    }

    @Test
    fun anAppBoundToTheMainServerOnPurposeShowsItsName() {
        assertEquals(CurrentServer.Bound(main.id), choices.current(telegram.copy(serverId = main.id)))
        assertEquals(main.name, choices.labelFor(telegram.copy(serverId = main.id))?.name)
    }

    @Test
    fun aChannelOtherThanVpnHasNoServer() {
        assertEquals(CurrentServer.None, choices.current(discord.copy(serverId = helsinki.id)))
        assertNull(choices.labelFor(discord.copy(serverId = helsinki.id)))
    }

    @Test
    fun aBoundServerShowsItsNameAndAChainShowsItsLastNode() {
        assertEquals(ServerLabel("Helsinki", isChain = false), choices.labelFor(telegram.copy(serverId = helsinki.id)))
        assertEquals(ServerLabel("Helsinki", isChain = true), choices.labelFor(telegram.copy(serverId = chain.id)))
    }

    @Test
    fun aRuleUsesTheSameServerLabelsAsAnApp() {
        assertEquals(ServerLabel("Helsinki", isChain = true), choices.label(ConnectionType.VPN, chain.id))
        assertNull(choices.label(ConnectionType.VPN, serverId = 99))
        assertNull(choices.label(ConnectionType.DIRECT, helsinki.id))
        assertEquals(CurrentServer.Bound(helsinki.id), choices.current(ConnectionType.VPN, helsinki.id))
    }

    @Test
    fun aServerThatDoesNotAnswerIsFlaggedOnItsLabel() {
        val down = ServerChoices(choices.tree, unreachable = setOf(helsinki.id))

        assertEquals(ServerLabel("Helsinki", isChain = false, unreachable = true), down.labelFor(telegram.copy(serverId = helsinki.id)))
        assertEquals(ServerLabel("Riga", isChain = false), down.labelFor(telegram.copy(serverId = riga.id)))
    }

    @Test
    fun serversCanBeChosenOnlyWhenThereIsMoreThanOne() {
        assertTrue(choices.canChoose)
        assertFalse(ServerChoices(ServerTree(listOf(main))).canChoose)
        assertFalse(ServerChoices().vpnEnabled)
    }

    @Test
    fun theTopPageShowsASubscriptionAsOneRowAndMarksTheMainServer() {
        val page = serverPickerPage(choices, query = "", folder = ServerFolder.Root, current = CurrentServer.Main)

        assertEquals(
            ServerPickerPage(
                folder = ServerFolder.Root,
                group = null,
                rows = listOf(
                    ServerPickerRow.Main("Main", checked = true),
                    ServerPickerRow.Server(1, "Main", checked = false),
                    ServerPickerRow.Server(2, "Helsinki", checked = false),
                    ServerPickerRow.Group(SUBSCRIPTION, SUBSCRIPTION_KIND, "sub.example", count = 2, current = null),
                    ServerPickerRow.Server(5, "ByeDPI → Helsinki", checked = false)
                ),
                testQueue = listOf(1, 2, 3, 5, 4)
            ),
            page
        )
    }

    @Test
    fun aGroupHoldingTheBoundServerNamesItOnTheTopPage() {
        val page = serverPickerPage(choices, query = "", folder = ServerFolder.Root, current = CurrentServer.Bound(oslo.id))

        assertEquals("Oslo", page.rows.filterIsInstance<ServerPickerRow.Group>().single().current)
    }

    @Test
    fun anOpenGroupListsOnlyItsServersAndMarksTheBoundOne() {
        val page = serverPickerPage(choices, query = "", folder = ServerFolder.Group(SUBSCRIPTION), current = CurrentServer.Bound(oslo.id))

        assertEquals(
            ServerPickerPage(
                folder = ServerFolder.Group(SUBSCRIPTION),
                group = "sub.example",
                rows = listOf(ServerPickerRow.Server(3, "Riga", checked = false), ServerPickerRow.Server(4, "Oslo", checked = true)),
                testQueue = listOf(3, 4)
            ),
            page
        )
    }

    @Test
    fun aPageOpensOneRowAboveWhatIsCurrentlyChosen() {
        val bound = serverPickerPage(choices, query = "", folder = ServerFolder.Root, current = CurrentServer.Bound(helsinki.id))
        val inGroup = serverPickerPage(choices, query = "", folder = ServerFolder.Root, current = CurrentServer.Bound(oslo.id))
        val nothing = serverPickerPage(choices, query = "", folder = ServerFolder.Root, current = CurrentServer.None, lead = PickerLead.NONE)

        assertEquals(1, bound.firstShownRow)
        assertEquals(2, inGroup.firstShownRow)
        assertEquals(0, nothing.firstShownRow)
    }

    @Test
    fun aGroupThatIsNotListedFallsBackToTheTopPage() {
        val page = serverPickerPage(choices, query = "", folder = ServerFolder.Group(99), current = CurrentServer.Main)

        assertNull(page.group)
        assertEquals(ServerPickerRow.Main("Main", checked = true), page.rows.first())
    }

    @Test
    fun searchListsMatchingServersAcrossGroupsWithTheirGroupName() {
        val page = serverPickerPage(choices, query = " os", folder = ServerFolder.Group(SUBSCRIPTION), current = CurrentServer.None)

        assertEquals(ServerPickerPage(ServerFolder.Group(SUBSCRIPTION), group = null, rows = listOf(ServerPickerRow.Server(4, "Oslo", checked = false, group = "sub.example")), testQueue = listOf(4)), page)
    }

    @Test
    fun byeDpiLeadReplacesTheMainRow() {
        val rows = serverPickerPage(choices, query = "", folder = ServerFolder.Root, current = CurrentServer.ByeDpi, lead = PickerLead.BYEDPI).rows

        assertEquals(ServerPickerRow.ByeDpi(checked = true), rows.first())
        assertTrue(rows.none { it is ServerPickerRow.Main })
    }

    @Test
    fun noLeadListsServersOnly() {
        val rows = serverPickerPage(choices, query = "", folder = ServerFolder.Root, current = CurrentServer.None, lead = PickerLead.NONE).rows

        assertTrue(rows.none { it is ServerPickerRow.Main || it is ServerPickerRow.ByeDpi })
    }

    @Test
    fun aServerRowCarriesItsMeasuredDelay() {
        val measured = ServerChoices(choices.tree, results = mapOf(helsinki.id to ProbeResult.Answered(120)))
        val rows = serverPickerPage(measured, query = "", folder = ServerFolder.Root, current = CurrentServer.None).rows

        assertEquals(ProbeResult.Answered(120), rows.filterIsInstance<ServerPickerRow.Server>().first { it.id == helsinki.id }.result)
        assertNull(rows.filterIsInstance<ServerPickerRow.Server>().first { it.id == main.id }.result)
    }

    @Test
    fun linksOnlyDropsChains() {
        assertEquals(listOf(main, helsinki, riga, oslo), choices.linksOnly().servers)
    }

    private companion object {
        const val SUBSCRIPTION = 7L
        val SUBSCRIPTION_KIND = GroupKind.Subscription("https://sub.example/list")
    }
}
