package io.github.nofuturekid.nova.ui.util

import android.content.res.Resources
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.appResources
import java.text.NumberFormat

/** Used shares the unit printed after total, as in "128 / 256 GB". */
internal data class ArrayCapacity(val used: String, val total: String, val free: String)

/** Pick one decimal unit for the entire array, even when used and free straddle a unit boundary. */
internal fun formatArrayCapacity(usedTb: Double, totalTb: Double, res: Resources = appResources): ArrayCapacity {
    val (scale, unit) = when {
        totalTb <= 0.0 || totalTb >= 1.0 -> 1.0 to R.string.capacity_tb
        totalTb >= 0.001 -> 1_000.0 to R.string.capacity_gb
        else -> 1_000_000.0 to R.string.capacity_mb
    }
    val number = NumberFormat.getNumberInstance(res.configuration.locales[0]).apply {
        isGroupingUsed = false
        maximumFractionDigits = 1
    }
    val total = number.format(totalTb * scale)
    if (scale == 1.0) number.minimumFractionDigits = 1 // Keep "5.0 / 20 TB" and "0.0 / 0 TB".
    return ArrayCapacity(
        used = number.format(usedTb * scale),
        total = res.getString(unit, total),
        free = res.getString(unit, number.format((totalTb - usedTb).coerceAtLeast(0.0) * scale)),
    )
}

/** Adaptive decimal throughput formatter: B/s · KB/s · MB/s · GB/s. */
fun formatBytesPerSec(bytesPerSec: Double): String {
    val b = bytesPerSec.coerceAtLeast(0.0)
    return when {
        b < 1_000.0 -> appResources.getString(R.string.bytes_sec, b)
        b < 1_000_000.0 -> appResources.getString(R.string.kilobytes_sec, b / 1_000.0)
        b < 1_000_000_000.0 -> appResources.getString(R.string.megabytes_sec, b / 1_000_000.0)
        else -> appResources.getString(R.string.gigabytes_sec, b / 1_000_000_000.0)
    }
}
