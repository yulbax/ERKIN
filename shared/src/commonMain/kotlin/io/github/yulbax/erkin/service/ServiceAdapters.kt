package io.github.yulbax.erkin.service

import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoDataStore
import io.github.yulbax.erkin.rulelist.InstalledSet
import io.github.yulbax.erkin.rulelist.RuleListStore
import io.github.yulbax.erkin.vpn.ProxyLatencyTester
import io.github.yulbax.erkin.vpn.connections.ConnectionTableSource
import io.github.yulbax.erkin.vpn.core.ByeDpiSiteTester
import io.github.yulbax.erkin.vpn.core.EngineProxy
import io.github.yulbax.erkin.vpn.core.NetworkOptions
import io.github.yulbax.erkin.vpn.core.RuleLists
import io.github.yulbax.erkin.vpn.core.RuleSetFormat
import io.github.yulbax.erkin.vpn.core.RuleSetKind
import io.github.yulbax.erkin.vpn.mihomo.MihomoConfigBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import kotlin.time.Duration

interface ServiceConnector {
    fun connect(): ServiceClient

    fun control(): ServiceClient

    fun running(): ServiceClient?

    fun peek(): ServiceClient.Hello?
}

class ServiceLatencyTester(private val service: ServiceConnector) : ProxyLatencyTester {
    override suspend fun measure(proxies: List<EngineProxy>, options: NetworkOptions, url: String, timeout: Duration, byeDpiPort: Int?, runningOnly: Boolean): String =
        withContext(Dispatchers.IO) {
            val client = if (runningOnly) checkNotNull(service.running()) { "ERKIN service is not running" } else service.connect()
            client.urlTest(MihomoConfigBuilder.proxiesForTest(proxies, options, byeDpiPort), url, timeout, options.ipv6Mode.ipv6Enabled, runningOnly)
        }
}

class ServiceSiteTester(private val service: ServiceConnector) : ByeDpiSiteTester {
    override suspend fun test(port: Int, resolver: String, sites: List<String>, timeout: Duration, ipv6: Boolean): Map<String, Boolean> =
        withContext(Dispatchers.IO) {
            ByeDpiSiteTester.decode(service.connect().testSites(port, resolver, sites, timeout, ipv6))
        }
}

class ServiceConnectionTable(private val service: ServiceConnector) : ConnectionTableSource {
    override suspend fun read(): String? = withContext(Dispatchers.IO) { service.running()?.connections() }
}

class ServiceRuleListStore(
    private val service: ServiceConnector,
    private val staging: Path,
    private val modifiedAt: (Path) -> Long?
) : RuleListStore {
    override fun installedAt(fileName: String): Long? =
        service.peek()?.workDir?.let { modifiedAt(Path(it, RuleLists.DIRECTORY, fileName)) }

    override fun stagingDir(): Path = staging

    override suspend fun install(key: String, source: Path, format: RuleSetFormat, kind: RuleSetKind?): InstalledSet =
        withContext(Dispatchers.IO) { service.connect().importRuleList(key, source.toString(), format, kind) }

    override suspend fun remove(fileName: String) = withContext(Dispatchers.IO) {
        service.connect().removeRuleList(fileName)
    }
}

class ServiceGeoDataStore(
    private val service: ServiceConnector,
    private val staging: Path,
    private val modifiedAt: (Path) -> Long?
) : GeoDataStore {
    override fun installedAt(base: GeoBase): Long? = service.peek()?.workDir?.let { modifiedAt(Path(it, base.fileName)) }

    override fun stagingDir(): Path = staging

    override suspend fun install(base: GeoBase, source: Path): Set<String> =
        withContext(Dispatchers.IO) { service.connect().importGeoData(source.toString(), base.wire) }
}
