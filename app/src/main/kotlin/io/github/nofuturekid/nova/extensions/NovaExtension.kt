package io.github.nofuturekid.nova.extensions

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import io.github.nofuturekid.nova.data.model.Access
import io.github.nofuturekid.nova.data.model.ArrayInfo
import io.github.nofuturekid.nova.data.model.Container
import io.github.nofuturekid.nova.data.model.ContainerLiveStats
import io.github.nofuturekid.nova.data.model.DisplayThresholds
import io.github.nofuturekid.nova.data.model.LiveMetrics
import io.github.nofuturekid.nova.data.model.NetworkThroughput
import io.github.nofuturekid.nova.data.model.Notifications
import io.github.nofuturekid.nova.data.model.ServerInfo
import io.github.nofuturekid.nova.data.model.Temperature
import io.github.nofuturekid.nova.data.model.Vm
import io.github.nofuturekid.nova.data.repository.ErrorReason

/** Compiled-in, reviewed implementations only. Imported cards use a separate data-only renderer. */
interface NovaExtension {
    val id: String
    @get:StringRes val titleRes: Int
    @get:StringRes val descriptionRes: Int

    @Composable fun Card(data: ExtensionData, actions: ExtensionActions)

    /** For sampling existing streams even when the card scrolls out of view. */
    @Composable fun Observe(data: ExtensionData) {}
}

data class ExtensionData(
    val serverId: String,
    val isDemo: Boolean,
    val info: ServerInfo? = null,
    val metrics: LiveMetrics? = null,
    val array: ArrayInfo? = null,
    val containers: List<Container>? = null,
    val dockerFailure: ErrorReason? = null,
    val vms: List<Vm>? = null,
    val network: NetworkThroughput? = null,
    val temperature: Temperature? = null,
    val thresholds: DisplayThresholds? = null,
    val notifications: Notifications? = null,
    val favorites: Set<String> = emptySet(),
    val stats: Map<String, ContainerLiveStats> = emptyMap(),
    val dockerAccess: Access = Access.Unknown,
)

data class ExtensionActions(
    val openDocker: () -> Unit = {},
    val openArray: () -> Unit = {},
    val openContainer: (Container) -> Unit = {},
    val openServers: () -> Unit = {},
)
