package io.github.nofuturekid.nova.ui.screens.main

import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.demo.DemoFixtures
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w432dp-h768dp")
class ConnectionPillTest {
    @get:Rule val rule = createComposeRule()
    private val tower = Server("id", "Tower", "tower", "https://tower", "https://tower.example")

    private fun show(server: Server, preferred: ConnectionMode) {
        rule.setContent {
            UnraidTheme {
                TopBar(
                    server = server, connection = preferred, state = DomainState.Content(Unit),
                    onOpenServerList = {}, onMenu = {}, onToggleConnection = {},
                    notificationBadge = 0, onOpenNotifications = {},
                )
            }
        }
    }

    @Test fun localOnlyShowsLocalWithoutASwitch() {
        show(tower.copy(remoteUrl = ""), ConnectionMode.Remote)
        rule.onNodeWithText("Local").assertHasNoClickAction()
    }

    @Test fun remoteOnlyShowsRemoteWithoutASwitch() {
        show(tower.copy(localUrl = ""), ConnectionMode.Local)
        rule.onNodeWithText("Remote").assertHasNoClickAction()
    }

    @Test fun twoAddressesKeepTheSwitch() {
        show(tower, ConnectionMode.Remote)
        rule.onNodeWithText("Remote").assertHasClickAction()
    }

    // WHY (#396): the top bar showed the local address while NOVA talked to the remote one.
    @Test fun theAddressUnderTheNameIsTheOneInUse() {
        show(tower, ConnectionMode.Remote)
        rule.onNodeWithText("tower.example").assertExists()
        rule.onNodeWithText("tower").assertDoesNotExist()
    }

    @Test fun demoKeepsItsOwnMarker() {
        show(DemoFixtures.server, ConnectionMode.Remote)
        rule.onNodeWithText("Demo").assertHasNoClickAction()
    }
}
