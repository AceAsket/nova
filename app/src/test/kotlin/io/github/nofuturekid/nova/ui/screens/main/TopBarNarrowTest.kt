package io.github.nofuturekid.nova.ui.screens.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.appResources
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.data.repository.ErrorReason
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * WHY (#381): with a long status ("Local · Key rejected") the settings icon was squeezed to a dot or out
 * of the bar, and Settings is where a rejected key gets fixed. The icons keep their size whatever the
 * status says; the server name and the status share the rest.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w480dp-h720dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TopBarNarrowTest {
    @get:Rule val rule = createComposeRule()

    private data class Case(val state: DomainState<*>, val mode: ConnectionMode, val width: Dp, val fontScale: Float, val switch: Boolean)

    private var case by mutableStateOf(Case(DomainState.Loading, ConnectionMode.Local, 360.dp, 1f, true))
    private var settingsOpened = 0
    private var unread by mutableStateOf(0)

    private val offline = DomainState.Error("x", reason = ErrorReason.Unreachable)
    private val rejected = DomainState.Error("x", reason = ErrorReason.KeyRejected)
    private val unreadable = DomainState.Error("x", reason = ErrorReason.Unreadable)
    private val httpError = DomainState.Error("x", reason = ErrorReason.HttpError)

    private fun show() = rule.setContent {
        val c = case
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, c.fontScale)) {
            UnraidTheme {
                Box(Modifier.width(c.width)) {
                    TopBar(
                        server = Server("id", "Basement server", "basement.example.internal", "https://a", if (c.switch) "https://b" else ""),
                        connection = c.mode, state = c.state, onOpenServerList = {}, onMenu = { settingsOpened++ },
                        onToggleConnection = {}, notificationBadge = unread, onOpenNotifications = {},
                    )
                }
            }
        }
    }

    private fun set(c: Case) { rule.runOnIdle { case = c }; rule.waitForIdle() }

    private fun SemanticsNodeInteraction.isCutOff(): Boolean {
        val layouts = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
        return layouts.single().isLineEllipsized(0)
    }

    private val everyCase = buildList {
        for (state in listOf(DomainState.Loading, DomainState.NoServer, offline, rejected, httpError, unreadable))
            for (mode in ConnectionMode.entries) for (switch in listOf(true, false))
                for (width in listOf(320.dp, 360.dp, 432.dp)) for (scale in listOf(1f, 1.3f, 2f))
                    add(Case(state, mode, width, scale, switch))
    }

    private fun checkEveryStatus() {
        show()
        val icons = listOf(R.string.notifications, R.string.settings).map { appResources.getString(it) }
        everyCase.forEachIndexed { i, c ->
            set(c)
            for (icon in icons) {
                val node = rule.onNodeWithContentDescription(icon)
                val b = node.getUnclippedBoundsInRoot()
                assertEquals("$icon keeps its size: $c", 40f, b.width.value, 0.5f)
                assertTrue("$icon is inside the bar: $c", b.right <= c.width - 12.dp)
                node.assertIsDisplayed().assertTouchWidthIsEqualTo(48.dp).assertTouchHeightIsEqualTo(48.dp)
            }
            rule.onNodeWithContentDescription(icons.last()).performClick()
            assertEquals("$c", i + 1, settingsOpened)
        }
        // The name may be shortened, but it does not vanish.
        everyCase.forEach { c ->
            set(c)
            val name = rule.onNodeWithText("Basement server", useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue("no name left: $c", name.width >= 24.dp)
        }
    }

    @Test fun iconsKeepTheirSizeWithEveryEnglishStatus() = checkEveryStatus()

    @Test
    @Config(qualifiers = "ru-rRU-w480dp-h720dp-xxhdpi")
    fun iconsKeepTheirSizeWithEveryRussianStatus() = checkEveryStatus()

    @Test
    @Config(qualifiers = "de-rDE-w480dp-h720dp-xxhdpi")
    fun iconsKeepTheirSizeWithEveryGermanStatus() = checkEveryStatus()

    private fun assertStatus(text: String, state: DomainState<*>, mode: ConnectionMode, width: Dp, scale: Float) {
        set(Case(state, mode, width, scale, switch = true))
        val status = rule.onNodeWithText(text, useUnmergedTree = true)
        status.assertIsDisplayed()
        assertFalse("'$text' is cut off at $width, font scale $scale", status.isCutOff())
    }

    // WHY (#391): the badge had a fixed size, so with larger text "9+" lost its plus and read as nine.
    // It may grow, but not into the settings icon (its picture starts 14 dp inside the touch area).
    @Test fun theBadgeShowsNinePlusWithLargerText() {
        show()
        for (width in listOf(320.dp, 360.dp)) for (scale in listOf(1f, 1.3f, 2f)) {
            rule.runOnIdle { unread = 12 }
            set(Case(offline, ConnectionMode.Local, width, scale, switch = true))
            val badge = rule.onNodeWithText("9+", useUnmergedTree = true)
            val layouts = mutableListOf<TextLayoutResult>()
            badge.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
            assertEquals("lines at $scale", 1, layouts.single().lineCount)
            assertTrue("cut off at $scale", layouts.single().run { getLineRight(0) <= size.width + 1 })
            val clipped = badge.getBoundsInRoot()
            assertEquals("clipped at $scale", badge.getUnclippedBoundsInRoot(), clipped)
            val settings = rule.onNodeWithContentDescription(appResources.getString(R.string.settings)).getUnclippedBoundsInRoot()
            assertTrue("covers the settings icon at $scale: $clipped $settings", clipped.right <= settings.left + 10.dp)
        }
    }

    // WHY: "Offline" alone hides which address failed (#217), so the mode only goes where it does not
    // fit, and the reason itself stays readable on a small phone with larger text.
    @Test fun theModeGivesWayBeforeTheReason() {
        show()
        assertStatus("Local · Key rejected", rejected, ConnectionMode.Local, 432.dp, 1f)
        assertStatus("Remote · Offline", offline, ConnectionMode.Remote, 360.dp, 1f)
        assertStatus("Offline", offline, ConnectionMode.Remote, 320.dp, 1.3f)
        assertStatus("HTTP error", httpError, ConnectionMode.Remote, 320.dp, 1.3f)
        assertStatus("Invalid answer", unreadable, ConnectionMode.Remote, 360.dp, 1.3f)
        assertStatus("Key rejected", rejected, ConnectionMode.Remote, 360.dp, 1.3f)
        // TalkBack still hears which address it is.
        rule.onNodeWithContentDescription("Remote · Key rejected", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "ru-rRU-w480dp-h720dp-xxhdpi")
    fun theRussianReasonIsReadableOnASmallPhoneWithLargerText() {
        show()
        assertStatus("Не в сети", offline, ConnectionMode.Remote, 360.dp, 1.3f)
        assertStatus("Ошибка ответа", unreadable, ConnectionMode.Remote, 360.dp, 1.3f)
        assertStatus("Ключ отклонён", rejected, ConnectionMode.Local, 360.dp, 1.3f)
        assertStatus("Ключ отклонён", rejected, ConnectionMode.Remote, 360.dp, 1.3f)
    }

    @Test
    @Config(qualifiers = "de-rDE-w480dp-h720dp-xxhdpi")
    fun theGermanReasonIsReadableOnASmallPhoneWithLargerText() {
        show()
        assertStatus("Extern · Offline", offline, ConnectionMode.Remote, 360.dp, 1f)
        assertStatus("Extern · Offline", offline, ConnectionMode.Remote, 360.dp, 1.3f)
        assertStatus("HTTP-Fehler", httpError, ConnectionMode.Remote, 360.dp, 1.3f)
        assertStatus("Antwortfehler", unreadable, ConnectionMode.Remote, 360.dp, 1.3f)
        assertStatus("Key abgelehnt", rejected, ConnectionMode.Local, 360.dp, 1.3f)
        assertStatus("Key abgelehnt", rejected, ConnectionMode.Remote, 360.dp, 1.3f)
    }
}
