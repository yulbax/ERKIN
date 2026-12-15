package io.github.yulbax.erkin.geodata

import androidx.room.Room
import com.sun.net.httpserver.HttpServer
import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.rulelist.RuleListException
import io.github.yulbax.erkin.rulelist.RuleListFailure
import io.github.yulbax.erkin.rulelist.Transfer
import io.github.yulbax.erkin.vpn.DownloadRoute
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.io.files.Path
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoDatabaseTest {
    private val database = AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), appsCanBypass = true)
    private val root = Files.createTempDirectory("geo").toFile()
    private val store = FakeStore(root)
    private var now = 1_000L
    private var body = "ru\ncn".toByteArray()
    private var etag = "\"v1\""
    private val requests = mutableListOf<String?>()
    private val encodings = mutableListOf<String?>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val sent = exchange.requestHeaders.getFirst("If-None-Match")
            requests += sent
            encodings += exchange.requestHeaders.getFirst("Accept-Encoding")
            exchange.responseHeaders.add("ETag", etag)
            if (exchange.requestURI.path == "/missing") {
                exchange.sendResponseHeaders(404, -1)
            } else if (sent == etag) {
                exchange.sendResponseHeaders(304, -1)
            } else {
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            exchange.close()
        }
        start()
    }
    private val geo = GeoDatabase(store, database.geoBaseDao(), DownloadRoute(), { base -> url(base.wire) }) { now }

    @After
    fun tearDown() {
        server.stop(0)
        database.close()
        root.deleteRecursively()
    }

    @Test
    fun aDownloadedBaseJoinsTheInventoryWithItsCodes() = runBlocking {
        assertFalse(geo.inventory().installed(GeoBase.IP))

        val transfers = mutableListOf<Transfer>()
        assertTrue(geo.download(GeoBase.IP) { transfers += it }.isSuccess)
        assertEquals(1f, transfers.last().fraction, 0f)
        assertEquals(listOf("identity"), encodings)

        val inventory = geo.inventory()
        assertTrue(inventory.has(GeoNeed(GeoBase.IP, "ru")))
        assertFalse(inventory.has(GeoNeed(GeoBase.IP, "de")))
        assertFalse(inventory.installed(GeoBase.SITE))
        val state = geo.states.first().getValue(GeoBase.IP)
        assertEquals(2, state.codes)
        assertNull(state.error)
    }

    @Test
    fun aFreshBaseIsNotCheckedAndAStaleOneAsksWithItsEtag() = runBlocking {
        geo.download(GeoBase.IP)
        requests.clear()

        assertFalse(geo.refreshStale(GeoBase.entries))
        assertEquals(emptyList<String?>(), requests)

        now += GeoDatabase.REFRESH_AFTER.inWholeMilliseconds
        assertFalse(geo.refreshStale(GeoBase.entries))
        assertEquals(listOf<String?>("\"v1\""), requests)
        assertEquals(1, store.installs)

        now += GeoDatabase.REFRESH_AFTER.inWholeMilliseconds
        etag = "\"v2\""
        body = "ru\ncn\nde".toByteArray()
        assertTrue(geo.refreshStale(GeoBase.entries))
        assertTrue(geo.inventory().has(GeoNeed(GeoBase.IP, "de")))
    }

    @Test
    fun aFailedDownloadIsRecordedAndKeepsTheInstalledBase() = runBlocking {
        geo.download(GeoBase.IP)
        store.failure = RuleListFailure.WRONG_KIND.wire
        etag = "\"v2\""

        val failure = geo.download(GeoBase.IP).exceptionOrNull() as RuleListException

        assertEquals(RuleListFailure.WRONG_KIND, failure.failure)
        assertTrue(geo.inventory().has(GeoNeed(GeoBase.IP, "ru")))
        assertEquals(RuleListFailure.WRONG_KIND, geo.states.first().getValue(GeoBase.IP).error?.failure)
        assertTrue(File(root, "staging").listFiles().orEmpty().isEmpty())
    }

    private fun url(path: String) = "http://127.0.0.1:${server.address.port}/$path"

    private class FakeStore(root: File) : GeoDataStore {
        private val installed = File(root, "installed").apply { mkdirs() }
        private val staging = File(root, "staging")
        var failure: String? = null
        var installs = 0

        override fun installedAt(base: GeoBase): Long? = File(installed, base.fileName).takeIf(File::isFile)?.lastModified()

        override fun stagingDir(): Path = Path(staging.path)

        override suspend fun install(base: GeoBase, source: Path): Set<String> {
            failure?.let { throw IllegalStateException(it) }
            installs++
            val text = File(source.toString()).readText()
            File(source.toString()).copyTo(File(installed, base.fileName), overwrite = true)
            return text.lines().filter { it.isNotEmpty() }.toSet()
        }
    }
}
