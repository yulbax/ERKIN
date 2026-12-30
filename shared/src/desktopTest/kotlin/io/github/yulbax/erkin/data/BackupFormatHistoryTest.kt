package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.data.server.ServerSort
import io.github.yulbax.erkin.vpn.core.Ipv6Mode
import io.github.yulbax.erkin.vpn.core.RuleLists
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.ServiceDns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupFormatHistoryTest {

    @Test
    fun appsOnlyBackupsFromVersionOneStillImport() {
        assertEquals(mapOf("org.telegram.messenger" to "VPN", "com.discord" to "BYEDPI"), active(1).apps)
    }

    @Test
    fun settingsStoredAsDatabaseRowsInVersionTwoStillImport() {
        val settings = active(2).settings
        assertEquals(1500, settings.mtu)
        assertEquals("8.8.8.8", settings.dnsRemote)
        assertEquals(Ipv6Mode.ENABLE, settings.network().ipv6Mode)
        assertEquals(SettingsEntity().tunStack, read(2).settings?.tunStack)
    }

    @Test
    fun serversStoredAsDatabaseRowsInVersionThreeStillImport() {
        val backup = read(3)
        assertEquals(1400, active(3).settings.mtu)
        assertEquals("firefox", active(3).settings.preferredFingerprint)
        val server = requireNotNull(backup.servers).single()
        assertEquals("Example", server.name)
        assertEquals(server.id, active(3).mainServer)
    }

    @Test
    fun versionFourBackupsStillImport() {
        assertEquals(1380, active(4).settings.mtu)
        assertEquals(ConnectionType.VPN, active(4).settings.newApps(ConnectionType.DIRECT))
        assertEquals("Example", requireNotNull(read(4).servers).single().name)
    }

    @Test
    fun versionFiveBackupsStillImportAndFindTheirServerWithoutAnId() {
        assertEquals(1360, active(5).settings.mtu)
        assertTrue(active(5).settings.blockQuic)
        assertEquals("ru", active(5).rules.single().conditions.single().value)
        assertEquals(requireNotNull(read(5).servers).single().id, active(5).mainServer)
    }

    @Test
    fun versionSixBackupsCarryChains() {
        val chain = requireNotNull(read(6).servers).single { it.type == "chain" }
        assertEquals(chain.id, active(6).mainServer)
        val rule = active(6).rules.single().conditions.single()
        assertEquals(RuleMatch.COUNTRY.wire, rule.type)
        assertEquals("RU", rule.value)
    }

    @Test
    fun versionSevenBackupsCarryAppServersAndSubscriptionNames() {
        assertEquals(mapOf("org.telegram.messenger" to 4L), active(7).appServers)
        assertEquals("My home", requireNotNull(read(7).servers).single { it.id == 4L }.subscriptionName)
    }

    @Test
    fun versionTenBackupsBringTheOtherProfilesToo() {
        val backup = read(10)
        val (current, home, work) = requireNotNull(backup.profiles)

        assertEquals(listOf(true, false, false), listOf(current, home, work).map { it.active })
        assertEquals(listOf("", "", "Work"), listOf(current, home, work).map { it.name })
        assertEquals(listOf(2L, null, null), listOf(current, home, work).map { it.mainGroup })
        assertEquals(listOf(null, 6L, null), listOf(current, home, work).map { it.mainServer })
        assertEquals(listOf(1400, 1300, 9000), listOf(current, home, work).map { it.settings.mtu })
        assertEquals("-o1", current.settings.byeDpiArgs)
        assertEquals(mapOf("org.telegram.messenger" to 6L), current.appServers)
        assertEquals(mapOf("com.discord" to 5L), work.appServers)
        assertEquals(listOf(5L), work.rules.map { it.serverId })
        assertEquals(ServerSort.NAME, backup.settings?.serverSort())
        assertEquals(true, backup.settings?.autoConnect)
    }

    @Test
    fun versionElevenBackupsListTheirProfiles() {
        val backup = read(11)
        val (home, work) = requireNotNull(backup.profiles)

        assertEquals(listOf("0c8f2a", "91be07"), listOf(home, work).map { it.uid })
        assertEquals(listOf(6L to null, null to 2L), listOf(home, work).map { it.mainServer to it.mainGroup })
        assertEquals(work, active(11))
        assertEquals(listOf(RuleBackup(listOf(ConditionBackup("suffix", "ru")), "DIRECT")), home.rules)
        assertEquals(backup, BackupCodec.decode(BackupCodec.encode(backup), appsCanBypass = true))
    }

    @Test
    fun versionTwelveRulesCarrySeveralConditions() {
        val rule = active(12).rules.single()

        assertEquals(listOf("catalog" to "chatgpt", "country" to "NL", "suffix" to "example.org"), rule.conditions.map { it.type to it.value })
        assertEquals("VPN" to "com.discord", rule.target to rule.app)
        assertEquals(read(12), BackupCodec.decode(BackupCodec.encode(read(12)), appsCanBypass = true))
    }

    @Test
    fun exportsLeaveOutDatabaseOnlyColumns() {
        val encoded = BackupCodec.encode(
            AppConfigBackup(AppConfigBackup.CURRENT_VERSION, profiles = listOf(active(5)), settings = SettingsEntity(autoConnect = true))
        )
        assertTrue(encoded.contains("\"autoConnect\"") && encoded.contains("\"mtu\""))
        assertTrue(listOf("id", "tunStack", "profileId", "position").none { encoded.contains("\"$it\"") })
    }

    @Test
    fun anOlderBackupGetsTheSystemResolverForServerAddresses() {
        fun dnsOf(version: Int) = requireNotNull(
            BackupCodec.decode("""{"version":$version,"settings":{"dnsDirect":"8.8.8.8"}}""", appsCanBypass = true)?.profiles
        ).single().settings.network().serviceDns

        assertEquals(ServiceDns(listOf("8.8.8.8"), system = true), dnsOf(9))
        assertEquals(ServiceDns(listOf("8.8.8.8"), system = false), dnsOf(10))
    }

    private fun active(version: Int): ProfileBackup = requireNotNull(read(version).profiles).single { it.active }

    private fun read(version: Int): AppConfigBackup {
        val text = requireNotNull(javaClass.getResource("/backups/v$version.json")) { "missing v$version fixture" }.readText()
        return requireNotNull(BackupCodec.decode(text, appsCanBypass = true)) { "v$version backup no longer imports" }
    }
}
