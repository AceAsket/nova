package io.github.nofuturekid.nova.extensions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.repository.ServerRepository
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import javax.inject.Inject

@HiltViewModel
class JsonCardViewModel @Inject constructor(private val store: SettingsStore) : ViewModel() {
    internal fun address(serverId: String, card: CardManifest) =
        store.cardAddress(serverId, card).distinctUntilChanged()

    // A confirmed edit must finish even if the Overview recycles the card while DataStore writes.
    internal suspend fun save(serverId: String, card: CardManifest, address: String?) {
        viewModelScope.async { store.setCardAddress(serverId, card, address) }.await()
    }

    /** Called only by Get data. Restoring a saved address must never start a request. */
    internal suspend fun read(serverId: String, card: CardManifest, address: String): String {
        require(card.source == "https" && address.isNotBlank())
        require(store.cardAddress(serverId, card).first() == address)
        val snapshot = store.serverSnapshot.first()
        val active = ServerRepository.resolveActiveServer(snapshot.servers, snapshot.activeId)
        require(active != null && active.id == serverId && !active.isDemo)
        return fetchJson(address, MAX_RESPONSE_BYTES)
    }
}
