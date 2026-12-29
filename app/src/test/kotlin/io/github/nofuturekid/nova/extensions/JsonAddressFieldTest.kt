package io.github.nofuturekid.nova.extensions

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h720dp-night-320dpi")
class JsonAddressFieldTest {
    @get:Rule val rule = createComposeRule()

    @Test fun savingRestoringAndForgettingNeverFetchData() {
        var visible by mutableStateOf(true)
        var saved by mutableStateOf("")
        var requests = 0
        val url = "https://sensor.example.org/readings"
        rule.setContent {
            UnraidTheme {
                Column {
                    if (visible) JsonAddressField(
                        saved = saved,
                        save = { saved = it.orEmpty() },
                        fetch = { requests++; "{}" },
                        onEdit = {},
                        onResult = {},
                    )
                }
            }
        }
        fun field() = rule.onNodeWithContentDescription("JSON data URL")
        field().performTextReplacement("$url?token=value")
        rule.onNodeWithText("Save address").assertIsNotEnabled()
        field().performTextReplacement(url)
        rule.onNodeWithText("Save address").performClick()
        rule.runOnIdle {
            assertEquals(url, saved)
            visible = false
        }
        rule.onNodeWithText(url).assertDoesNotExist()
        rule.runOnIdle { visible = true }
        rule.onNodeWithText(url).assertIsDisplayed()
        rule.runOnIdle { assertEquals(0, requests) }
        val received = rule.onNodeWithText("Received ", substring = true)
        received.assertDoesNotExist()
        rule.onNodeWithText("Get data").performClick()
        rule.waitUntil(5_000) { requests == 1 }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Get data").fetchSemanticsNodes().isNotEmpty() }
        received.assertIsDisplayed()
        field().performTextClearance()
        received.assertDoesNotExist()
        rule.onNodeWithText("Forget address").performClick()
        rule.runOnIdle {
            assertEquals("", saved)
            assertEquals(1, requests)
        }
    }
}
