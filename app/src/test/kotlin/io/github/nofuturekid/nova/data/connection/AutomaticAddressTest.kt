package io.github.nofuturekid.nova.data.connection

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.apollographql.apollo.ApolloClient
import com.apollographql.apollo.api.ApolloRequest
import com.apollographql.apollo.api.ApolloResponse
import com.apollographql.apollo.api.Operation
import com.apollographql.apollo.exception.ApolloNetworkException
import com.apollographql.apollo.network.NetworkTransport
import io.github.nofuturekid.nova.data.api.TlsTrust
import kotlinx.coroutines.flow.flow
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.alerts.AlertNotifier
import io.github.nofuturekid.nova.data.alerts.AlertScheduler
import io.github.nofuturekid.nova.data.alerts.SettingsAlertStateStore
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.api.ApolloClientFactory
import io.github.nofuturekid.nova.data.demo.DemoUnraid
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.local.FakeAndroidKeyStore
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.AutoStatus
import io.github.nofuturekid.nova.data.model.ConnectionChoice
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.data.repository.UnraidGateway
import io.github.nofuturekid.nova.data.repository.UnraidRepository
import io.github.nofuturekid.nova.ui.screens.main.MainViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * WHY (#326, ADR-0053): on another network the user's local address can belong to somebody else's machine,
 * and automatic mode sends requests with nobody choosing. These tests run the real store, repositories,
 * clients and probe against real https and http servers on this machine and look at what ARRIVES there.
 * Every test has a settings file of its own.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class AutomaticAddressTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val folder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val peers = mutableListOf<AutoCloseable>()
    private val network = MutableStateFlow<NetworkId?>(NetworkId(1, setOf(1)))
    private lateinit var store: SettingsStore
    private lateinit var keys: ApiKeyStore
    private lateinit var alerts: AlertScheduler

    @Before fun setUp() {
        FakeAndroidKeyStore.install()
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        store = SettingsStore(PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "test.preferences_pb") })
        keys = ApiKeyStore(ctx)
        alerts = AlertScheduler(ctx, store, SettingsAlertStateStore(store), AlertNotifier(ctx))
    }

    @After fun tearDown() {
        scope.cancel()
        peers.forEach { it.close() }
        FakeAndroidKeyStore.uninstall()
    }

    private fun peer(certificate: TestCertificate? = null, port: Int = 0) = RecordingPeer(certificate, port).also { peers += it }

    private fun server(local: String, remote: String, id: String = "auto-tower") =
        Server(id, "Tower", "tower.example", local, remote, trustSelfSignedLocal = local.startsWith("https"))

    private suspend fun waitFor(what: String, condition: suspend () -> Boolean) =
        withTimeout(20_000) { while (!condition()) delay(20) }.also { check(condition()) { what } }

    /** The production wiring: the real selector with the real probe, only the network is ours. */
    private fun production(): Pair<ServerRepository, UnraidRepository> {
        val factory = ApolloClientFactory()
        val selector = AddressSelector(scope, store.serverSnapshot, flowOf(true), network, LocalProbe(factory)::ask) { System.nanoTime() / 1_000_000 }
        val servers = ServerRepository(store, keys, alerts, selector)
        return servers to UnraidRepository(servers, factory)
    }

    // ── What arrives where ───────────────────────────────────────────

    @Test fun aForeignMachineAtTheLocalAddressNeverGetsTheKey() = runBlocking {
        val home = peer(homeCertificate)
        val remote = peer()
        val (servers, unraid) = production()
        servers.upsert(server(home.url, remote.url), KEY, localCertPin = homeCertificate.fingerprint)
        val polling = scope.launch { unraid.arrayStream(intervalMs = 50).collect {} }
        waitFor("the key goes to the confirmed server") { KEY in home.keys }
        assertEquals(AutoStatus.Local, servers.connection.first().auto)
        assertEquals("nothing went to the remote address", emptyList<String>(), remote.keys.toList())

        // The phone is somewhere else now, but Android has not said so yet: the polls keep going to the local address.
        home.close()
        val foreign = peer(foreignCertificate, port = home.port)
        waitFor("NOVA moves on by itself") { KEY in remote.keys }

        assertEquals("not one request got through to the foreign machine", emptyList<String>(), foreign.keys.toList())
        assertEquals(AutoStatus.LocalNotTrusted, servers.connection.first().auto)
        assertNull("nobody may be asked to trust it", unraid.certPrompt.value)

        // The same with the network change announced.
        network.value = NetworkId(2, setOf(1))
        delay(2_000)
        assertEquals(emptyList<String>(), foreign.keys.toList())
        polling.cancel()
    }

    // WHY: with a certificate that was never confirmed, first use must not happen on a network NOVA knows nothing about.
    @Test fun anUnconfirmedCertificateIsLeftAloneWithoutAPrompt() = runBlocking {
        val unknown = peer(foreignCertificate)
        val remote = peer()
        val (servers, unraid) = production()
        servers.upsert(server(unknown.url, remote.url), KEY)
        val polling = scope.launch { unraid.arrayStream(intervalMs = 50).collect {} }
        waitFor("remote is used") { KEY in remote.keys }
        assertEquals(emptyList<String>(), unknown.keys.toList())
        assertNull(unraid.certPrompt.value)

        // Choosing Local is the way to confirm it: there the prompt comes, as always.
        servers.setConnectionMode(ConnectionMode.Local)
        waitFor("the prompt") { unraid.certPrompt.value?.presentedSha256 == foreignCertificate.fingerprint }
        assertEquals(emptyList<String>(), unknown.keys.toList())
        polling.cancel()
    }

    // WHY: over http nothing tells the user's server from another machine at 192.168.x.x, which would simply get the key.
    @Test fun aPlainHttpLocalAddressIsNeverContacted() = runBlocking {
        val local = peer()
        val remote = peer()
        val (servers, unraid) = production()
        servers.upsert(server(local.url, remote.url), KEY)
        val polling = scope.launch { unraid.arrayStream(intervalMs = 50).collect {} }
        waitFor("remote is used") { KEY in remote.keys }
        network.value = NetworkId(2, setOf(1))
        delay(1_500)
        assertEquals("neither the key nor a probe", emptyList<String>(), local.keys.toList())
        assertEquals(ConnectionChoice(ConnectionMode.Remote, AutoStatus.LocalNotEncrypted), servers.connection.first())

        // The user can still choose it.
        servers.setConnectionMode(ConnectionMode.Local)
        waitFor("the user's own choice") { KEY in local.keys }
        polling.cancel()
    }

    @Test fun aServerWithOneAddressStaysAsItIs() = runBlocking {
        val only = peer()
        val (servers, unraid) = production()
        servers.upsert(server(only.url, ""), KEY)
        val polling = scope.launch { unraid.arrayStream(intervalMs = 50).collect {} }
        waitFor("its only address is used") { KEY in only.keys }
        assertNull(servers.connection.first().auto)
        assertFalse(servers.activeWithKey.first()!!.automatic)
        polling.cancel()
    }

    // ── Actions while the address changes ────────────────────────────

    private val status = MutableStateFlow(AutoStatus.Local)

    /** Records each request as "address operation"; an answer from the local address waits for [gate]. */
    private inner class Recorder(private val gate: CompletableDeferred<Unit>? = null) : ApolloClientFactory() {
        val requests = CopyOnWriteArrayList<String>()

        override fun build(baseUrl: String, apiKey: String, trust: TlsTrust) =
            ApolloClient.Builder().networkTransport(object : NetworkTransport {
                override fun <D : Operation.Data> execute(
                    request: ApolloRequest<D>,
                ) = flow {
                    requests += "$apiKey@$baseUrl ${request.operation.name()}"
                    if (baseUrl == LOCAL) gate?.await()
                    emit(
                        ApolloResponse.Builder(request.operation, request.requestUuid)
                            .exception(ApolloNetworkException("lost")).build(),
                    )
                }
                override fun dispose() = Unit
            }).build()
    }

    private fun gateway(factory: ApolloClientFactory): Pair<ServerRepository, UnraidGateway> {
        val servers = ServerRepository(store, keys, alerts, localStatus = { status })
        return servers to UnraidGateway(servers, UnraidRepository(servers, factory), DemoUnraid(servers, scope))
    }

    // WHY: "Stop the array?" was opened at home and confirmed on the way out: same server, one command.
    @Test fun aConfirmationOpenDuringTheChangeReachesTheSameServerOnce() = runBlocking {
        val recorder = Recorder()
        val (servers, gateway) = gateway(recorder)
        servers.upsert(server(LOCAL, REMOTE), KEY)
        servers.upsert(server("https://other.example", "https://other-remote.example", id = "auto-other"), "other-key")
        servers.setActive("auto-tower")
        val confirmed = gateway.actionsFor("auto-tower")
        assertEquals(LOCAL, servers.activeWithKey.first()!!.endpoint.url)

        status.value = AutoStatus.Remote
        runCatching { confirmed.stopArray() }
        assertEquals(listOf("$KEY@$REMOTE StopArray"), recorder.requests.toList())

        servers.setActive("auto-other")
        runCatching { confirmed.stopArray() }
        assertEquals("and never another server", 1, recorder.requests.size)
    }

    // WHY: a command whose answer is lost with the network may have run. Sending it again could run it twice.
    @Test fun anActionInFlightIsNotRepeatedOnTheNewAddress() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val recorder = Recorder(gate)
        val (servers, gateway) = gateway(recorder)
        servers.upsert(server(LOCAL, REMOTE), KEY)
        val action = scope.async { runCatching { gateway.actionsFor("auto-tower").stopContainer("plex") } }
        waitFor("sent") { recorder.requests.isNotEmpty() }

        status.value = AutoStatus.Remote
        waitFor("moved") { servers.activeWithKey.first()!!.endpoint.url == REMOTE }
        delay(200)
        assertTrue("the change must not cancel it", action.isActive)
        gate.complete(Unit)

        assertTrue("its failure is reported", action.await().isFailure)
        assertEquals(listOf("$KEY@$LOCAL StopContainer"), recorder.requests.toList())
    }

    // WHY: before the first probe has ended nothing may be sent, or the wrong address would be asked first.
    @Test fun nothingIsAskedWhileTheFirstCheckRuns() = runBlocking {
        status.value = AutoStatus.Checking
        val (servers, _) = gateway(Recorder())
        servers.upsert(server(LOCAL, REMOTE), KEY)
        val active = scope.async { servers.activeWithKey.first() }
        delay(300)
        assertTrue(active.isActive)
        assertEquals("the screen still knows the server", "auto-tower", servers.activeServer.first()?.id)
        assertEquals(AutoStatus.Checking, servers.connection.first().auto)
        status.value = AutoStatus.Local
        assertEquals(LOCAL, active.await()!!.endpoint.url)
    }

    // ── The screen while the address changes ─────────────────────────

    // WHY: it is the same server, so its figures stay until the new address answers. A failure of the old
    // address says nothing about the new one, and another entry's figures stay hidden (#380, #390).
    @Test fun figuresOfTheSameServerStayWhenItsAddressChanges() {
        val own = setOf(LOCAL, REMOTE)
        val figures = DomainState.Content("figures", LOCAL, "auto-tower")
        assertEquals(figures, MainViewModel.resetIfForeignServer(figures, "auto-tower", REMOTE, own))
        assertEquals(DomainState.Loading, MainViewModel.resetIfForeignServer(figures, "auto-other", REMOTE, own))
        assertEquals(DomainState.Loading, MainViewModel.resetIfForeignServer(figures.copy(serverBaseUrl = "https://old.example"), "auto-tower", REMOTE, own))
        val failure = DomainState.Error("down", serverBaseUrl = LOCAL, serverId = "auto-tower")
        assertEquals(DomainState.Loading, MainViewModel.resetIfForeignServer(failure, "auto-tower", REMOTE, own))
    }

    // ── The stored mode ──────────────────────────────────────────────

    private suspend fun automatic() = store.serverSnapshot.map { it.automatic }.first()
    private suspend fun storedMode() = store.serverSnapshot.map { it.mode }.first()

    @Test fun aNewInstallStartsWithAutomatic() = runBlocking {
        val servers = ServerRepository(store, keys, alerts)
        servers.upsert(server(LOCAL, REMOTE), "")
        assertTrue(automatic())
    }

    // WHY: looking at the demo first does not make somebody an existing user.
    @Test fun aNewInstallThatStartedWithTheDemoStartsWithAutomatic() = runBlocking {
        val servers = ServerRepository(store, keys, alerts)
        servers.enterDemo()
        servers.upsert(server(LOCAL, REMOTE), "")
        assertTrue(automatic())
    }

    @Test fun anUpdateKeepsTheStoredMode() = runBlocking {
        for (mode in ConnectionMode.entries) {
            store.setServers(listOf(server(LOCAL, REMOTE)))
            store.setConnectionMode(mode)
            val servers = ServerRepository(store, keys, alerts)
            servers.upsert(server(LOCAL, REMOTE).copy(name = "Renamed"), "")
            servers.upsert(server(LOCAL, REMOTE, id = "auto-second"), "")
            assertFalse("$mode", automatic())
            assertEquals(mode, storedMode())
        }
    }

    // WHY: the switch starts at Local without storing anything, so "nothing stored" with a server is Local by choice.
    @Test fun anUpdateKeepsLocalForThoseWhoNeverTouchedTheSwitch() = runBlocking {
        store.setServers(listOf(server(LOCAL, REMOTE)))
        val servers = ServerRepository(store, keys, alerts)
        servers.upsert(server(LOCAL, REMOTE, id = "auto-second"), "")
        assertFalse(automatic())
        assertEquals(ConnectionMode.Local, storedMode())
    }

    private companion object {
        const val KEY = "secret-key"
        const val LOCAL = "https://local.example"
        const val REMOTE = "https://remote.example"
        val homeCertificate = TestCertificate("home")
        val foreignCertificate = TestCertificate("foreign")
    }
}
