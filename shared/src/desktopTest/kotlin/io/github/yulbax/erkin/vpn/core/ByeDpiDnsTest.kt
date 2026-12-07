package io.github.yulbax.erkin.vpn.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ByeDpiDnsTest {
    @Test
    fun everyResolverCarriesTheTransport() {
        assertEquals("tls://1.1.1.1", ByeDpiDns.DEFAULT.resolvers())
        assertEquals("udp://9.9.9.9", ByeDpiDns(listOf("9.9.9.9"), DnsTransport.UDP).resolvers())
        assertEquals(
            "tls://1.1.1.1 tls://[2606:4700:4700::1111]",
            ByeDpiDns(listOf("1.1.1.1", "2606:4700:4700::1111"), DnsTransport.TLS).resolvers()
        )
    }

    @Test
    fun onlyPlainIpAddressesAreAcceptedAndKeptAsTyped() {
        assertEquals("1.1.1.1", ByeDpiDns.normalizeAddress(" 1.1.1.1 "))
        assertEquals("2606:4700:4700::1111", ByeDpiDns.normalizeAddress("2606:4700:4700::1111"))
        assertEquals("2606:4700:4700::1111", ByeDpiDns.normalizeAddress("2606:4700:4700::1111".uppercase()))
        listOf("dns.google", "tls://1.1.1.1", "1.1.1.0/24", "1.1.1.256", "")
            .forEach { assertNull(it, ByeDpiDns.normalizeAddress(it)) }
    }

    @Test
    fun unknownStoredTransportFallsBackToEncrypted() {
        assertEquals(DnsTransport.UDP, DnsTransport.fromWire("udp"))
        assertEquals(DnsTransport.TLS, DnsTransport.fromWire("quic"))
        assertEquals(DnsTransport.TLS, DnsTransport.of(encrypted = true))
        assertEquals(DnsTransport.UDP, DnsTransport.of(encrypted = false))
    }
}
