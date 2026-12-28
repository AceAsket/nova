package io.github.nofuturekid.nova.ui.screens.overview

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.demo.DemoFixtures
import io.github.nofuturekid.nova.data.model.ArrayInfo
import io.github.nofuturekid.nova.data.model.ArrayState
import io.github.nofuturekid.nova.data.model.OverviewCard
import io.github.nofuturekid.nova.data.model.OverviewLayout
import io.github.nofuturekid.nova.data.model.ParityCheck
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.ui.theme.Density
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
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h640dp-xhdpi")
class OverviewEditorTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val rule = createComposeRule()

    private fun showWhileArrayLoads(): () -> Unit {
        val array = mutableStateOf<DomainState<ArrayInfo>>(DomainState.Loading)
        rule.setContent {
            UnraidTheme {
                OverviewTab(
                    infoState = DomainState.Content(DemoFixtures.info),
                    arrayState = array.value,
                    metricsState = DomainState.Loading, dockerState = DomainState.Loading, vmsState = DomainState.Loading,
                    server = null, onAddServer = {},
                )
            }
        }
        rule.onNodeWithText("CPU").assertIsDisplayed()
        return {
            rule.runOnIdle { array.value = DomainState.Content(DemoFixtures.array.copy(state = ArrayState.Stopped)) }
            rule.waitForIdle()
        }
    }

    @Test fun aWarningThatArrivesAfterTheFirstCardsIsOnScreen() {
        val warn = showWhileArrayLoads()
        warn()
        rule.onNodeWithText("Array is not started").assertIsDisplayed()
    }

    @Test fun aLateWarningKeepsTheReadersPlaceFurtherDown() {
        val warn = showWhileArrayLoads()
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(4)
        val system = rule.onNodeWithText("SYSTEM")
        val before = system.assertIsDisplayed().getBoundsInRoot().top
        warn()
        assertEquals(before, system.assertIsDisplayed().getBoundsInRoot().top)
    }

    @Test fun draggingACardAcrossTwoRowsKeepsBothNeighbours() {
        var saved: OverviewLayout? = null
        rule.setContent {
            UnraidTheme { OverviewEditor(OverviewLayout(), onDismiss = {}, onSave = { saved = it }) }
        }
        rule.onNodeWithTag("reorder-array").performTouchInput {
            swipe(center, center.copy(y = center.y + 2f * height), durationMillis = 500)
        }
        rule.onNodeWithText("Save").performClick()
        rule.runOnIdle { assertEquals(OverviewLayout().move(OverviewCard.Array, 2), saved) }
    }

    @Test fun reorderAndHideAreOnlyCommittedOnSave() {
        var saved: OverviewLayout? = null
        rule.setContent {
            UnraidTheme { OverviewEditor(OverviewLayout(), onDismiss = {}, onSave = { saved = it }) }
        }
        rule.onNodeWithContentDescription("Move CPU up").performClick()
        rule.onNodeWithText("Memory").performClick()
        rule.runOnIdle { assertEquals(null, saved) }
        rule.onNodeWithText("Save").performClick()
        rule.runOnIdle { assertEquals(OverviewLayout().move(OverviewCard.Cpu, -1).toggle(OverviewCard.Memory), saved) }
        rule.onNodeWithText("Restore defaults").performScrollTo().performClick()
        rule.onNodeWithText("Save").performClick()
        rule.runOnIdle { assertEquals(OverviewLayout(), saved) }
    }

    @Test
    @Config(qualifiers = "ru-rRU-w640dp-h1024dp-port-400dpi")
    fun portraitTabletFitsTwoColumnsAndShowsParityProgressInRussian() {
        rule.setContent {
            UnraidTheme(density = Density.Spacious) {
                OverviewTab(
                    infoState = DomainState.Content(DemoFixtures.info),
                    arrayState = DomainState.Content(DemoFixtures.array.copy(
                        state = ArrayState.Parity, parity = ParityCheck(0.42f, 187.0, paused = true),
                    )),
                    metricsState = DomainState.Loading, dockerState = DomainState.Loading, vmsState = DomainState.Loading,
                    server = null, onAddServer = {}, layout = OverviewLayout(),
                )
            }
        }
        val array = rule.onNodeWithText("Массив").getBoundsInRoot()
        val cpu = rule.onNodeWithText("ЦП").getBoundsInRoot()
        val memory = rule.onNodeWithText("Память").getBoundsInRoot()
        val network = rule.onNodeWithText("Сеть").getBoundsInRoot()
        assertTrue(array.right < cpu.left && cpu.top < memory.top)
        assertTrue(memory.top == network.top && memory.right < network.left)
        // The same warning is also shown above the grid in Needs attention.
        val paused = rule.onAllNodesWithText("Операция с чётностью приостановлена")
            .onLast().assertIsDisplayed().getBoundsInRoot()
        val progress = rule.onNodeWithText("42% · 187 МБ/с").assertIsDisplayed().getBoundsInRoot()
        assertTrue(paused.top > array.bottom && paused.right < cpu.left)
        assertTrue(progress.top >= paused.bottom && progress.bottom < memory.top)
    }

    @Test
    @Config(qualifiers = "en-rUS-w1200dp-h800dp-land-mdpi")
    fun aHiddenArrayStillWarnsAndThreeCardsShareTheFirstRow() {
        rule.setContent {
            UnraidTheme {
                OverviewTab(
                    infoState = DomainState.Content(DemoFixtures.info),
                    arrayState = DomainState.Content(DemoFixtures.array.copy(state = ArrayState.Stopped)),
                    metricsState = DomainState.Loading, dockerState = DomainState.Loading, vmsState = DomainState.Loading,
                    server = null, onAddServer = {}, layout = OverviewLayout().toggle(OverviewCard.Array),
                )
            }
        }
        rule.onNodeWithText("Array is not started").assertIsDisplayed()
        rule.onNodeWithText("Array").assertDoesNotExist()
        val cards = listOf("CPU", "Memory", "Network").map { rule.onNodeWithText(it).getBoundsInRoot() }
        assertTrue(cards.zipWithNext().all { (left, right) -> left.top == right.top && left.right < right.left })
    }
}
