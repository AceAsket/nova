package io.github.nofuturekid.nova.data.repository

import io.github.nofuturekid.nova.data.api.TlsTrust
import io.github.nofuturekid.nova.data.local.ApiKeyResult
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.Server
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerEndpointTest {
    private val tower = Server("id", "Tower", "tower", "https://tower", "https://tower.example", trustSelfSignedLocal = true)

    private fun active(server: Server, preferred: ConnectionMode) =
        ActiveServer(server, preferred, "key", ApiKeyResult.Present("key"), localCertPin = "AA")

    // The global preference may come from another server. Trust follows the address actually selected.
    @Test fun remoteOnlyIgnoresLocalPreferenceAndNeverUsesTheLocalPin() {
        val active = active(tower.copy(localUrl = ""), ConnectionMode.Local)
        assertEquals(tower.remoteUrl, active.endpoint.url)
        assertEquals(ConnectionMode.Remote, active.endpoint.mode)
        assertEquals(TlsTrust.Default, active.tlsTrust)
    }

    @Test fun localOnlyKeepsItsPinEvenWithRemotePreferred() {
        val active = active(tower.copy(remoteUrl = ""), ConnectionMode.Remote)
        assertEquals(tower.localUrl, active.endpoint.url)
        assertEquals(ConnectionMode.Local, active.endpoint.mode)
        assertEquals(TlsTrust.PinnedSelfSigned("AA"), active.tlsTrust)
    }

    @Test fun withBothAddressesThePreferenceStillSelectsTheEndpoint() {
        assertEquals(tower.localUrl, active(tower, ConnectionMode.Local).endpoint.url)
        assertEquals(tower.remoteUrl, active(tower, ConnectionMode.Remote).endpoint.url)
    }
}
