package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.profile.MainRoute
import io.github.yulbax.erkin.data.profile.Profile
import io.github.yulbax.erkin.data.profile.ProfileId
import io.github.yulbax.erkin.vpn.core.NetworkOptions
import org.junit.Assert.assertEquals
import org.junit.Test

class ProfileNamesTest {
    @Test
    fun noTwoProfilesAreShownUnderOneName() {
        val profiles = listOf("", "Work", "Work (2)", "Work", "Main").mapIndexed { index, name -> profile(index + 1L, name) }

        assertEquals(listOf("Main", "Work", "Work (2)", "Work (3)", "Main (2)"), profiles.displayNames("Main").values.toList())
    }

    private fun profile(id: Long, name: String) = Profile(
        id = ProfileId(id),
        uid = "$id",
        name = name,
        active = false,
        main = MainRoute.None,
        newApps = ConnectionType.DIRECT,
        channels = emptyMap(),
        rules = emptyList(),
        byeDpiArgs = "",
        network = NetworkOptions.DEFAULT
    )
}
