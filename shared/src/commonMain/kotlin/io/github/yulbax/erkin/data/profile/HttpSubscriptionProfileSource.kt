package io.github.yulbax.erkin.data.profile

import io.github.yulbax.erkin.util.absoluteUrl
import io.github.yulbax.erkin.util.scheme
import io.github.yulbax.erkin.proxy.ClashRulesReader
import io.github.yulbax.erkin.proxy.SubscriptionParser
import io.github.yulbax.erkin.proxy.protocol.decodeBase64Lenient
import io.github.yulbax.erkin.util.readBounded
import io.github.yulbax.erkin.vpn.DownloadRoute
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.takeFrom
import kotlinx.io.IOException
import kotlin.time.Duration.Companion.milliseconds

class HttpSubscriptionProfileSource(
    private val route: DownloadRoute = DownloadRoute(),
    private val device: () -> DeviceIdentity? = { null }
) : SubscriptionProfileSource {
    override suspend fun fetch(url: String): FetchedSubscription {
        val body = download(url, MAX_REDIRECTS)
        return FetchedSubscription(
            profiles = SubscriptionParser.parseBody(body.text),
            info = SubscriptionInfo(
                title = SubscriptionHeaders.title(body.title),
                usage = SubscriptionHeaders.usage(body.userInfo),
                notes = SubscriptionNotes(
                    supportUrl = SubscriptionHeaders.link(body.supportUrl),
                    pageUrl = SubscriptionHeaders.link(body.pageUrl),
                    announce = SubscriptionHeaders.announce(body.announce),
                    updateHours = SubscriptionHeaders.updateHours(body.updateInterval)
                )
            ),
            rules = ClashRulesReader.read(body.text)
        )
    }

    private suspend fun download(url: String, redirectsLeft: Int): Body {
        val reply = route.fetch(url, TIMEOUT, followRedirects = false, request = {
            header(HttpHeaders.UserAgent, SubscriptionHeaders.CLIENT)
            device()?.headers?.forEach { (name, value) -> header(name, value) }
        }) { response ->
            val code = response.status.value
            SubscriptionRefusal.of(code) { response.headers[it] }?.let { throw SubscriptionRefusedException(it) }
            if (code in 300..399) {
                Redirect(response.headers[HttpHeaders.Location] ?: throw IOException("Redirect without location"))
            } else {
                if (code !in 200..299) throw IOException("HTTP $code")
                Body(
                    text = response.readBounded(MAX_BYTES).decodeToString(),
                    title = response.headers[SubscriptionHeaders.TITLE],
                    userInfo = response.headers[SubscriptionHeaders.USER_INFO],
                    supportUrl = response.headers[SubscriptionHeaders.SUPPORT_URL],
                    pageUrl = response.headers[SubscriptionHeaders.PAGE_URL],
                    announce = response.headers[SubscriptionHeaders.ANNOUNCE],
                    updateInterval = response.headers[SubscriptionHeaders.UPDATE_INTERVAL]
                )
            }
        }
        return when (reply) {
            is Body -> reply
            is Redirect -> {
                if (redirectsLeft == 0) throw IOException("Too many redirects")
                download(resolve(url, reply.location), redirectsLeft - 1)
            }
        }
    }

    private fun resolve(base: String, location: String): String =
        URLBuilder(base).takeFrom(location).apply { encodedPathSegments = withoutDotSegments(encodedPathSegments) }.buildString()

    private fun withoutDotSegments(segments: List<String>): List<String> {
        val kept = ArrayList<String>(segments.size)
        segments.forEach { segment ->
            when (segment) {
                "." -> Unit
                ".." -> if (kept.size > 1) kept.removeAt(kept.lastIndex)
                else -> kept += segment
            }
        }
        if (segments.lastOrNull() == "." || segments.lastOrNull() == "..") kept += ""
        return kept
    }

    private sealed interface Reply
    private class Body(
        val text: String,
        val title: String?,
        val userInfo: String?,
        val supportUrl: String?,
        val pageUrl: String?,
        val announce: String?,
        val updateInterval: String?
    ) : Reply
    private class Redirect(val location: String) : Reply

    private companion object {
        val TIMEOUT = 15_000.milliseconds
        const val MAX_REDIRECTS = 5
        const val MAX_BYTES = 10L shl 20
    }
}

internal object SubscriptionHeaders {
    const val TITLE = "profile-title"
    const val USER_INFO = "subscription-userinfo"
    const val SUPPORT_URL = "support-url"
    const val PAGE_URL = "profile-web-page-url"
    const val ANNOUNCE = "announce"
    const val UPDATE_INTERVAL = "profile-update-interval"
    const val CLIENT = "clash.meta"
    private const val BASE64_PREFIX = "base64:"
    private const val MAX_TITLE_LENGTH = 128
    private const val MAX_ANNOUNCE_LENGTH = 500
    private const val MAX_LINK_LENGTH = 2048
    private val LINK_SCHEMES = setOf("http", "https", "tg")
    private val UPDATE_HOURS = 1..720

    fun title(raw: String?): String? =
        decoded(raw)?.trim()?.take(MAX_TITLE_LENGTH)?.takeIf { it.isNotEmpty() }

    fun announce(raw: String?): String? =
        decoded(raw)?.filter { it == '\n' || !it.isISOControl() }?.trim()?.take(MAX_ANNOUNCE_LENGTH)?.takeIf { it.isNotEmpty() }

    fun link(raw: String?): String? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() && it.length <= MAX_LINK_LENGTH } ?: return null
        val scheme = absoluteUrl(value)?.takeIf { it.host.isNotEmpty() }?.scheme ?: return null
        return value.takeIf { scheme in LINK_SCHEMES }
    }

    fun updateHours(raw: String?): Int? = raw?.trim()?.toIntOrNull()?.takeIf { it in UPDATE_HOURS }

    private fun decoded(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        return if (value.startsWith(BASE64_PREFIX, ignoreCase = true)) {
            decodeBase64Lenient(value.substring(BASE64_PREFIX.length))
        } else {
            value
        }
    }

    fun usage(raw: String?): SubscriptionUsage? {
        val fields = raw.orEmpty().split(';').mapNotNull { part ->
            val key = part.substringBefore('=', "").trim().lowercase()
            val number = part.substringAfter('=', "").trim().toDoubleOrNull()?.toLong()
            if (key.isEmpty() || number == null || number < 0) null else key to number
        }.toMap()
        if (fields.keys.none { it in USAGE_KEYS }) return null
        return SubscriptionUsage(
            upload = fields["upload"] ?: 0,
            download = fields["download"] ?: 0,
            total = fields["total"] ?: 0,
            expire = fields["expire"] ?: 0
        )
    }

    private val USAGE_KEYS = setOf("upload", "download", "total", "expire")
}
