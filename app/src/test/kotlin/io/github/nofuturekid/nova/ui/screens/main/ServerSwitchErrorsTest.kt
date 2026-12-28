package io.github.nofuturekid.nova.ui.screens.main

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.apollographql.apollo.ApolloClient
import com.apollographql.apollo.api.ApolloRequest
import com.apollographql.apollo.api.ApolloResponse
import com.apollographql.apollo.api.Error
import com.apollographql.apollo.api.Operation
import com.apollographql.apollo.api.Subscription
import com.apollographql.apollo.exception.ApolloNetworkException
import com.apollographql.apollo.network.NetworkTransport
import io.github.nofuturekid.nova.data.alerts.AlertNotifier
import io.github.nofuturekid.nova.data.alerts.AlertScheduler
import io.github.nofuturekid.nova.data.alerts.PendingNavigation
import io.github.nofuturekid.nova.data.alerts.SettingsAlertStateStore
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.api.ApolloClientFactory
import io.github.nofuturekid.nova.data.api.TlsTrust
import io.github.nofuturekid.nova.data.demo.DemoFixtures
import io.github.nofuturekid.nova.data.demo.DemoUnraid
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.local.FakeAndroidKeyStore
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.model.UpdateState
import io.github.nofuturekid.nova.data.repository.CapabilityRepository
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.data.repository.SettingsRepository
import io.github.nofuturekid.nova.data.repository.UnraidGateway
import io.github.nofuturekid.nova.data.repository.UnraidRepository
import io.github.nofuturekid.nova.data.update.UpdateTracker
import io.github.nofuturekid.nova.graphql.GetVmsQuery
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import java.net.ConnectException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * WHY (#390): after switching away from a server with a rejected key, the working server was labelled
 * "Local · Key rejected" until its first answer, one to two seconds later. A user who believes it goes
 * looking for a fault in the wrong server. Until the new server has answered, nothing may be said about it.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w432dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ServerSwitchErrorsTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val compose = createComposeRule()

    // The key decides which fake server answers, so every entry but the keyless one needs a stored key.
    @Before fun keyStore() = FakeAndroidKeyStore.install()
    @After fun noKeyStore() = FakeAndroidKeyStore.uninstall()

    private fun server(id: String) = Server(id, "Server $id", "$id.example", "https://$id.example", "")
    private val working = server("working")
    private val rejected = server("rejected")
    private val down = server("down")
    private val keyless = server("keyless")

    private val texts = mapOf("rejected" to "Local · Key rejected", "down" to "Local · Offline", "keyless" to "Local · Offline")

    @Test fun fromARejectedKeyToAWorkingServer() = switch(rejected, working)

    @Test fun fromAnUnreachableToAWorkingServer() = switch(down, working)

    @Test fun fromAServerWithoutAKeyToAWorkingServer() = switch(keyless, working)

    @Test fun fromAWorkingToAFailingServer() = switch(working, down)

    @Test fun fromOneFailureToAnother() = switch(down, rejected)

    @Test fun fromARejectedKeyToASecondEntryWithTheSameAddress() =
        switch(rejected, working.copy(localUrl = rejected.localUrl))

    @Test fun fromTheDemoToAFailingServer() = switch(DemoFixtures.server, rejected)

    /** Shows [first] until it has answered, switches to [next], and lets [next] answer only after the check. */
    private fun switch(first: Server, next: Server) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(ctx)
        val scheduler = AlertScheduler(ctx, store, SettingsAlertStateStore(store), AlertNotifier(ctx))
        val keys = ApiKeyStore(ctx)
        val servers = ServerRepository(store, keys, scheduler)
        val fake = FakeServers()
        runBlocking {
            listOf(working, rejected, down).forEach { keys.put(it.id, it.id) }
            store.setServers(listOf(first, next))
            store.setConnectionMode(ConnectionMode.Local)
            store.setActiveServer(first.id)
        }
        val scope = CoroutineScope(Dispatchers.Default)
        val vm = MainViewModel(
            servers, UnraidGateway(servers, UnraidRepository(servers, fake), DemoUnraid(servers, scope)),
            SettingsRepository(store), UpdateTracker(scope, { UpdateState.UpToDate }, flowOf(false), {}, false),
            CapabilityRepository(scope, flowOf(null), { null }, { error("unexpected probe") }), scheduler, PendingNavigation(),
        )
        fun answered(server: Server): Boolean {
            compose.waitForIdle() // delivers what the fake servers have sent to the main thread
            val failure = texts[server.id]
            return if (failure != null) shows(failure)
            else (vm.vmsState.value as? DomainState.Content)?.serverId == server.id && !showsAFailure()
        }
        try {
            fake.release(first)
            compose.setContent { UnraidTheme { MainScreen({}, {}, {}, vm) } }
            compose.waitUntil(10_000) { answered(first) }

            runBlocking { store.setActiveServer(next.id) }
            compose.waitUntil(10_000) { compose.waitForIdle(); vm.ui.value.activeServer?.id == next.id }
            compose.waitForIdle()
            assertFalse("a failure is shown before the new server has answered", showsAFailure())
            listOf(vm.infoState, vm.arrayState, vm.dockerState, vm.vmsState, vm.metricsState).forEach {
                assertFalse("the view model still holds a failure: ${it.value}", it.value is DomainState.Error)
            }

            fake.release(next)
            compose.waitUntil(10_000) { answered(next) }
            // Its own failure must stay on screen: a wrongly tagged one would turn into an endless "Connecting".
            texts[next.id]?.let { failure ->
                compose.waitForIdle()
                assertEquals(1, compose.onAllNodesWithText(failure).fetchSemanticsNodes().size)
            }
        } finally {
            vm.viewModelScope.cancel()
            scope.cancel()
        }
    }

    private fun shows(text: String) =
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    // "· Offline" is the pill; a bare "Offline" is also what the array card says before the array has loaded.
    private fun showsAFailure() =
        listOf("Key rejected", "· Offline", "Can't reach the server", "didn't accept the API key").any(::shows)

    /** Every server is silent until [release]; the API key says how it answers then. */
    private class FakeServers : ApolloClientFactory() {
        private val gates = listOf("working", "rejected", "down").associateWith { CompletableDeferred<Unit>() }

        fun release(server: Server) { gates[server.id]?.complete(Unit) }

        private fun transport(apiKey: String) = object : NetworkTransport {
            override fun <D : Operation.Data> execute(request: ApolloRequest<D>): Flow<ApolloResponse<D>> = flow {
                if (request.operation is Subscription<*>) awaitCancellation()
                gates.getValue(apiKey).await()
                val response = ApolloResponse.Builder(request.operation, request.requestUuid)
                emit(
                    when (apiKey) {
                        "rejected" -> response.errors(
                            listOf(Error.Builder("API key validation failed").extensions(mapOf("code" to "UNAUTHENTICATED")).build()),
                        ).build()
                        "down" -> response.exception(ApolloNetworkException("x", platformCause = ConnectException("refused"))).build()
                        else -> {
                            if (request.operation !is GetVmsQuery) awaitCancellation()
                            @Suppress("UNCHECKED_CAST")
                            response.data(GetVmsQuery.Data(null) as D).build()
                        }
                    },
                )
            }
            override fun dispose() = Unit
        }

        private fun client(apiKey: String) = transport(apiKey).let {
            ApolloClient.Builder().networkTransport(it).subscriptionNetworkTransport(it).build()
        }
        override fun build(baseUrl: String, apiKey: String, trust: TlsTrust) = client(apiKey)
        override fun buildWs(baseUrl: String, apiKey: String, trust: TlsTrust) = client(apiKey)
    }
}
