package io.github.nofuturekid.nova.extensions.server

import io.github.nofuturekid.nova.data.alerts.CheckOutcome
import io.github.nofuturekid.nova.data.alerts.ProbeResult
import io.github.nofuturekid.nova.data.alerts.SERVER_CHECK_TIMEOUT_MS
import io.github.nofuturekid.nova.data.alerts.ServerProbe
import io.github.nofuturekid.nova.data.alerts.isBackgroundCheckable
import io.github.nofuturekid.nova.data.alerts.loadedArray
import io.github.nofuturekid.nova.data.alerts.loadedNotifications
import io.github.nofuturekid.nova.data.alerts.toOutcome
import io.github.nofuturekid.nova.data.local.ServerSnapshot
import io.github.nofuturekid.nova.data.model.ArrayState
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.extensions.ExtensionData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull

/** A reduced, short-lived projection. Do not retain raw errors, addresses or notification text. */
internal data class ServerHealth(
    val name: String,
    val outcome: CheckOutcome,
    val array: ArrayState? = null,
    val attention: Int? = null,
)

internal fun ServerSnapshot.targetsFor(serverId: String): List<Server> {
    val active = ServerRepository.resolveActiveServer(servers, activeId)
    if (active == null || active.id != serverId || active.isDemo) return emptyList()
    return servers.filter { it.isBackgroundCheckable() }
}

internal fun checkSavedProfiles(
    snapshot: ServerSnapshot,
    serverId: String,
    probe: ServerProbe,
): Flow<ServerHealth> = flow {
    // Use the same HTTPS-only, pin-aware probe as alerts without enabling or updating alerts.
    for (server in snapshot.targetsFor(serverId)) {
        currentCoroutineContext().ensureActive()
        val result = try {
            withTimeoutOrNull(SERVER_CHECK_TIMEOUT_MS) { probe.probe(server, snapshot.pins[server.id]) }
                ?: ProbeResult.Unreachable
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ProbeResult.Unreachable
        }
        emit(
            ServerHealth(
                server.name,
                result.toOutcome(),
                result.loadedArray?.state,
                result.loadedNotifications?.let { it.unreadWarning + it.unreadAlert },
            ),
        )
    }
}

internal fun demoProfiles(data: ExtensionData): List<ServerHealth> = listOf(
    ServerHealth(
        "Tower", CheckOutcome.Ok, data.array?.state ?: ArrayState.Started,
        data.notifications?.let { it.unreadWarning + it.unreadAlert } ?: 1,
    ),
    ServerHealth("Vault", CheckOutcome.Ok, ArrayState.Parity, 0),
    ServerHealth("Archive", CheckOutcome.Unreachable),
)
