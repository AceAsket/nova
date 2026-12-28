package io.github.nofuturekid.nova.extensions.local

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.demo.DemoFixtures
import io.github.nofuturekid.nova.data.model.LiveMetrics
import io.github.nofuturekid.nova.extensions.ExtensionActions
import io.github.nofuturekid.nova.extensions.ExtensionData
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h720dp-night-320dpi")
class LocalCardsTest {
    @get:Rule val rule = createComposeRule()

    private val data = ExtensionData(
        serverId = DemoFixtures.SERVER_ID, isDemo = true, containers = DemoFixtures.containers,
        stats = DemoFixtures.stats, array = DemoFixtures.array, thresholds = DemoFixtures.thresholds,
    )

    @Test fun tappingAStarredRowOpensTheContainerInsteadOfTheDockerTab() {
        var opened: String? = null
        val actions = ExtensionActions(openDocker = { error("Opened Docker") }, openContainer = { opened = it.id })
        rule.setContent {
            UnraidTheme { FavoritesExtension().Card(data.copy(favorites = setOf("plex")), actions) }
        }
        rule.onNodeWithText("plex").assertIsDisplayed().performClick()
        rule.onNodeWithText("sonarr").assertDoesNotExist()
        rule.runOnIdle { assertEquals("plex", opened) }
    }

    @Test fun diskOverviewHidesTheSleepingTemperatureAndNavigatesToTheArray() {
        var opened = false
        rule.setContent {
            UnraidTheme { DiskMonitorExtension().Card(data, ExtensionActions(openArray = { opened = true })) }
        }
        rule.onNodeWithText("Standby · 1").assertIsDisplayed()
        rule.onNodeWithText("0 °C").assertDoesNotExist()
        rule.onNodeWithText("41 °C").assertIsDisplayed().performClick()
        rule.runOnIdle { assertTrue(opened) }
    }

    @Test fun historySamplesBeforeTheCardIsComposedAndNeverCarriesValuesToANewServer() {
        val history = HistoryExtension()
        var current by mutableStateOf(data.copy(metrics = LiveMetrics(25.0, 16.0, 8.0, 1.0)))
        var show by mutableStateOf(false)
        rule.setContent {
            UnraidTheme {
                history.Observe(current)
                if (show) history.Card(current, ExtensionActions())
            }
        }
        rule.runOnIdle {
            current = data
            show = true
        }
        rule.onNodeWithText("CPU 25.0%").assertIsDisplayed()
        rule.onNodeWithText("5 min").performClick()
        rule.onNodeWithText("Memory 50.0%").assertIsDisplayed()
        rule.runOnIdle { current = data.copy(serverId = "other") }
        rule.onNodeWithText("CPU 25.0%").assertDoesNotExist()
        rule.onNodeWithText("live unavailable").assertIsDisplayed()
    }

    @Test fun viewOnlyProjectsStillOpenContainerDetails() {
        var opened: String? = null
        rule.setContent {
            UnraidTheme {
                ProjectsPanel(data, ExtensionActions(openContainer = { opened = it.name })) { _, _ ->
                    error("Read-only profile")
                }
            }
        }
        rule.onNodeWithText("media").performClick()
        rule.onNodeWithText("Stop (3)").assertDoesNotExist()
        rule.onNodeWithText("Start (1)").assertDoesNotExist()
        rule.onNodeWithText("plex").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals("plex", opened) }
    }

    @Test fun onlyConfirmedTargetsAreSentAndSwitchingServerDismissesAConfirmation() {
        var current by mutableStateOf(data.copy(canControlDocker = true))
        val dispatched = mutableListOf<String>()
        rule.setContent {
            UnraidTheme {
                ProjectsPanel(current, ExtensionActions()) { _, target -> dispatched += target.name }
            }
        }
        rule.onNodeWithText("media").performClick()
        rule.onNodeWithText("Stop (3)").performClick()
        rule.onNodeWithText("Cancel").performClick()
        rule.runOnIdle { assertTrue(dispatched.isEmpty()) }
        rule.onNodeWithText("Start (1)").performClick()
        rule.onNodeWithText("Start").performClick()
        rule.runOnIdle { assertEquals(listOf("jellyfin"), dispatched) }
        rule.onNodeWithText("Stop (3)").performClick()
        rule.runOnIdle { current = current.copy(serverId = "other") }
        rule.onNodeWithText("Stop").assertDoesNotExist()
        rule.runOnIdle { assertEquals(listOf("jellyfin"), dispatched) }
    }
}
