package io.github.yulbax.erkin.geodata

enum class GeoBase(val wire: String, val fileName: String, private val release: String) {
    SITE("geosite", "GeoSite.dat", "geosite.dat"),
    IP("geoip", "GeoIP.dat", "geoip.dat"),
    ASN("asn", "ASN.mmdb", "GeoLite2-ASN.mmdb");

    val url: String get() = RELEASE_URL + release

    val hasCodes: Boolean get() = this != ASN

    companion object {
        private const val RELEASE_URL = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/release/"

        fun fromWire(value: String?): GeoBase? = entries.firstOrNull { it.wire == value }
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
            GeoBase.SITE -> code.removePrefix(NEGATION).substringBefore(ATTRIBUTE).takeIf { it.isNotEmpty() }?.let { GeoNeed(base, it) }
        }
    }

    companion object {
        private const val LAN = "lan"
        private const val NEGATION = "!"
        private const val ATTRIBUTE = '@'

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
}

object GeoNeeds {
    private val REFERENCE = Regex("""(?:^|\()\s*([A-Za-z-]+)\s*,\s*([^,()\s]+)""")

    fun of(condition: String): List<GeoNeed> =
        REFERENCE.findAll(condition).mapNotNull { match -> GeoRuleType.of(match.groupValues[1])?.need(match.groupValues[2]) }.toList()
}
