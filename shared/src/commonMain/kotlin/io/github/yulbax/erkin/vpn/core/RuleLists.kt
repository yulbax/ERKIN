package io.github.yulbax.erkin.vpn.core

import org.kotlincrypto.hash.sha2.SHA256

enum class RuleSetKind(val behavior: String) {
    DOMAIN("domain"),
    IPCIDR("ipcidr");

    companion object {
        fun fromBehavior(value: String?): RuleSetKind? = entries.firstOrNull { it.behavior == value }
    }
}

enum class RuleSetFormat(val wire: String) {
    TEXT("text"),
    MRS("mrs");

    companion object {
        fun fromWire(value: String?): RuleSetFormat? = entries.firstOrNull { it.wire == value }
    }
}

data class RuleListSource(val url: String, val kind: RuleSetKind?)

object RuleLists {
    const val DIRECTORY = "lists"
    private const val KEY_BYTES = 8
    private const val EXTENSION = "mrs"

    fun url(condition: RuleCondition): String? = when (condition.match) {
        RuleMatch.RULE_SET -> condition.value
        RuleMatch.DOMAIN_SUFFIX, RuleMatch.DOMAIN, RuleMatch.DOMAIN_KEYWORD, RuleMatch.IP_CIDR, RuleMatch.COUNTRY, RuleMatch.GEOSITE, RuleMatch.GEOIP, RuleMatch.CATALOG -> null
    }

    fun key(url: String): String =
        SHA256().digest(url.encodeToByteArray()).copyOf(KEY_BYTES).toHexString()

    fun fileName(url: String, kind: RuleSetKind): String = "${key(url)}.${kind.behavior}.$EXTENSION"

    fun path(url: String, kind: RuleSetKind): String = "$DIRECTORY/${fileName(url, kind)}"

    fun providerName(url: String, kind: RuleSetKind): String = "list-${key(url)}-${kind.behavior}"
}
