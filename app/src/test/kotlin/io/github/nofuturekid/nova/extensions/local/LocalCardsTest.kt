package io.github.nofuturekid.nova.extensions.local

import android.view.inspector.WindowInspector
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.view.allViews
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.demo.DemoFixtures
import io.github.nofuturekid.nova.data.model.Access
import io.github.nofuturekid.nova.data.model.LiveMetrics
import io.github.nofuturekid.nova.data.repository.ActionFailedException
import io.github.nofuturekid.nova.extensions.ExtensionActions
import io.github.nofuturekid.nova.extensions.ExtensionData
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        dockerAccess = Access.Denied,
        stats = DemoFixtures.stats, array = DemoFixtures.array, thresholds = DemoFixtures.thresholds,
    )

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
        var current by mutableStateOf(data)
        var show by mutableStateOf(false)
        rule.setContent {
            UnraidTheme {
                history.Observe(current)
                if (show) history.Card(current, ExtensionActions())
            }
        }
        rule.runOnIdle { current = data.copy(metrics = LiveMetrics(25.0, 16.0, 8.0, 1.0)) }
        rule.runOnIdle { show = true }
        rule.onNodeWithText("CPU 25.0%").assertIsDisplayed()
        rule.onNodeWithText("5 min").performClick()
        rule.onNodeWithText("Memory 50.0%").assertIsDisplayed()
        rule.runOnIdle { current = data.copy(serverId = "other") }
        rule.onNodeWithText("CPU 25.0%").assertDoesNotExist()
        rule.onNodeWithText("live unavailable").assertIsDisplayed()
    }

    @Test fun historyIgnoresCachedReadingsAtStartupAndOnResume() {
        val history = HistoryExtension()
        val owner = Owner()
        var current by mutableStateOf(data.copy(metrics = LiveMetrics(25.0, 16.0, 8.0, 1.0)))
        rule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                UnraidTheme {
                    history.Observe(current)
                    history.Card(current, ExtensionActions())
                }
            }
        }
        rule.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        rule.onNodeWithText("live unavailable").assertIsDisplayed()
        rule.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        rule.runOnIdle { current = data.copy(metrics = LiveMetrics(35.0, 16.0, 8.0, 1.0)) }
        rule.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        rule.onNodeWithText("CPU 35.0%").assertDoesNotExist()
        rule.runOnIdle { current = data.copy(metrics = LiveMetrics(45.0, 16.0, 8.0, 1.0)) }
        rule.onNodeWithText("CPU 45.0%").assertIsDisplayed()
    }

    @Test fun unknownAccessShowsControlsAndExplainsServerRefusals() {
        val compose = ComposeExtension { _, _ -> throw ActionFailedException("Permission denied") }
        rule.setContent {
            UnraidTheme { compose.Card(data.copy(dockerAccess = Access.Unknown), ExtensionActions()) }
        }
        rule.onNodeWithText("media").performClick()
        rule.onNodeWithText("Stop (3)").performClick()
        rule.onNodeWithText("Stop").performClick()
        rule.onNodeWithText("plex — Permission denied", substring = true).assertIsDisplayed()
    }

    @Test fun viewOnlyProjectsStillOpenContainerDetails() {
        var opened: String? = null
        val compose = ComposeExtension { _, _ -> error("Read-only profile") }
        rule.setContent {
            UnraidTheme {
                compose.Card(data, ExtensionActions(openContainer = { opened = it.name }))
            }
        }
        rule.onNodeWithText("media").performClick()
        rule.onNodeWithText("Stop (3)").assertDoesNotExist()
        rule.onNodeWithText("Start (1)").assertDoesNotExist()
        rule.onNodeWithText("plex").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals("plex", opened) }
    }

    @Test fun onlyConfirmedTargetsAreSentAndSwitchingServerDismissesAConfirmation() {
        var current by mutableStateOf(data.copy(dockerAccess = Access.Allowed))
        val dispatched = mutableListOf<String>()
        val compose = ComposeExtension { _, target -> dispatched += target.name }
        rule.setContent {
            UnraidTheme {
                compose.Card(current, ExtensionActions())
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

    @Test fun interruptionSurvivesRecreationAndOnlyAppearsOnTheOriginalProfile() {
        val dispatched = mutableListOf<String>()
        val compose = ComposeExtension { _, target ->
            dispatched += target.name
            if (target.name == "sonarr") awaitCancellation()
        }
        val original = data.copy(dockerAccess = Access.Allowed)
        var current by mutableStateOf(original)
        var showCard by mutableStateOf(true)
        var owner by mutableStateOf(Owner())
        rule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                UnraidTheme {
                    compose.Observe(current)
                    if (showCard) compose.Card(current, ExtensionActions())
                }
            }
        }
        rule.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        rule.onNodeWithText("media").performClick()
        rule.onNodeWithText("Stop (3)").performClick()
        rule.onNodeWithText("Stop").performClick()
        rule.runOnIdle {
            assertEquals(listOf("plex", "sonarr"), dispatched)
            owner.lifecycle.currentState = Lifecycle.State.CREATED
        }
        val title = "Stop interrupted · media"
        rule.onNodeWithText(title).assertDoesNotExist()
        rule.runOnIdle {
            showCard = false
            current = original.copy(serverId = "other")
            owner.lifecycle.currentState = Lifecycle.State.DESTROYED
            owner = Owner().apply { lifecycle.currentState = Lifecycle.State.RESUMED }
        }
        rule.onNodeWithText(title).assertDoesNotExist()
        rule.runOnIdle { current = original }
        rule.onNodeWithText(title).assertIsDisplayed()
        rule.onNodeWithText("Commands attempted · 2 of 3", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Close").performClick()
        rule.runOnIdle { showCard = true }
        rule.onNodeWithText(title).assertDoesNotExist()
        rule.runOnIdle { assertEquals(listOf("plex", "sonarr"), dispatched) }
    }

    @Test fun explicitCancellationAlsoWarnsAboutAnInFlightCommand() {
        fun keepsScreenOn() = WindowInspector.getGlobalWindowViews().any { window ->
            window.allViews.any { it.keepScreenOn }
        }
        val compose = ComposeExtension { _, _ -> awaitCancellation() }
        val current = data.copy(dockerAccess = Access.Allowed)
        rule.setContent {
            UnraidTheme {
                compose.Observe(current)
                compose.Card(current, ExtensionActions())
            }
        }
        rule.onNodeWithText("media").performClick()
        rule.onNodeWithText("Start (1)").performClick()
        rule.runOnIdle { assertFalse(keepsScreenOn()) }
        rule.onNodeWithText("Start").performClick()
        rule.runOnIdle { assertTrue(keepsScreenOn()) }
        rule.onNodeWithText("Cancel remaining requests").performClick()
        rule.runOnIdle { assertFalse(keepsScreenOn()) }
        rule.onNodeWithText("Start interrupted · media").assertIsDisplayed()
        rule.onNodeWithText("Commands attempted · 1 of 1", substring = true).assertIsDisplayed()
        rule.onNodeWithText("Close").performClick()
        rule.onNodeWithText("media").assertIsDisplayed()
    }

    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }
}
