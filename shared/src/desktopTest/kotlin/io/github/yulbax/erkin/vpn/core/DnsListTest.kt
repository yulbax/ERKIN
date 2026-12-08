package io.github.yulbax.erkin.vpn.core

import io.github.yulbax.erkin.data.SettingsEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsListTest {
    @Test
    fun aListIsNormalizedDeduplicatedAndBounded() {
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), DnsList.normalize(listOf(" 1.1.1.1", "8.8.8.8", "1.1.1.1 "), ByeDpiDns::normalizeAddress))
        assertNull(DnsList.normalize(listOf("1.1.1.1", "dns.google"), ByeDpiDns::normalizeAddress))
        assertNull(DnsList.normalize(emptyList(), ByeDpiDns::normalizeAddress))
        assertNull(DnsList.normalize(List(DnsList.MAX_SERVERS + 1) { "10.0.0.$it" }, ByeDpiDns::normalizeAddress))
    }

    @Test
    fun aSingleStoredValueOfAnOlderVersionIsAListOfOne() {
        val options = SettingsEntity(dnsRemote = "8.8.8.8", dnsDirect = "9.9.9.9", byeDpiDnsAddress = "1.0.0.1").networkOptions()
        assertEquals(listOf("8.8.8.8"), options.dnsRemote)
        assertEquals(ServiceDns(listOf("9.9.9.9"), system = false), options.serviceDns)
        assertEquals(listOf("1.0.0.1"), options.byeDpiDns.addresses)
    }

    @Test
    fun turningOnTheSystemResolverKeepsTheStoredServers() {
        assertEquals("system\n8.8.8.8\n1.1.1.1", ServiceDns.withSystem("8.8.8.8\n1.1.1.1"))
        assertEquals("system\n9.9.9.9", ServiceDns.withSystem("system\n9.9.9.9"))
        assertEquals(ServiceDns.DEFAULT.stored(), ServiceDns.withSystem("dns.google"))
        assertTrue(ServiceDns.DEFAULT.system)
    }

    @Test
    fun listsSurviveStorageAndBrokenValuesFallBackToTheDefault() {
        val options = NetworkOptions(
            dnsRemote = listOf("1.1.1.1", "https://dns.google/dns-query"),
            serviceDns = ServiceDns(listOf("77.88.8.8", "tls://1.1.1.1"), system = true),
            byeDpiDns = ByeDpiDns(listOf("1.1.1.1", "2606:4700:4700::1111"), DnsTransport.UDP)
        )
        assertEquals(options, SettingsEntity().withNetworkOptions(options).networkOptions())
        val broken = SettingsEntity(dnsRemote = "", dnsDirect = "dns.google", byeDpiDnsAddress = "x").networkOptions()
        assertEquals(RemoteDns.DEFAULT, broken.dnsRemote)
        assertEquals(ServiceDns(ServiceDns.DEFAULT.addresses, system = false), broken.serviceDns)
        assertEquals(ServiceDns.DEFAULT, SettingsEntity(dnsDirect = "").networkOptions().serviceDns)
        assertEquals(ByeDpiDns.DEFAULT.addresses, broken.byeDpiDns.addresses)
    }

    @Test
    fun serviceDnsTakesIpAddressesWithOrWithoutAProtocol() {
        assertEquals("1.1.1.1", ServiceDns.normalizeAddress(" 1.1.1.1 "))
        assertEquals("2606:4700:4700::1111", ServiceDns.normalizeAddress("[2606:4700:4700::1111]"))
        assertEquals("tls://1.1.1.1:853", ServiceDns.normalizeAddress("TLS://1.1.1.1:853"))
        assertEquals("https://1.1.1.1/dns-query", ServiceDns.normalizeAddress("https://1.1.1.1/dns-query"))
        listOf("dns.google", "tls://dns.google", "tls://1.1.1.1#p1", "ftp://1.1.1.1", "system://", "")
            .forEach { assertNull(it, ServiceDns.normalizeAddress(it)) }
        assertEquals(listOf("[2606:4700:4700::1111]", "tls://1.1.1.1"), ServiceDns(listOf("2606:4700:4700::1111", "tls://1.1.1.1"), false).nameservers())
    }

    @Test
    fun storedServiceDnsKeepsTheSystemSwitchFirst() {
        assertEquals("system\n1.1.1.1", ServiceDns(listOf("1.1.1.1"), system = true).stored())
        assertTrue(ServiceDns.isValidStored("system\n1.1.1.1"))
        assertTrue(ServiceDns.isValidStored("1.1.1.1\n8.8.8.8"))
        assertFalse(ServiceDns.isValidStored("system"))
        assertFalse(ServiceDns.isValidStored("1.1.1.1\nsystem"))
        assertFalse(ServiceDns.isValidStored("1.1.1.1\n\n8.8.8.8"))
    }
}
