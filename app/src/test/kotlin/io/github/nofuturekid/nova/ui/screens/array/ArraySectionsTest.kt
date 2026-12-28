package io.github.nofuturekid.nova.ui.screens.array

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.demo.DemoFixtures
import io.github.nofuturekid.nova.data.local.LayoutMode
import io.github.nofuturekid.nova.data.model.ParityHistoryEntry
import io.github.nofuturekid.nova.data.model.ParityOutcome
import io.github.nofuturekid.nova.data.model.UserShare
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.data.repository.ErrorReason
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/** WHY (#324): what the two sections say, and that a failure in one stays in it: the disks keep standing above. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h720dp-night")
class ArraySectionsTest {
    @get:Rule val rule = createComposeRule()

    private val noShares = DomainState.Content(emptyList<UserShare>())
    private val noRuns = DomainState.Content(emptyList<ParityHistoryEntry>())

    private fun show(
        shares: DomainState<List<UserShare>> = noShares,
        runs: DomainState<List<ParityHistoryEntry>> = noRuns,
        open: Set<ArraySection> = ArraySection.entries.toSet(),
        fontScale: Float = 1f,
    ) {
        var opened by mutableStateOf(open)
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                UnraidTheme {
                    ArrayTab(
                        state = DomainState.Content(DemoFixtures.array), view = LayoutMode.List, onAddServer = {},
                        onStartArray = {}, onStopArray = {}, onStartParity = {}, onPauseParity = {},
                        onResumeParity = {}, onCancelParity = {},
                        sections = ArraySections(shares, runs, opened) { opened = if (it in opened) opened - it else opened + it },
                    )
                }
            }
        }
    }

    private fun scrollTo(text: String) =
        rule.onNode(hasScrollAction()).performScrollToNode(hasText(text, substring = true))

    private fun assertShown(text: String) {
        scrollTo(text)
        rule.onNodeWithText(text, substring = true).assertIsDisplayed()
    }

    private fun failed(reason: ErrorReason) = DomainState.Error("server text", detail = null, reason = reason)

    private fun run(outcome: ParityOutcome, errors: Int?, speed: Double? = 150.4) =
        ParityHistoryEntry(Instant.parse("2026-11-01T12:30:00Z"), 12_600, speed, outcome, errors)

    @Test fun aMissingShareRightIsNamedInTheSection_andTheTabStands() {
        show(shares = failed(ErrorReason.Forbidden))
        rule.onNodeWithText("Array status").assertIsDisplayed()
        assertShown("This API key can't read shares")
        assertShown("It needs the permission SHARE:READ_ANY.")
        assertShown("No finished parity checks yet.")
    }

    @Test fun anOldServerIsExplainedInTheSection_andTheTabStands() {
        show(runs = failed(ErrorReason.ApiTooOld))
        rule.onNodeWithText("Array status").assertIsDisplayed()
        assertShown("The server reports no user shares.")
        assertShown("This server's Unraid API is too old")
    }

    @Test fun aRunReadsAsOneSentence() {
        show(runs = DomainState.Content(listOf(run(ParityOutcome.Completed, errors = 0))))
        scrollTo("Nov 1, 2026")
        rule.onNode(
            hasText("Nov 1, 2026", substring = true) and hasText("Completed") and hasText("3h 30m · 150 MB/s · No errors"),
        ).assertIsDisplayed()
    }

    @Test fun errorsAreCounted() {
        show(runs = DomainState.Content(listOf(run(ParityOutcome.Completed, errors = 1))))
        assertShown("150 MB/s · 1 error")
    }

    // WHY: a check that was cancelled half way did not find the disks free of errors, and has no speed.
    @Test fun aCancelledRunDoesNotClaimThereWereNoErrors() {
        show(runs = DomainState.Content(listOf(run(ParityOutcome.Cancelled, errors = 0, speed = null))))
        scrollTo("Cancelled")
        rule.onNode(hasText("Cancelled") and hasText("3h 30m")).assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText("No errors", substring = true).fetchSemanticsNodes().isEmpty())
    }

    // WHY: the figures belong to the disks, not to the share; two shares on one pool show the same ones.
    @Test fun aShareShowsItsSpace_andTheNoteSaysWhoseSpaceItIs() {
        show(shares = DomainState.Content(listOf(UserShare("media", "Films", usedTb = 1.5, freeTb = 2.5))))
        assertShown("Used and free space of the disks each share is on.")
        scrollTo("media")
        rule.onNode(hasText("media") and hasText("Films") and hasText("1.5 / 4 TB used · 2.5 TB free")).assertIsDisplayed()
    }

    @Test fun aClosedSectionShowsOnlyItsHeader_whichIsAButtonThatSaysSo() {
        show(open = emptySet())
        scrollTo("Parity history")
        assertTrue(rule.onAllNodesWithText("No finished parity checks yet.").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText("Parity history")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .assert(hasStateDescription("Collapsed"))
            .assertHasClickAction()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        rule.onNodeWithText("Parity history").assert(hasStateDescription("Expanded"))
        assertShown("No finished parity checks yet.")
    }

    @Test fun everyDemoRowIsReachableWithLargeText() {
        show(
            shares = DomainState.Content(DemoFixtures.shares),
            runs = DomainState.Content(DemoFixtures.parityHistory(System.currentTimeMillis())),
            fontScale = 1.3f,
        )
        DemoFixtures.shares.forEach { assertShown(it.name) }
        assertShown("2 errors")
    }

    @Test
    @Config(qualifiers = "ru-rRU-w360dp-h720dp-night")
    fun russianUsesItsOwnFormsAndNumbers() {
        show(
            shares = DomainState.Content(listOf(UserShare("media", null, usedTb = 1.5, freeTb = 2.5))),
            runs = DomainState.Content(listOf(run(ParityOutcome.Completed, errors = 3))),
        )
        assertShown("Занято 1,5 из 4 ТБ · свободно 2,5 ТБ")
        assertShown("3 ч 30 мин · 150 МБ/с · 3 ошибки")
    }
}
