package io.github.nofuturekid.nova.ui.util

import android.content.res.Resources
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.appResources
import java.text.DecimalFormatSymbols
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

private val DOCKER_SIZE = Regex("""(\d+(?:\.\d+)?) ?([kKMGT]?i?B)\b""")

/**
 * Docker sends container sizes as finished text ("2.17GiB / 12.7MB"). Shows them with the decimal separator
 * and the units of the app's language. The figures and the kind of unit (GiB or GB) stay what Docker says.
 */
internal fun localizedDockerSizes(text: String, res: Resources = appResources): String =
    DOCKER_SIZE.replace(text) { match ->
        val (number, unit) = match.destructured
        val id = when (unit) {
            "B" -> R.string.capacity_b
            "kB", "KB" -> R.string.capacity_kb
            "MB" -> R.string.capacity_mb
            "GB" -> R.string.capacity_gb
            "TB" -> R.string.capacity_tb
            "KiB", "kiB" -> R.string.capacity_kib
            "MiB" -> R.string.capacity_mib
            "GiB" -> R.string.capacity_gib
            "TiB" -> R.string.capacity_tib
            else -> return@replace match.value
        }
        val separator = DecimalFormatSymbols.getInstance(res.configuration.locales[0]).decimalSeparator
        res.getString(id, number.replace('.', separator)).replace(' ', '\u00A0') // Docker's "0B" never wraps either.
    }
