package io.github.nofuturekid.nova.ui.screens.server

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.apollographql.apollo.ApolloClient
import com.apollographql.apollo.api.http.HttpRequest
import com.apollographql.apollo.api.http.HttpResponse
import com.apollographql.apollo.exception.ApolloNetworkException
import com.apollographql.apollo.network.http.HttpEngine
import io.github.nofuturekid.nova.data.alerts.AlertNotifier
import io.github.nofuturekid.nova.data.alerts.AlertScheduler
import io.github.nofuturekid.nova.data.alerts.SettingsAlertStateStore
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.api.ApolloClientFactory
import io.github.nofuturekid.nova.data.api.CertificateUntrustedException
import io.github.nofuturekid.nova.data.api.TlsTrust
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.data.repository.UnraidRepository
import io.github.nofuturekid.nova.ui.nav.SheetTarget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException

/** Drive the real form and probe with delayed HTTP replies on the same virtual clock. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@OptIn(ExperimentalCoroutinesApi::class)
class ConnectionCheckTest {
    @get:Rule val stallWatch = StallWatch()

    private var started = 0

    private val unconfirmed = { IOException("First server", CertificateUntrustedException("AA:BB")) }

    /** What Android's own certificate check throws. */
    private val refused = {
        ApolloNetworkException("x", platformCause = SSLHandshakeException("x").apply { initCause(CertificateException()) })
    }

    private fun withForm(
        failure: () -> Exception = unconfirmed,
        check: TestScope.(AddEditServerViewModel) -> Unit,
    ) = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(ctx)
        val alerts = AlertScheduler(ctx, store, SettingsAlertStateStore(store), AlertNotifier(ctx))
        val servers = ServerRepository(store, ApiKeyStore(ctx), alerts)
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engine = object : HttpEngine {
            override suspend fun execute(request: HttpRequest): HttpResponse {
                started++
                delay(100)
                throw failure()
            }
            override fun close() {}
        }
        val client = ApolloClient.Builder().serverUrl("https://first.example/graphql")
            .dispatcher(dispatcher).httpEngine(engine).build()
        val factory = object : ApolloClientFactory() {
            override fun build(baseUrl: String, apiKey: String, trust: TlsTrust) = client
        }
        val form = AddEditServerViewModel(servers, UnraidRepository(servers, factory))
        Dispatchers.setMain(dispatcher)
        try {
            form.setLocalHost("first.example")
            form.setLocalSsl(true)
            form.setTrustSelfSigned(true)
            form.setRemoteHost("first.example")
            form.setApiKey("test")
            check(form)
        } finally {
            form.viewModelScope.cancel()
            client.close()
            Dispatchers.resetMain()
        }
    }

    // WHY (#395): at the local address with the switch off, the refusal has to name the switch; a remote
    // address has no such switch, so its text stays.
    @Test fun refusedSelfSignedCertificate_namesTheSwitch_forTheLocalAddressOnly() = withForm(refused) { form ->
        form.setTrustSelfSigned(false)
        form.testLocal()
        form.testRemote()
        advanceUntilIdle()
        assertEquals(
            "This device does not trust the server's certificate, or it was issued for another address. " +
                "If the certificate is self-signed, switch on \"Trust self-signed certificate\" and test again.",
            form.state.value.localTestMsg?.invoke(),
        )
        assertEquals(
            "This device does not trust the server's certificate, or it was issued for another address. " +
                "A self-signed certificate works only for the local address.",
            form.state.value.remoteTestMsg?.invoke(),
        )
    }

    @Test fun changingRemoteTwice_discardsOldReply_butKeepsLocalCheck() = withForm { form ->
        form.testRemote()
        form.testLocal()
        runCurrent()
        assertEquals(2, started)
        form.setRemoteHost("second.example")
        form.setRemoteHost("first.example")
        advanceUntilIdle()
        assertEquals(TestState.Idle, form.state.value.remoteTest)
        assertNull(form.state.value.remoteTestMsg)
        assertEquals("AA:BB", form.state.value.certDialogSha256)
        form.setLocalHost("second.example")
        form.confirmLocalCert()
        assertNull(form.state.value.pendingLocalCertSha256)
    }

    @Test fun changingKey_discardsBothChecksAndCertificatePrompt() = withForm { form ->
        form.testLocal()
        form.testRemote()
        runCurrent()
        assertEquals(2, started)
        form.setApiKey("replacement")
        advanceUntilIdle()
        assertNull(form.state.value.certDialogSha256)
        assertEquals(TestState.Idle, form.state.value.localTest)
        assertEquals(TestState.Idle, form.state.value.remoteTest)
    }

    @Test fun reopeningForm_dropsChecksFromPreviousSession() = withForm { form ->
        form.testLocal()
        form.testRemote()
        runCurrent()
        assertEquals(2, started)
        form.open(SheetTarget(null))
        advanceUntilIdle()
        assertEquals(AddEditUiState(), form.state.value)
    }
}
