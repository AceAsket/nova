package io.github.nofuturekid.nova.ui.screens.main

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.alerts.AlertNotifier
import io.github.nofuturekid.nova.data.alerts.AlertScheduler
import io.github.nofuturekid.nova.data.alerts.NavigationRequest
import io.github.nofuturekid.nova.data.alerts.PendingNavigation
import io.github.nofuturekid.nova.data.alerts.SettingsAlertStateStore
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.api.ApolloClientFactory
import io.github.nofuturekid.nova.data.demo.DemoFixtures
import io.github.nofuturekid.nova.data.demo.DemoUnraid
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.AttentionTarget
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.model.UpdateState
import io.github.nofuturekid.nova.data.repository.CapabilityRepository
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.data.repository.SettingsRepository
import io.github.nofuturekid.nova.data.repository.UnraidGateway
import io.github.nofuturekid.nova.data.repository.UnraidRepository
import io.github.nofuturekid.nova.data.update.UpdateTracker
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ServerSwitchConfirmationTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val compose = createComposeRule()

    @Test fun alertNavigationClearsThePreviousServersConfirmation() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(ctx)
        val scheduler = AlertScheduler(ctx, store, SettingsAlertStateStore(store), AlertNotifier(ctx))
        val servers = ServerRepository(store, ApiKeyStore(ctx), scheduler)
        val first = DemoFixtures.server.copy(name = "Server A")
        val second = Server("second", "Server B", "second.example", "https://second.example", "")
        runBlocking {
            store.setServers(listOf(first, second))
            store.setActiveServer(first.id)
        }

        // A serves demo data, B has no key. Neither server can make a network request.
        val scope = CoroutineScope(Dispatchers.Default)
        val nav = PendingNavigation()
        val vm = MainViewModel(
            servers, UnraidGateway(servers, UnraidRepository(servers, ApolloClientFactory()), DemoUnraid(servers, scope)),
            SettingsRepository(store), UpdateTracker(scope, { UpdateState.UpToDate }, flowOf(false), {}, false),
            CapabilityRepository(scope, flowOf(null), { null }, { error("unexpected probe") }), scheduler, nav,
        )
        try {
            vm.setSelectedTab(MainTab.Array)
            compose.setContent { UnraidTheme { MainScreen({}, {}, {}, vm) } }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("Stop").fetchSemanticsNodes().isNotEmpty() &&
                    vm.ui.value.activeServer?.id == first.id
            }
            compose.onNodeWithText("Stop").performClick()
            compose.onNodeWithText("Stop the array?").assertIsDisplayed()
            compose.onNodeWithText("Server A\n\n", substring = true).assertExists()

            nav.post(NavigationRequest(second.id, AttentionTarget.Array))
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                vm.ui.value.activeServer?.id == second.id && nav.request.value == null
            }
            compose.onNodeWithText("Stop the array?").assertDoesNotExist()
            compose.onNodeWithText("Stop array").assertDoesNotExist()
        } finally {
            vm.viewModelScope.cancel()
            scope.cancel()
        }
    }
}
