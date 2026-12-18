package io.github.yulbax.erkin.vpn.mihomo

import org.junit.Assert.assertEquals
import org.junit.Test

class ResolvConfDnsTest {
    private fun detect(configured: String?, upstream: String? = null): SystemDns = ResolvConfDns.detect { path ->
        when (path.toString()) {
            "/etc/resolv.conf" -> configured
            "/run/systemd/resolve/resolv.conf" -> upstream
            else -> null
        }
    }

    @Test fun aRealNameserverIsLeftToTheSystem() {
        assertEquals(SystemDns.Local, detect("nameserver 192.168.1.1\n"))
    }

    @Test fun missingConfigIsLeftToTheSystem() {
        assertEquals(SystemDns.Local, detect(null))
    }

    @Test fun aLocalStubIsReplacedByItsUpstream() {
        val upstream = "# comment\nnameserver 127.0.0.1\nnameserver fe80::1%eth0\nnameserver 9.9.9.9\n"
        assertEquals(SystemDns.Server("9.9.9.9"), detect("nameserver 127.0.0.53\noptions edns0\n", upstream))
    }

    @Test fun anIpv6UpstreamKeepsItsAddress() {
        assertEquals(SystemDns.Server("2001:db8::1"), detect("nameserver ::1\n", "nameserver 2001:db8::1\n"))
    }

    @Test fun theTunnelsOwnDnsIsSkipped() {
        val upstream = "nameserver 172.19.0.2\nnameserver fdfe:dcba:9876::2\nnameserver 192.168.1.1\n"
        assertEquals(SystemDns.Server("192.168.1.1"), detect("nameserver 127.0.0.53\n", upstream))
    }

    @Test fun onlyTheTunnelsOwnDnsIsLeftToTheSystem() {
        assertEquals(SystemDns.Local, detect("nameserver 127.0.0.53\n", "nameserver 172.19.0.2\nnameserver fdfe:dcba:9876::2\n"))
    }

    @Test fun aStubWithoutUpstreamIsUnknown() {
        assertEquals(SystemDns.Unknown, detect("nameserver 127.0.0.53\n", "nameserver 169.254.1.1\n"))
    }

    @Test fun garbageIsIgnored() {
        assertEquals(SystemDns.Unknown, detect("nameserver 127.0.0.53\nnameserver\nnameserver example.com\n", "nameserver nope\n"))
    }
}
