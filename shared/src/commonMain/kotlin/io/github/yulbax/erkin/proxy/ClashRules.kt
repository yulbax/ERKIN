package io.github.yulbax.erkin.proxy

import io.github.yulbax.erkin.geodata.GeoRuleType
import io.github.yulbax.erkin.data.server.SkipReason
import io.github.yulbax.erkin.data.server.SkippedRule
import io.github.yulbax.erkin.data.server.SubscriptionProvider
import io.github.yulbax.erkin.data.server.SubscriptionRule
import io.github.yulbax.erkin.data.server.SubscriptionRules
import io.github.yulbax.erkin.data.server.SubscriptionTarget
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

internal object ClashRulesReader {
    private const val SEPARATOR = ','
    private const val MATCH = "MATCH"
    private const val RULE_SET = "RULE-SET"
    private const val PROVIDER_HTTP = "http"
    private const val PROVIDER_INLINE = "inline"
    private val DROPPED_PROVIDER_KEYS = setOf("path", "proxy")
    private val COMPOSITE = setOf("AND", "OR", "NOT")
    private val SUPPORTED = setOf(
        "DOMAIN", "DOMAIN-SUFFIX", "DOMAIN-KEYWORD", "DOMAIN-REGEX", "DOMAIN-WILDCARD",
        "IP-CIDR", "IP-CIDR6", "IP-SUFFIX", "SRC-IP-CIDR", "SRC-IP-SUFFIX",
        "DST-PORT", "SRC-PORT", "IN-PORT", "IN-TYPE", "NETWORK", "UID", "DSCP",
        "PROCESS-NAME", "PROCESS-NAME-REGEX", "PROCESS-PATH", "PROCESS-PATH-REGEX",
        RULE_SET
    ) + COMPOSITE + GeoRuleType.entries.map { it.mihomo }
    private val NESTED_TYPE = Regex("""\(\s*([A-Za-z0-9-]+)\s*,""")

    fun read(text: String): SubscriptionRules? {
        val root = ClashYamlDocument.load(text) as? JsonObject ?: return null
        val lines = (root["rules"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
            ?: return null
        val providers = providers(root["rule-providers"] as? JsonObject)
        val targets = TargetResolver(root)
        val declared = providers.mapTo(HashSet()) { it.name }
        val rules = mutableListOf<SubscriptionRule>()
        val skipped = mutableListOf<SkippedRule>()
        lines.forEach { line ->
            when (val parsed = parse(line, declared, targets)) {
                Parsed.Dropped -> Unit
                is Parsed.Kept -> rules += parsed.rule
                is Parsed.Skipped -> skipped += SkippedRule(line, parsed.reason)
            }
        }
        val used = rules.flatMap { it.providers }.toSet()
        return SubscriptionRules(rules, providers.filter { it.name in used }, skipped).takeUnless { it.isEmpty }
    }

    private sealed interface Parsed {
        data object Dropped : Parsed
        data class Kept(val rule: SubscriptionRule) : Parsed
        data class Skipped(val reason: SkipReason) : Parsed
    }

    private fun parse(line: String, declared: Set<String>, targets: TargetResolver): Parsed {
        val tokens = splitTopLevel(line)
        val type = tokens.first().uppercase()
        if (type == MATCH) return Parsed.Dropped
        val conditionSize = 2
        if (tokens.size < conditionSize + 1) return Parsed.Skipped(SkipReason.UNSUPPORTED)
        val condition = tokens.take(conditionSize).joinToString(SEPARATOR.toString())
        if (!supported(type, condition.substringAfter(SEPARATOR))) return Parsed.Skipped(SkipReason.UNSUPPORTED)
        val rule = SubscriptionRule(condition, tokens.drop(conditionSize + 1), SubscriptionTarget.VPN)
        if (rule.providers.any { it !in declared }) return Parsed.Skipped(SkipReason.NO_PROVIDER)
        val target = targets.resolve(tokens[conditionSize]) ?: return Parsed.Skipped(SkipReason.NO_TARGET)
        return Parsed.Kept(rule.copy(target = target))
    }

    private fun supported(type: String, argument: String): Boolean {
        val types = if (type in COMPOSITE) listOf(type) + NESTED_TYPE.findAll(argument).map { it.groupValues[1].uppercase() } else listOf(type)
        return types.all { it in SUPPORTED }
    }

    private fun splitTopLevel(line: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        var depth = 0
        line.forEach { char ->
            when {
                char == '(' -> depth++
                char == ')' -> depth--
            }
            if (char == SEPARATOR && depth <= 0) {
                tokens += current.toString().trim()
                current.clear()
            } else {
                current.append(char)
            }
        }
        tokens += current.toString().trim()
        return tokens
    }

    private fun providers(definitions: JsonObject?): List<SubscriptionProvider> =
        definitions.orEmpty().mapNotNull { (name, element) ->
            val definition = element as? JsonObject ?: return@mapNotNull null
            val keep = when ((definition["type"] as? JsonPrimitive)?.contentOrNull?.lowercase()) {
                PROVIDER_HTTP -> (definition["url"] as? JsonPrimitive)?.contentOrNull?.isNotBlank() == true
                PROVIDER_INLINE -> definition["payload"] is JsonArray
                else -> false
            }
            if (keep) SubscriptionProvider(name, JsonObject(definition.filterKeys { it !in DROPPED_PROVIDER_KEYS })) else null
        }

    private class TargetResolver(root: JsonObject) {
        private val proxies = (root["proxies"] as? JsonArray).orEmpty().mapNotNull { name(it as? JsonObject) }.toSet()
        private val groups = (root["proxy-groups"] as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .mapNotNull { group -> name(group)?.let { it to group } }
            .toMap()

        fun resolve(name: String, visited: Set<String> = emptySet()): SubscriptionTarget? {
            BUILT_IN[name]?.let { return it }
            if (name in proxies) return SubscriptionTarget.VPN
            if (name in visited) return null
            val group = groups[name] ?: return null
            return when ((group["type"] as? JsonPrimitive)?.contentOrNull?.lowercase()) {
                "select" -> firstMember(group)?.let { resolve(it, visited + name) }
                    ?: SubscriptionTarget.VPN.takeIf { firstMember(group) == null && providesMembers(group) }
                "url-test", "fallback", "load-balance" -> SubscriptionTarget.VPN
                else -> null
            }
        }

        private fun firstMember(group: JsonObject): String? =
            ((group["proxies"] as? JsonArray)?.firstOrNull() as? JsonPrimitive)?.contentOrNull

        private fun providesMembers(group: JsonObject): Boolean =
            group.keys.any { it == "use" || it.startsWith("include-all") }

        private fun name(item: JsonObject?): String? = (item?.get("name") as? JsonPrimitive)?.contentOrNull

        private companion object {
            val BUILT_IN = mapOf(
                "DIRECT" to SubscriptionTarget.DIRECT,
                "REJECT" to SubscriptionTarget.BLOCK,
                "REJECT-DROP" to SubscriptionTarget.BLOCK
            )
        }
    }
}
