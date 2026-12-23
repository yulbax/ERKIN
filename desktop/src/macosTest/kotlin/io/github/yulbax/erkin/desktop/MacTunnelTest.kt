package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.service.ServiceClient
import io.github.yulbax.erkin.vpn.core.EngineConfig
import io.github.yulbax.erkin.vpn.core.EngineProxy
import io.github.yulbax.erkin.vpn.core.NetworkOptions
import io.github.yulbax.erkin.vpn.core.freeLoopbackPort
import io.github.yulbax.erkin.vpn.core.randomToken
import io.github.yulbax.erkin.vpn.mihomo.DesktopOs
import io.github.yulbax.erkin.vpn.mihomo.MihomoConfigBuilder
import io.github.yulbax.erkin.vpn.mihomo.MihomoPlatform
import io.github.yulbax.erkin.vpn.mihomo.ProbeInbound
import java.io.DataInputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class MacTunnelTest {
    private val workDir = Files.createTempDirectory("erkin-mac-test").toFile().canonicalFile

    @After
    fun cleanup() {
        workDir.deleteRecursively()
    }

    @Test
    fun theTunnelRoutesEachAppBundleToItsChannel() {
        assumeTrue("set ERKIN_TEST_TUN on a Mac with the ERKIN service installed", System.getenv("ERKIN_TEST_TUN") != null)
        val tunneled = appWithCurl("Tunneled")
        val direct = appWithCurl("Direct")
        val systemDns = nameservers()
        SocksRecorder().use { recorder ->
            val server = EngineProxy("p1", """{"type":"socks5","server":"127.0.0.1","port":${recorder.port}}""")
            val vpn = listOf(AppBundles.idOf(tunneled.path))
            val config = MihomoConfigBuilder.build(
                EngineConfig(listOf(server), "p1", emptyList(), vpn, vpn, freeLoopbackPort(), NetworkOptions(), listOf(AppBundles.idOf(direct.path))),
                ProbeInbound(freeLoopbackPort(), randomToken(), randomToken()),
                MihomoPlatform.Desktop(DesktopOs.MACOS, listOf("ciadpi"), MacSystemDns.detect())
            )
            ServiceClient(UnixSocketLink(MacSystem.installedServiceSocket)).use { client ->
                client.start(config, "", "", emptyList())
                try {
                    assertNotEquals("the tunneled app must not reach the site directly", "200", fetch(tunneled))
                    assertTrue("the site must be resolved inside the tunnel: ${recorder.destinations()}", HOST in recorder.destinations())
                    val seen = recorder.destinations().count { it == HOST }
                    assertEquals("the direct app must bypass the server", "200", fetch(direct))
                    assertEquals(seen, recorder.destinations().count { it == HOST })
                } finally {
                    client.stop()
                }
            }
        }
        assertEquals("the system DNS must be restored once the tunnel stops", systemDns, nameservers())
    }

    private fun appWithCurl(name: String): File {
        val executable = File(workDir, "$name.app/Contents/MacOS/curl")
        executable.parentFile.mkdirs()
        File("/usr/bin/curl").copyTo(executable)
        executable.setExecutable(true)
        return executable
    }

    private fun nameservers(): List<String> = output("scutil", "--dns").lines().map(String::trim).filter { it.startsWith("nameserver[") }

    private fun fetch(curl: File): String = output(curl.path, "-s", "-o", "/dev/null", "-m", "15", "-w", "%{http_code}", "https://$HOST/").trim()

    private fun output(vararg command: String): String {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().use { it.readText() }
        process.waitFor(20, TimeUnit.SECONDS)
        return text
    }

    private class SocksRecorder : AutoCloseable {
        private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
        private val seen = mutableListOf<String>()
        val port: Int get() = server.localPort

        init {
            thread(isDaemon = true, name = "socks-recorder") {
                while (!server.isClosed) {
                    val client = runCatching { server.accept() }.getOrNull() ?: break
                    runCatching { client.use(::record) }
                }
            }
        }

        fun destinations(): List<String> = synchronized(seen) { seen.toList() }

        private fun record(client: Socket) {
            val input = DataInputStream(client.getInputStream())
            val output = client.getOutputStream()
            input.readUnsignedByte()
            input.skipBytes(input.readUnsignedByte())
            output.write(byteArrayOf(5, 0))
            input.readFully(ByteArray(3))
            val host = when (input.readUnsignedByte()) {
                1 -> InetAddress.getByAddress(ByteArray(4).also(input::readFully)).hostAddress
                4 -> InetAddress.getByAddress(ByteArray(16).also(input::readFully)).hostAddress
                else -> String(ByteArray(input.readUnsignedByte()).also(input::readFully))
            }
            synchronized(seen) { seen += host }
            output.write(byteArrayOf(5, 5, 0, 1, 0, 0, 0, 0, 0, 0))
        }

        override fun close() = server.close()
    }

    private companion object {
        const val HOST = "example.com"
    }
}
