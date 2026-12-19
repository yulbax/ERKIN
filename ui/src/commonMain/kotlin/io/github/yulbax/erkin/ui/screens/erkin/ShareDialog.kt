package io.github.yulbax.erkin.ui.screens.erkin

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.yulbax.erkin.ui.components.AppDialog
import io.github.yulbax.erkin.ui.components.QrCode
import io.github.yulbax.erkin.ui.components.QrLayout
import io.github.yulbax.erkin.ui.components.qrImage
import io.github.yulbax.erkin.ui.components.rememberQrStyle
import io.github.yulbax.erkin.ui.platform.encodeQr
import io.github.yulbax.erkin.ui.platform.rememberCopyText
import io.github.yulbax.erkin.ui.platform.rememberSharer
import io.github.yulbax.erkin.ui.res.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource

private val QR_MAX_WIDTH = 320.dp
private val BUTTON_ICON_SIZE = 18.dp
private val BUTTON_GAP = 8.dp
private val BUTTON_PADDING = 16.dp
private const val ELLIPSIS = "…"

@Composable
internal fun ShareDialog(title: String, text: String, onDismiss: () -> Unit) {
    val sharer = rememberSharer()
    val chooserTitle = stringResource(Res.string.share_server_chooser)
    val layout = remember(text) { encodeQr(text)?.let(QrLayout::of) }
    val style = rememberQrStyle()
    val measurer = rememberTextMeasurer()
    val titleStyle = MaterialTheme.typography.headlineSmall
    val scope = rememberCoroutineScope()
    val copy = rememberCopyText(stringResource(Res.string.share_copied))
    val share: () -> Unit = {
        if (layout == null) {
            sharer.shareText(text, chooserTitle)
        } else {
            scope.launch {
                val image = withContext(Dispatchers.Default) { qrImage(layout, style, title, titleStyle, measurer) }
                sharer.shareImage(image, text, chooserTitle)
            }
        }
    }
    AppDialog(
        title = null,
        onDismiss = onDismiss,
        buttons = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.done)) } }
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            if (layout != null) {
                QrCode(layout, style, Modifier.widthIn(max = QR_MAX_WIDTH).fillMaxWidth())
            }
            Text(
                text = title,
                style = titleStyle,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
            )
            if (layout == null) {
                Text(
                    text = stringResource(Res.string.share_qr_too_long),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
            LinkLine(text, measurer)
            val actions = buildList {
                if (sharer.opensChooser) add(LinkAction(Icons.Default.Share, stringResource(Res.string.share), share))
                add(LinkAction(Icons.Default.ContentCopy, stringResource(Res.string.share_copy)) { copy(text) })
            }
            LabelsOrIcons(
                labeled = { LinkActions(actions, labeled = true) },
                iconsOnly = { LinkActions(actions, labeled = false) },
                modifier = Modifier.padding(top = 16.dp)
            )
        }
    }
}

private class LinkAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

@Composable
private fun LinkActions(actions: List<LinkAction>, labeled: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(BUTTON_GAP)) {
        actions.forEach { action ->
            OutlinedButton(
                onClick = action.onClick,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                contentPadding = PaddingValues(horizontal = BUTTON_PADDING, vertical = 8.dp)
            ) {
                Icon(
                    imageVector = action.icon,
                    contentDescription = if (labeled) null else action.label,
                    modifier = Modifier.size(BUTTON_ICON_SIZE)
                )
                if (labeled) {
                    Text(text = action.label, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun LabelsOrIcons(labeled: @Composable () -> Unit, iconsOnly: @Composable () -> Unit, modifier: Modifier) {
    SubcomposeLayout(modifier) { constraints ->
        val loose = constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity)
        val full = subcompose(true, labeled).map { it.measure(loose) }
        val shown = if (full.all { it.width <= constraints.maxWidth }) {
            full
        } else {
            subcompose(false, iconsOnly).map { it.measure(constraints.copy(minWidth = 0)) }
        }
        layout(shown.maxOfOrNull { it.width } ?: 0, shown.maxOfOrNull { it.height } ?: 0) {
            shown.forEach { it.place(0, 0) }
        }
    }
}

@Composable
private fun LinkLine(text: String, measurer: TextMeasurer) {
    val style = MaterialTheme.typography.bodyMedium.copy(
        fontFamily = FontFamily.Monospace,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val shown = remember(text, width, style) { fitInMiddle(text.replace('\n', ' '), width, measurer, style) }
        Text(shown, style = style, maxLines = 1, softWrap = false, modifier = Modifier.fillMaxWidth())
    }
}

private fun fitInMiddle(text: String, width: Int, measurer: TextMeasurer, style: TextStyle): String {
    fun fits(candidate: String) = measurer.measure(candidate, style, maxLines = 1, softWrap = false).size.width <= width
    if (fits(text)) return text
    var low = 0
    var high = text.length
    while (low < high) {
        val keep = (low + high + 1) / 2
        if (fits(cutMiddle(text, keep))) low = keep else high = keep - 1
    }
    return cutMiddle(text, low)
}

private fun cutMiddle(text: String, keep: Int): String = text.take(keep - keep / 2) + ELLIPSIS + text.takeLast(keep / 2)
