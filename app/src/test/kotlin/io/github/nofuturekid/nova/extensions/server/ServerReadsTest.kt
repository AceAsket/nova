package io.github.nofuturekid.nova.extensions.server

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sun.net.httpserver.HttpServer
import io.github.nofuturekid.nova.data.alerts.AlertNotifier
import io.github.nofuturekid.nova.data.alerts.AlertScheduler
import io.github.nofuturekid.nova.data.alerts.SettingsAlertStateStore
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.api.ApolloClientFactory
import io.github.nofuturekid.nova.data.demo.DemoFixtures
import io.github.nofuturekid.nova.data.demo.DemoUnraid
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.data.repository.ErrorReason
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.data.repository.UnraidGateway
import io.github.nofuturekid.nova.data.repository.UnraidRepository
import io.github.nofuturekid.nova.data.local.FakeAndroidKeyStore
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class ServerReadsTest {
    @get:Rule val stallWatch = StallWatch()

    private val id = "extensions-test"
    private val scope = CoroutineScope(Dispatchers.Default)
    private lateinit var http: HttpServer
    private lateinit var servers: ServerRepository
    private lateinit var gateway: UnraidGateway
    private val requests = CopyOnWriteArrayList<String>()
    @Volatile private var reply = "{}"

    @Before fun setUp() = runBlocking {
        FakeAndroidKeyStore.install()
        http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/graphql") { exchange ->
            requests += exchange.requestBody.readBytes().decodeToString()
            val body = reply.encodeToByteArray()
            exchange.responseHeaders.add("Content-Type", "application/graphql-response+json; charset=utf-8")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        http.start()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(context)
        val keys = ApiKeyStore(context)
        val scheduler = AlertScheduler(context, store, SettingsAlertStateStore(store), AlertNotifier(context))
        servers = ServerRepository(store, keys, scheduler)
        val local = "http://127.0.0.1:" + http.address.port
        keys.put(id, "fake-key")
        store.setServers(listOf(Server(id, "Rack", "rack.example", local, ""), DemoFixtures.server))
        store.setActiveServer(id)
        gateway = UnraidGateway(servers, UnraidRepository(servers, ApolloClientFactory()), DemoUnraid(servers, scope))
    }

    @After fun tearDown() {
        scope.cancel()
        http.stop(0)
        FakeAndroidKeyStore.uninstall()
    }

    private fun <T> read(stream: Flow<DomainState<T>>) = runBlocking { withTimeout(10_000) { stream.first() } }

    @Test fun upsAndLogUseSeparateBoundedReads() {
        val ups = gateway.upsStream(id)
        val logs = gateway.syslogOnce(id)
        assertTrue(requests.isEmpty())
        reply = """{"data":{"upsDevices":[{"name":"Rack UPS","status":"ONLINE","battery":{"chargeLevel":97,"estimatedRuntime":181},"power":{"loadPercentage":32}}]}}"""
        val reading = read(ups) as DomainState.Content
        assertEquals(id, reading.serverId)
        assertEquals(UpsReading("Rack UPS", "ONLINE", 97, 32, 181), reading.value.single())
        assertEquals(1, requests.size)
        reply = """{"data":{"logFile":{"content":"first line\nsecond line\n"}}}"""
        val tail = read(logs) as DomainState.Content
        assertEquals("second line", tail.value.first().text)
        assertEquals(2, requests.size)
        assertTrue(requests.last().contains("syslog"))
        assertTrue(requests.last().contains(LOG_LIMIT.toString()))
    }

    @Test fun lostUpsContactDoesNotSurfaceApiDefaults() {
        reply = """{"data":{"upsDevices":[{"name":"Rack UPS","status":"COMMLOST","battery":{"chargeLevel":100,"estimatedRuntime":3600},"power":{"loadPercentage":25}}]}}"""
        val result = read(gateway.upsStream(id)) as DomainState.Content
        assertEquals(UpsReading("Rack UPS", "COMMLOST", null, null, null), result.value.single())
    }

    @Test fun olderApiMissingUpsMessageIsEmptyButOtherFailuresStayErrors() {
        val missing = "Failed to get UPS data: No UPS data returned from apcaccess"
        reply = """{"errors":[{"message":"$missing"}]}"""
        val noUps = read(gateway.upsStream(id)) as DomainState.Content
        assertTrue(noUps.value.isEmpty())
        assertEquals(id, noUps.serverId)
        reply = """{"errors":[{"message":"$missing","extensions":{"code":"FORBIDDEN"}}]}"""
        val denied = read(gateway.upsStream(id)) as DomainState.Error
        assertEquals(ErrorReason.Forbidden, denied.reason)
        reply = """{"errors":[{"message":"Failed to get UPS data"}]}"""
        assertTrue(read(gateway.upsStream(id)) is DomainState.Error)
        reply = """{"errors":[{"message":"Failed to get UPS data: timeout"}]}"""
        assertTrue(read(gateway.upsStream(id)) is DomainState.Error)
        reply = """{"errors":[{"message":"$missing"},{"message":"Another failure"}]}"""
        assertTrue(read(gateway.upsStream(id)) is DomainState.Error)
    }

    @Test fun staleProfilesAndDemoDoNotReadTheRealServer() {
        assertEquals(DomainState.NoServer, read(gateway.upsStream("another")))
        assertEquals(DomainState.NoServer, read(gateway.syslogOnce("another")))
        runBlocking { servers.setActive(DemoFixtures.SERVER_ID) }
        assertEquals(DomainState.NoServer, read(gateway.syslogOnce(id)))
        val demoUps = read(gateway.upsStream(DemoFixtures.SERVER_ID)) as DomainState.Content
        val demoLog = read(gateway.syslogOnce(DemoFixtures.SERVER_ID)) as DomainState.Content
        assertEquals(DemoFixtures.SERVER_ID, demoUps.serverId)
        assertEquals(98, demoUps.value.first().charge)
        assertEquals(UpsReading("APC Smart-UPS 750", "COMMLOST", null, null, null), demoUps.value.last())
        assertTrue(demoLog.value.matching("", true).isNotEmpty())
        assertTrue(requests.isEmpty())
    }

    @Test fun forbiddenIsAnErrorRatherThanAnEmptyLog() {
        reply = """{"errors":[{"message":"Forbidden","extensions":{"code":"FORBIDDEN"}}]}"""
        val error = read(gateway.syslogOnce(id)) as DomainState.Error
        assertEquals(ErrorReason.Forbidden, error.reason)
    }
}
