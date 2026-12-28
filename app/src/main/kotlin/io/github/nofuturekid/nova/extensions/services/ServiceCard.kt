package io.github.nofuturekid.nova.extensions.services

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.extensions.local.LocalPanel
import io.github.nofuturekid.nova.extensions.local.PanelMessage
import io.github.nofuturekid.nova.ui.components.BtnVariant
import io.github.nofuturekid.nova.ui.components.Tone
import io.github.nofuturekid.nova.ui.components.UnraidButton
import io.github.nofuturekid.nova.ui.components.UnraidProgress
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import io.github.nofuturekid.nova.ui.util.formatBytesPerSec

@Composable
internal fun ServiceCard(
    title: String,
    id: String,
    demo: Boolean,
    services: List<Service>,
    connections: ServiceConnections,
    icon: @Composable () -> Unit,
) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val started = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    val states = remember {
        mutableStateMapOf<Service, ServiceState>().apply {
            if (demo) services.forEach { put(it, demoState(it)) }
        }
    }
    // One read per visible service. Only an explicit refresh repeats it while this card is mounted.
    if (started && !demo) services.forEach { service ->
        if (service !in states) LaunchedEffect(service) { states[service] = connections.load(id, service) }
    }
    var selected by remember { mutableStateOf(services.first()) }
    var open by remember { mutableStateOf(false) }
    LocalPanel(title, icon, onClick = { open = true }) {
        services.forEach { service ->
            val state = states[service] ?: ServiceState.Loading
            val preview = (state as? ServiceState.Ready)?.items?.firstOrNull()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val t = UnraidTheme.colors
                Text(service.displayName, color = t.text, style = MaterialTheme.typography.labelLarge)
                Text(
                    preview?.title ?: state.message(service),
                    modifier = Modifier.weight(1f),
                    color = if (state is ServiceState.Failed) t.danger else t.muted,
                    style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                preview?.percent?.let {
                    Text(stringResource(R.string.percent, it), color = t.accent, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
    // Removing the dialog on stop also drops password state and cancels in-flight tests.
    if (!started || !open) return
    var editing by remember { mutableStateOf(false) }
    val close = { if (editing) editing = false else open = false }
    val state = states[selected] ?: ServiceState.Loading
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            securePolicy = if (editing) SecureFlagPolicy.SecureOn else SecureFlagPolicy.Inherit,
        ),
    ) {
        Surface(
            modifier = Modifier.padding(12.dp).widthIn(max = 540.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge, color = UnraidTheme.colors.surface,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (editing) selected.displayName else title, Modifier.weight(1f),
                        color = UnraidTheme.colors.text, style = MaterialTheme.typography.titleMedium,
                    )
                    UnraidButton(close, stringResource(if (editing) R.string.cancel else R.string.close), variant = BtnVariant.Text)
                }
                key(selected, editing) {
                    Column(
                        Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (editing && !demo) {
                            ConnectionForm(id, selected, state, connections) { updated ->
                                states[selected] = updated
                                editing = false
                            }
                        } else {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                services.forEach { service ->
                                    FilterChip(
                                        selected = service == selected, onClick = { selected = service },
                                        label = { Text(service.displayName) },
                                    )
                                }
                            }
                            ServiceDetails(selected, state, demo, { editing = true }, { states.remove(selected) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ServiceState.message(service: Service): String = stringResource(
    when (this) {
        ServiceState.Loading -> R.string.loading
        ServiceState.New -> R.string.ext_services_new
        is ServiceState.Failed -> message
        is ServiceState.Ready -> if (service.isLibrary) R.string.ext_services_library_empty else R.string.ext_services_empty
    },
)

/** Library metadata and unknown service-provided values must keep their original wording. */
internal fun Service.statusLabel(status: String): Int? {
    if (isLibrary) return null
    return when (status.lowercase()) {
        "downloading", "forceddl", "metadl", "forcedmetadl" -> R.string.ext_services_downloading
        "queued", "queueddl" -> R.string.ext_services_queued
        "stalleddl" -> R.string.ext_services_stalled
        "paused", "pauseddl" -> R.string.ext_services_paused
        "stoppeddl" -> R.string.ext_services_stopped
        "completed" -> R.string.ext_services_finished
        "checkingdl", "checkingresumedata", "verifying" -> R.string.ext_services_checking_files
        "failed", "error", "missingfiles" -> R.string.ext_services_failed
        "warning" -> R.string.ext_services_warning
        "moving", "processing", "extracting", "repairing", "unpacking" -> R.string.ext_services_processing
        else -> null
    }
}

internal val ServiceState.addressOrNull: String?
    get() = when (this) {
        is ServiceState.Ready -> address
        is ServiceState.Failed -> address
        else -> null
    }

@Composable
private fun ServiceDetails(
    service: Service,
    state: ServiceState,
    demo: Boolean,
    edit: () -> Unit,
    refresh: () -> Unit,
) {
    val t = UnraidTheme.colors
    val uriHandler = LocalUriHandler.current
    var browserFailed by remember { mutableStateOf(false) }
    if (!demo && state != ServiceState.Loading) {
        val link = state.addressOrNull?.let { service.webUrl(it) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state != ServiceState.New) {
                UnraidButton(refresh, stringResource(R.string.ext_services_refresh))
            }
            UnraidButton(
                edit, stringResource(if (state == ServiceState.New) R.string.ext_services_connect else R.string.settings),
                variant = if (state == ServiceState.New) BtnVariant.Filled else BtnVariant.Tonal,
            )
            if (link != null) {
                UnraidButton(
                    onClick = { browserFailed = runCatching { uriHandler.openUri(link) }.isFailure },
                    label = stringResource(R.string.open_web), variant = BtnVariant.Text, tone = Tone.Neutral,
                )
            }
        }
    }
    if (browserFailed) PanelMessage(stringResource(R.string.no_browser))
    Text(
        stringResource(if (service.isLibrary) R.string.ext_services_library else R.string.ext_services_queue),
        color = t.text, style = MaterialTheme.typography.titleSmall,
    )
    if (state !is ServiceState.Ready || state.items.isEmpty()) {
        PanelMessage(state.message(service))
        return
    }
    if (state.items.size == SERVICE_LIMIT) PanelMessage(stringResource(R.string.ext_services_limit))
    state.items.forEach { item ->
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.title, color = t.text, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val summary = listOfNotNull(
                item.percent?.let { stringResource(R.string.percent, it) },
                item.rate?.let(::formatBytesPerSec),
                item.status?.let { status -> service.statusLabel(status)?.let { stringResource(it) } ?: status },
            ).joinToString(" · ")
            if (summary.isNotBlank()) PanelMessage(summary)
            item.percent?.let { UnraidProgress(it / 100f) }
        }
    }
}
