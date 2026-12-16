package io.github.yulbax.erkin.vpn

import io.github.yulbax.erkin.vpn.core.ByeDpiReachability

data class SiteGroup(val name: String, val sites: List<String>)

data class SiteResult(val host: String, val group: String, val reachable: Boolean)

fun List<SiteResult>.reachability(): ByeDpiReachability = ByeDpiReachability(count { it.reachable }, size)

object SiteListDefaults {
    val UPGRADE: Set<String> = setOf("youtube", "googlevideo")
    private val TURKISH_LISTS: Set<String> = setOf("turkiye", "discord")
    private const val TURKISH = "tr"

    fun forLanguage(language: String): Set<String> = if (language == TURKISH) TURKISH_LISTS else UPGRADE
}

object ByeDpiSites {
    val HEALTH_CHECK: List<String> = listOf(
        "youtube.com", "discord.com", "instagram.com", "facebook.com", "x.com", "twitter.com",
        "telegram.org", "rutracker.org", "proton.me", "linkedin.com", "medium.com", "cloudflare.com"
    )
}
