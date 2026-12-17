package io.github.yulbax.erkin.ui.screens.rules

import java.util.Locale

internal fun countryName(code: String): String =
    runCatching { Locale.Builder().setRegion(code).build().displayCountry }.getOrNull()?.takeIf { it.isNotBlank() } ?: code
