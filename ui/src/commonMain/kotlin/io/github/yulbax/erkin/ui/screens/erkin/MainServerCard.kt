package io.github.yulbax.erkin.ui.screens.erkin

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.yulbax.erkin.data.server.isLink
import io.github.yulbax.erkin.data.server.protocolLabel
import io.github.yulbax.erkin.ui.components.ChainIcon
import io.github.yulbax.erkin.ui.components.CountryFlag
import io.github.yulbax.erkin.ui.components.label
import io.github.yulbax.erkin.ui.components.serverName
import io.github.yulbax.erkin.ui.platform.rememberCopyText
import io.github.yulbax.erkin.ui.res.*
import io.github.yulbax.erkin.ui.screens.rules.countryName
import io.github.yulbax.erkin.ui.viewmodel.MainServerHealth
import io.github.yulbax.erkin.ui.viewmodel.MainServerUse
import io.github.yulbax.erkin.ui.viewmodel.ServerChoices
import io.github.yulbax.erkin.ui.viewmodel.exit
import io.github.yulbax.erkin.ui.viewmodel.responds
import io.github.yulbax.erkin.vpn.ExitCountry
import io.github.yulbax.erkin.vpn.core.GroupHealth
import io.github.yulbax.erkin.vpn.core.ProbeResult
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun MainServerCard(use: MainServerUse, choices: ServerChoices, health: MainServerHealth, testing: Boolean) {
    val group = use.wholeGroup
    val result = if (group == null) choices.resultOf(use.server.id) else null
    val color = serverStatusColor(use.responds(choices, health), result)
    FactCard(Modifier.padding(bottom = 8.dp)) {
        if (group != null) {
            FactHeadline(wholeGroupName(group.displayName), note = "") { GroupValue(health.group, color) }
        } else {
            FactHeadline(
                value = serverName(use.server.name),
                note = use.server.protocolLabel.orEmpty(),
                leading = { if (!use.server.isLink) LeadingIcon(RowIcon(ChainIcon, Res.string.chain), size = 18.dp, gap = 8.dp) }
            ) { ServerValue(result, testing, color) }
        }
        when (val exit = use.exit(health)) {
            is ExitCountry.Known -> Facts {
                AddressFact(exit)
                exit.owner?.let { owner -> Fact(Icons.Filled.Business, title = owner.name, detail = "AS${owner.number}") }
            }
            ExitCountry.Pending -> WaveDots(color = MaterialTheme.colorScheme.onSurfaceVariant)
            ExitCountry.Unknown -> Unit
        }
    }
}

@Composable
private fun GroupValue(health: GroupHealth?, color: Color) {
    if (health == null) WaveDots(color = MaterialTheme.colorScheme.onSurfaceVariant) else FactHeadlineValue("${health.alive}/${health.total}", color)
}

@Composable
private fun ServerValue(result: ProbeResult?, testing: Boolean, color: Color) {
    when {
        testing -> WaveDots(color = MaterialTheme.colorScheme.onSurfaceVariant)
        result != null -> FactHeadlineValue(result.label(), color)
        else -> StatusDot(color)
    }
}

@Composable
private fun AddressFact(exit: ExitCountry.Known) {
    val copy = rememberCopyText(stringResource(Res.string.connections_copied))
    Fact(
        title = exit.address,
        detail = countryName(exit.code),
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { copy(exit.address) },
        trailing = {
            Icon(
                Icons.Filled.ContentCopy,
                contentDescription = stringResource(Res.string.connections_copy),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, top = 2.dp).size(16.dp)
            )
        }
    ) { CountryFlag(exit.code, fontSize = 14.sp, framed = false) }
}
