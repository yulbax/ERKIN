package io.github.yulbax.erkin.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

@Composable
fun FieldWithButtons(buttons: @Composable RowScope.() -> Unit, modifier: Modifier = Modifier, field: @Composable (Modifier) -> Unit) {
    val focus = rememberNestedFocus()
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        field(Modifier.weight(1f).then(focus.ownerModifier))
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurfaceVariant) {
            Row(focus.insideModifier, content = buttons)
        }
    }
}
