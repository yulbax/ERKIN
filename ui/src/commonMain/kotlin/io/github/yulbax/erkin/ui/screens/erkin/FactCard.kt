package io.github.yulbax.erkin.ui.screens.erkin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun FactCard(
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    bottom: Dp = 16.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(24.dp)
    val color = MaterialTheme.colorScheme.surfaceContainerHigh
    val body: @Composable () -> Unit = {
        Column(
            contentModifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = bottom),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
    if (onClick == null) {
        Surface(modifier.fillMaxWidth(), shape = shape, color = color, content = body)
    } else {
        Surface(onClick, modifier.fillMaxWidth(), shape = shape, color = color, content = body)
    }
}

@Composable
internal fun FactHeadline(value: String, note: String, leading: @Composable () -> Unit = {}, trailing: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        leading()
        Row(Modifier.weight(1f), verticalAlignment = Alignment.Bottom) {
            Text(
                value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                note,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 3.dp)
            )
        }
        Spacer(Modifier.width(8.dp))
        trailing()
    }
}

@Composable
internal fun FactHeadlineValue(text: String, color: Color) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = color)
}

@Composable
internal fun Facts(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
internal fun Fact(icon: ImageVector, title: String, detail: String?, accent: Color? = null) {
    Fact(title, detail, accent) {
        Icon(icon, contentDescription = null, tint = accent ?: MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp).padding(top = 1.dp))
    }
}

@Composable
internal fun Fact(
    title: String,
    detail: String?,
    accent: Color? = null,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
    leading: @Composable () -> Unit
) {
    Row(modifier, verticalAlignment = Alignment.Top) {
        leading()
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f, fill = false)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = accent ?: MaterialTheme.colorScheme.onSurface)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = accent ?: MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        trailing()
    }
}
