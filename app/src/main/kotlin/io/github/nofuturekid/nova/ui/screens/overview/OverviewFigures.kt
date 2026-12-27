package io.github.nofuturekid.nova.ui.screens.overview

import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.appResources
import io.github.nofuturekid.nova.data.model.ArrayInfo
import io.github.nofuturekid.nova.data.model.Container
import io.github.nofuturekid.nova.data.model.ContainerStatus
import io.github.nofuturekid.nova.data.model.Vm
import io.github.nofuturekid.nova.data.model.VmState
import io.github.nofuturekid.nova.ui.util.formatArrayCapacity

/** What a card shows for a value that is not known (offline, not loaded yet). Same dash as the Network and Temperature cards. */
internal const val PLACEHOLDER = "—"

/** Sub line of a card whose live source is missing; same wording as the Network and Temperature cards. */
internal val LIVE_UNAVAILABLE: String get() = appResources.getString(R.string.live_unavailable)

/** Number of points a sparkline holds. */
internal const val SERIES_LENGTH = 40

/**
 * Texts and bar weights of the Array card. An unknown array ([array] null:
 * offline or not loaded yet) is not an empty array: it shows the placeholder
 * and an empty bar, while a real 0 TB from the server stays "0.0 / 0 TB".
 *
 * [barWeights] is (used, free) and null when the bar has nothing to say:
 * unknown array, or a total of 0 (no share can be drawn).
 */
internal data class ArrayFigures(
    val usedText: String,
    val totalText: String,
    val percentText: String,
    val freeText: String,
    val barWeights: Pair<Float, Float>?,
)

internal fun arrayFigures(array: ArrayInfo?): ArrayFigures {
    if (array == null) {
        return ArrayFigures(PLACEHOLDER, appResources.getString(R.string.tb_used), PLACEHOLDER, PLACEHOLDER, barWeights = null)
    }
    val total = array.totalTb
    val used = array.usedTb
    val share = if (total > 0) (used / total).coerceIn(0.0, 1.0) else 0.0
    val capacity = formatArrayCapacity(used, total)
    return ArrayFigures(
        usedText = capacity.used,
        totalText = appResources.getString(R.string.array_used_total, capacity.total),
        percentText = appResources.getString(R.string.used_percent, (share * 100).toInt()),
        freeText = appResources.getString(R.string.array_free, capacity.free),
        barWeights = if (total > 0) used.toFloat() to (total - used).coerceAtLeast(0.0).toFloat() else null,
    )
}

/**
 * Headline and sub line of the Containers or Virtual machines card. Unknown ([containers] or
 * [vms] null: not loaded yet, turned off, not allowed, offline) shows the placeholder, never
 * "0 running · all healthy" (#356); a real empty list stays 0.
 */
internal data class CountFigures(val value: String, val sub: String)

internal fun containerFigures(containers: List<Container>?): CountFigures {
    if (containers == null) return CountFigures(PLACEHOLDER, PLACEHOLDER)
    val stopped = containers.count { it.status == ContainerStatus.Exited }
    val paused = containers.count { it.status == ContainerStatus.Paused }
    return CountFigures(
        value = "${containers.count { it.status == ContainerStatus.Running }}",
        sub = if (stopped == 0 && paused == 0) appResources.getString(R.string.all_healthy) else listOfNotNull(
            if (stopped > 0) appResources.getQuantityString(R.plurals.stopped_count, stopped, stopped) else null,
            if (paused > 0) appResources.getQuantityString(R.plurals.paused_count, paused, paused) else null,
        ).joinToString(" · "),
    )
}

internal fun vmFigures(vms: List<Vm>?): CountFigures =
    if (vms == null) CountFigures(PLACEHOLDER, PLACEHOLDER)
    else CountFigures("${vms.count { it.state == VmState.Running }}", appResources.getQuantityString(R.plurals.configured_count, vms.size, vms.size))

/** CPU headline: the load, or the placeholder while it is unknown. */
internal fun cpuValue(cpuPercent: Double?): String =
    cpuPercent?.let { "%.1f%%".format(appResources.configuration.locales[0], it) } ?: PLACEHOLDER

/**
 * CPU sub line "8 cores · Ryzen 7 5800X": only the known parts. With nothing
 * known it shows [LIVE_UNAVAILABLE] while the load is also missing, else the placeholder.
 */
internal fun cpuSub(cores: Int?, brandTail: String?, loadKnown: Boolean): String =
    listOfNotNull(cores?.let { appResources.getQuantityString(R.plurals.cores, it, it) }, brandTail?.takeIf { it.isNotBlank() })
        .joinToString(" · ")
        .ifEmpty { if (loadKnown) PLACEHOLDER else LIVE_UNAVAILABLE }

/** Texts and sparkline sample of the Memory card; every field falls back to the placeholder when its input is unknown. */
internal data class MemoryFigures(
    val value: String,
    val sub: String,
    /** Used share in percent for the sparkline, null when it cannot be computed. */
    val percent: Float?,
)

/**
 * [totalGb] is the OS-reported total, else the DIMM-slot sum; a total of 0 is
 * never a real memory size (some virtualised setups report it), so it counts as unknown.
 */
internal fun memoryFigures(usedGb: Double?, cachedGb: Double?, totalGb: Double?): MemoryFigures {
    val total = totalGb?.takeIf { it > 0.0 }
    val percent = if (usedGb != null && total != null) usedGb / total * 100 else null
    val sub = listOfNotNull(
        percent?.let { appResources.getString(R.string.memory_percent, it.toInt(), total) },
        cachedGb?.let { appResources.getString(R.string.memory_cached, it) },
    ).joinToString(" · ").ifEmpty { LIVE_UNAVAILABLE }
    return MemoryFigures(
        value = usedGb?.let { appResources.getString(R.string.used_gb, it) } ?: PLACEHOLDER,
        sub = sub,
        percent = percent?.toFloat(),
    )
}

/**
 * Next sparkline buffer. A missing sample ([sample] null) empties the buffer:
 * an unknown value is not a 0 on the graph. The first real sample fills the
 * whole buffer, so the graph starts as a flat line at that value.
 */
internal fun rollSeries(series: List<Float>, sample: Float?): List<Float> = when {
    sample == null -> emptyList()
    series.isEmpty() -> List(SERIES_LENGTH) { sample }
    else -> (series + sample).takeLast(SERIES_LENGTH)
}
