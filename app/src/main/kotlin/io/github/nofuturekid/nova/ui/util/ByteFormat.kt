package io.github.nofuturekid.nova.ui.util

import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.appResources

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
