package io.github.nofuturekid.nova.ui.screens.overview

import androidx.compose.ui.platform.LocalResources
import io.github.nofuturekid.nova.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import io.github.nofuturekid.nova.data.model.OverviewCard
import io.github.nofuturekid.nova.data.model.OverviewLayout
import io.github.nofuturekid.nova.extensions.ExtensionHost
import io.github.nofuturekid.nova.ui.components.BtnVariant
import io.github.nofuturekid.nova.ui.components.UnraidButton
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.nofuturekid.nova.data.model.ArrayInfo
import io.github.nofuturekid.nova.data.model.ArrayState
import io.github.nofuturekid.nova.data.model.AttentionItem
import io.github.nofuturekid.nova.data.model.AttentionSnapshot
import io.github.nofuturekid.nova.data.model.AttentionTarget
import io.github.nofuturekid.nova.data.model.attentionItems
import io.github.nofuturekid.nova.data.model.Container
import io.github.nofuturekid.nova.data.model.DisplayThresholds
import io.github.nofuturekid.nova.data.model.LiveMetrics
import io.github.nofuturekid.nova.data.model.NetworkThroughput
import io.github.nofuturekid.nova.data.model.Notifications
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.model.ServerInfo
import io.github.nofuturekid.nova.data.model.Temperature
import io.github.nofuturekid.nova.data.model.TemperatureUnit
import io.github.nofuturekid.nova.data.model.Vm
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.ui.components.Pill
import io.github.nofuturekid.nova.ui.components.Sparkline
import io.github.nofuturekid.nova.ui.components.StackBar
import io.github.nofuturekid.nova.ui.components.StackSegment
import io.github.nofuturekid.nova.ui.components.Tone
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.components.UnraidCard
import io.github.nofuturekid.nova.ui.components.UnraidProgress
import io.github.nofuturekid.nova.ui.screens.ErrorState
import io.github.nofuturekid.nova.ui.screens.LoadingState
import io.github.nofuturekid.nova.ui.screens.NoServerState
import io.github.nofuturekid.nova.ui.util.formatBytesPerSec
import io.github.nofuturekid.nova.ui.util.uptimeLabel
import io.github.nofuturekid.nova.ui.screens.demo.DemoNote
import io.github.nofuturekid.nova.ui.theme.JetBrainsMono
import io.github.nofuturekid.nova.ui.theme.UnraidAlpha
import io.github.nofuturekid.nova.ui.theme.UnraidTheme

/**
 * Overview is the only tab that subscribes to *all* five per-domain streams
 * (info + metrics + array + docker + vms) — every stat card needs a different
 * source. We render progressively: any sub-state that hasn't loaded yet
 * contributes default/empty values to the layout, so the user sees the
 * dashboard fill in as polls complete rather than a single overall spinner.
 */
@Composable
fun OverviewTab(
    infoState: DomainState<ServerInfo>,
    metricsState: DomainState<LiveMetrics>,
    arrayState: DomainState<ArrayInfo>,
    dockerState: DomainState<List<Container>>,
    vmsState: DomainState<List<Vm>>,
    server: Server?,
    onAddServer: () -> Unit,
    networkThroughput: NetworkThroughput? = null,
    temperature: Temperature? = null,
    cpuWarnC: Int? = null,
    cpuCritC: Int? = null,
    notifications: Notifications? = null,
    displayThresholds: DisplayThresholds? = null,
    onOpenAttention: (AttentionTarget) -> Unit = {},
    layout: OverviewLayout? = null,
    onSaveLayout: (OverviewLayout) -> Unit = {},
    extensions: ExtensionHost? = null,
) {
    // Any single NoServer → no server picked.
    if (infoState is DomainState.NoServer || metricsState is DomainState.NoServer ||
        arrayState is DomainState.NoServer || dockerState is DomainState.NoServer ||
        vmsState is DomainState.NoServer) {
        NoServerState(onAdd = onAddServer)
        return
    }

    // A batch can interrupt the connection itself. Its notice must survive the error page.
    extensions?.Observe()

    val info = (infoState as? DomainState.Content<ServerInfo>)?.value
    val metrics = (metricsState as? DomainState.Content<LiveMetrics>)?.value
    val array = (arrayState as? DomainState.Content<ArrayInfo>)?.value
    val containers = (dockerState as? DomainState.Content<List<Container>>)?.value
    val vms = (vmsState as? DomainState.Content<List<Vm>>)?.value

    // Nothing yet → either Loading or surface the first Error.
    if (info == null && metrics == null && array == null && containers == null && vms == null) {
        val err = overviewFailure(infoState, metricsState, arrayState, dockerState, vmsState)
        // The reason picks the same title and next step as the tabs do (#247, #217).
        if (err != null) ErrorState(err.message, detail = err.detail, reason = err.reason) else LoadingState()
        return
    }

    // Same rule as the top bar's Offline pill: only an Error that says the server cannot be used
    // means there is nothing trustworthy to flag. Docker or VMs being switched off, or a key that
    // may not read one domain, leaves the server reachable and the card in place (#217, #356).
    val offline = isOffline(infoState, arrayState, dockerState, vmsState)
    val attention = remember(array, notifications, displayThresholds, offline) {
        if (offline) emptyList()
        else attentionItems(AttentionSnapshot(array, notifications, displayThresholds))
    }

    OverviewContent(
        info, metrics, array, containers, vms, server, networkThroughput, temperature, cpuWarnC, cpuCritC,
        attention, onOpenAttention, layout, onSaveLayout, extensions,
    )
}

/**
 * The error the Overview shows when no domain has loaded: a connection problem (server
 * unreachable, HTTP error, unreadable answer, key rejected) wins over any other reason, because it is the cause of the rest;
 * otherwise the first error in the order given. Null when nothing failed.
 */
internal fun overviewFailure(vararg states: DomainState<*>): DomainState.Error? {
    val errors = states.filterIsInstance<DomainState.Error>()
    return errors.firstOrNull { it.reason.isConnectionProblem } ?: errors.firstOrNull()
}

/** True when any state is an Error that says the server itself cannot be used ([ErrorReason.isConnectionProblem]). */
internal fun isOffline(vararg states: DomainState<*>): Boolean =
    states.any { it is DomainState.Error && it.reason.isConnectionProblem }

@Composable
private fun OverviewContent(
    info: ServerInfo?,
    metrics: LiveMetrics?,
    array: ArrayInfo?,
    containers: List<Container>?,
    vms: List<Vm>?,
    server: Server?,
    networkThroughput: NetworkThroughput? = null,
    temperature: Temperature? = null,
    cpuWarnC: Int? = null,
    cpuCritC: Int? = null,
    attention: List<AttentionItem> = emptyList(),
    onOpenAttention: (AttentionTarget) -> Unit = {},
    layout: OverviewLayout? = null,
    onSaveLayout: (OverviewLayout) -> Unit = {},
    extensions: ExtensionHost? = null,
) {
    val res = LocalResources.current
    val t = UnraidTheme.colors

    // Values that are not known (offline, not loaded yet) stay null all the
    // way to the card, which shows the placeholder; they are never turned
    // into 0 here (#303).
    val cpuPercent = metrics?.cpuPercent
    // Prefer the OS-reported total (metrics) — falls back to the sum of
    // hardware DIMM slots from info when metrics hasn't loaded yet or
    // the server returns zero (some virtualised setups do).
    val memTotalGb = (metrics?.memTotalGb?.takeIf { it > 0.0 })
        ?: info?.memTotalGb
    val memory = memoryFigures(metrics?.memUsedGb, metrics?.memBuffGb, memTotalGb)

    // Rolling sparkline buffers — extend from the polled value each tick.
    // A missing sample empties the buffer instead of adding a fake 0.
    // One set per server: the graphs never continue another server's points (#380).
    val cpuSeries = remember(server?.id) { mutableStateOf(emptyList<Float>()) }
    val ramSeries = remember(server?.id) { mutableStateOf(emptyList<Float>()) }
    val netSeries = remember(server?.id) { mutableStateOf(emptyList<Float>()) }
    val tempCpuSeries = remember(server?.id) { mutableStateOf(emptyList<Float>()) }
    val tempSysSeries = remember(server?.id) { mutableStateOf(emptyList<Float>()) }

    // Of the figures, key on metrics only: a 60 s info poll can change memTotalGb without a
    // new metrics sample — keying on it too injected a spurious sparkline tick.
    LaunchedEffect(server?.id, metrics) {
        cpuSeries.value = rollSeries(cpuSeries.value, cpuPercent?.toFloat())
        ramSeries.value = rollSeries(ramSeries.value, memory.percent)
    }
    LaunchedEffect(server?.id, networkThroughput) {
        val total = networkThroughput?.let { (it.rxBytesPerSec + it.txBytesPerSec).toFloat() }
        netSeries.value = rollSeries(netSeries.value, total)
    }
    LaunchedEffect(server?.id, temperature) {
        val live = temperature?.takeIf { it.available }
        tempCpuSeries.value = rollSeries(tempCpuSeries.value, live?.cpuC?.toFloat())
        tempSysSeries.value = rollSeries(tempSysSeries.value, live?.systemC?.toFloat())
    }

    val arrayFig = arrayFigures(array)
    val arrState = array?.state ?: ArrayState.Offline
    val dockerFig = containerFigures(containers)
    val vmFig = vmFigures(vms)

    val arrTone = when (arrState) {
        ArrayState.Started -> Tone.Accent
        ArrayState.Parity  -> Tone.Info
        ArrayState.Error   -> Tone.Danger
        else               -> Tone.Neutral
    }
    val arrLabel = when (arrState) {
        ArrayState.Started -> res.getString(R.string.array_started)
        ArrayState.Stopped -> res.getString(R.string.array_stopped)
        ArrayState.Parity  -> res.getString(R.string.array_parity)
        ArrayState.Error   -> res.getString(R.string.array_error)
        ArrayState.Offline -> res.getString(R.string.array_offline)
    }

    var editing by rememberSaveable(server?.id) { mutableStateOf(false) }
    if (editing && layout != null) {
        OverviewEditor(
            initial = layout,
            extensions = extensions?.titles().orEmpty(),
            onDismiss = { editing = false },
            onSave = { updated ->
                editing = false
                onSaveLayout(updated)
            },
        )
    }

    OverviewGrid(
        cards = (layout ?: OverviewLayout()).visible,
        demo = server?.isDemo == true,
        attention = attention,
        onOpenAttention = onOpenAttention,
        onCustomize = if (layout != null) ({ editing = true }) else null,
        onExtensions = extensions?.openCatalog,
    ) { card ->
        when (card) {
            OverviewCard.Array -> UnraidCard(padding = UnraidTheme.tokens.padHero) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        UC.Shield(18.dp, t.muted)
                        Spacer(Modifier.width(8.dp))
                        Text(res.getString(R.string.array), color = t.muted, style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.weight(1f))
                        Pill(arrLabel, tone = arrTone, dot = true)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = arrayFig.usedText,
                            color = t.text,
                            style = MaterialTheme.typography.displayLarge,
                        )
                        Text(
                            text = arrayFig.totalText,
                            color = t.muted,
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    // No segments when the total is unknown: the bar shows only its track.
                    StackBar(
                        segments = arrayFig.barWeights?.let { (used, free) ->
                            listOf(
                                StackSegment(used, t.accent),
                                StackSegment(free, t.muted.copy(alpha = UnraidAlpha.track)),
                            )
                        }.orEmpty(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(arrayFig.percentText, color = t.muted, style = MaterialTheme.typography.bodySmall)
                        Text(
                            arrayFig.freeText,
                            color = t.muted,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    array?.parity?.let { p ->
                        Spacer(Modifier.height(14.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(t.info.copy(alpha = UnraidAlpha.softFill), RoundedCornerShape(10.dp))
                                .border(1.dp, t.info.copy(alpha = UnraidAlpha.softBorder), RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    res.getString(if (p.paused) R.string.parity_paused_label else R.string.parity_running_label),
                                    modifier = Modifier.padding(end = 8.dp),
                                    color = t.info,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                                Text(
                                    res.getString(R.string.parity_progress, (p.progress * 100).toInt(), p.speedMbps),
                                    color = t.info,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            UnraidProgress(p.progress, color = t.info, height = 4.dp)
                        }
                    }
                }
            }

            OverviewCard.Cpu -> StatCard(
                iconColor = t.muted,
                icon = { UC.Cpu(18.dp, t.muted) },
                label = res.getString(R.string.cpu),
                value = cpuValue(cpuPercent),
                sub = cpuSub(
                    cores = info?.cpuCores,
                    brandTail = info?.cpuBrand?.split(" ")?.takeLast(2)?.joinToString(" "),
                    loadKnown = cpuPercent != null,
                ),
                series = cpuSeries.value,
                seriesColor = if ((cpuPercent ?: 0.0) > 80) t.warn else t.accent,
                max = 100f,
            )
            OverviewCard.Memory -> StatCard(
                iconColor = t.muted,
                icon = { UC.Ram(18.dp, t.muted) },
                label = res.getString(R.string.memory),
                value = memory.value,
                sub = memory.sub,
                series = ramSeries.value,
                seriesColor = t.accent,
                max = 100f,
            )
            OverviewCard.Network -> StatCard(
                iconColor = t.muted,
                icon = { UC.Network(18.dp, t.muted) },
                label = res.getString(R.string.network),
                value = networkThroughput
                    ?.let { formatBytesPerSec(it.rxBytesPerSec + it.txBytesPerSec) }
                    ?: "—",
                sub = networkThroughput
                    ?.let { "↓ ${formatBytesPerSec(it.rxBytesPerSec)}  ·  ↑ ${formatBytesPerSec(it.txBytesPerSec)}" }
                    ?: res.getString(R.string.live_unavailable),
                series = netSeries.value,
                seriesColor = Color(0xFFA78BFA),
                max = null,
            )
            OverviewCard.Temperature -> {
                val temp = temperature?.takeIf { it.available }
                // Accent is CPU-driven: prefer global display thresholds (cpuWarnC/cpuCritC)
                // from dynamix display settings when available; fall back to the sensor-derived
                // status flags (temp.cpuCritical / temp.cpuWarning) when not yet loaded.
                val cpuColor = when {
                    temp == null -> t.muted
                    cpuCritC != null && temp.cpuC != null && temp.cpuC >= cpuCritC -> t.danger
                    cpuWarnC != null && temp.cpuC != null && temp.cpuC >= cpuWarnC -> t.warn
                    cpuCritC == null && cpuWarnC == null && temp.cpuCritical -> t.danger
                    cpuCritC == null && cpuWarnC == null && temp.cpuWarning  -> t.warn
                    else -> t.accent
                }
                // System line: a distinct M3-consistent secondary (info/blue) so the
                // two lines read apart on the shared scale (Rule 13).
                val sysColor = t.info
                StatCard(
                    iconColor = t.muted,
                    icon = { UC.Thermo(18.dp, t.muted) },
                    label = res.getString(R.string.temperature),
                    // Headline = CPU (the meaningful number); fall back to system
                    // when a box reports no CPU sensor at all.
                    value = temp?.let {
                        val headline = it.cpuC ?: it.systemC
                        headline?.let { v -> "%.0f%s".format(res.configuration.locales[0], v, unitSymbol(it.unit)) } ?: "—"
                    } ?: "—",
                    sub = temp?.let {
                        listOfNotNull(
                            it.cpuC?.let { v -> res.getString(R.string.temperature_cpu, v, unitSymbol(it.unit)) },
                            it.systemC?.let { v -> res.getString(R.string.temperature_system, v, unitSymbol(it.unit)) },
                        ).joinToString("  ·  ").ifEmpty { res.getString(R.string.all_normal) }
                    } ?: res.getString(R.string.live_unavailable),
                    series = tempCpuSeries.value,
                    seriesColor = cpuColor,
                    max = null,
                    series2 = tempSysSeries.value,
                    seriesColor2 = sysColor,
                )
            }
            OverviewCard.Docker -> WorkloadCard(res.getString(R.string.containers), dockerFig) { UC.Docker(16.dp, t.muted) }
            OverviewCard.Vms -> WorkloadCard(res.getString(R.string.virtual_machines), vmFig) { UC.Vm(16.dp, t.muted) }
            OverviewCard.System -> UnraidCard(padding = UnraidTheme.tokens.pad) {
                Column {
                    Text(
                        text = res.getString(R.string.system),
                        color = t.muted,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    InfoRow(icon = { UC.Server(15.dp, t.muted) }, label = res.getString(R.string.hostname), value = server?.hostname ?: info?.hostname.orEmpty())
                    InfoRow(icon = { UC.Power(15.dp, t.muted) },  label = res.getString(R.string.uptime),   value = uptimeLabel(info?.uptime))
                    InfoRow(icon = { UC.Info(15.dp, t.muted) },   label = res.getString(R.string.unraid),   value = info?.unraidVersion.orEmpty())
                    InfoRow(icon = { UC.Terminal(15.dp, t.muted) }, label = res.getString(R.string.kernel), value = info?.kernel.orEmpty(), last = true)
                }
            }
            else -> extensions?.Card(card)
        }
    }
}

/** Width excludes screen padding. Two cards fit a 640 dp portrait tablet even
 * with spacious padding. Keep the wider minimum for a third column. */
internal fun overviewColumns(widthDp: Float, fontScale: Float, gapDp: Float): Int {
    val scale = fontScale.coerceAtLeast(1f)
    return when {
        widthDp >= 3 * 320f * scale + 2 * gapDp -> 3
        widthDp >= 2 * 288f * scale + gapDp -> 2
        else -> 1
    }
}

@Composable
private fun OverviewGrid(
    cards: List<OverviewCard>,
    demo: Boolean,
    attention: List<AttentionItem>,
    onOpenAttention: (AttentionTarget) -> Unit,
    onCustomize: (() -> Unit)?,
    onExtensions: (() -> Unit)?,
    content: @Composable (OverviewCard) -> Unit,
) {
    val d = UnraidTheme.tokens
    val res = LocalResources.current
    val t = UnraidTheme.colors
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale
        val available = (maxWidth - d.screenPad * 2).value
        val columns = overviewColumns(available, scale, d.gap.value).coerceAtMost(cards.size)
        val pairCounts = columns == 1 && maxWidth >= 350.dp && scale <= 1.1f &&
            cards.windowed(2).any { it.contains(OverviewCard.Docker) && it.contains(OverviewCard.Vms) }
        val grid = rememberLazyGridState()
        // Stable card keys normally keep the first visible card in place. At the top, include
        // a newly inserted attention row too, without pulling a reader back up the grid.
        val revealAttention = remember(grid, attention.isNotEmpty()) {
            Snapshot.withoutReadObservation {
                attention.isNotEmpty() && grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0
            }
        }
        LaunchedEffect(grid, revealAttention) {
            if (revealAttention) grid.requestScrollToItem(0)
        }
        LazyVerticalGrid(
            state = grid,
            columns = GridCells.Fixed(if (pairCounts) 2 else columns),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = d.screenPad, end = d.screenPad, top = 4.dp, bottom = 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(d.gap),
            horizontalArrangement = Arrangement.spacedBy(d.gap),
        ) {
            if (demo) item(span = { GridItemSpan(maxLineSpan) }) { DemoNote() }
            if (attention.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { AttentionCard(attention, onOpenAttention) }
            }
            itemsIndexed(
                items = cards,
                key = { _, card -> card.id },
                span = { index, card ->
                    GridItemSpan(when {
                        pairCounts && (card == OverviewCard.Docker || card == OverviewCard.Vms) -> 1
                        columns == 1 -> maxLineSpan
                        index == cards.lastIndex -> maxCurrentLineSpan
                        else -> 1
                    })
                },
            ) { _, card -> content(card) }
            if (onCustomize != null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        UnraidButton(
                            onClick = onCustomize,
                            label = res.getString(R.string.overview_customize),
                            variant = BtnVariant.Text,
                            leadingIcon = { UC.Edit(18.dp, t.accent) },
                        )
                        if (onExtensions != null) UnraidButton(
                            onClick = onExtensions,
                            label = res.getString(R.string.extensions_title),
                            variant = BtnVariant.Text,
                            leadingIcon = { UC.Plus(18.dp, t.accent) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkloadCard(label: String, figures: CountFigures, icon: @Composable () -> Unit) {
    val t = UnraidTheme.colors
    UnraidCard(padding = UnraidTheme.tokens.pad) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                icon()
                Spacer(Modifier.width(8.dp))
                Text(label, color = t.muted, style = MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(figures.value, color = t.text, style = MaterialTheme.typography.headlineMedium)
                Text(LocalResources.current.getString(R.string.running_count_label), color = t.muted, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(6.dp))
            Text(figures.sub, color = t.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun StatCard(
    iconColor: Color,
    icon: @Composable () -> Unit,
    label: String,
    value: String,
    sub: String,
    series: List<Float>,
    seriesColor: Color,
    max: Float?,
    series2: List<Float>? = null,
    seriesColor2: Color? = null,
) {
    val t = UnraidTheme.colors
    UnraidCard(padding = UnraidTheme.tokens.pad) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                icon()
                Spacer(Modifier.width(8.dp))
                Text(label, color = t.muted, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.weight(1f))
                Text(
                    text = value,
                    color = t.text,
                    style = MaterialTheme.typography.headlineMedium,
                )
            }
            Spacer(Modifier.height(8.dp))
            Sparkline(
                data = series,
                color = seriesColor,
                height = 56.dp,
                maxValue = max,
                data2 = series2,
                color2 = seriesColor2,
            )
            Text(sub, color = t.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

// With the space in front, one that never breaks the line: "46 °C", as everywhere else.
private fun unitSymbol(unit: TemperatureUnit): String = when (unit) {
    TemperatureUnit.Celsius    -> "\u00A0°C"
    TemperatureUnit.Fahrenheit -> "\u00A0°F"
    TemperatureUnit.Kelvin     -> "\u00A0K"
    TemperatureUnit.Rankine    -> "\u00A0°R"
    TemperatureUnit.Unknown    -> ""
}

@Composable
private fun InfoRow(
    icon: @Composable () -> Unit,
    label: String,
    value: String,
    last: Boolean = false,
) {
    val t = UnraidTheme.colors
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            icon()
            Text(label, color = t.muted, style = MaterialTheme.typography.bodyMedium)
            Text(
                value, color = t.text, style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMono),
                modifier = Modifier.weight(1f), textAlign = TextAlign.End,
            )
        }
        if (!last) HorizontalDivider(color = t.border)
    }
}
