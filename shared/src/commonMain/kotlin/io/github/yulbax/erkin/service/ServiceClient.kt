package io.github.yulbax.erkin.service

import io.github.yulbax.erkin.rulelist.InstalledSet
import io.github.yulbax.erkin.vpn.core.GroupHealth
import io.github.yulbax.erkin.vpn.core.RuleSetFormat
import io.github.yulbax.erkin.vpn.core.RuleSetKind
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.io.IOException
import kotlinx.io.Source
import kotlinx.io.readLine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.concurrent.Volatile
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

interface ServiceLink : AutoCloseable {
    val incoming: Source

    fun send(bytes: ByteArray)
}

data class HostProcess(
    val pid: Long,
    val parent: Long,
    val exe: String?,
    val name: String,
    val unit: String? = null,
    val packaged: String? = null,
    val owner: String? = null
)

class ServiceClient(
    private val link: ServiceLink,
    private val onLog: (level: String, message: String) -> Unit = { _, _ -> }
) : AutoCloseable {

    data class Hello(val version: String, val core: String, val workDir: String)

    data class Traffic(val up: Long, val down: Long)

    private val lock = SynchronizedObject()
    private var lastId = 0L
    private val pending = HashMap<Long, CompletableDeferred<JsonObject>>()
    private val reader = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile var isOpen: Boolean = true
        private set

    init {
        reader.launch { readLoop() }
    }

    fun hello(): Hello {
        val reply = call("hello")
        return Hello(version = reply.string("version"), core = reply.string("core"), workDir = reply.string("workDir"))
    }

    fun check(config: String) = call("check", timeout = CHECK_TIMEOUT) { put("config", config) }.throwIfFailed()

    fun start(config: String, resolvedProxy: String, resolver: String, helpers: List<String>, ruled: List<String> = emptyList()) =
        call("start", timeout = START_TIMEOUT) {
            put("config", config)
            put("resolved", resolvedProxy)
            put("resolver", resolver)
            putJsonArray("helpers") { helpers.forEach { add(it) } }
            putJsonArray("ruled") { ruled.forEach { add(it) } }
        }.throwIfFailed()

    fun reload(config: String, resolvedProxy: String, resolver: String, helpers: List<String>, ruled: List<String> = emptyList()) =
        call("reload", timeout = START_TIMEOUT) {
            put("config", config)
            put("resolved", resolvedProxy)
            put("resolver", resolver)
            putJsonArray("helpers") { helpers.forEach { add(it) } }
            putJsonArray("ruled") { ruled.forEach { add(it) } }
        }.throwIfFailed()

    fun stop() = call("stop", timeout = STOP_TIMEOUT).throwIfFailed()

    fun clearLog() = call("clearLog").throwIfFailed()

    fun subscribeLog() = call("logs").throwIfFailed()

    fun importRuleList(key: String, path: String, format: RuleSetFormat, kind: RuleSetKind?): InstalledSet {
        val reply = call("rulelist", timeout = RULE_LIST_TIMEOUT) {
            put("key", key)
            put("path", path)
            put("format", format.wire)
            kind?.let { put("behavior", it.behavior) }
        }
        reply.throwIfFailed()
        val installed = checkNotNull(RuleSetKind.fromBehavior(reply.string("kind"))) { "Unknown rule list kind" }
        return InstalledSet(installed, reply["count"]?.jsonPrimitive?.longOrNull ?: 0)
    }

    fun importGeoData(path: String, base: String): Set<String> {
        val reply = call("geodata", timeout = RULE_LIST_TIMEOUT) {
            put("path", path)
            put("name", base)
        }
        reply.throwIfFailed()
        return reply.string("codes").split(CODE_SEPARATOR).filterTo(HashSet()) { it.isNotEmpty() }
    }

    fun removeRuleList(name: String) = call("rulelistRemove") { put("name", name) }.throwIfFailed()

    fun urlTest(proxies: String, url: String, timeout: Duration, ipv6: Boolean, runningOnly: Boolean): String = call("urltest", timeout = timeout + URL_TEST_MARGIN) {
        put("proxies", proxies)
        put("url", url)
        put("timeout", timeout.inWholeMilliseconds.toInt())
        put("ipv6", ipv6)
        put("runningOnly", runningOnly)
    }.let { reply ->
        reply.throwIfFailed()
        checkNotNull(reply["delays"]) { "ERKIN service returned no delays" }.toString()
    }

    fun testSites(port: Int, resolver: String, sites: List<String>, timeout: Duration, ipv6: Boolean): String =
        call("sites", timeout = SITES_TEST_TIMEOUT) {
            put("port", port)
            put("resolver", resolver)
            put("sites", sites.joinToString(" "))
            put("timeout", timeout.inWholeMilliseconds.toInt())
            put("ipv6", ipv6)
        }.let { reply ->
            reply.throwIfFailed()
            checkNotNull(reply["sites"]) { "ERKIN service returned no site results" }.toString()
        }

    fun traffic(): Traffic? = call("traffic").takeIf { it.ok }?.let { reply ->
        Traffic(reply["up"]?.jsonPrimitive?.longOrNull ?: 0, reply["down"]?.jsonPrimitive?.longOrNull ?: 0)
    }

    fun groupHealth(name: String, url: String): GroupHealth? = call("group") {
        put("name", name)
        put("url", url)
    }.takeIf { it.ok }?.let { reply ->
        (reply["group"] as? JsonObject)?.let { group ->
            GroupHealth(group["alive"]?.jsonPrimitive?.intOrNull ?: 0, group["total"]?.jsonPrimitive?.intOrNull ?: 0)
        }
    }

    fun processes(ruled: List<String>): List<HostProcess> = call("processes") {
        putJsonArray("ruled") { ruled.forEach { add(it) } }
    }.let { reply ->
        reply.throwIfFailed()
        reply["processes"]?.jsonArray.orEmpty().map { element ->
            val fields = element.jsonObject
            fun text(key: String) = fields[key]?.jsonPrimitive?.contentOrNull?.ifEmpty { null }
            HostProcess(
                pid = fields["pid"]?.jsonPrimitive?.longOrNull ?: 0,
                parent = fields["ppid"]?.jsonPrimitive?.longOrNull ?: 0,
                exe = text("exe"),
                name = text("name").orEmpty(),
                unit = text("unit"),
                packaged = text("package"),
                owner = text("owner")
            )
        }
    }

    fun connections(): String = call("connections").let { reply ->
        reply.throwIfFailed()
        checkNotNull(reply["table"]) { "ERKIN service returned no connection table" }.toString()
    }

    override fun close() {
        isOpen = false
        runCatching { link.close() }
        val waiting = synchronized(lock) { pending.values.toList().also { pending.clear() } }
        waiting.forEach { it.completeExceptionally(IOException("ERKIN service connection closed")) }
        reader.cancel()
    }

    private fun call(op: String, timeout: Duration = DEFAULT_TIMEOUT, fields: JsonObjectBuilder.() -> Unit = {}): JsonObject {
        check(isOpen) { "ERKIN service connection closed" }
        val reply = CompletableDeferred<JsonObject>()
        val id = synchronized(lock) {
            val id = ++lastId
            pending[id] = reply
            val message = buildJsonObject {
                put("id", id)
                put("op", op)
                fields()
            }
            link.send((message.toString() + "\n").encodeToByteArray())
            id
        }
        return try {
            runBlocking { withTimeout(timeout) { reply.await() } }
        } catch (late: TimeoutCancellationException) {
            throw IOException("ERKIN service did not answer '$op' in $timeout", late)
        } finally {
            synchronized(lock) { pending.remove(id) }
        }
    }

    private fun readLoop() {
        runCatching {
            while (true) {
                val line = link.incoming.readLine() ?: break
                val reply = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                (reply["log"] as? JsonObject)?.let { event ->
                    runCatching { onLog(event.string("level"), event.string("message")) }
                    continue
                }
                val id = reply["id"]?.jsonPrimitive?.longOrNull ?: continue
                synchronized(lock) { pending.remove(id) }?.complete(reply)
            }
        }
        close()
    }

    private val JsonObject.ok: Boolean get() = this["ok"]?.jsonPrimitive?.booleanOrNull == true

    private fun JsonObject.string(key: String): String = (this[key] as? JsonPrimitive)?.content.orEmpty()

    private fun JsonObject.throwIfFailed() {
        val error = string("error")
        if (error.isNotEmpty()) throw IllegalStateException(error)
    }

    private companion object {
        val DEFAULT_TIMEOUT = 10_000.milliseconds
        val CHECK_TIMEOUT = 30_000.milliseconds
        val START_TIMEOUT = 120_000.milliseconds
        val STOP_TIMEOUT = 30_000.milliseconds
        val URL_TEST_MARGIN = 2_000.milliseconds
        val SITES_TEST_TIMEOUT = 60_000.milliseconds
        val RULE_LIST_TIMEOUT = 60_000.milliseconds
        const val CODE_SEPARATOR = "\n"
    }
}
