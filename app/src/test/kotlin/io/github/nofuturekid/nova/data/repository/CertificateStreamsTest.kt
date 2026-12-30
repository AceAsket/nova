package io.github.nofuturekid.nova.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.apollographql.apollo.ApolloClient
import com.apollographql.apollo.api.ApolloRequest
import com.apollographql.apollo.api.ApolloResponse
import com.apollographql.apollo.api.Operation
import com.apollographql.apollo.exception.ApolloNetworkException
import com.apollographql.apollo.network.NetworkTransport
import io.github.nofuturekid.nova.data.alerts.AlertNotifier
import io.github.nofuturekid.nova.data.alerts.AlertScheduler
import io.github.nofuturekid.nova.data.alerts.SettingsAlertStateStore
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.api.ApolloClientFactory
import io.github.nofuturekid.nova.data.api.CertificateUntrustedException
import io.github.nofuturekid.nova.data.api.TlsTrust
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.local.FakeAndroidKeyStore
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.Server
import java.io.IOException
import java.security.cert.CertificateException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** WHY (#411): what the user reads and is asked when the certificate check fails while polling. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class CertificateStreamsTest {
    @get:Rule val stallWatch = StallWatch()

    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val store = SettingsStore(ctx)
    private val keys by lazy { ApiKeyStore(ctx) }
    private val servers by lazy {
        ServerRepository(store, keys, AlertScheduler(ctx, store, SettingsAlertStateStore(store), AlertNotifier(ctx)))
    }
    private var failure: Throwable = CertificateException("not trusted")
    private val repository by lazy { UnraidRepository(servers, Refusing()) }

    @Before fun keyStore() = FakeAndroidKeyStore.install()
    @After fun noKeyStore() = FakeAndroidKeyStore.uninstall()

    private suspend fun use(mode: ConnectionMode, trust: Boolean) {
        val server = Server("s1", "Tower", "tower", "https://tower", "https://away", trustSelfSignedLocal = trust)
        keys.put(server.id, "key")
        store.setServers(listOf(server))
        store.setConnectionMode(mode)
        store.setActiveServer(server.id)
    }

    private suspend fun error() = withTimeout(10_000) {
        repository.arrayStream().first { it is DomainState.Error } as DomainState.Error
    }

    @Test fun aTabNamesTheSwitchOnlyForTheLocalAddress() = runBlocking {
        use(ConnectionMode.Local, trust = false)
        assertTrue(error().message, error().message.contains("switch on \"Trust self-signed certificate\""))
        use(ConnectionMode.Remote, trust = false)
        assertFalse(error().message, error().message.contains("switch on"))
    }

    @Test fun cancelHoldsForThisCertificateButNotForAnother() = runBlocking {
        use(ConnectionMode.Local, trust = true)
        failure = CertificateUntrustedException("AA:BB")
        error()
        val asked = repository.certPrompt.value!!
        repository.dismissCertPrompt(asked)
        repository.dismissCertPrompt(asked) // a double tap must not undo it
        error()
        assertNull("the same question came back", repository.certPrompt.value)

        failure = CertificateUntrustedException("CC:DD")
        error()
        assertEquals("CC:DD", repository.certPrompt.value?.presentedSha256)
    }

    private inner class Refusing : ApolloClientFactory() {
        private val transport = object : NetworkTransport {
            override fun <D : Operation.Data> execute(request: ApolloRequest<D>): Flow<ApolloResponse<D>> = flowOf(
                ApolloResponse.Builder(request.operation, request.requestUuid)
                    .exception(ApolloNetworkException("x", platformCause = IOException("handshake", failure))).build(),
            )
            override fun dispose() = Unit
        }
        private fun client() = ApolloClient.Builder().networkTransport(transport).subscriptionNetworkTransport(transport).build()
        override fun build(baseUrl: String, apiKey: String, trust: TlsTrust) = client()
        override fun buildWs(baseUrl: String, apiKey: String, trust: TlsTrust) = client()
    }
}
