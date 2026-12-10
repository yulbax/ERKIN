package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.vpn.mihomo.ResolvConfDns
import io.github.yulbax.erkin.vpn.mihomo.SystemDns

object LinuxSystemDns : SystemDnsSource {
    override fun detect(): SystemDns = if (FlatpakSandbox.isActive) SystemDns.Local else ResolvConfDns.detect()
}
