package io.github.nofuturekid.nova.ui.screens.main

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.apollographql.apollo.ApolloClient
import com.apollographql.apollo.api.ApolloRequest
import com.apollographql.apollo.api.ApolloResponse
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
import io.github.nofuturekid.nova.data.api.CertificateUntrustedException
import io.github.nofuturekid.nova.data.api.TlsTrust
import io.github.nofuturekid.nova.data.demo.DemoUnraid
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.local.FakeAndroidKeyStore
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.model.UpdateState
import io.github.nofuturekid.nova.data.repository.CapabilityRepository
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.data.repository.SettingsRepository
import io.github.nofuturekid.nova.data.repository.UnraidGateway
import io.github.nofuturekid.nova.data.repository.UnraidRepository
import io.github.nofuturekid.nova.data.update.UpdateTracker
import io.github.nofuturekid.nova.ui.screens.CertificateHost
import io.github.nofuturekid.nova.ui.screens.CertificateViewModel
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * WHY (#395): after Cancel on "Trust this certificate?" the screen asked the user to confirm the certificate
 * and offered no way to. The button must bring the question back, and nothing may be trusted on the way.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w432dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CertificateReviewTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val compose = createComposeRule()

    @Before fun keyStore() = FakeAndroidKeyStore.install()
    @After fun noKeyStore() = FakeAndroidKeyStore.uninstall()

    @Test fun afterCancel_theButtonAsksAgain_andTrustsNothing() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(ctx)
        val scheduler = AlertScheduler(ctx, store, SettingsAlertStateStore(store), AlertNotifier(ctx))
        val keys = ApiKeyStore(ctx)
        val servers = ServerRepository(store, keys, scheduler)
        val server = Server("s1", "Tower", "tower", "https://tower", "", trustSelfSignedLocal = true)
        runBlocking {
            keys.put(server.id, "key")
            store.setServers(listOf(server))
            store.setConnectionMode(ConnectionMode.Local)
            store.setActiveServer(server.id)
        }
        val scope = CoroutineScope(Dispatchers.Default)
        val gateway = UnraidGateway(servers, UnraidRepository(servers, Untrusted()), DemoUnraid(servers, scope))
        val certificates = CertificateViewModel(gateway)
        val vm = MainViewModel(
            servers, gateway,
            SettingsRepository(store), UpdateTracker(scope, { UpdateState.UpToDate }, flowOf(false), {}, false),
            CapabilityRepository(scope, flowOf(null), { null }, { error("unexpected probe") }), scheduler, PendingNavigation(),
        )
        fun waitFor(text: String) = compose.waitUntil(10_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        fun gone(text: String) = compose.waitUntil(10_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()
        }
        try {
            compose.setContent { UnraidTheme { CertificateHost(certificates) { MainScreen({}, {}, {}, vm) } } }
            waitFor("Trust this certificate?")
            compose.onNodeWithText("Cancel").performClick()
            gone("Trust this certificate?")

            // The fallback polls for the live values start 6 s later and meet the same certificate (#411).
            Thread.sleep(UnraidRepository.SUB_FALLBACK_GRACE_MS + 1_500)
            compose.waitForIdle()
            assertNull("the question came back by itself", gateway.certPrompt.value)

            waitFor("Review certificate")
            compose.onNodeWithText("Review certificate").performClick()
            waitFor("Trust this certificate?")
            waitFor("SHA-256: AA:BB")
            assertNull(runBlocking { servers.pinFor(server.id) })
        } finally {
            vm.viewModelScope.cancel()
            certificates.viewModelScope.cancel()
            scope.cancel()
        }
    }

    /** Every request is refused like an unconfirmed certificate at the local address. */
    private class Untrusted : ApolloClientFactory() {
        private val transport = object : NetworkTransport {
            override fun <D : Operation.Data> execute(request: ApolloRequest<D>): Flow<ApolloResponse<D>> = flow {
                if (request.operation is Subscription<*>) awaitCancellation()
                val cause = IOException("handshake", CertificateUntrustedException("AA:BB"))
                emit(
                    ApolloResponse.Builder(request.operation, request.requestUuid)
                        .exception(ApolloNetworkException("x", platformCause = cause)).build(),
                )
            }
            override fun dispose() = Unit
        }

        private fun client() = ApolloClient.Builder().networkTransport(transport).subscriptionNetworkTransport(transport).build()
        override fun build(baseUrl: String, apiKey: String, trust: TlsTrust) = client()
        override fun buildWs(baseUrl: String, apiKey: String, trust: TlsTrust) = client()
    }
}
