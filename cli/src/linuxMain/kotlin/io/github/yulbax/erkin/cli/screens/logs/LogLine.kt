package io.github.yulbax.erkin.cli.screens.logs

import io.github.yulbax.erkin.cli.text.Text
import io.github.yulbax.erkin.util.LogLevel

internal val LogLevel.label: Text
    get() = when (this) {
        LogLevel.INFO -> Text.tui_level_info
        LogLevel.WARN -> Text.tui_level_warning
        LogLevel.ERROR -> Text.tui_level_error
    }
