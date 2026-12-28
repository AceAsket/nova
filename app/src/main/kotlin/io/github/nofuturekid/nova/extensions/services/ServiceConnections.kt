package io.github.nofuturekid.nova.extensions.services

import androidx.annotation.StringRes
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.local.ApiKeyResult
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.local.ServerSnapshot
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.repository.ServerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLException

// Separate associated data for every service, also distinct from the server's own key.
internal fun Service.slot(serverId: String) = "ext.services.$name.$serverId"

private val writes = Mutex()

internal suspend fun clearServiceConnections(keys: ApiKeyStore, serverId: String) {
    writes.withLock {
        keys.removeAll(listOf(serverId) + Service.entries.map { it.slot(serverId) })
    }
}

internal sealed interface ServiceState {
    data object Loading : ServiceState
    data object New : ServiceState
    data class Ready(val items: List<ServiceItem>, val address: String? = null) : ServiceState
    data class Failed(@StringRes val message: Int, val address: String? = null) : ServiceState
}

// Never expose an exception message (possibly including credentials) to UI, logs or crash reports.
private suspend fun attempt(
    @StringRes fallback: Int,
    address: String? = null,
    block: suspend () -> ServiceState,
): ServiceState = try {
    block()
} catch (cancel: CancellationException) {
    throw cancel
} catch (error: Exception) {
    val message = when (error) {
        is ServiceDenied -> R.string.ext_services_denied
        is ServiceReplyInvalid -> R.string.ext_services_invalid_reply
        is SSLException -> R.string.ext_services_tls
        else -> fallback
    }
    ServiceState.Failed(message, address)
}

@Singleton
internal class ServiceConnections(
    private val snapshot: suspend () -> ServerSnapshot,
    private val readKey: suspend (String) -> ApiKeyResult,
    private val saveKey: suspend (String, String) -> Unit,
    private val removeKey: suspend (String) -> Unit,
    private val calls: () -> Call.Factory = { ServiceApi.http },
) {
    @Inject
    constructor(keys: ApiKeyStore, profiles: SettingsStore) : this(
        { profiles.serverSnapshot.first() }, keys::getResult, keys::put, keys::remove,
    )

    private suspend fun activeProfile(id: String): Boolean {
        val selected = snapshot()
        val server = ServerRepository.resolveActiveServer(selected.servers, selected.activeId)
        return server != null && server.id == id && !server.isDemo
    }

    private suspend fun readItems(id: String, service: Service, config: ServiceConnection) =
        ServiceApi.fetch(service, config, calls()) { require(activeProfile(id)) }

    suspend fun load(id: String, service: Service): ServiceState = attempt(R.string.ext_services_storage) {
        if (!activeProfile(id)) return@attempt ServiceState.New
        when (val result = readKey(service.slot(id))) {
            ApiKeyResult.Absent -> ServiceState.New
            ApiKeyResult.Undecryptable -> ServiceState.Failed(R.string.ext_services_storage)
            is ApiKeyResult.Present -> {
                val config = Json.decodeFromString<ServiceConnection>(result.key)
                require(config.validFor(service))
                attempt(R.string.ext_services_unreachable, config.address) {
                    val items = readItems(id, service, config)
                    if (activeProfile(id)) ServiceState.Ready(items, config.address) else ServiceState.New
                }
            }
        }
    }

    /** Test first. The old encrypted connection survives invalid edits, failed probes and cancellation. */
    suspend fun connect(id: String, service: Service, config: ServiceConnection): ServiceState =
        attempt(R.string.ext_services_storage) {
            require(activeProfile(id))
            attempt(R.string.ext_services_unreachable) {
                val items = readItems(id, service, config)
                attempt(R.string.ext_services_storage) {
                    writes.withLock {
                        // The active profile can change or disappear while the test is in flight.
                        require(activeProfile(id))
                        saveKey(service.slot(id), Json.encodeToString(config))
                    }
                    ServiceState.Ready(items, config.address)
                }
            }
        }

    suspend fun disconnect(id: String, service: Service): ServiceState = attempt(R.string.ext_services_storage) {
        writes.withLock {
            require(activeProfile(id))
            removeKey(service.slot(id))
        }
        ServiceState.New
    }
}
