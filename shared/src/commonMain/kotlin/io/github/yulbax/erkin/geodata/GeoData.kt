package io.github.yulbax.erkin.geodata

import io.github.yulbax.erkin.vpn.core.RuleValues

enum class GeoBase(val wire: String, val fileName: String, private val release: String) {
    SITE("geosite", "GeoSite.dat", "geosite.dat"),
    IP("geoip", "GeoIP.dat", "geoip.dat"),
    ASN("asn", "ASN.mmdb", "GeoLite2-ASN.mmdb");

    val url: String get() = RELEASE_URL + release

    val hasCodes: Boolean get() = this != ASN

    companion object {
        private const val RELEASE_URL = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/release/"

        fun fromWire(value: String?): GeoBase? = entries.firstOrNull { it.wire == value }

        fun listed(present: Set<GeoBase>): List<GeoBase> = entries.filter { it.hasCodes || it in present }
    }
}

enum class GeoRuleType(val mihomo: String, val base: GeoBase) {
    GEOSITE("GEOSITE", GeoBase.SITE),
    GEOIP("GEOIP", GeoBase.IP),
    SRC_GEOIP("SRC-GEOIP", GeoBase.IP),
    IP_ASN("IP-ASN", GeoBase.ASN),
    SRC_IP_ASN("SRC-IP-ASN", GeoBase.ASN);

    fun need(value: String): GeoNeed? {
        val code = value.trim().lowercase()
        return when (base) {
            GeoBase.ASN -> GeoNeed(base)
            GeoBase.IP -> code.takeUnless { it == LAN || it.isEmpty() }?.let { GeoNeed(base, it) }
            GeoBase.SITE -> code.removePrefix(NEGATION).substringBefore(GeoCode.ATTRIBUTE).takeIf { it.isNotEmpty() }?.let { GeoNeed(base, it) }
        }
    }

    companion object {
        private const val LAN = "lan"
        private const val NEGATION = "!"

        fun of(mihomo: String): GeoRuleType? = entries.firstOrNull { it.mihomo.equals(mihomo.trim(), ignoreCase = true) }
    }
}

data class GeoNeed(val base: GeoBase, val code: String? = null)

data class GeoInventory(val codes: Map<GeoBase, Set<String>> = emptyMap()) {
    fun installed(base: GeoBase): Boolean = base in codes

    fun has(need: GeoNeed): Boolean {
        val known = codes[need.base] ?: return false
        return need.code == null || need.code in known
    }

    fun missing(needs: Collection<GeoNeed>): Set<GeoBase> = needs.mapTo(LinkedHashSet()) { it.base }.filterNotTo(LinkedHashSet(), ::installed)

    val sites: List<GeoCode>? get() = codes[GeoBase.SITE]?.let(GeoCode::listOf)

    val networks: List<String>? get() = codes[GeoBase.IP]?.filter { RuleValues.GeoIp.normalize(it) == it }?.sorted()
}

enum class GeoAttribute(val wire: String) {
    ADS("ads"),
    TELEMETRY("telemetry"),
    CHINA("cn"),
    OUTSIDE_CHINA("!cn");

    companion object {
        fun fromWire(value: String): GeoAttribute? = entries.firstOrNull { it.wire == value }
    }
}

data class GeoCode(val name: String, val attributes: List<String> = emptyList()) {
    fun code(attribute: String?): String = if (attribute == null) name else "$name$ATTRIBUTE$attribute"

    companion object {
        const val ATTRIBUTE = '@'

        fun listOf(codes: Collection<String>): List<GeoCode> =
            codes.groupBy({ it.substringBefore(ATTRIBUTE) }, { it.substringAfter(ATTRIBUTE, "") })
                .map { (name, attributes) -> GeoCode(name, attributes.filter { it.isNotEmpty() }.sorted()) }
                .sortedBy { it.name }

        fun count(codes: Collection<String>): Int = codes.count { ATTRIBUTE !in it }

        fun search(codes: List<GeoCode>, query: String): List<GeoCode> {
            val wanted = query.trim().lowercase()
            if (wanted.isEmpty()) return codes
            return codes.mapNotNull { code -> rank(code.name, wanted)?.let { it to code } }
                .sortedWith(compareBy({ it.first }, { it.second.name.length }, { it.second.name }))
                .map { it.second }
        }

        private fun rank(name: String, query: String): Int? = when {
            name == query -> 0
            name.startsWith(query) -> 1
            WORD_STARTS.any { "$it$query" in name } -> 2
            query in name -> 3
            else -> null
        }

        private val WORD_STARTS = listOf('-', '!', '.')
    }
}

object GeoNeeds {
    private val REFERENCE = Regex("""(?:^|\()\s*([A-Za-z-]+)\s*,\s*([^,()\s]+)""")

    fun of(condition: String): List<GeoNeed> =
        REFERENCE.findAll(condition).mapNotNull { match -> GeoRuleType.of(match.groupValues[1])?.need(match.groupValues[2]) }.toList()
}
