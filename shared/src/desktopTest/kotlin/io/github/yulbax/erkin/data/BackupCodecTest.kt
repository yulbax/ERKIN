package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.data.profile.ProfileSettings
import io.github.yulbax.erkin.data.server.ChainEntry
import io.github.yulbax.erkin.data.server.ProxyChain
import io.github.yulbax.erkin.data.server.ServerSort
import io.github.yulbax.erkin.util.readBounded
import io.github.yulbax.erkin.vpn.core.ByeDpiDns
import io.github.yulbax.erkin.vpn.core.Ipv6Mode
import kotlinx.io.Buffer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCodecTest {
    @Test
    fun acceptsLegacyV1AppsOnlyBackup() {
        assertEquals("VPN", profile("""{"version":1,"apps":{"com.example.app":"VPN"}}""").apps["com.example.app"])
    }

    @Test
    fun readsLegacyEntityFieldsAndPreservesSelectedServer() {
        val outbound = Json.encodeToString("""{"type":"vless","server":"example.com","server_port":443}""")
        fun legacy(selected: String) = """
            {
              "version": 3,
              "settings": {"id": 1, "mtu": 1500},
              "profiles": [
                {"id": 41, "name": "First", "type": "vless", "link": "$VALID_LINK", "outboundJson": $outbound, "selected": $selected, "subscriptionUrl": ""},
                {"id": 42, "name": "Example", "type": "vless", "link": "$VALID_LINK", "outboundJson": $outbound, "selected": true, "subscriptionUrl": ""}
              ]
            }
        """.trimIndent()

        assertEquals(1500, profile(legacy("false")).settings.mtu)
        assertEquals(42L, profile(legacy("false")).mainServer)
        assertNull(BackupCodec.decode(legacy("true"), appsCanBypass = true))
    }

    @Test
    fun acceptsBackupsThatStillCarryARemovedTunStack() {
        assertEquals(1500, profile("""{"version":4,"settings":{"tunStack":"system","mtu":1500}}""").settings.mtu)
    }

    @Test
    fun removedIpv6ModesStillImportAsEnabled() {
        assertEquals(Ipv6Mode.ENABLE, profile("""{"version":4,"settings":{"ipv6Mode":"prefer"}}""").settings.network().ipv6Mode)
        assertEquals(Ipv6Mode.ENABLE, ProfileSettings(ipv6Mode = "only").network().ipv6Mode)
        assertFalse(valid(ProfileSettings(ipv6Mode = "sometimes")))
    }

    @Test
    fun aBackupWithAnUnknownWholeGroupModeIsRejected() {
        val backup = AppConfigBackup(version = AppConfigBackup.CURRENT_VERSION, settings = SettingsEntity())
        assertTrue(BackupCodec.isValid(backup))
        assertFalse(BackupCodec.isValid(backup.copy(settings = SettingsEntity(balancerMode = "fastst"))))
    }

    @Test
    fun byeDpiDnsDefaultsWhenMissingAndMustBeAnAddressWithAKnownTransport() {
        assertEquals(ByeDpiDns.DEFAULT, profile("""{"version":4,"settings":{"mtu":1400}}""").settings.network().byeDpiDns)
        assertTrue(valid(ProfileSettings(byeDpiDnsAddress = "9.9.9.9", byeDpiDnsTransport = "udp")))
        assertTrue(valid(ProfileSettings(byeDpiDnsAddress = "2606:4700:4700::1111")))
        assertFalse(valid(ProfileSettings(byeDpiDnsAddress = "dns.google")))
        assertFalse(valid(ProfileSettings(byeDpiDnsTransport = "quic")))
    }

    @Test
    fun dnsListsInABackupMustBeNormalized() {
        assertTrue(valid(ProfileSettings(dnsRemote = "1.1.1.1\nhttps://dns.google/dns-query", dnsDirect = "system\n1.1.1.1\ntls://9.9.9.9", byeDpiDnsAddress = "1.1.1.1\n8.8.8.8")))
        assertFalse(valid(ProfileSettings(dnsRemote = "1.1.1.1\nsystem://")))
        assertFalse(valid(ProfileSettings(dnsDirect = "dns.google")))
        assertFalse(valid(ProfileSettings(dnsDirect = "system")))
        assertFalse(valid(ProfileSettings(byeDpiDnsAddress = "1.1.1.1\n1.1.1.1")))
        assertFalse(valid(ProfileSettings(byeDpiDnsAddress = (1..5).joinToString("\n") { "10.0.0.$it" })))
    }

    @Test
    fun rejectsUnsupportedVersionsAndInvalidSettings() {
        listOf(0, AppConfigBackup.CURRENT_VERSION + 1).forEach { version ->
            assertNull(BackupCodec.decode("""{"version":$version,"settings":{"autoConnect":true}}""", appsCanBypass = true))
        }
        assertFalse(valid(ProfileSettings(mtu = 100)))
    }

    @Test
    fun rejectsAFileWithoutAnythingToImport() {
        assertNull(BackupCodec.decode("""{"version":12}""", appsCanBypass = true))
        assertFalse(BackupCodec.isValid(validBackup().copy(profiles = emptyList())))
    }

    @Test
    fun rejectsAmbiguousProfiles() {
        val profile = requireNotNull(validBackup().profiles).single()
        fun valid(vararg profiles: ProfileBackup) = BackupCodec.isValid(validBackup().copy(profiles = profiles.toList()))

        assertTrue(valid(profile, profile.copy(uid = "b", active = false)))
        assertFalse(valid(profile, profile.copy(active = false)))
        assertFalse(valid(profile, profile.copy(uid = "b")))
        assertFalse(valid(profile.copy(mainServer = 1, mainGroup = 1)))
        assertFalse(valid(profile.copy(name = " Work")))
        assertFalse(valid(profile.copy(uid = "")))
    }

    @Test
    fun rejectsAMismatchedServerType() {
        val server = requireNotNull(validBackup().servers).single()
        assertFalse(BackupCodec.isValid(validBackup().copy(servers = listOf(server.copy(type = "trojan")))))
    }

    @Test
    fun onlyServerIdsLeaveTheDatabaseAsBackupKeys() {
        val rule = RuleBackup(listOf(ConditionBackup("suffix", "ru")), target = "DIRECT")
        val backup = validBackup().copy(
            servers = validBackup().servers?.map { it.copy(id = 7) },
            profiles = validBackup().profiles?.map { it.copy(rules = listOf(rule)) }
        )
        val encoded = Json.parseToJsonElement(BackupCodec.encode(backup)).jsonObject
        val server = encoded.getValue("servers").jsonArray.single().jsonObject
        val stored = encoded.getValue("profiles").jsonArray.single().jsonObject.getValue("rules").jsonArray.single().jsonObject

        assertEquals(7, server.getValue("id").jsonPrimitive.int)
        assertFalse(server.containsKey("position"))
        assertEquals(setOf("conditions", "target"), stored.keys)
    }

    @Test
    fun aRuleNeedsKnownConditionsWithoutRepeats() {
        fun valid(vararg conditions: ConditionBackup) = BackupCodec.isValid(
            validBackup().copy(profiles = validBackup().profiles?.map { it.copy(rules = listOf(RuleBackup(conditions.toList(), "DIRECT"))) })
        )

        val ru = ConditionBackup("suffix", "ru")
        assertTrue(valid(ru, ConditionBackup("catalog", "youtube")))
        assertFalse(valid())
        assertFalse(valid(ru, ru))
        assertFalse(valid(ru, ConditionBackup("suffix", "RU.")))
        assertFalse(valid(ru, ConditionBackup("unheard", "ru")))
    }

    @Test
    fun chainsMustPointAtServersInTheSameBackup() {
        val server = requireNotNull(validBackup().servers).single().copy(id = 7)
        fun chainTo(exit: Long) = ServerBackup(id = 9, name = "Chain", type = ProxyChain.TYPE, outboundJson = ProxyChain(ChainEntry.ByeDpi, exit).encode())

        assertTrue(BackupCodec.isValid(validBackup().copy(servers = listOf(server, chainTo(7)))))
        assertFalse(BackupCodec.isValid(validBackup().copy(servers = listOf(server, chainTo(8)))))
    }

    @Test
    fun boundedReadRejectsOversizedInput() {
        val input = Buffer().apply { write(ByteArray(6)) }

        val error = runCatching {
            input.readBounded(maxBytes = 5)
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun boundedReadReturnsInputUpToTheLimit() {
        val bytes = ByteArray(5) { it.toByte() }

        assertTrue(bytes.contentEquals(Buffer().apply { write(bytes) }.readBounded(maxBytes = 5)))
    }

    @Test
    fun rejectsMalformedJson() {
        assertNull(BackupCodec.decode("{not-json", appsCanBypass = true))
    }

    @Test
    fun backupsFromBeforeTheSortChoiceKeepTheirManualOrder() {
        fun sortOf(settings: String) = BackupCodec.decode("""{"version":8,"settings":$settings}""", appsCanBypass = true)?.settings?.serverSort()

        assertEquals(ServerSort.MANUAL, sortOf("""{"sortServersByPing":false}"""))
        assertEquals(ServerSort.DEFAULT, sortOf("""{"mtu":1500}"""))
    }

    private fun profile(text: String): ProfileBackup = requireNotNull(BackupCodec.decode(text, appsCanBypass = true)?.profiles).single()

    private fun valid(settings: ProfileSettings) =
        BackupCodec.isValid(validBackup().copy(profiles = validBackup().profiles?.map { it.copy(settings = settings) }))

    private fun validBackup(): AppConfigBackup = AppConfigBackup(
        version = AppConfigBackup.CURRENT_VERSION,
        profiles = listOf(ProfileBackup(uid = "a", active = true, apps = mapOf("com.example.app" to "VPN"))),
        servers = listOf(
            ServerBackup(
                name = "Example",
                type = "vless",
                link = VALID_LINK,
                outboundJson = """{"type":"vless","server":"example.com","port":443}"""
            )
        ),
        settings = SettingsEntity()
    )

    private companion object {
        const val VALID_LINK =
            "vless://00000000-0000-0000-0000-000000000000@example.com:443?security=tls#Example"
    }
}
