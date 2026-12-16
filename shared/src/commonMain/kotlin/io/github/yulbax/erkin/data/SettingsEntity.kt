package io.github.yulbax.erkin.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import io.github.yulbax.erkin.data.server.ServerSort
import io.github.yulbax.erkin.data.server.SubscriptionSchedule
import io.github.yulbax.erkin.vpn.ServerProbePolicy
import io.github.yulbax.erkin.vpn.core.BalancerMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
@Entity(tableName = "settings")
data class SettingsEntity(
    @Transient @PrimaryKey val id: Int = 1,
    @Transient val tunStack: String = "gvisor",
    val autoConnect: Boolean = false,
    val homeHintSeen: Boolean = false,
    val appsHintSeen: Boolean = false,
    val rulesHintSeen: Boolean = false,
    val chainsHintSeen: Boolean = false,
    val serverSort: String = ServerSort.DEFAULT.wire,
    val homeCardPosition: String = HomeCardPosition.DEFAULT.wire,
    val byeDpiSearchSni: String = "",
    val themeMode: String = ThemeMode.DEFAULT.wire,
    val missesToSwitch: Int = ServerProbePolicy.MISSES_TO_SWITCH,
    val balancerMode: String = BalancerMode.DEFAULT.wire,
    val palette: String = Palette.DEFAULT.wire,
    val subscriptionUpdateHours: Int = SubscriptionSchedule.DEFAULT_HOURS
) {
    fun palette(): Palette = Palette.fromWire(palette) ?: Palette.DEFAULT

    fun balancerMode(): BalancerMode = BalancerMode.fromWire(balancerMode) ?: BalancerMode.DEFAULT

    fun missesBeforeSwitch(): Int = missesToSwitch.coerceIn(ServerProbePolicy.MISSES_TO_SWITCH_RANGE)

    fun themeMode(): ThemeMode = ThemeMode.fromWire(themeMode) ?: ThemeMode.DEFAULT

    fun homeCardPosition(): HomeCardPosition = HomeCardPosition.fromWire(homeCardPosition) ?: HomeCardPosition.DEFAULT

    fun serverSort(): ServerSort = ServerSort.fromWire(serverSort) ?: ServerSort.DEFAULT
}

enum class HomeCardPosition(val wire: String) {
    TOP("top"),
    BOTTOM("bottom");

    companion object {
        val DEFAULT = TOP

        fun fromWire(wire: String): HomeCardPosition? = entries.firstOrNull { it.wire == wire }
    }
}

enum class Palette(val wire: String) {
    SYSTEM("system"),
    CATPPUCCIN("catppuccin"),
    TOKYO_NIGHT("tokyo-night"),
    NORD("nord"),
    GRUVBOX("gruvbox"),
    ROSE_PINE("rose-pine"),
    DRACULA("dracula"),
    NEON_SUNSET("neon-sunset");

    companion object {
        val DEFAULT = SYSTEM

        fun fromWire(wire: String): Palette? = entries.firstOrNull { it.wire == wire }
    }
}

enum class ThemeMode(val wire: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        val DEFAULT = SYSTEM

        fun fromWire(wire: String): ThemeMode? = entries.firstOrNull { it.wire == wire }
    }
}
