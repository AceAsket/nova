package io.github.nofuturekid.nova.extensions.server

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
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
import io.github.nofuturekid.nova.ui.components.BtnVariant
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.components.UnraidButton
import io.github.nofuturekid.nova.ui.components.UnraidField
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import javax.inject.Inject

internal class SystemLogsExtension @Inject constructor(private val gateway: UnraidGateway) : NovaExtension {
    override val id = "logs"
    override val titleRes = R.string.ext_server_logs
    override val descriptionRes = R.string.ext_server_logs_description

    @Composable
    override fun Card(data: ExtensionData, actions: ExtensionActions) {
        key(data.serverId) {
            var open by remember { mutableStateOf(false) }
            val title = stringResource(titleRes)
            LocalPanel(
                title = title,
                icon = { UC.Terminal(18.dp, UnraidTheme.colors.accent) },
                onClick = { open = true },
            ) {
                PanelMessage(stringResource(R.string.ext_server_show_log, LOG_LIMIT))
            }
            if (open) ServerDialog(title, onClose = { open = false }) {
                LogDetails(data.serverId)
            }
        }
    }

    @Composable
    private fun LogDetails(serverId: String) {
        val t = UnraidTheme.colors
        // Intentionally absent from saved instance state. Never persist logs or search terms.
        var search by remember { mutableStateOf("") }
        var problemsOnly by remember { mutableStateOf(false) }
        var request by remember { mutableIntStateOf(0) }
        val state = key(request) {
            val read = remember { gateway.syslogOnce(serverId) }
            read.collectAsStateWithLifecycle(initialValue = DomainState.Loading).value
        }
        val content = (state as? DomainState.Content)?.takeIf { it.serverId == serverId }?.value
        val filtered = remember(content, search, problemsOnly) { content?.matching(search, problemsOnly).orEmpty() }
        LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                UnraidField(
                    label = stringResource(R.string.ext_server_log_search),
                    value = search,
                    onChange = { search = it.take(128) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UnraidButton(
                        onClick = { request++ },
                        enabled = state != DomainState.Loading,
                        label = stringResource(R.string.ext_server_refresh),
                        variant = BtnVariant.Tonal,
                    )
                    UnraidButton(
                        onClick = { problemsOnly = !problemsOnly },
                        label = stringResource(if (problemsOnly) R.string.ext_server_log_all else R.string.ext_server_log_issues),
                        variant = BtnVariant.Outline,
                    )
                }
            }
            item {
                when {
                    content == null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { ReadMessage(state, "LOGS") }
                    content.isEmpty() -> PanelMessage(stringResource(R.string.ext_server_log_empty))
                    else -> PanelMessage(stringResource(R.string.ext_server_log_count, filtered.size, content.size))
                }
            }
            items(filtered) { line ->
                Text(
                    text = line.text,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (line.needsAttention) t.warn else t.text,
                )
            }
        }
    }
}
