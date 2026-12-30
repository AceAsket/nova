package io.github.nofuturekid.nova.extensions.local

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.extensions.ExtensionActions
import io.github.nofuturekid.nova.extensions.ExtensionData
import io.github.nofuturekid.nova.extensions.NovaExtension
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.theme.UnraidAlpha
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import io.github.nofuturekid.nova.ui.util.formatBytesPerSec
import javax.inject.Inject

internal class HistoryExtension @Inject constructor() : NovaExtension {
    override val id = "history"
    override val titleRes = R.string.ext_local_history
    override val descriptionRes = R.string.ext_local_history_description

    private class Session(val serverId: String) {
        var samples by mutableStateOf(HistorySamples())
    }

    // One observer per Overview. Recycled grid cells can read its samples but never own them.
    private val sessions = mutableStateMapOf<LifecycleOwner, Session>()

    @Composable
    override fun Observe(data: ExtensionData) {
        val owner = LocalLifecycleOwner.current
        val session = remember(owner, data.serverId) { Session(data.serverId) }
        val latest by rememberUpdatedState(data)
        DisposableEffect(owner, session) {
            sessions[owner] = session
            onDispose {
                if (sessions[owner] === session) sessions.remove(owner)
            }
        }
        LaunchedEffect(owner, session) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                // The first state on each start can be MainViewModel's last cached reading.
                var previous = latest
                snapshotFlow { latest }.collect { current ->
                    if (current.serverId == session.serverId) {
                        session.samples = session.samples.update(previous, current, SystemClock.elapsedRealtime())
                        previous = current
                    }
                }
            }
        }
    }

    @Composable
    override fun Card(data: ExtensionData, actions: ExtensionActions) {
        val session = sessions[LocalLifecycleOwner.current]?.takeIf { it.serverId == data.serverId }
        var minutes by rememberSaveable { mutableIntStateOf(1) }
        LocalPanel(
            title = stringResource(titleRes),
            icon = { UC.Dashboard(18.dp, UnraidTheme.colors.accent) },
        ) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (period in listOf(1, 5, MAX_MINUTES)) {
                    FilterChip(
                        selected = minutes == period,
                        onClick = { minutes = period },
                        label = { Text(stringResource(R.string.interval_minutes, period)) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = UnraidTheme.colors.accent.copy(alpha = UnraidAlpha.tonalFill),
                            selectedLabelColor = UnraidTheme.colors.accent,
                        ),
                    )
                }
            }
            val samples = session?.samples
            val now = SystemClock.elapsedRealtime()
            val system = samples?.system.orEmpty().within(minutes, now)
            val network = samples?.network.orEmpty().within(minutes, now)
            if (system.none { it.cpu != null || it.ram != null } && network.none { it.rx != null || it.tx != null }) {
                PanelMessage(stringResource(R.string.live_unavailable))
            } else {
                HistoryCharts(system, network)
            }
        }
    }
}

@Composable
private fun HistoryCharts(system: List<HistoryPoint>, network: List<HistoryPoint>) {
    val start = minOf(system.firstOrNull()?.timeMs ?: Long.MAX_VALUE, network.firstOrNull()?.timeMs ?: Long.MAX_VALUE)
    val end = maxOf(system.lastOrNull()?.timeMs ?: 0, network.lastOrNull()?.timeMs ?: 0)
    val duration = (end - start) / 1000
    val peak = network.maxOfOrNull { maxOf(it.rx ?: 0.0, it.tx ?: 0.0) } ?: 0.0
    val missing = "—"
    HistoryChart(
        system, start, end, 100.0,
        stringResource(R.string.cpu) + " " + (system.lastOrNull()?.cpu?.let { stringResource(R.string.percent_decimal, it) } ?: missing),
        stringResource(R.string.memory) + " " + (system.lastOrNull()?.ram?.let { stringResource(R.string.percent_decimal, it) } ?: missing),
        HistoryPoint::cpu, HistoryPoint::ram,
    )
    HistoryChart(
        network, start, end, peak.coerceAtLeast(1.0),
        stringResource(R.string.ext_local_rx, network.lastOrNull()?.rx?.let(::formatBytesPerSec) ?: missing),
        stringResource(R.string.ext_local_tx, network.lastOrNull()?.tx?.let(::formatBytesPerSec) ?: missing),
        HistoryPoint::rx, HistoryPoint::tx,
    )
    val label = stringResource(R.string.ext_local_span, duration / 60, duration % 60)
    val scale = if (network.any { it.rx != null || it.tx != null }) {
        " · " + stringResource(R.string.ext_local_peak, formatBytesPerSec(peak))
    } else ""
    Text(label + scale, color = UnraidTheme.colors.muted, style = MaterialTheme.typography.labelSmall)
}

@Composable
private fun HistoryChart(
    points: List<HistoryPoint>,
    startMs: Long,
    end: Long,
    max: Double,
    firstLabel: String,
    secondLabel: String,
    first: (HistoryPoint) -> Double?,
    second: (HistoryPoint) -> Double?,
) {
    val t = UnraidTheme.colors
    val alternate = if (t.accent == t.info) t.warn else t.info
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(firstLabel, style = MaterialTheme.typography.labelMedium, color = t.accent)
        Text(secondLabel, style = MaterialTheme.typography.labelMedium, color = alternate)
    }
    Canvas(
        Modifier.fillMaxWidth().height(64.dp)
            .background(t.surface2, MaterialTheme.shapes.small).padding(5.dp),
    ) {
        for (fraction in listOf(0f, .5f, 1f)) {
            val y = size.height * fraction
            drawLine(t.border, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
        }
        val span = (end - startMs).coerceAtLeast(1L)
        fun plot(color: Color, select: (HistoryPoint) -> Double?) {
            var previous: Offset? = null
            points.forEachIndexed { index, point ->
                val value = select(point)
                if (value == null) {
                    previous = null
                    return@forEachIndexed
                }
                val x = size.width * (1f - (end - point.timeMs).toFloat() / span)
                val y = size.height * (1f - (value / max).toFloat())
                val position = Offset(x, y)
                val start = previous
                if (start != null && point.follows(points[index - 1])) {
                    drawLine(color, start, position, 2.dp.toPx(), StrokeCap.Round)
                } else {
                    drawCircle(color, 2.dp.toPx(), position)
                }
                previous = position
            }
        }
        plot(t.accent, first)
        plot(alternate, second)
    }
}
