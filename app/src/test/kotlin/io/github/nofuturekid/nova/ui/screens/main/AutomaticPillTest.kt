package io.github.nofuturekid.nova.ui.screens.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.model.AutoStatus
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** WHY (#326): the user must see which address is in use, that NOVA chose it, and be able to take over with two taps. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w432dp-h768dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AutomaticPillTest {
    @get:Rule val rule = createComposeRule()
    private val tower = Server("id", "Tower", "tower", "https://tower", "https://tower.example")
    private val chosen = mutableListOf<ConnectionMode?>()

    private fun show(
        auto: AutoStatus?,
        mode: ConnectionMode = ConnectionMode.Remote,
        server: Server = tower,
        state: DomainState<*> = DomainState.Content(Unit),
        width: Dp = 432.dp,
        fontScale: Float = 1f,
    ) = rule.setContent {
        UnraidTheme {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                Box(Modifier.width(width)) {
                    TopBar(
                        server = server, connection = mode, state = state,
                        onOpenServerList = {}, onMenu = {}, onToggleConnection = { chosen += it },
                        notificationBadge = 0, onOpenNotifications = {}, auto = auto,
                    )
                }
            }
        }
    }

    private fun choice(text: String) = rule.onNode(isSelectable() and hasText(text))

    @Test fun theAddressInUseIsShownAndReadOutAsAutomatic() {
        show(AutoStatus.Local, ConnectionMode.Local)
        rule.onNodeWithText("Local").assertIsDisplayed()
        rule.onNodeWithContentDescription("Local, chosen automatically").assertIsDisplayed()
    }

    @Test fun nothingIsClaimedBeforeTheFirstCheckHasEnded() {
        show(AutoStatus.Checking, state = DomainState.Loading)
        rule.onNodeWithText("Automatic").assertIsDisplayed()
        rule.onNodeWithText("Remote").assertDoesNotExist()
    }

    @Test fun theMenuMarksAutomaticAndTakesTheUsersChoice() {
        show(AutoStatus.Remote)
        rule.onNode(hasText("Remote") and hasClickAction()).performClick()
        choice("Automatic").assertIsSelected()
        choice("Remote").assertIsNotSelected()
        rule.onNodeWithText("The local address when it answers, otherwise the remote one", useUnmergedTree = true).assertExists()
        choice("Local").performClick()
        assertEquals(listOf<ConnectionMode?>(ConnectionMode.Local), chosen)
        choice("Local").assertDoesNotExist()
    }

    @Test fun aFixedChoiceIsMarkedAndAutomaticIsOffered() {
        show(null, ConnectionMode.Local)
        rule.onNodeWithText("Local").performClick()
        choice("Local").assertIsSelected()
        choice("Automatic").assertIsNotSelected()
        choice("Automatic").performClick()
        assertEquals(listOf<ConnectionMode?>(null), chosen)
    }

    // WHY: a user at home who sees "Remote" has to learn why, also before choosing automatic.
    @Test fun theMenuExplainsWhyAnHttpAddressIsLeftOut() {
        show(null, ConnectionMode.Local, tower.copy(localUrl = "http://tower"))
        rule.onNodeWithText("Local").performClick()
        rule.onNodeWithText("the local one uses http", substring = true, useUnmergedTree = true).assertExists()
    }

    @Test fun theMenuExplainsAnUnconfirmedCertificate() {
        show(AutoStatus.LocalNotTrusted)
        rule.onNodeWithText("Remote").performClick()
        rule.onNodeWithText("At home, choose Local to check it", substring = true, useUnmergedTree = true).assertExists()
    }

    // WHY (#381): the mark needs room too; it must not come from the settings icon.
    @Test fun theMarkLeavesTheIconsTheirSize() {
        show(AutoStatus.Remote, state = DomainState.Error("x"), width = 320.dp, fontScale = 1.3f)
        rule.onNodeWithText("Offline").assertIsDisplayed()
        rule.onNodeWithContentDescription("Remote · Offline, chosen automatically").assertIsDisplayed()
        rule.onNodeWithContentDescription("Settings").assertTouchWidthIsEqualTo(48.dp)
    }

    // WHY (#327): German is longer, and the menu is where the user learns why the local address is left out.
    @Test @Config(qualifiers = "de-rDE-w360dp-h720dp-xxhdpi") fun theGermanMenuIsReadableWithLargerText() {
        show(AutoStatus.LocalNotTrusted, width = 360.dp, fontScale = 1.3f)
        rule.onNodeWithContentDescription("Extern, automatisch gewählt").assertIsDisplayed().performClick()
        assertReadable("Automatisch")
        assertReadable("Jetzt die externe Adresse: Das Zertifikat der lokalen ist nicht bestätigt. Wähle zu Hause „Lokal“, um es zu prüfen")
        assertReadable("Lokal")
    }

    @Test @Config(qualifiers = "de-rDE-w360dp-h720dp-xxhdpi") fun theGermanPillIsReadableBeforeTheFirstCheckHasEnded() {
        show(AutoStatus.Checking, state = DomainState.Loading, width = 360.dp, fontScale = 1.3f)
        assertReadable("Automatisch")
    }

    private fun assertReadable(text: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(text, useUnmergedTree = true).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        val last = layout.lineCount - 1
        assertFalse(text, layout.didOverflowHeight || layout.isLineEllipsized(last) || layout.getLineRight(last) > layout.size.width + 1)
        for (line in 0 until last) assertTrue(text, text[layout.getLineEnd(line) - 1].isWhitespace())
    }
}
