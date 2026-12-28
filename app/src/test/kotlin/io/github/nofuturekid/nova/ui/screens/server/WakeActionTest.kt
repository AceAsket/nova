package io.github.nofuturekid.nova.ui.screens.server

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.connection.WakeResult
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h720dp-xxhdpi")
class WakeActionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun savingOpeningAndClearingNeverSendAPacket() {
        val saved = mutableStateOf<String?>(null)
        val sent = mutableListOf<String>()
        compose.setContent {
            UnraidTheme {
                WakeAction(
                    serverName = "Tower",
                    address = saved.value,
                    onSave = { saved.value = it; true },
                    onSend = { sent.add(it); WakeResult.Sent },
                )
            }
        }
        val open = compose.onNodeWithContentDescription("Wake-on-LAN for Tower")
        val input = compose.onNodeWithContentDescription("MAC address")
        val save = compose.onNodeWithText("Save")
        val send = compose.onNodeWithText("Send packet")
        open.performClick()
        input.performTextReplacement("FF:FF:FF:FF:FF:FF")
        save.assertIsNotEnabled()
        send.assertIsNotEnabled()
        input.performTextReplacement("0211223344aa")
        save.performScrollTo().performClick()
        send.assertIsEnabled()
        compose.onNodeWithText("Close").performClick()
        open.performClick()
        compose.runOnIdle {
            assertEquals("02:11:22:33:44:AA", saved.value)
            assertEquals(0, sent.size)
        }
        send.performClick()
        compose.onNodeWithText("Packet sent.", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear MAC address field").performScrollTo().performClick()
        send.assertIsNotEnabled()
        compose.onNodeWithText("Remove MAC address").performScrollTo().performClick()
        compose.runOnIdle {
            assertNull(saved.value)
            assertEquals(listOf("02:11:22:33:44:AA"), sent)
        }
    }
}
