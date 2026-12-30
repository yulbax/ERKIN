package io.github.yulbax.erkin.vpn

import io.github.yulbax.erkin.vpn.core.RuleTarget
import io.github.yulbax.erkin.vpn.core.RuleMatch
import io.github.yulbax.erkin.vpn.core.RuleCondition
import io.github.yulbax.erkin.data.rules.SavedRule
import io.github.yulbax.erkin.builtInCatalog
import io.github.yulbax.erkin.data.App
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.channelsOf
import io.github.yulbax.erkin.data.profile.MainRoute
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.data.server.AppliedSubscriptionRules
import io.github.yulbax.erkin.data.server.ServerEntity
import io.github.yulbax.erkin.data.server.ServerGroupEntity
import io.github.yulbax.erkin.data.server.ServerOperationResult
import io.github.yulbax.erkin.vpn.core.NetworkOptions
import io.github.yulbax.erkin.vpn.core.RoutingRule
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf

internal fun testProfile(apps: List<App> = emptyList(), main: MainRoute = MainRoute.None) = Profile(
    id = ProfileId(1),
    uid = "test",
    name = "",
    active = true,
    main = main,
    newApps = ConnectionType.BYPASS,
    channels = channelsOf(apps),
    rules = emptyList(),
    byeDpiArgs = "",
    network = NetworkOptions.DEFAULT
)

internal fun sessionInputs(
    apps: List<App> = emptyList(),
    servers: List<ServerEntity> = emptyList(),
    main: ServerEntity? = servers.firstOrNull(),
    groups: List<ServerGroupEntity> = emptyList()
) = SessionInputs(testProfile(apps, main?.let { MainRoute.Server(it.id) } ?: MainRoute.None), servers, groups, catalog = builtInCatalog)

internal fun SessionInputs.onNewApps(channel: ConnectionType) = copy(profile = profile.copy(newApps = channel))

internal fun SessionInputs.withRules(rules: List<RoutingRule>) = copy(
    profile = profile.copy(
        rules = rules.mapIndexed { index, rule -> SavedRule(index + 1L, rule) }
    )
)

internal fun ruleOf(match: RuleMatch, value: String, target: RuleTarget, serverId: Long? = null, app: String? = null) =
    RoutingRule(listOf(RuleCondition(match, value)), target, serverId, app)

internal fun SessionInputs.withSubscription(applied: AppliedSubscriptionRules) = copy(
    servers = servers.map { it.copy(groupId = applied.groupId) },
    groups = listOf(ServerGroupEntity(id = applied.groupId, url = "https://sub.example", rules = applied.rules.encode(), rulesEnabled = true))
)

internal open class FixedStore(private val inputs: SessionInputs?) : VpnSessionStore {
    override fun inputs(): Flow<SessionInputs> = flowOf(checkNotNull(inputs) { "this test must not read the database" })
    override suspend fun load(): SessionInputs = inputs().first()
    override suspend fun refreshServers() = Unit
    override suspend fun refreshSubscription(groupId: Long): ServerOperationResult = ServerOperationResult.EmptySubscription
    override suspend fun refreshDueSubscriptions() = Unit
    override suspend fun select(profile: ProfileId, server: ServerEntity) = Unit
}
