package io.github.nofuturekid.nova.extensions.server

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.data.repository.UnraidGateway
import io.github.nofuturekid.nova.extensions.ExtensionActions
import io.github.nofuturekid.nova.extensions.ExtensionData
import io.github.nofuturekid.nova.extensions.NovaExtension
import io.github.nofuturekid.nova.extensions.local.LocalPanel
import io.github.nofuturekid.nova.extensions.local.PanelMessage
import io.github.nofuturekid.nova.extensions.local.PreviewList
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.components.UnraidProgress
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import javax.inject.Inject

internal class UpsExtension @Inject constructor(private val gateway: UnraidGateway) : NovaExtension {
    override val id = "ups"
    override val titleRes = R.string.ext_server_ups
    override val descriptionRes = R.string.ext_server_ups_description

    @Composable
    override fun Card(data: ExtensionData, actions: ExtensionActions) {
        key(data.serverId) {
            val readings = remember { gateway.upsStream(data.serverId) }
            val state by readings.collectAsStateWithLifecycle(initialValue = DomainState.Loading)
            LocalPanel(
                title = stringResource(titleRes),
                icon = { UC.Power(18.dp, UnraidTheme.colors.accent) },
            ) {
                val content = state as? DomainState.Content
                when {
                    content == null || content.serverId != data.serverId -> ReadMessage(state, "CONFIG")
                    content.value.isEmpty() -> PanelMessage(stringResource(R.string.ext_server_ups_none))
                    else -> PreviewList(data.serverId, content.value) { UpsDetails(it) }
                }
            }
        }
    }
}

internal fun upsStatusLabel(status: String): Int? = when (status.uppercase()) {
    "ONLINE", "ON LINE" -> R.string.ext_server_ups_online
    "ONBATT", "ON BATTERY" -> R.string.ext_server_ups_battery
    "LOWBATT", "LOW BATTERY" -> R.string.ext_server_ups_low
    "REPLACEBATT", "REPLACE BATTERY" -> R.string.ext_server_ups_replace
    "OVERLOAD" -> R.string.ext_server_ups_overload
    "COMMLOST" -> R.string.ext_server_ups_communication_lost
    "OFFLINE" -> R.string.mode_offline_short
    "UNKNOWN", "" -> R.string.ext_server_unknown
    else -> null // Preserve combined flags from apcupsd.
}

@Composable
private fun UpsDetails(ups: UpsReading) {
    val t = UnraidTheme.colors
    val status = upsStatusLabel(ups.status)
    val label = if (status != null) stringResource(status) else ups.status
    Text(
        listOf(ups.name, label).filter { it.isNotBlank() }.joinToString(" · "),
        style = MaterialTheme.typography.bodyMedium,
        color = when (status) {
            R.string.ext_server_ups_online -> t.text
            R.string.ext_server_ups_low, R.string.ext_server_ups_replace,
            R.string.ext_server_ups_overload, R.string.ext_server_ups_communication_lost -> t.danger
            else -> t.warn
        },
    )
    if (status == R.string.ext_server_ups_communication_lost) return
    if (ups.matchesDefaults) {
        PanelMessage(stringResource(R.string.ext_server_ups_defaults))
        return
    }
    val charge = ups.charge?.let { stringResource(R.string.ext_server_percent, it) } ?: "—"
    val load = ups.load?.let { stringResource(R.string.ext_server_percent, it) } ?: "—"
    PanelMessage(stringResource(R.string.ext_server_ups_levels, charge, load))
    ups.charge?.let { UnraidProgress(value = it / 100f, height = 4.dp, color = if (it < 20) t.warn else t.accent) }
    val runtime = ups.seconds?.let { stringResource(R.string.ext_server_runtime, it / 60, it % 60) }
    PanelMessage(runtime ?: stringResource(R.string.ext_server_runtime_unknown))
}
