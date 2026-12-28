package io.github.nofuturekid.nova.extensions.local

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.model.Container
import io.github.nofuturekid.nova.data.model.ContainerLiveStats
import io.github.nofuturekid.nova.data.model.ContainerStatus
import io.github.nofuturekid.nova.data.model.hasUpdate
import io.github.nofuturekid.nova.extensions.ExtensionActions
import io.github.nofuturekid.nova.extensions.ExtensionData
import io.github.nofuturekid.nova.extensions.NovaExtension
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import io.github.nofuturekid.nova.ui.util.localizedDockerSizes
import io.github.nofuturekid.nova.ui.util.memUsed
import javax.inject.Inject

internal class FavoritesExtension @Inject constructor() : NovaExtension {
    override val id = "favorites"
    override val titleRes = R.string.ext_local_favorites
    override val descriptionRes = R.string.ext_local_favorites_description

    @Composable
    override fun Card(data: ExtensionData, actions: ExtensionActions) {
        LocalPanel(
            title = stringResource(titleRes),
            icon = { UC.Star(true, 18.dp, UnraidTheme.colors.accent) },
            onClick = actions.openDocker,
        ) {
            val favorites = data.favoriteContainers()
            when {
                favorites == null -> PanelMessage(stringResource(R.string.live_unavailable))
                data.favorites.isEmpty() -> PanelMessage(stringResource(R.string.ext_local_star_hint))
                favorites.isEmpty() -> PanelMessage(stringResource(R.string.ext_local_missing_favorites))
                else -> PreviewList(data.serverId, favorites) { container ->
                    ContainerRow(container, data.stats[container.id]) { actions.openContainer(container) }
                }
            }
        }
    }
}

// Stars belong to names so that a recreated container opens with its new ID and current stats.
internal fun ExtensionData.favoriteContainers(): List<Container>? =
    containers?.filter { it.name in favorites }

@Composable
internal fun ContainerRow(
    container: Container,
    stats: ContainerLiveStats?,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val t = UnraidTheme.colors
    val res = LocalResources.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                container.name, color = t.text, style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val (label, color) = when (container.status) {
                    ContainerStatus.Running -> R.string.state_running to t.accent
                    ContainerStatus.Paused -> R.string.state_paused to t.warn
                    ContainerStatus.Exited -> R.string.state_stopped to t.muted
                }
                val style = MaterialTheme.typography.labelMedium
                Text(stringResource(label), color = color, style = style)
                if (container.updateStatus.hasUpdate()) {
                    Text(stringResource(R.string.update_badge), color = t.warn, style = style)
                }
                if (container.status == ContainerStatus.Running && stats != null) {
                    Text(stringResource(R.string.cpu_percent, stats.cpuPercent), color = t.muted, style = style)
                    Text(localizedDockerSizes(memUsed(stats.memUsage), res), color = t.muted, style = style)
                }
            }
        }
        UC.ChevR(18.dp, t.muted)
    }
}
