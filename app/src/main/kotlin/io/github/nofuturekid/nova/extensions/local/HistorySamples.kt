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

internal fun List<HistoryPoint>.within(minutes: Int): List<HistoryPoint> {
    val latest = lastOrNull()?.timeMs ?: return emptyList()
    return dropWhile { it.timeMs < latest - minutes * 60_000L }
}

internal fun List<HistoryPoint>.appendSample(point: HistoryPoint): List<HistoryPoint> =
    (this + point).takeLast(MAX_POINTS).within(MAX_MINUTES)
