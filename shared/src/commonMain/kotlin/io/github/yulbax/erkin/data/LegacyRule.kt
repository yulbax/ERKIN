package io.github.yulbax.erkin.data

import io.github.yulbax.erkin.data.catalog.CatalogMigrations
import io.github.yulbax.erkin.data.geo.GeoMigrations
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleValues
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

@Serializable
internal data class LegacyRule(
    val type: String = "",
    val value: String = "",
    val target: String = "",
    val serverId: Long? = null,
    val app: String? = null
) {
    fun upgraded(): LegacyRule = when (type) {
        RuleMatch.COUNTRY.wire -> copy(value = RuleValues.Country.normalize(value) ?: value)
        RuleMatch.RULE_SET.wire -> GeoMigrations.countryOf(value)?.let { copy(type = RuleMatch.COUNTRY.wire, value = it) } ?: this
        LEGACY_LIST -> copy(type = RuleMatch.RULE_SET.wire)
        else -> this
    }

    private fun toBackup() = RuleBackup(listOf(ConditionBackup(type, value)), target, serverId, app)

    companion object {
        const val LEGACY_COUNTRY = "country"
        const val LEGACY_LIST = "list"
        const val LAST_BACKUP_VERSION = 11

        fun toBackup(rules: List<LegacyRule>): List<RuleBackup> = CatalogMigrations.upgraded(rules).map { it.toBackup() }

        fun upgradedBackup(json: Json, backup: JsonObject): JsonObject {
            val profiles = backup["profiles"]?.let { it as? JsonArray }?.map { profile -> upgradedProfile(json, profile.jsonObject) }
            return JsonObject(backup + ("version" to JsonPrimitive(AppConfigBackup.CURRENT_VERSION)) + listOfNotNull(profiles?.let { "profiles" to JsonArray(it) }))
        }

        private fun upgradedProfile(json: Json, profile: JsonObject): JsonObject {
            val rules = profile["rules"]?.jsonArray?.let { json.decodeFromJsonElement(ListSerializer(serializer()), it) } ?: return profile
            return JsonObject(profile + ("rules" to json.encodeToJsonElement(ListSerializer(RuleBackup.serializer()), toBackup(rules))))
        }
    }
}
