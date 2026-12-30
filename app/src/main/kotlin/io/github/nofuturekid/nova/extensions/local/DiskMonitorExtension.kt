package io.github.nofuturekid.nova.extensions.local

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.model.Disk
import io.github.nofuturekid.nova.data.model.DiskStatus
import io.github.nofuturekid.nova.data.model.DiskTempLevel
import io.github.nofuturekid.nova.data.model.DisplayThresholds
import io.github.nofuturekid.nova.data.model.tempLevel
import io.github.nofuturekid.nova.extensions.ExtensionActions
import io.github.nofuturekid.nova.extensions.ExtensionData
import io.github.nofuturekid.nova.extensions.NovaExtension
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import javax.inject.Inject

internal class DiskMonitorExtension @Inject constructor() : NovaExtension {
    override val id = "disks"
    override val titleRes = R.string.ext_local_disks
    override val descriptionRes = R.string.ext_local_disks_description

    @Composable
    override fun Card(data: ExtensionData, actions: ExtensionActions) {
        val t = UnraidTheme.colors
        LocalPanel(
            title = stringResource(titleRes),
            icon = { UC.Disk(18.dp, t.accent) },
            onClick = actions.openArray,
        ) {
            val disks = data.array?.disks
            when {
                disks == null -> PanelMessage(stringResource(R.string.live_unavailable))
                disks.isEmpty() -> PanelMessage(stringResource(R.string.ext_local_no_disks))
                else -> DiskSummary(summarizeDisks(disks, data.thresholds))
            }
        }
    }
}

internal data class DiskReport(
    val hottest: List<Pair<Disk, DiskTempLevel>>,
    val sleeping: Int,
    val errors: Int,
    val warnings: Int,
    val critical: Int,
)

internal fun summarizeDisks(disks: List<Disk>, thresholds: DisplayThresholds?): DiskReport {
    val active = disks.filter { it.isSpinning }.map {
        it to it.tempLevel(thresholds?.diskWarnC, thresholds?.diskCritC)
    }
    // A cooler drive can have a lower threshold than any of the three hottest ones.
    return DiskReport(
        hottest = active.filter { it.first.tempC != null }.sortedByDescending { it.first.tempC }.take(3),
        sleeping = disks.size - active.size,
        errors = disks.count { it.status == DiskStatus.Error || it.numErrors > 0 },
        warnings = active.count { it.second == DiskTempLevel.Warn },
        critical = active.count { it.second == DiskTempLevel.Danger },
    )
}

@Composable
private fun DiskSummary(report: DiskReport) {
    val t = UnraidTheme.colors
    val style = MaterialTheme.typography.labelMedium
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.ext_local_sleeping, report.sleeping), color = t.muted, style = style)
        Text(
            stringResource(R.string.ext_local_disk_errors, report.errors),
            color = if (report.errors > 0) t.danger else t.muted, style = style,
        )
        if (report.critical > 0) {
            Text(stringResource(R.string.ext_local_critical, report.critical), color = t.danger, style = style)
        }
        if (report.warnings > 0) {
            Text(stringResource(R.string.ext_local_warnings, report.warnings), color = t.warn, style = style)
        }
    }
    report.hottest.forEach { (disk, level) ->
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                disk.name, Modifier.weight(1f), color = t.text,
                style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val color = when (level) {
                DiskTempLevel.Danger -> t.danger
                DiskTempLevel.Warn -> t.warn
                else -> t.text
            }
            if (level == DiskTempLevel.Danger || level == DiskTempLevel.Warn) UC.Alert(16.dp, color)
            Text(
                disk.tempC?.let { stringResource(R.string.ext_local_celsius, it) } ?: "—",
                color = color, style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}
