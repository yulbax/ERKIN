package io.github.yulbax.erkin.data.profile

import io.github.yulbax.erkin.proxy.ServerAddress
import io.github.yulbax.erkin.proxy.descriptorJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

enum class ServerSecurity(val label: String) {
    TLS("tls"),
    REALITY("reality")
}

data class ServerEndpoint(val address: ServerAddress, val transport: String?, val security: ServerSecurity?)

fun ProfileEntity.endpoint(): ServerEndpoint? {
    val handler = protocol?.handler ?: return null
    val descriptor = runCatching { descriptorJson.parseToJsonElement(outboundJson) }.getOrNull() as? JsonObject ?: return null
    val address = handler.server(descriptor) ?: return null
    val transport = (descriptor["network"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    val security = when {
        descriptor["reality-opts"] != null -> ServerSecurity.REALITY
        (descriptor["tls"] as? JsonPrimitive)?.booleanOrNull == true -> ServerSecurity.TLS
        else -> null
    }
    return ServerEndpoint(address, transport, security)
}
