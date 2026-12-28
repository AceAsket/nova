package io.github.nofuturekid.nova.extensions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.repository.ServerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

internal data class ExtensionCatalog(val server: Server?, val extensions: ExtensionState?)

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class ExtensionsViewModel @Inject constructor(
    private val store: SettingsStore,
    registry: ExtensionRegistry,
    servers: ServerRepository,
) : ViewModel() {
    internal val catalog = servers.activeServer.distinctUntilChanged().flatMapLatest { server ->
        if (server == null) flowOf(ExtensionCatalog(null, null))
        else store.extensions(server.id).distinctUntilChanged().map {
            ExtensionCatalog(server, registry.resolve(it))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val failedFor = MutableStateFlow<String?>(null)
    val error = failedFor.asStateFlow()

    fun enable(serverId: String, id: String, enabled: Boolean) = edit(serverId) {
        store.enableExtension(serverId, id, enabled)
    }

    fun uninstall(serverId: String, id: String) = edit(serverId) {
        store.uninstallExtension(serverId, id)
    }

    fun install(serverId: String, manifest: CardManifest) = edit(serverId) {
        store.installExtension(serverId, manifest)
    }

    private fun edit(serverId: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            failedFor.value = null
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failedFor.value = serverId
            }
        }
    }
}
