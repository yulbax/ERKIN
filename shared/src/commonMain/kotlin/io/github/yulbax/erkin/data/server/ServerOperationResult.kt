package io.github.yulbax.erkin.data.server

sealed interface ServerOperationResult {
    data class Success(val affected: Int = 1) : ServerOperationResult
    data class SubscriptionSynced(val added: Int, val updated: Int, val removed: Int, val selectedDropped: Boolean) : ServerOperationResult {
        operator fun plus(other: SubscriptionSynced) = SubscriptionSynced(
            added = added + other.added,
            updated = updated + other.updated,
            removed = removed + other.removed,
            selectedDropped = selectedDropped || other.selectedDropped
        )
    }
    data class SubscriptionExists(val url: String) : ServerOperationResult
    data object InvalidLink : ServerOperationResult
    data object EmptySubscription : ServerOperationResult
    data class FetchFailed(val cause: Throwable) : ServerOperationResult
    data class Refused(val refusal: SubscriptionRefusal) : ServerOperationResult
}
