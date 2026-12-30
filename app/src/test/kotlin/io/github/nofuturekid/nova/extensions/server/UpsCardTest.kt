package io.github.nofuturekid.nova.extensions.server

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.extensions.ExtensionActions
import io.github.nofuturekid.nova.extensions.ExtensionData
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h640dp-xhdpi")
class UpsCardTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val rule = createComposeRule()

    @Test fun pollingSurvivesRecyclingButFollowsProfileAndVisibility() {
        val started = mutableListOf<String>()
        val stopped = mutableListOf<String>()
        val ups = UpsExtension { server ->
            flow {
                started += server
                try {
                    val reading = UpsReading.from(server, "ONBATT LOWBATT", 12, 25, 45)
                    emit(DomainState.Content(listOf(reading), serverId = server))
                    awaitCancellation()
                } finally {
                    stopped += server
                }
            }
        }
        var active by mutableStateOf(true)
        var visible by mutableStateOf(false)
        var profile by mutableStateOf("A")
        rule.setContent {
            UnraidTheme {
                val data = ExtensionData(serverId = profile, isDemo = false)
                if (active) {
                    ups.Observe(data)
                    if (visible) ups.Card(data, ExtensionActions())
                }
            }
        }
        rule.runOnIdle {
            assertEquals(emptyList<String>(), started)
            visible = true
        }
        rule.onNodeWithText("A · On battery · Low battery").assertIsDisplayed()
        rule.onNodeWithText("25% (possible default)", substring = true).assertIsDisplayed()
        rule.runOnIdle { visible = false }
        rule.runOnIdle {
            assertEquals(emptyList<String>(), stopped)
            visible = true
        }
        rule.onNodeWithText("A · On battery · Low battery").assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(listOf("A"), started)
            profile = "B"
        }
        rule.onNodeWithText("B · On battery · Low battery").assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(listOf("A", "B"), started)
            assertEquals(listOf("A"), stopped)
            active = false
        }
        rule.runOnIdle { assertEquals(started, stopped) }
    }
}
