package io.github.nofuturekid.nova.ui.screens.main

import android.content.Context
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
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
class AlertTapOpensUnreadTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val compose = createComposeRule()

    /**
     * WHY (#383): the sheet can still be open on "Archived" when an alert is tapped. It then answered the
     * tap with "Nothing archived." instead of the alert. Also for the server that is already shown, where
     * nothing but the tap itself changes, and more than once.
     */
    @Test fun anAlertOpensUnreadHoweverTheSheetWasLeft() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(ctx)
        val scheduler = AlertScheduler(ctx, store, SettingsAlertStateStore(store), AlertNotifier(ctx))
        val servers = ServerRepository(store, ApiKeyStore(ctx), scheduler)
        val shown = DemoFixtures.server
        val other = Server("second", "Server B", "second.example", "https://second.example", "")
        runBlocking {
            store.setServers(listOf(shown, other))
            store.setActiveServer(shown.id)
        }

        // The demo answers from memory, the other server has no key: no network request.
        val scope = CoroutineScope(Dispatchers.Default)
        val nav = PendingNavigation()
        val vm = MainViewModel(
            servers, UnraidGateway(servers, UnraidRepository(servers, ApolloClientFactory()), DemoUnraid(servers, scope)),
            SettingsRepository(store), UpdateTracker(scope, { UpdateState.UpToDate }, flowOf(false), {}, false),
            CapabilityRepository(scope, flowOf(null), { null }, { error("unexpected probe") }), scheduler, nav,
        )
        fun tab(name: String) = compose.onNode(hasText(name, substring = true) and hasClickAction() and isSelectable())
        fun tapAlertOf(server: Server) {
            nav.post(NavigationRequest(server.id, AttentionTarget.Notifications))
            compose.waitUntil(10_000) {
                compose.waitForIdle()
                nav.request.value == null && vm.ui.value.activeServer?.id == server.id
            }
            compose.waitForIdle()
        }
        try {
            compose.setContent { UnraidTheme { MainScreen({}, {}, {}, vm) } }
            compose.waitUntil(10_000) { compose.waitForIdle(); vm.ui.value.activeServer?.id == shown.id }

            tapAlertOf(shown) // closed sheet
            tab("Unread").assertIsSelected()

            repeat(2) {
                tab("Archived").performClick()
                tab("Archived").assertIsSelected()
                tapAlertOf(shown) // same server, sheet open on Archived
                tab("Unread").assertIsSelected()
            }

            tab("Archived").performClick()
            tapAlertOf(other) // another server
            tab("Unread").assertIsSelected()
        } finally {
            vm.viewModelScope.cancel()
            scope.cancel()
        }
    }
}
