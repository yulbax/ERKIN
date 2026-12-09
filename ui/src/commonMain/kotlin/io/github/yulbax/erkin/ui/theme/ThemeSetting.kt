package io.github.yulbax.erkin.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import io.github.yulbax.erkin.data.Palette
import io.github.yulbax.erkin.data.ThemeMode
import io.github.yulbax.erkin.ui.viewmodel.StoredDataCache
import kotlinx.coroutines.flow.map
import org.koin.compose.koinInject

@Composable
fun rememberDarkTheme(): Boolean? {
    val stored = koinInject<StoredDataCache>()
    val mode: ThemeMode? by remember(stored) { stored.settings.map { it.themeMode() } }.collectAsState(stored.current.value?.settings?.themeMode())
    val systemDark = isSystemInDarkTheme()
    return mode?.isDark(systemDark)
}

@Composable
fun rememberPalette(): Palette {
    val stored = koinInject<StoredDataCache>()
    val palette by remember(stored) { stored.settings.map { it.palette() } }.collectAsState(stored.current.value?.settings?.palette() ?: Palette.DEFAULT)
    return palette
}
