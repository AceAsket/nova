package io.github.nofuturekid.nova.extensions.local

import io.github.nofuturekid.nova.extensions.ExtensionData

internal const val SAMPLE_MS = 2_000
internal const val MAX_MINUTES = 15
private const val MAX_POINTS = MAX_MINUTES * 60_000 / SAMPLE_MS + 1

internal data class HistoryPoint(
    val timeMs: Long,
    val cpu: Double?,
    val ram: Double?,
    val rx: Double?,
    val tx: Double?,
) {
    fun follows(previous: HistoryPoint): Boolean = timeMs - previous.timeMs in 1L..3L * SAMPLE_MS
}

private fun Double.validValue() = takeIf { it.isFinite() && it >= 0.0 }

internal fun ExtensionData.sample(timeMs: Long): HistoryPoint {
    val total = metrics?.memTotalGb?.takeIf { it.isFinite() && it > 0 }
        ?: info?.memTotalGb?.takeIf { it.isFinite() && it > 0 }
    val used = metrics?.memUsedGb?.validValue()
    return HistoryPoint(
        timeMs,
        cpu = metrics?.cpuPercent?.validValue()?.coerceAtMost(100.0),
        ram = if (total != null && used != null) (used / total * 100).coerceAtMost(100.0) else null,
        rx = network?.rxBytesPerSec?.validValue(),
        tx = network?.txBytesPerSec?.validValue(),
    )
}

internal fun List<HistoryPoint>.within(
    minutes: Int,
    now: Long = lastOrNull()?.timeMs ?: 0L,
): List<HistoryPoint> = dropWhile { it.timeMs < now - minutes * 60_000L }

internal fun List<HistoryPoint>.appendSample(point: HistoryPoint): List<HistoryPoint> {
    // At most one observation per two-second bucket, always at its actual arrival time.
    val previous = lastOrNull()
    val older = if (previous != null && previous.timeMs / SAMPLE_MS == point.timeMs / SAMPLE_MS) dropLast(1) else this
    return (older + point).takeLast(MAX_POINTS).within(MAX_MINUTES)
}

internal data class HistorySamples(
    val system: List<HistoryPoint> = emptyList(),
    val network: List<HistoryPoint> = emptyList(),
) {
    // A network update must never turn cached CPU or memory into a new reading (and vice versa).
    fun update(previous: ExtensionData, current: ExtensionData, now: Long): HistorySamples {
        val point = current.sample(now)
        return HistorySamples(
            if (current.metrics != previous.metrics) system.appendSample(point.copy(rx = null, tx = null))
            else system.within(MAX_MINUTES, now),
            if (current.network != previous.network) network.appendSample(point.copy(cpu = null, ram = null))
            else network.within(MAX_MINUTES, now),
        )
    }
}
