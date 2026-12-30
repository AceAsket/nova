package io.github.nofuturekid.nova.ui.screens.network

import androidx.compose.ui.platform.LocalResources
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.appResources
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import io.github.nofuturekid.nova.data.model.NetworkInterface
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.ui.components.ExpandIndicator
import io.github.nofuturekid.nova.ui.components.Pill
import io.github.nofuturekid.nova.ui.components.SectionLabel
import io.github.nofuturekid.nova.ui.components.Tone
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.components.UnraidCard
import io.github.nofuturekid.nova.ui.components.UnraidIconButton
import io.github.nofuturekid.nova.ui.screens.ReviewCertificateButton
import io.github.nofuturekid.nova.ui.theme.UnraidTheme

/** Read-only inventory of server network interfaces. */
@Composable
fun NetworkScreen(
    onBack: () -> Unit,
    vm: NetworkViewModel = hiltViewModel(),
) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    val d = UnraidTheme.tokens
    val state by vm.interfaces.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(t.bg)
            .windowInsetsPadding(WindowInsets.systemBars),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UnraidIconButton(icon = { UC.ChevL(20.dp, t.text) }, onClick = onBack, contentDescription = res.getString(R.string.back))
            Text(res.getString(R.string.network_interfaces), color = t.text, style = MaterialTheme.typography.titleLarge)
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = d.screenPad, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(d.gap),
        ) {
            SectionLabel(res.getString(R.string.interfaces))
            UnraidCard(padding = UnraidTheme.tokens.pad) {
                InterfacesSection(state)
            }
        }
    }
}

@Composable
private fun InterfacesSection(state: DomainState<List<NetworkInterface>>) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    when (state) {
        is DomainState.Loading, is DomainState.NoServer ->
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        is DomainState.Error -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(state.message, color = t.danger, style = MaterialTheme.typography.bodyMedium)
            ReviewCertificateButton(state.reason)
        }
        is DomainState.Content<List<NetworkInterface>> -> {
            // Sort primary first, then alphabetical by name.
            val ifaces = state.value.sortedWith(
                compareByDescending<NetworkInterface> { it.isPrimary }
                    .thenBy { it.name.lowercase() },
            )
            if (ifaces.isEmpty()) {
                Text(res.getString(R.string.no_interfaces), color = t.muted, style = MaterialTheme.typography.bodyMedium)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ifaces.forEach { InterfaceRow(it) }
                }
            }
        }
    }
}

@Composable
private fun InterfaceRow(iface: NetworkInterface) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = iface.name,
                color = t.text,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.weight(1f),
            )
            if (iface.isPrimary) Pill(res.getString(R.string.primary), tone = Tone.Accent)
            iface.status?.takeIf { it.isNotBlank() }?.let { s ->
                Pill(interfaceStateLabel(s), tone = s.statusTone())
            }
            ExpandIndicator(expanded = expanded)
        }
        iface.ipAddress?.takeIf { it.isNotBlank() }?.let { ip ->
            Text(ip, color = t.muted, style = MaterialTheme.typography.labelSmall)
        }

        if (expanded) {
            val hasIpv4 = iface.ipAddress != null || iface.netmask != null ||
                iface.gateway != null || iface.useDhcp != null
            val hasIpv6 = iface.ipv6Address != null || iface.ipv6Netmask != null ||
                iface.ipv6Gateway != null || iface.useDhcp6 != null
            val hwRows = hardwareRows(iface)

            Column(
                modifier = Modifier.padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                iface.description?.let { DetailRow(res.getString(R.string.description), it) }
                iface.protocol?.let { DetailRow(res.getString(R.string.protocol), it) }

                if (hasIpv4) {
                    SubHeading(res.getString(R.string.ipv4))
                    iface.ipAddress?.let { DetailRow(res.getString(R.string.address), it) }
                    iface.netmask?.let { DetailRow(res.getString(R.string.netmask), it) }
                    iface.gateway?.let { DetailRow(res.getString(R.string.gateway), it) }
                    iface.useDhcp?.let { DetailRow(res.getString(R.string.dhcp), if (it) res.getString(R.string.yes) else res.getString(R.string.no)) }
                }
                if (hasIpv6) {
                    SubHeading(res.getString(R.string.ipv6))
                    iface.ipv6Address?.let { DetailRow(res.getString(R.string.address), it) }
                    iface.ipv6Netmask?.let { DetailRow(res.getString(R.string.netmask), it) }
                    iface.ipv6Gateway?.let { DetailRow(res.getString(R.string.gateway), it) }
                    iface.useDhcp6?.let { DetailRow(res.getString(R.string.dhcp), if (it) res.getString(R.string.yes) else res.getString(R.string.no)) }
                }
                if (hwRows.isNotEmpty()) {
                    SubHeading(res.getString(R.string.hardware))
                    hwRows.forEach { (label, value) -> DetailRow(label, value) }
                }
            }
        }
    }
}

/** The translated name of an interface state; a state NOVA does not know is shown as the server sends it. */
internal fun interfaceStateLabel(state: String): String = when (state.lowercase()) {
    "up" -> appResources.getString(R.string.interface_up)
    "down" -> appResources.getString(R.string.interface_down)
    "connected" -> appResources.getString(R.string.interface_connected)
    "disconnected" -> appResources.getString(R.string.interface_disconnected)
    "unknown" -> appResources.getString(R.string.interface_unknown)
    else -> state.uppercase()
}

/**
 * Hardware rows that actually have a value. A stock Unraid API returns an
 * empty `info.devices.network` (unraid/api#1818), so vendor/model/speed/
 * virtual are missing; only a third-party plugin fills them. Blank or null
 * values are dropped so the section (and its heading) disappears instead of
 * showing empty fields (#223).
 */
internal fun hardwareRows(iface: NetworkInterface): List<Pair<String, String>> = listOfNotNull(
    iface.macAddress?.takeIf { it.isNotBlank() }?.let { appResources.getString(R.string.mac) to it },
    iface.vendor?.takeIf { it.isNotBlank() }?.let { appResources.getString(R.string.vendor) to it },
    iface.model?.takeIf { it.isNotBlank() }?.let { appResources.getString(R.string.model) to it },
    iface.speed?.takeIf { it.isNotBlank() }?.let { appResources.getString(R.string.link_speed) to it },
    iface.virtual?.let { appResources.getString(R.string.virtual) to if (it) appResources.getString(R.string.yes) else appResources.getString(R.string.no) },
)

@Composable
private fun SubHeading(text: String) {
    val t = UnraidTheme.colors
    Text(
        text = text,
        color = t.accent,
        style = MaterialTheme.typography.labelSmall,
    )
}

@Composable
private fun DetailRow(label: String, value: String) {
    val t = UnraidTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            color = t.muted,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            color = t.text,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

/** Map an Unraid-reported status string to a pill tone. Values seen on
 *  the live server include `up` / `down` / `connected` / `disconnected`
 *  (case-insensitive). Anything else falls through to neutral. */
private fun String.statusTone(): Tone = when (lowercase()) {
    "up", "connected"       -> Tone.Accent
    "down", "disconnected"  -> Tone.Danger
    else                    -> Tone.Neutral
}
