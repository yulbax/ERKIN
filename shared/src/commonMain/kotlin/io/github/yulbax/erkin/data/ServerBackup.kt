package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import kotlinx.serialization.Serializable

@Serializable
data class ServerBackup(
    val id: Long = 0,
    val name: String = "",
    val type: String = "",
    val link: String = "",
    val outboundJson: String = "",
    val selected: Boolean = false,
    val subscriptionUrl: String = "",
    val subscriptionName: String? = null,
    val groupId: Long? = null,
    val remembered: Boolean = false,
    val wholeGroup: Boolean = false,
    val hidden: Boolean = false
) {
    fun toEntity(groupId: Long? = null) = ServerEntity(
        id = id,
        name = name,
        type = type,
        link = link,
        outboundJson = outboundJson,
        selected = selected,
        groupId = groupId,
        hidden = hidden
    )

    companion object {
        fun of(server: ServerEntity, group: ServerGroupEntity?) = ServerBackup(
            id = server.id,
            name = server.name,
            type = server.type,
            link = server.link,
            outboundJson = server.outboundJson,
            selected = server.selected,
            subscriptionUrl = group?.url.orEmpty(),
            subscriptionName = group?.name,
            groupId = group?.id,
            remembered = group?.currentId == server.id,
            wholeGroup = group?.takeIf { it.currentId == server.id }?.wholeGroup == true,
            hidden = server.hidden
        )
    }
}
