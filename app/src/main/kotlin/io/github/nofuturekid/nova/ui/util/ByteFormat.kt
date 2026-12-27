package io.github.nofuturekid.nova.ui.util

import java.text.NumberFormat

/** Used shares the unit printed after total, as in "128 / 256 GB". */
internal data class ArrayCapacity(val used: String, val total: String, val free: String)

/** Pick one decimal unit for the entire array, even when used and free straddle a unit boundary. */
internal fun formatArrayCapacity(usedTb: Double, totalTb: Double): ArrayCapacity {
    val (scale, unit) = when {
        totalTb <= 0.0 || totalTb >= 1.0 -> 1.0 to "TB"
        totalTb >= 0.001 -> 1_000.0 to "GB"
        else -> 1_000_000.0 to "MB"
    }
    val number = NumberFormat.getNumberInstance().apply {
        isGroupingUsed = false
        maximumFractionDigits = 1
    }
    val total = number.format(totalTb * scale)
    if (scale == 1.0) number.minimumFractionDigits = 1 // Keep "5.0 / 20 TB" and "0.0 / 0 TB".
    return ArrayCapacity(
        used = number.format(usedTb * scale),
        total = "$total $unit",
        free = "${number.format((totalTb - usedTb).coerceAtLeast(0.0) * scale)} $unit",
    )
}

/** Adaptive decimal throughput formatter: B/s · KB/s · MB/s · GB/s. */
fun formatBytesPerSec(bytesPerSec: Double): String {
    val b = bytesPerSec.coerceAtLeast(0.0)
    return when {
        b < 1_000.0 -> "%.0f B/s".format(b)
        b < 1_000_000.0 -> "%.1f KB/s".format(b / 1_000.0)
        b < 1_000_000_000.0 -> "%.1f MB/s".format(b / 1_000_000.0)
        else -> "%.1f GB/s".format(b / 1_000_000_000.0)
    }
}
