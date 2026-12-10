package io.github.yulbax.erkin.update

import io.github.yulbax.erkin.util.readBounded
import java.io.IOException
import io.github.yulbax.erkin.vpn.DownloadRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.io.asSource
import kotlinx.io.buffered
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Duration.Companion.milliseconds

object GitHubReleases {
    private const val RELEASES_URL = "https://api.github.com/repos/yulbax/ERKIN/releases?per_page=30"
    private val TIMEOUT = 15_000.milliseconds
    private const val MAX_BYTES = 1L shl 20
    private const val SHA256_PREFIX = "sha256:"
    private val BUILD_LABEL = Regex("""\(([0-9a-f]{7,40})\)$""")
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun releases(route: DownloadRoute): List<AppRelease> = parse(runInterruptible(Dispatchers.IO) { download(route) })

    fun parse(body: String): List<AppRelease> = json.decodeFromString<List<ReleaseJson>>(body).mapNotNull(::release)

    private fun release(release: ReleaseJson): AppRelease? {
        if (release.draft || release.prerelease) return null
        val version = AppVersion.parse(release.tag) ?: return null
        return AppRelease(
            version = version,
            pageUrl = release.page,
            assets = release.assets.map { asset ->
                ReleaseAsset(
                    name = asset.name,
                    url = asset.url,
                    size = asset.size,
                    sha256 = asset.digest?.takeIf { it.startsWith(SHA256_PREFIX) }?.removePrefix(SHA256_PREFIX),
                    build = asset.label?.let { BUILD_LABEL.find(it) }?.groupValues?.get(1)
                )
            },
            notes = release.body.orEmpty().trim()
        )
    }

    private fun download(route: DownloadRoute): String = route.fetch(RELEASES_URL) { connection ->
        connection.connectTimeout = TIMEOUT.inWholeMilliseconds.toInt()
        connection.readTimeout = TIMEOUT.inWholeMilliseconds.toInt()
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            connection.inputStream.asSource().buffered().use { it.readBounded(MAX_BYTES).decodeToString() }
        } finally {
            connection.disconnect()
        }
    }

    @Serializable
    private class ReleaseJson(
        @SerialName("tag_name") val tag: String,
        @SerialName("html_url") val page: String,
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        val body: String? = null,
        val assets: List<AssetJson> = emptyList()
    )

    @Serializable
    private class AssetJson(
        val name: String,
        @SerialName("browser_download_url") val url: String,
        val size: Long = 0,
        val digest: String? = null,
        val label: String? = null
    )
}
