package io.github.nofuturekid.nova.extensions.services

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.extensions.ExtensionActions
import io.github.nofuturekid.nova.extensions.ExtensionData
import io.github.nofuturekid.nova.extensions.NovaExtension
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import javax.inject.Inject

@Module
@InstallIn(SingletonComponent::class)
internal abstract class ServiceExtensionsModule {
    @Binds @IntoSet abstract fun downloads(extension: DownloadExtension): NovaExtension
    @Binds @IntoSet abstract fun media(extension: MediaExtension): NovaExtension
}

internal class DownloadExtension @Inject constructor(
    private val connections: ServiceConnections,
) : NovaExtension {
    override val id = "downloads"
    override val titleRes = R.string.ext_services_downloads
    override val descriptionRes = R.string.ext_services_downloads_description
    private val services = listOf(Service.QB, Service.SAB)

    @Composable
    override fun Card(data: ExtensionData, actions: ExtensionActions) {
        key(data.serverId, data.isDemo) {
            ServiceCard(stringResource(titleRes), data.serverId, data.isDemo, services, connections) {
                UC.Cloud(18.dp, UnraidTheme.colors.accent)
            }
        }
    }
}

internal class MediaExtension @Inject constructor(
    private val connections: ServiceConnections,
) : NovaExtension {
    override val id = "media"
    override val titleRes = R.string.ext_services_media
    override val descriptionRes = R.string.ext_services_media_description
    private val services = listOf(Service.SONARR, Service.RADARR, Service.JELLYFIN, Service.PLEX)

    @Composable
    override fun Card(data: ExtensionData, actions: ExtensionActions) {
        key(data.serverId, data.isDemo) {
            ServiceCard(stringResource(titleRes), data.serverId, data.isDemo, services, connections) {
                UC.Play(18.dp, UnraidTheme.colors.accent)
            }
        }
    }
}

internal fun demoState(service: Service): ServiceState.Ready = ServiceState.Ready(
    when (service) {
        Service.QB -> listOf(
            ServiceItem("Debian 13.0 amd64 DVD", "downloading", percent = 72, rate = 18_400_000.0),
            ServiceItem("OpenStreetMap • Europe", "downloading", percent = 28, rate = 4_100_000.0),
        )
        Service.SAB -> listOf(
            ServiceItem("Solar Archive • 2026-03", "Downloading", percent = 55),
            ServiceItem("Lunar Atlas • 4K", "Queued", percent = 0),
        )
        Service.SONARR -> listOf(
            ServiceItem("Coastal Trails • S02E03", "downloading", percent = 41),
            ServiceItem("Coastal Trails • S02E04", "paused", percent = 12),
        )
        Service.RADARR -> listOf(ServiceItem("Under the Polar Sky (2025)", "downloading", percent = 89))
        Service.JELLYFIN -> listOf(
            ServiceItem("Across the Strait", "Coastal Trails • S02E02"),
            ServiceItem("Old Observatory", "2024"),
        )
        Service.PLEX -> listOf(
            ServiceItem("The Last Tram", "2026"),
            ServiceItem("Northern Passage", "2023"),
        )
    },
)
