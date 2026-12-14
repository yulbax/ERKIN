package io.github.yulbax.erkin.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.yulbax.erkin.ui.res.Res
import io.github.yulbax.erkin.ui.res.data_too_new_text
import io.github.yulbax.erkin.ui.res.data_too_new_title
import io.github.yulbax.erkin.ui.res.ok
import io.github.yulbax.erkin.ui.res.running_elsewhere_text
import io.github.yulbax.erkin.ui.res.running_elsewhere_title
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

enum class StartupMessage(val title: StringResource, val text: StringResource) {
    DATA_TOO_NEW(Res.string.data_too_new_title, Res.string.data_too_new_text),
    RUNNING_ELSEWHERE(Res.string.running_elsewhere_title, Res.string.running_elsewhere_text)
}

@Composable
fun StartupMessageContent(message: StartupMessage, onClose: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 12.dp)) {
            Text(
                text = stringResource(message.title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(bottom = 16.dp)
            )
            Text(
                text = stringResource(message.text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.weight(1f))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onClose) { Text(stringResource(Res.string.ok)) }
            }
        }
    }
}
