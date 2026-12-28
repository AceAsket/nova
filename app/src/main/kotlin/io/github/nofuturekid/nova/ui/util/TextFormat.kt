package io.github.nofuturekid.nova.ui.util

import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.appResources
import java.time.Clock
import java.time.Duration
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException

internal fun notificationSummary(alerts: Int, warnings: Int, info: Int): String =
    appResources.getString(
        R.string.summary,
        appResources.getQuantityString(R.plurals.alerts, alerts, alerts),
        appResources.getQuantityString(R.plurals.warnings, warnings, warnings),
        appResources.getQuantityString(R.plurals.info_count, info, info),
    )

/**
 * Docker reports memory as one preformatted "used / limit" string
 * ("1.15GiB / 31.3GiB"). Narrow layouts show only the used part; the limit
 * is returned separately (null when the server sends no " / ").
 */
internal fun memUsed(memUsage: String): String =
    memUsage.substringBefore(" / ").trim().ifEmpty { "—" }

internal fun memLimit(memUsage: String): String? =
    memUsage.substringAfter(" / ", "").trim().ifEmpty { null }

/**
 * VM list subtitle "4 vCPU · 8 GB · GPU". Each part is skipped while its
 * value is unknown (null); null when nothing is known, so the caller can
 * hide the line instead of showing "0 vCPU · 0 GB".
 */
internal fun vmSpecSummary(vcpus: Int?, memGb: Int?, gpu: String?): String? =
    listOfNotNull(vcpus?.let { appResources.getString(R.string.vcpu_count, it) }, memGb?.let { appResources.getString(R.string.size_gb, it) }, gpu)
        .takeIf { it.isNotEmpty() }
        ?.joinToString(" · ")

/** VM detail rows (label to value) for the values that are known, in display order. */
internal fun vmSpecRows(vcpus: Int?, memGb: Int?, gpu: String?): List<Pair<String, String>> =
    listOfNotNull(
        vcpus?.let { appResources.getString(R.string.vcpus) to "$it" },
        memGb?.let { appResources.getString(R.string.memory) to appResources.getString(R.string.size_gb, it) },
        gpu?.let { appResources.getString(R.string.gpu) to it },
    )

/**
 * Uptime for the System card. The API reports the BOOT TIME as an ISO-8601
 * timestamp ("2026-11-12T13:56:22.425Z"), not a duration, so the uptime is
 * [clock] now minus that time, in the compact form the app uses elsewhere
 * ("3d 4h", "23h 4m", "12m", "<1m"). A missing, unparsable or future
 * boot time gives "—": a wrong duration is worse than none.
 */
internal fun uptimeLabel(bootTime: String?, clock: Clock = Clock.systemUTC()): String {
    val boot = try {
        OffsetDateTime.parse(bootTime?.trim().orEmpty()).toInstant()
    } catch (_: DateTimeParseException) {
        return "—"
    }
    val up = Duration.between(boot, clock.instant())
    if (up.isNegative) return "—"
    return durationLabel(up)
}

/** A length of time in the app's compact form ("3d 4h", "23h 4m", "12m", "<1m"). */
internal fun durationLabel(duration: Duration): String {
    val minutes = duration.toMinutes()
    val days = minutes / (24 * 60)
    val hours = minutes / 60 % 24
    return when {
        days > 0 -> appResources.getString(R.string.uptime_days, days, hours)
        hours > 0 -> appResources.getString(R.string.uptime_hours, hours, minutes % 60)
        minutes > 0 -> appResources.getString(R.string.uptime_minutes, minutes)
        else -> appResources.getString(R.string.uptime_short)
    }
}

/**
 * Disk row subtitle "sdb · Samsung SSD 870": device and model, only the parts
 * that are known. The stock API sends no model (it maps to ""), which used to
 * leave "sdb ·" on screen. Null when neither is known, so the caller can hide the line.
 */
internal fun diskSubtitle(device: String?, model: String?): String? =
    listOfNotNull(device?.trim()?.takeIf { it.isNotEmpty() }, model?.trim()?.takeIf { it.isNotEmpty() })
        .takeIf { it.isNotEmpty() }
        ?.joinToString(" · ")
