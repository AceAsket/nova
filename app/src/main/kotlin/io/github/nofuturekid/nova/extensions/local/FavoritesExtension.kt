package io.github.nofuturekid.nova.extensions.local

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.model.Container
import io.github.nofuturekid.nova.extensions.ExtensionActions
import io.github.nofuturekid.nova.extensions.ExtensionData
import io.github.nofuturekid.nova.extensions.NovaExtension
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.screens.ErrorSubject
import io.github.nofuturekid.nova.ui.screens.errorTexts
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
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
                favorites == null -> PanelMessage(
                    data.dockerFailure?.let { errorTexts(it, ErrorSubject.Docker, "").title }
                        ?: stringResource(R.string.loading),
                )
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
