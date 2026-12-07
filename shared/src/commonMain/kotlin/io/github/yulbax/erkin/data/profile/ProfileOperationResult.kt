package io.github.yulbax.erkin.data.profile

sealed interface ProfileOperationResult {
    data class Success(val affected: Int = 1) : ProfileOperationResult
    data class SubscriptionSynced(val added: Int, val updated: Int, val removed: Int, val selectedDropped: Boolean) : ProfileOperationResult {
        operator fun plus(other: SubscriptionSynced) = SubscriptionSynced(
            added = added + other.added,
            updated = updated + other.updated,
            removed = removed + other.removed,
            selectedDropped = selectedDropped || other.selectedDropped
        )
    }
    data class SubscriptionExists(val url: String) : ProfileOperationResult
    data object InvalidLink : ProfileOperationResult
    data object EmptySubscription : ProfileOperationResult
    data class FetchFailed(val cause: Throwable) : ProfileOperationResult
    data class Refused(val refusal: SubscriptionRefusal) : ProfileOperationResult
}
