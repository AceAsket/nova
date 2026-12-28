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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.alerts.CheckOutcome
import io.github.nofuturekid.nova.data.alerts.ServerProbe
import io.github.nofuturekid.nova.data.local.ServerSnapshot
import io.github.nofuturekid.nova.data.model.ArrayState
import io.github.nofuturekid.nova.data.repository.SettingsRepository
import io.github.nofuturekid.nova.extensions.ExtensionActions
import io.github.nofuturekid.nova.extensions.ExtensionData
import io.github.nofuturekid.nova.extensions.NovaExtension
import io.github.nofuturekid.nova.extensions.local.LocalPanel
import io.github.nofuturekid.nova.extensions.local.PanelMessage
import io.github.nofuturekid.nova.ui.components.BtnVariant
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.components.UnraidButton
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import javax.inject.Inject
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch

internal class ServerMonitorExtension @Inject constructor(
    private val settings: SettingsRepository,
    private val probe: ServerProbe,
) : NovaExtension {
    override val id = "servers"
    override val titleRes = R.string.ext_server_monitor
    override val descriptionRes = R.string.ext_server_monitor_description

    @Composable
    override fun Card(data: ExtensionData, actions: ExtensionActions) {
        key(data.serverId, data.isDemo) {
            var open by remember { mutableStateOf(false) }
            val title = stringResource(titleRes)
            val snapshot = if (data.isDemo) null else settings.serverSnapshot.collectAsStateWithLifecycle(null).value
            val count = if (data.isDemo) demoProfiles(data).size else snapshot?.targetsFor(data.serverId)?.size
            LocalPanel(
                title = title,
                icon = { UC.Server(18.dp, UnraidTheme.colors.accent) },
                onClick = { open = true },
            ) {
                PanelMessage(
                    if (count == null) stringResource(R.string.loading)
                    else stringResource(R.string.ext_server_profiles, count),
                )
            }
            if (open) ServerDialog(title, onClose = { open = false }) {
                // A profile edit, pin change, switch, close or host stop cancels the entire check.
                key(snapshot) {
                    ServerProfiles(data, snapshot, count ?: 0, probe) {
                        open = false
                        actions.openServers()
                    }
                }
            }
        }
    }
}

@Composable
internal fun ServerProfiles(
    data: ExtensionData,
    snapshot: ServerSnapshot?,
    count: Int,
    probe: ServerProbe,
    onServers: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var results by remember { mutableStateOf(emptyList<ServerHealth>()) }
    var checking by remember { mutableStateOf(false) }
    // The host can stop recomposing before the dialog's visibility changes.
    // Cancel directly on ON_STOP, before another saved profile can be contacted.
    LifecycleStartEffect(scope) {
        onStopOrDispose {
            scope.coroutineContext.cancelChildren()
            checking = false
            results = emptyList()
        }
    }
    LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            PanelMessage(stringResource(if (data.isDemo) R.string.ext_server_demo else R.string.ext_server_https))
        }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UnraidButton(
                    enabled = count > 0 && !checking,
                    onClick = {
                        if (data.isDemo) {
                            results = demoProfiles(data)
                        } else if (snapshot != null && !checking) {
                            checking = true
                            results = emptyList()
                            scope.launch {
                                try {
                                    checkSavedProfiles(snapshot, data.serverId, probe).collect { results += it }
                                } finally {
                                    checking = false
                                }
                            }
                        }
                    },
                    label = if (checking) stringResource(R.string.ext_server_checking, results.size, count)
                        else stringResource(R.string.check_now),
                )
                UnraidButton(onClick = onServers, label = stringResource(R.string.servers), variant = BtnVariant.Text)
            }
        }
        if (!checking && results.isNotEmpty()) {
            item {
                PanelMessage(
                    stringResource(R.string.ext_server_reached, results.count { it.outcome == CheckOutcome.Ok }, count),
                )
            }
        }
        items(results) { HealthRow(it) }
    }
}

@Composable
private fun HealthRow(health: ServerHealth) {
    val t = UnraidTheme.colors
    val status = when (health.outcome) {
        CheckOutcome.Ok -> R.string.ext_server_online
        CheckOutcome.NotEncrypted -> R.string.ext_server_skip_http
        CheckOutcome.CertificateProblem -> R.string.ext_server_certificate
        CheckOutcome.KeyMissing -> R.string.check_no_key
        CheckOutcome.KeyUnreadable -> R.string.check_unreadable
        CheckOutcome.Rejected -> R.string.check_rejected
        CheckOutcome.Unreachable -> R.string.error_unreachable
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(health.name, style = MaterialTheme.typography.titleSmall, color = t.text)
        if (health.outcome != CheckOutcome.Ok) {
            Text(stringResource(status), color = t.warn, style = MaterialTheme.typography.bodyMedium)
        } else {
            val array = when (health.array) {
                ArrayState.Started -> R.string.array_started
                ArrayState.Stopped -> R.string.array_stopped
                ArrayState.Parity -> R.string.array_parity
                ArrayState.Error -> R.string.array_error
                ArrayState.Offline -> R.string.array_offline
                null -> R.string.ext_server_array_unknown
            }
            PanelMessage(stringResource(R.string.ext_server_array, stringResource(status), stringResource(array)))
            val attention = health.attention
            Text(
                if (attention == null) stringResource(R.string.ext_server_alerts_unknown)
                else stringResource(R.string.ext_server_alerts, attention),
                color = if ((attention ?: 0) > 0) t.warn else t.muted,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
