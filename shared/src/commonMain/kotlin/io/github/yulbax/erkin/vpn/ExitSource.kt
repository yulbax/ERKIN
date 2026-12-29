package io.github.yulbax.erkin.vpn

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class ExitSource(val url: String, val referer: String?) {
    META("https://speed.cloudflare.com/meta", "https://speed.cloudflare.com/") {
        override fun read(answer: String): ExitCountry.Known? {
            val meta = runCatching { json.decodeFromString<Meta>(answer) }.getOrNull() ?: return null
            val owner = meta.asOrganization?.takeIf { it.isNotBlank() }?.let { name -> meta.asn?.let { NetworkOwner(name, it.toString()) } }
            return exit(meta.country, meta.clientIp)?.copy(owner = owner)
        }
    },
    TRACE("https://www.cloudflare.com/cdn-cgi/trace", null) {
        override fun read(answer: String): ExitCountry.Known? {
            val fields = answer.lineSequence().associate { it.substringBefore('=') to it.substringAfter('=', "").trim() }
            return exit(fields["loc"], fields["ip"])
        }
    };

    abstract fun read(answer: String): ExitCountry.Known?

    @Serializable
    private data class Meta(
        val clientIp: String? = null,
        val country: String? = null,
        val asn: Long? = null,
        val asOrganization: String? = null
    )

    private companion object {
        const val UNKNOWN_CODE = "XX"
        val CODE = Regex("[A-Za-z]{2}")
        val json = Json { ignoreUnknownKeys = true }

        fun exit(country: String?, address: String?): ExitCountry.Known? {
            val code = country?.takeIf(CODE::matches)?.uppercase()?.takeIf { it != UNKNOWN_CODE } ?: return null
            return address?.takeIf { it.isNotEmpty() }?.let { ExitCountry.Known(code, it) }
        }
    }
}
