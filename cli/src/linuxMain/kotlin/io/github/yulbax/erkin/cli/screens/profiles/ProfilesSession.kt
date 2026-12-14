package io.github.yulbax.erkin.cli.screens.profiles

import io.github.yulbax.erkin.cli.screens.Ask
import io.github.yulbax.erkin.cli.screens.Navigator
import io.github.yulbax.erkin.cli.screens.TuiModels
import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.cli.text.Tr
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.ui.viewmodel.ProfilesUiState
import io.github.yulbax.erkin.ui.viewmodel.displayNames

internal class ProfilesView(private val state: ProfilesUiState) {
    private val names: Map<ProfileId, String> = state.profiles.displayNames(Tr(Text.profile_default_name))

    val loaded: Boolean get() = state.loaded
    val profiles: List<Profile> get() = state.profiles
    val active: Profile? get() = state.active
    val main get() = state.main

    fun nameOf(profile: Profile): String = names.getValue(profile.id)
}

internal class ProfilesSession(models: TuiModels, private val navigator: Navigator) {
    private val viewModel = models.profiles

    fun view() = ProfilesView(viewModel.uiState.value)

    fun activate(profile: Profile) = viewModel.activate(profile.id)

    fun create() {
        val source = view().active ?: return
        navigator.ask(Ask.Input(Tr(Text.profile_new), maxLength = Profile.MAX_NAME_LENGTH) { name -> viewModel.create(source.id, name) })
    }

    fun rename(profile: Profile) =
        navigator.ask(Ask.Input(Tr(Text.rename), profile.name, maxLength = Profile.MAX_NAME_LENGTH) { name -> viewModel.rename(profile.id, name) })

    fun delete(profile: Profile) {
        if (profile.active) return
        navigator.ask(Ask.Confirm(Tr(Text.profile_delete_message, view().nameOf(profile))) { viewModel.delete(profile.id) })
    }
}
