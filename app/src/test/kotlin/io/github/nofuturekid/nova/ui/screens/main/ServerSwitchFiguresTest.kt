package io.github.nofuturekid.nova.ui.screens.main

import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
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
import io.github.nofuturekid.nova.data.api.TlsTrust
import io.github.nofuturekid.nova.data.demo.DemoFixtures
import io.github.nofuturekid.nova.data.demo.DemoUnraid
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.local.FakeAndroidKeyStore
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.LiveMetrics
import io.github.nofuturekid.nova.data.model.NetworkThroughput
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.model.UpdateState
import io.github.nofuturekid.nova.data.repository.CapabilityRepository
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.data.repository.SettingsRepository
import io.github.nofuturekid.nova.data.repository.UnraidGateway
import io.github.nofuturekid.nova.data.repository.UnraidRepository
import io.github.nofuturekid.nova.data.update.UpdateTracker
import io.github.nofuturekid.nova.graphql.DockerContainerStatsSubscription
import io.github.nofuturekid.nova.graphql.GetDisplayQuery
import io.github.nofuturekid.nova.graphql.GetNetworkThroughputQuery
import io.github.nofuturekid.nova.graphql.SystemMetricsCpuSubscription
import io.github.nofuturekid.nova.graphql.SystemMetricsMemorySubscription
import io.github.nofuturekid.nova.graphql.SystemMetricsNetworkSubscription
import io.github.nofuturekid.nova.graphql.SystemMetricsTemperatureSubscription
import io.github.nofuturekid.nova.ui.screens.overview.OverviewTab
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * WHY (#380): after adding a server that could not load, the Overview said "Offline" and still showed
 * the previous server's CPU, memory, network and temperature. Someone reading them would judge the
 * wrong machine.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w432dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ServerSwitchFiguresTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val compose = createComposeRule()

    // Both keys are needed: a server entry without one never gets as far as a request.
    @Before fun keyStore() = FakeAndroidKeyStore.install()
    @After fun noKeyStore() = FakeAndroidKeyStore.uninstall()

    private val live = Server("live", "Server A", "live.example", "https://live.example", "")
    private val silent = Server("silent", "Server B", "silent.example", "https://silent.example", "")

    @Test fun fromALiveServerToOneThatNeverAnswers() = switchLeavesNothingBehind(live, silent)

    @Test fun fromALiveServerToASecondEntryWithTheSameAddress() =
        switchLeavesNothingBehind(live, silent.copy(localUrl = live.localUrl))

    @Test fun fromTheDemoToAServerThatNeverAnswers() = switchLeavesNothingBehind(DemoFixtures.server, silent)

    @Test fun fromALiveServerToTheDemo() = switchLeavesNothingBehind(live, DemoFixtures.server)

    /**
     * [first] on screen, then [next]: once from the server list, where the visit outlasts the 5 s for
     * which `stateIn` keeps the streams alive, and once without leaving the screen (an alert was tapped).
     */
    private fun switchLeavesNothingBehind(first: Server, next: Server) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(ctx)
        val scheduler = AlertScheduler(ctx, store, SettingsAlertStateStore(store), AlertNotifier(ctx))
        val keys = ApiKeyStore(ctx)
        val servers = ServerRepository(store, keys, scheduler)
        runBlocking {
            // The key says which fake server answers; two entries may share one address.
            keys.put(live.id, "live-key")
            keys.put(silent.id, "silent-key")
            store.setServers(listOf(first, next))
            store.setActiveServer(first.id)
        }
        val scope = CoroutineScope(Dispatchers.Default)
        val vm = MainViewModel(
            servers, UnraidGateway(servers, UnraidRepository(servers, FakeServers), DemoUnraid(servers, scope)),
            SettingsRepository(store), UpdateTracker(scope, { UpdateState.UpToDate }, flowOf(false), {}, false),
            CapabilityRepository(scope, flowOf(null), { null }, { error("unexpected probe") }), scheduler, PendingNavigation(),
        )
        val figures = mapOf(
            "metrics" to vm.metricsState, "network" to vm.networkThroughputState,
            "temperature" to vm.temperatureState, "container stats" to vm.dockerStatsState,
            "thresholds" to vm.displayState,
        )
        fun owners() = figures.mapValues { (_, state) -> (state.value as? DomainState.Content)?.serverId }
        var onOverview by mutableStateOf(true)
        fun activate(server: Server) {
            runBlocking { store.setActiveServer(server.id) }
            compose.waitUntil(10_000) { compose.waitForIdle(); vm.ui.value.activeServer?.id == server.id }
        }
        fun assertNothingOfFirst(how: String) {
            // Longer than a frame, shorter than the 6 s after which the live streams fall back to the poll.
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
            compose.waitForIdle()
            owners().forEach { (what, owner) -> assertNotEquals("$what $how", first.id, owner) }
            if (!next.isDemo) assertFalse("memory figure on screen $how", shows("cached"))
        }
        try {
            compose.setContent { UnraidTheme { if (onOverview) MainScreen({}, {}, {}, vm) } }
            fun waitForFirst() {
                try {
                    compose.waitUntil(10_000) { shows("cached") && owners().values.all { it == first.id } }
                } catch (e: ComposeTimeoutException) {
                    throw AssertionError("not all figures of the first server arrived: ${owners()}", e)
                }
            }
            waitForFirst()
            activate(next)
            assertNothingOfFirst("after a switch on the Overview")

            activate(first)
            waitForFirst()
            onOverview = false
            compose.waitForIdle()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6))
            runBlocking { store.setActiveServer(next.id) }
            onOverview = true
            compose.waitUntil(10_000) { compose.waitForIdle(); vm.ui.value.activeServer?.id == next.id }
            assertNothingOfFirst("after coming back from the server list")
        } finally {
            vm.viewModelScope.cancel()
            scope.cancel()
        }
    }

    private fun shows(text: String) =
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    /** "live-key" is answered with fixed figures over HTTP and WebSocket; any other key never gets an answer. */
    private object FakeServers : ApolloClientFactory() {
        private val answers = object : NetworkTransport {
            override fun <D : Operation.Data> execute(request: ApolloRequest<D>): Flow<ApolloResponse<D>> = flow {
                val data: Operation.Data? = when (request.operation) {
                    is SystemMetricsCpuSubscription ->
                        SystemMetricsCpuSubscription.Data(SystemMetricsCpuSubscription.SystemMetricsCpu(42.0))
                    is SystemMetricsMemorySubscription -> SystemMetricsMemorySubscription.Data(
                        SystemMetricsMemorySubscription.SystemMetricsMemory(64L shl 30, 32L shl 30, 7L shl 30),
                    )
                    is SystemMetricsTemperatureSubscription -> SystemMetricsTemperatureSubscription.Data(null)
                    is GetNetworkThroughputQuery -> GetNetworkThroughputQuery.Data(GetNetworkThroughputQuery.Metrics(emptyList()))
                    is SystemMetricsNetworkSubscription -> SystemMetricsNetworkSubscription.Data(
                        listOf(SystemMetricsNetworkSubscription.SystemMetricsNetwork("eth0", 1_000.0, 1_000.0)),
                    )
                    is DockerContainerStatsSubscription -> DockerContainerStatsSubscription.Data(
                        DockerContainerStatsSubscription.DockerContainerStats("c1", 1.0, "1MiB / 1GiB", 1.0, "", ""),
                    )
                    is GetDisplayQuery -> GetDisplayQuery.Data(GetDisplayQuery.Display(45, 55, 70, 85))
                    else -> null
                }
                @Suppress("UNCHECKED_CAST")
                emit(
                    if (data != null) ApolloResponse.Builder(request.operation, request.requestUuid).data(data as D).build()
                    else ApolloResponse.Builder(request.operation, request.requestUuid)
                        .exception(ApolloNetworkException("not part of this test")).build(),
                )
                if (request.operation is Subscription<*>) awaitCancellation()
            }
            override fun dispose() = Unit
        }
        private val silence = object : NetworkTransport {
            override fun <D : Operation.Data> execute(request: ApolloRequest<D>): Flow<ApolloResponse<D>> =
                flow { awaitCancellation() }
            override fun dispose() = Unit
        }

        private fun client(apiKey: String) = (if (apiKey == "live-key") answers else silence).let {
            ApolloClient.Builder().networkTransport(it).subscriptionNetworkTransport(it).build()
        }
        override fun build(baseUrl: String, apiKey: String, trust: TlsTrust) = client(apiKey)
        override fun buildWs(baseUrl: String, apiKey: String, trust: TlsTrust) = client(apiKey)
    }

    /**
     * The next server's first figures can arrive in the same frame as the switch (the demo answers at
     * once), so the graphs never see the gap in between. They must still start afresh: after the switch
     * the Overview looks exactly as if B had been opened first.
     */
    @Test fun theGraphsDoNotContinueThePreviousServersPoints() {
        fun metrics(cpu: Double) = DomainState.Content(LiveMetrics(cpu, 64.0, cpu / 2, 1.0))
        fun network(rate: Double) = NetworkThroughput(rate, rate)
        var server by mutableStateOf(DemoFixtures.server.copy(id = "first", isDemo = false))
        var visit by mutableStateOf(0)
        var busy by mutableStateOf(true)
        compose.setContent {
            UnraidTheme {
                key(visit) {
                    OverviewTab(
                        infoState = DomainState.Loading, metricsState = metrics(if (busy) 90.0 else 10.0),
                        arrayState = DomainState.Loading, dockerState = DomainState.Loading, vmsState = DomainState.Loading,
                        server = server, onAddServer = {},
                        networkThroughput = network(if (busy) 9_000_000.0 else 1_000.0),
                    )
                }
            }
        }
        val first = picture()
        compose.runOnIdle { server = server.copy(id = "second"); busy = false }
        val switched = picture()
        compose.runOnIdle { visit++ }
        val opened = picture()

        assertFalse("the two servers must look different, or this test proves nothing", first.sameAs(switched))
        assertTrue("the graph still carries the first server's points", switched.sameAs(opened))
    }

    private fun picture(): Bitmap {
        compose.waitForIdle()
        return compose.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
    }
}
