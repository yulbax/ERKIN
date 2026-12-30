package io.github.yulbax.erkin.vpn.core

import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.util.absoluteUrl
import io.github.yulbax.erkin.util.scheme
import at.asitplus.cidre.IpAddress

enum class RuleMatch(val wire: String, val mihomo: String, val format: RuleValueFormat) {
    DOMAIN_SUFFIX("suffix", "DOMAIN-SUFFIX", RuleValues.Domain),
    DOMAIN("domain", "DOMAIN", RuleValues.Domain),
    DOMAIN_KEYWORD("keyword", "DOMAIN-KEYWORD", RuleValues.Keyword),
    IP_CIDR("ip_cidr", "IP-CIDR", RuleValues.Cidr),
    RULE_SET("ruleset", "RULE-SET", RuleValues.Link),
    COUNTRY("country", "GEOIP", RuleValues.Country),
    GEOSITE("geosite", "GEOSITE", RuleValues.GeoSite),
    GEOIP("geoip", "GEOIP", RuleValues.GeoIp),
    CATALOG("catalog", "RULE-SET", RuleValues.CatalogId);

    fun normalize(raw: String): String? = format.normalize(raw)

    fun display(value: String): String = format.display(value)

    companion object {
        fun fromWire(value: String): RuleMatch? = entries.firstOrNull { it.wire == value }
    }
}

interface RuleValueFormat {
    fun normalize(raw: String): String?

    fun display(value: String): String = value
}

enum class RuleTarget(val wire: String, val channel: ConnectionType) {
    VPN("VPN", ConnectionType.VPN),
    BYEDPI("BYEDPI", ConnectionType.BYEDPI),
    DIRECT("DIRECT", ConnectionType.DIRECT),
    BLOCK("BLOCK", ConnectionType.BLOCK);

    companion object {
        fun fromWire(value: String): RuleTarget? = entries.firstOrNull { it.wire == value }

        fun of(channel: ConnectionType): RuleTarget? = entries.firstOrNull { it.channel == channel }
    }
}

data class RuleCondition(val match: RuleMatch, val value: String) {
    companion object {
        fun of(match: RuleMatch, raw: String): RuleCondition? = match.normalize(raw)?.let { RuleCondition(match, it) }
    }
}

data class RoutingRule(val conditions: List<RuleCondition>, val target: RuleTarget, val serverId: Long? = null, val app: String? = null) {
    fun normalized(): RoutingRule? {
        val known = conditions.map { RuleCondition.of(it.match, it.value) ?: return null }
        return copy(conditions = known.distinct()).takeIf { known.isNotEmpty() }
    }
}

class ConditionInput private constructor(val conditions: List<RuleCondition>, val invalid: List<String>) {
    companion object {
        private val SEPARATORS = Regex("[\\s,;]+")

        fun of(match: RuleMatch, text: String): ConditionInput {
            val typed = (if (match == RuleMatch.RULE_SET) listOf(text.trim()) else text.split(SEPARATORS)).filter { it.isNotEmpty() }.distinct()
            return ConditionInput(typed.mapNotNull { RuleCondition.of(match, it) }.distinct(), typed.filter { match.normalize(it) == null })
        }
    }
}

object RuleValues {
    private const val MAX_DOMAIN_LENGTH = 253
    private val DOMAIN_LABELS = Regex("^[a-z0-9_]([a-z0-9_-]*[a-z0-9_])?(\\.[a-z0-9_]([a-z0-9_-]*[a-z0-9_])?)*$")
    private val KEYWORD = Regex("^[a-z0-9._-]+$")
    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
    private val IPV6 = Regex("^[0-9a-f:.]*:[0-9a-f:.]*$")

    fun isIpAddress(value: String): Boolean {
        val address = value.trim().lowercase()
        return IPV4.matches(address) || (':' in address && IPV6.matches(address))
    }

    object Domain : RuleValueFormat {
        override fun normalize(raw: String): String? {
            val input = raw.trim().lowercase()
            val host = if ("://" in input) absoluteUrl(input)?.host ?: return null else input.substringBefore('/')
            val trimmed = host.removePrefix("*.").trim('.')
            if (trimmed.isEmpty()) return null
            val ascii = runCatching { idnToAscii(trimmed) }.getOrNull()?.lowercase() ?: return null
            return ascii.takeIf { it.length <= MAX_DOMAIN_LENGTH && DOMAIN_LABELS.matches(it) }
        }

        override fun display(value: String): String = runCatching { idnToUnicode(value) }.getOrDefault(value)
    }

    object Keyword : RuleValueFormat {
        override fun normalize(raw: String): String? =
            raw.trim().lowercase().takeIf { it.length <= MAX_DOMAIN_LENGTH && KEYWORD.matches(it) }
    }

    object Cidr : RuleValueFormat {
        override fun normalize(raw: String): String? {
            val input = raw.trim().lowercase()
            val address = input.substringBefore('/')
            val v4 = IPV4.matches(address)
            if (!v4 && !IPV6.matches(address)) return null
            if (v4 && address.split('.').any { it.toInt() > 255 }) return null
            val maxPrefix = if (v4) 32 else 128
            val prefix = if ('/' in input) input.substringAfter('/').toIntOrNull() ?: return null else maxPrefix
            if (prefix !in 0..maxPrefix) return null
            val canonical = runCatching { canonical(IpAddress(address)) }.getOrNull() ?: return null
            return "$canonical/$prefix"
        }

        private fun canonical(address: IpAddress<*, *>): String = when (address) {
            is IpAddress.V4 -> address.toString()
            is IpAddress.V6 -> address.segments.joinToString(":") { (it.toInt() and 0xFFFF).toString(16) }
        }
    }

    object Link : RuleValueFormat {
        private val SCHEMES = setOf("http", "https")

        override fun normalize(raw: String): String? {
            val input = raw.trim()
            val url = absoluteUrl(input) ?: return null
            if (url.scheme !in SCHEMES || url.host.isEmpty()) return null
            return input
        }
    }

    object Country : RuleValueFormat {
        val CODES: Set<String> = ISO_COUNTRY_CODES

        override fun normalize(raw: String): String? = raw.trim().uppercase().takeIf { it in CODES }
    }

    object GeoSite : RuleValueFormat {
        private val CODE = Regex("^[a-z0-9!][a-z0-9._!-]*(@[a-z0-9!._-]+)?$")

        override fun normalize(raw: String): String? =
            raw.trim().lowercase().takeIf { it.length <= MAX_DOMAIN_LENGTH && CODE.matches(it) }
    }

    object GeoIp : RuleValueFormat {
        private val CODE = Regex("^[a-z0-9!][a-z0-9._!-]*$")

        override fun normalize(raw: String): String? =
            raw.trim().lowercase().takeIf { it.length <= MAX_DOMAIN_LENGTH && CODE.matches(it) && Country.normalize(it) == null }
    }

    object CatalogId : RuleValueFormat {
        private const val MAX_LENGTH = 48
        private val ID = Regex("^[a-z0-9]+(-[a-z0-9]+)*$")

        override fun normalize(raw: String): String? = raw.trim().takeIf { it.length <= MAX_LENGTH && ID.matches(it) }
    }
}
