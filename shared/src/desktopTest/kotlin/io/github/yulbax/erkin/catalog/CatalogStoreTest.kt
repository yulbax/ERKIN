package io.github.yulbax.erkin.catalog

import com.sun.net.httpserver.HttpServer
import io.github.yulbax.erkin.data.testLog
import io.github.yulbax.erkin.vpn.DownloadRoute
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.hours
import kotlinx.coroutines.runBlocking
import kotlinx.io.files.Path
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogStoreTest {
    private val root = Files.createTempDirectory("catalog").toFile()
    private val requests = AtomicInteger()
    private var body = catalogNamed("Remote")
    private var now = 0L
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/catalog.json") { exchange ->
            requests.incrementAndGet()
            val etag = "\"${body.hashCode()}\""
            exchange.responseHeaders.add("ETag", etag)
            if (exchange.requestHeaders.getFirst("If-None-Match") == etag) {
                exchange.sendResponseHeaders(304, -1)
                exchange.close()
                return@createContext
            }
            val bytes = body.encodeToByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }

    @After
    fun tearDown() {
        server.stop(0)
        root.deleteRecursively()
    }

    @Test
    fun aDownloadedCatalogIsCheckedEverySixHoursAndKeptWhenUnchanged() = runBlocking {
        val store = store(catalogNamed("Built-in"))
        assertEquals("Built-in", store.catalog.value.groupName())

        assertTrue(store.refreshIfDue())
        assertEquals("Remote", store.catalog.value.groupName())
        assertFalse(store.refreshIfDue())
        assertEquals(1, requests.get())

        now += 5.hours.inWholeMilliseconds
        assertFalse(store.refreshIfDue())
        assertEquals(1, requests.get())
        now += 1.hours.inWholeMilliseconds
        assertFalse(store.refreshIfDue())
        assertEquals(2, requests.get())
        assertEquals("Remote", store(catalogNamed("Built-in")).catalog.value.groupName())
    }

    @Test
    fun everyLaunchAsksForTheCatalogUntilItAnswers() = runBlocking {
        store(catalogNamed("Built-in")).refreshIfDue()
        val launched = store(catalogNamed("Built-in"))
        body = "<html>blocked</html>"

        assertFalse(launched.refreshIfDue())
        assertEquals("Remote", launched.catalog.value.groupName())
        body = catalogNamed("Newer remote")
        assertTrue(launched.refreshIfDue())
        assertEquals("Newer remote", launched.catalog.value.groupName())
        assertFalse(launched.refreshIfDue())
        assertEquals(3, requests.get())
    }

    @Test
    fun aNewBuiltInSnapshotReplacesAnOlderDownload() = runBlocking {
        store(catalogNamed("Built-in")).refreshIfDue()

        assertEquals("Newer built-in", store(catalogNamed("Newer built-in")).catalog.value.groupName())
    }

    @Test
    fun anUnreadableDownloadKeepsTheCurrentCatalog() = runBlocking {
        body = "<html>blocked</html>"
        val store = store(catalogNamed("Built-in"))

        assertFalse(store.refreshIfDue())
        assertEquals("Built-in", store.catalog.value.groupName())
        assertEquals("Built-in", store(catalogNamed("Built-in")).catalog.value.groupName())
    }

    @Test
    fun aForcedRefreshDownloadsBeforeItIsDueAndReportsFailures() = runBlocking {
        val store = store(catalogNamed("Built-in"))
        store.refreshIfDue()
        body = catalogNamed("Newer remote")

        assertEquals(CatalogRefresh.CHANGED, store.refreshNow())
        assertEquals("Newer remote", store.catalog.value.groupName())
        assertEquals(CatalogRefresh.UNCHANGED, store.refreshNow())
        body = "<html>blocked</html>"
        assertEquals(CatalogRefresh.FAILED, store.refreshNow())
        assertEquals("Newer remote", store.catalog.value.groupName())
    }

    @Test
    fun aDownloadOlderThanTheBuiltInCatalogIsNotUsed() = runBlocking {
        body = catalogNamed("Stale remote", revision = 5)
        val store = store(catalogNamed("Built-in", revision = 9))

        assertFalse(store.refreshIfDue())
        assertEquals("Built-in", store.catalog.value.groupName())
        assertEquals(CatalogRefresh.UNCHANGED, store.refreshNow())
        assertEquals("Built-in", store(catalogNamed("Built-in", revision = 9)).catalog.value.groupName())
        assertFalse(store.refreshIfDue())
        assertEquals(2, requests.get())

        body = catalogNamed("Newer remote", revision = 12)
        assertEquals(CatalogRefresh.CHANGED, store.refreshNow())
        assertEquals("Newer remote", store.catalog.value.groupName())
    }

    private fun store(builtIn: String) = CatalogStore(
        Path(root.path),
        DownloadRoute(),
        testLog,
        builtIn = builtIn,
        url = "http://127.0.0.1:${server.address.port}/catalog.json",
        nowMs = { now }
    )

    private fun Catalog.groupName() = groups.single().names.pick("en")

    private fun catalogNamed(name: String, revision: Long = 0) = """{"revision":$revision,"groups":[{"id":"ads","names":{"en":"$name"}}]}"""
}
