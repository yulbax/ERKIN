package io.github.yulbax.erkin.vpn

import io.github.yulbax.erkin.data.server.ServerOperationResult
import io.github.yulbax.erkin.data.server.GroupKind
import io.github.yulbax.erkin.data.server.runnableIn
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.vpn.core.ProbeResult

class ServerFailover(
    private val store: VpnSessionStore,
    private val checks: ServerChecks,
    private val log: AppLog
) {
    suspend fun replace(testAgain: Boolean): Boolean {
        val inputs = store.load()
        val serverId = inputs.main.server?.id ?: return false
        val group = inputs.mainGroup
        if (group == null) {
            log.i(TAG, "server $serverId is not in a group; nothing to switch to")
            return false
        }
        val candidates = inputs.servers.runnableIn(group.id).filter { it.id != serverId }
        val target = checks.firstAnswering(candidates.map { it.id })?.let { id -> candidates.first { it.id == id } }
        if (target == null) {
            log.w(TAG, "no other server of group ${group.id} answers; keeping server $serverId")
            return false
        }
        if (testAgain) {
            val result = checks.check(listOf(serverId))?.get(serverId)
            if (result is ProbeResult.Answered) {
                log.i(TAG, "server $serverId answers again ($result); keeping it")
                return false
            }
        }
        log.i(TAG, "switching from server $serverId to ${target.id}, the first server of group ${group.id} to answer")
        store.select(inputs.profile.id, target)
        return true
    }

    suspend fun refreshSubscription() {
        val group = store.load().mainGroup
        if (group?.kind is GroupKind.Subscription) refresh(group.id)
    }

    private suspend fun refresh(id: Long) {
        log.i(TAG, "refreshing subscription $id")
        when (val result = store.refreshSubscription(id)) {
            is ServerOperationResult.SubscriptionSynced ->
                log.i(TAG, "subscription refreshed: +${result.added} ~${result.updated} -${result.removed}")
            is ServerOperationResult.Success, is ServerOperationResult.SubscriptionExists -> Unit
            ServerOperationResult.EmptySubscription ->
                log.i(TAG, "subscription refresh returned no servers; keeping the stored list")
            is ServerOperationResult.FetchFailed ->
                log.w(TAG, "subscription refresh failed; keeping the stored list", result.cause)
            ServerOperationResult.InvalidLink ->
                log.w(TAG, "subscription refresh rejected an invalid link; keeping the stored list")
            is ServerOperationResult.Refused ->
                log.w(TAG, "subscription refused this device: ${result.refusal}; keeping the stored list")
        }
    }

    private companion object {
        const val TAG = "ServerFailover"
    }
}
