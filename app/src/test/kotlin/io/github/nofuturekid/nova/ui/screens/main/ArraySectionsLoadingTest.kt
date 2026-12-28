package io.github.nofuturekid.nova.ui.screens.main

import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.viewModelScope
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
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.model.UpdateState
import io.github.nofuturekid.nova.data.repository.CapabilityRepository
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.data.repository.SettingsRepository
import io.github.nofuturekid.nova.data.repository.UnraidGateway
import io.github.nofuturekid.nova.data.repository.UnraidRepository
import io.github.nofuturekid.nova.data.update.UpdateTracker
import io.github.nofuturekid.nova.graphql.GetArrayQuery
import io.github.nofuturekid.nova.graphql.GetParityHistoryQuery
import io.github.nofuturekid.nova.graphql.GetSharesQuery
import io.github.nofuturekid.nova.graphql.type.ArrayState
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * WHY (#324): the shares and the parity history are asked for only while somebody looks at them,
 * never for the wrong server (#376, #380), and the demo answers them itself. Tested on the real
 * screen and view model, because the gate, the server check and the demo routing meet there.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w432dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ArraySectionsLoadingTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val compose = createComposeRule()

    private val first = Server("sections-a", "Server A", "a.example", "https://a.example", "")
    private val silent = Server("sections-b", "Server B", "b.example", "https://b.example", "")
    private val requests = CopyOnWriteArrayList<String>()
    private val scope = CoroutineScope(Dispatchers.Default)
    private lateinit var store: SettingsStore
    private lateinit var vm: MainViewModel

    @Before fun setUp() {
        FakeAndroidKeyStore.install()
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        store = SettingsStore(ctx)
        val keys = ApiKeyStore(ctx)
        val scheduler = AlertScheduler(ctx, store, SettingsAlertStateStore(store), AlertNotifier(ctx))
        val servers = ServerRepository(store, keys, scheduler)
        runBlocking {
            keys.put(first.id, "answering-key")
            keys.put(silent.id, "silent-key")
            // The stored servers outlive a test class inside one JVM: replace them all.
            store.setServers(listOf(first, silent, DemoFixtures.server))
            store.setActiveServer(first.id)
        }
        vm = MainViewModel(
            servers, UnraidGateway(servers, UnraidRepository(servers, FakeServers()), DemoUnraid(servers, scope)),
            SettingsRepository(store), UpdateTracker(scope, { UpdateState.UpToDate }, flowOf(false), {}, false),
            CapabilityRepository(scope, flowOf(null), { null }, { error("unexpected probe") }), scheduler, PendingNavigation(),
        )
    }

    @After fun tearDown() {
        vm.viewModelScope.cancel()
        scope.cancel()
        FakeAndroidKeyStore.uninstall()
    }

    private fun openArrayTab(server: Server) {
        runBlocking { store.setActiveServer(server.id) }
        vm.setSelectedTab(MainTab.Array)
        compose.setContent { UnraidTheme { MainScreen({}, {}, {}, vm) } }
        waitForText("Parity history")
    }

    private fun shows(text: String) =
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitForText(text: String) = compose.waitUntil(10_000) { shows(text) }

    private fun tap(header: String) {
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(header))
        compose.onNodeWithText(header).performClick()
    }

    private fun pass(time: Duration) {
        shadowOf(Looper.getMainLooper()).idleFor(time)
        compose.waitForIdle()
    }

    private fun count(operation: String) = requests.count { it == operation }

    @Test fun aSectionLoadsOnlyWhileItIsOpenOnTheTab_andPullToRefreshReachesIt() {
        openArrayTab(first)
        pass(Duration.ofMinutes(3))
        assertEquals("closed sections were loaded", 0, count("GetShares") + count("GetParityHistory"))

        tap("Shares")
        waitForText("share-of-a")
        assertEquals("one open section must not load the other", 0, count("GetParityHistory"))

        val opened = count("GetShares")
        pass(Duration.ofSeconds(50))
        assertEquals("polled faster than once a minute", opened, count("GetShares"))
        vm.viewModelScope.launch { vm.refresh() }
        compose.waitUntil(10_000) { compose.waitForIdle(); count("GetShares") == opened + 1 }

        vm.setSelectedTab(MainTab.Docker)
        compose.waitForIdle()
        val left = count("GetShares")
        pass(Duration.ofMinutes(3))
        assertEquals("polled on another tab", left, count("GetShares"))
    }

    @Test fun afterASwitch_thePreviousServersListsAreGone() {
        openArrayTab(first)
        tap("Shares")
        waitForText("share-of-a")
        tap("Parity history")
        waitForText("Completed")

        runBlocking { store.setActiveServer(silent.id) }
        compose.waitUntil(10_000) { compose.waitForIdle(); vm.ui.value.activeServer?.id == silent.id }
        pass(Duration.ofMillis(200))
        assertFalse("the share of server A is still shown", shows("share-of-a"))
        assertEquals(DomainState.Loading, vm.sharesState.value)
        assertEquals(DomainState.Loading, vm.parityHistoryState.value)
    }

    @Test fun theDemoShowsItsOwnLists_withoutARequest() {
        openArrayTab(DemoFixtures.server)
        tap("Shares")
        waitForText("appdata")
        tap("Parity history")
        compose.waitUntil(10_000) { vm.parityHistoryState.value is DomainState.Content }
        assertTrue("requests: $requests", requests.none { it == "GetShares" || it == "GetParityHistory" })
    }

    /** "answering-key" gets fixed answers for the Array tab; any other key never gets one. */
    private inner class FakeServers : ApolloClientFactory() {
        private fun transport(answers: Boolean) = object : NetworkTransport {
            override fun <D : Operation.Data> execute(request: ApolloRequest<D>): Flow<ApolloResponse<D>> = flow {
                requests += request.operation.name()
                if (!answers) awaitCancellation()
                val data: Operation.Data? = when (request.operation) {
                    is GetArrayQuery -> GetArrayQuery.Data(
                        GetArrayQuery.Array(
                            state = ArrayState.STARTED,
                            capacity = GetArrayQuery.Capacity(GetArrayQuery.Kilobytes(total = "0", used = "0", free = "0")),
                            parities = emptyList(), disks = emptyList(), caches = emptyList(), parityCheckStatus = null,
                        ),
                    )
                    is GetSharesQuery -> GetSharesQuery.Data(listOf(GetSharesQuery.Share("share-of-a", null, 1_000_000_000, 1_000_000_000)))
                    is GetParityHistoryQuery -> GetParityHistoryQuery.Data(
                        listOf(
                            GetParityHistoryQuery.ParityHistory(
                                "2026-11-01T03:30:00.000Z", 12_600, "150400000",
                                io.github.nofuturekid.nova.graphql.type.ParityCheckStatus.COMPLETED, 0,
                            ),
                        ),
                    )
                    else -> null
                }
                val response = ApolloResponse.Builder(request.operation, request.requestUuid)
                @Suppress("UNCHECKED_CAST")
                emit(
                    if (data != null) response.data(data as D).build()
                    else response.exception(ApolloNetworkException("not part of this test")).build(),
                )
            }
            override fun dispose() = Unit
        }

        private fun client(apiKey: String) = transport(apiKey == "answering-key").let {
            ApolloClient.Builder().networkTransport(it).subscriptionNetworkTransport(it).build()
        }
        override fun build(baseUrl: String, apiKey: String, trust: TlsTrust) = client(apiKey)
        override fun buildWs(baseUrl: String, apiKey: String, trust: TlsTrust) = client(apiKey)
    }
}
