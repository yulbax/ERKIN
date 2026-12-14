package io.github.yulbax.erkin.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.server.MainServer
import io.github.yulbax.erkin.data.server.ServerTree
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

data class ProfilesUiState(
    val loaded: Boolean = false,
    val profiles: List<Profile> = emptyList(),
    val main: MainServer = MainServer.None
) {
    val active: Profile? get() = profiles.firstOrNull { it.active }
}

class ProfilesViewModel(
    private val profiles: ProfileRepository,
    stored: StoredDataCache
) : ViewModel() {

    val uiState: StateFlow<ProfilesUiState> = combine(profiles.profiles, stored.tree, ::uiStateOf)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), ProfilesUiState())

    fun activate(id: ProfileId) {
        viewModelScope.launch(Dispatchers.IO) { profiles.activate(id) }
    }

    fun create(source: ProfileId, name: String) {
        viewModelScope.launch(Dispatchers.IO) { profiles.create(source, name) }
    }

    fun rename(id: ProfileId, name: String) {
        viewModelScope.launch(Dispatchers.IO) { profiles.rename(id, name) }
    }

    fun delete(id: ProfileId) {
        viewModelScope.launch(Dispatchers.IO) { profiles.delete(id) }
    }

    private fun uiStateOf(all: List<Profile>, tree: ServerTree) = ProfilesUiState(loaded = true, profiles = all, main = tree.main)
}

fun List<Profile>.displayNames(defaultName: String): Map<ProfileId, String> {
    val taken = HashSet<String>()
    return associate { profile ->
        val name = profile.name.ifBlank { defaultName }
        val numbered = generateSequence(2) { it + 1 }.map { "$name ($it)" }
        profile.id to (sequenceOf(name) + numbered).first(taken::add)
    }
}
