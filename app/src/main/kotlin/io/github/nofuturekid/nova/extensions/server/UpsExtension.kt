package io.github.nofuturekid.nova.extensions.server

import androidx.annotation.StringRes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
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
import kotlinx.coroutines.flow.Flow

internal class UpsExtension(
    private val readings: (String) -> Flow<DomainState<List<UpsReading>>>,
) : NovaExtension {
    @Inject constructor(gateway: UnraidGateway) : this(gateway::upsStream)

    override val id = "ups"
    override val titleRes = R.string.ext_server_ups
    override val descriptionRes = R.string.ext_server_ups_description

    private class Session(val serverId: String) {
        var opened by mutableStateOf(false)
        var state by mutableStateOf<DomainState<List<UpsReading>>>(DomainState.Loading)
    }

    // The first visible cell starts the session. Recycling it must not restart the one-minute poll.
    private val sessions = mutableStateMapOf<LifecycleOwner, Session>()

    @Composable
    override fun Observe(data: ExtensionData) {
        val owner = LocalLifecycleOwner.current
        val session = remember(owner, data.serverId) { Session(data.serverId) }
        DisposableEffect(owner, session) {
            sessions[owner] = session
            onDispose {
                if (sessions[owner] === session) sessions.remove(owner)
            }
        }
        if (session.opened) {
            LaunchedEffect(owner, session) {
                owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    session.state = DomainState.Loading
                    readings(session.serverId).collect { session.state = it }
                }
            }
        }
    }

    @Composable
    override fun Card(data: ExtensionData, actions: ExtensionActions) {
        val session = sessions[LocalLifecycleOwner.current]?.takeIf { it.serverId == data.serverId }
        SideEffect { session?.opened = true }
        val state = session?.state ?: DomainState.Loading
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

internal enum class UpsSeverity { Normal, Warning, Danger }

internal data class UpsFlag(val raw: String, @StringRes val label: Int?, val severity: UpsSeverity)

// Keep word pairs from older servers together when apcupsd also reports other flags.
private val flagPattern = Regex("""\b(?:ON\s+(?:LINE|BATTERY)|(?:LOW|REPLACE)\s+BATTERY|SHUTTING\s+DOWN)\b|\S+""", RegexOption.IGNORE_CASE)

internal fun upsFlags(status: String): List<UpsFlag> = flagPattern.findAll(status.ifBlank { "UNKNOWN" }).map {
    val raw = it.value
    fun normal(id: Int) = UpsFlag(raw, id, UpsSeverity.Normal)
    fun warning(id: Int?) = UpsFlag(raw, id, UpsSeverity.Warning)
    fun danger(id: Int) = UpsFlag(raw, id, UpsSeverity.Danger)
    when (raw.filterNot { c -> c.isWhitespace() }.uppercase()) {
        "ONLINE" -> normal(R.string.ext_server_ups_online)
        "SLAVE" -> normal(R.string.ext_server_ups_slave)
        "ONBATT", "ONBATTERY" -> warning(R.string.ext_server_ups_battery)
        "CAL" -> warning(R.string.ext_server_ups_calibration)
        "TRIM" -> warning(R.string.ext_server_ups_trim)
        "BOOST" -> warning(R.string.ext_server_ups_boost)
        "LOWBATT", "LOWBATTERY" -> danger(R.string.ext_server_ups_low)
        "REPLACEBATT", "REPLACEBATTERY" -> danger(R.string.ext_server_ups_replace)
        "OVERLOAD" -> danger(R.string.ext_server_ups_overload)
        "NOBATT" -> danger(R.string.ext_server_ups_no_battery)
        "SHUTTINGDOWN" -> danger(R.string.ext_server_ups_shutdown)
        "SLAVEDOWN" -> danger(R.string.ext_server_ups_slave_down)
        "COMMLOST" -> danger(R.string.ext_server_ups_communication_lost)
        "OFFLINE" -> danger(R.string.mode_offline_short)
        "UNKNOWN" -> warning(R.string.ext_server_unknown)
        else -> warning(null)
    }
}.toList()

@Composable
private fun readingLabel(value: String?, possibleDefault: Boolean): String = when {
    value == null -> "—"
    possibleDefault -> stringResource(R.string.ext_server_ups_possible_default, value)
    else -> value
}

@Composable
private fun UpsDetails(ups: UpsReading) {
    val t = UnraidTheme.colors
    val flags = remember(ups.status) { upsFlags(ups.status) }
    val labels = flags.map { flag -> flag.label?.let { stringResource(it) } ?: flag.raw }
    Text(
        (listOf(ups.name) + labels).filter { it.isNotBlank() }.joinToString(" · "),
        style = MaterialTheme.typography.bodyMedium,
        color = when (flags.maxOf { it.severity }) {
            UpsSeverity.Normal -> t.text
            UpsSeverity.Warning -> t.warn
            UpsSeverity.Danger -> t.danger
        },
    )
    if (ups.charge == null && ups.load == null && ups.seconds == null) return
    if (ups.matchesDefaults) {
        PanelMessage(stringResource(R.string.ext_server_ups_defaults))
        return
    }
    val charge = readingLabel(ups.charge?.let { stringResource(R.string.ext_server_percent, it) }, ups.defaultCharge)
    val load = readingLabel(ups.load?.let { stringResource(R.string.ext_server_percent, it) }, ups.defaultLoad)
    Text(
        stringResource(R.string.ext_server_ups_levels, charge, load),
        color = if ((ups.load ?: 0) > 100) t.danger else t.muted,
        style = MaterialTheme.typography.bodyMedium,
    )
    ups.charge?.takeUnless { ups.defaultCharge }?.let {
        UnraidProgress(value = it / 100f, height = 4.dp, color = if (it < 20) t.warn else t.accent)
    }
    val runtime = ups.seconds?.let { stringResource(R.string.ext_server_runtime, it / 60, it % 60) }
    PanelMessage(readingLabel(runtime ?: stringResource(R.string.ext_server_runtime_unknown), ups.defaultRuntime))
}
