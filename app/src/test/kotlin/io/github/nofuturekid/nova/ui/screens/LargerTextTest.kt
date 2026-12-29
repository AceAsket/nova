package io.github.nofuturekid.nova.ui.screens

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.appResources
import io.github.nofuturekid.nova.data.alerts.AlertNotifier
import io.github.nofuturekid.nova.data.alerts.AlertScheduler
import io.github.nofuturekid.nova.data.alerts.SettingsAlertStateStore
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.api.ApolloClientFactory
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.Container
import io.github.nofuturekid.nova.data.model.ContainerLiveStats
import io.github.nofuturekid.nova.data.model.ContainerStatus
import io.github.nofuturekid.nova.data.model.ContainerUpdateStatus
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.model.Vm
import io.github.nofuturekid.nova.data.model.VmState
import io.github.nofuturekid.nova.data.lock.AppLock
import io.github.nofuturekid.nova.ui.screens.settings.AppLockSection
import io.github.nofuturekid.nova.ui.screens.settings.AppLockViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.data.repository.UnraidRepository
import io.github.nofuturekid.nova.data.local.LayoutMode
import io.github.nofuturekid.nova.ui.nav.SheetTarget
import io.github.nofuturekid.nova.ui.screens.container.ContainerDetailSheet
import io.github.nofuturekid.nova.ui.screens.docker.DockerTab
import io.github.nofuturekid.nova.ui.screens.server.AddEditServerSheet
import io.github.nofuturekid.nova.ui.screens.server.AddEditServerViewModel
import io.github.nofuturekid.nova.ui.screens.settings.SettingRow
import io.github.nofuturekid.nova.ui.screens.vms.VmDetailSheet
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import io.github.nofuturekid.nova.ui.lock.LocalAuthenticate
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.nofuturekid.nova.data.demo.DemoFixtures
import io.github.nofuturekid.nova.data.model.ArrayState
import io.github.nofuturekid.nova.data.model.ParityCheck
import io.github.nofuturekid.nova.ui.components.ConfirmDialog
import io.github.nofuturekid.nova.ui.components.ConfirmRequest
import io.github.nofuturekid.nova.ui.screens.array.ArrayTab
import io.github.nofuturekid.nova.ui.screens.main.MainTab
import io.github.nofuturekid.nova.ui.screens.main.TabBar

private const val ENGLISH = "en-rUS-w360dp-h720dp-xxhdpi"
private const val RUSSIAN = "ru-rRU-w360dp-h720dp-xxhdpi"
private const val GERMAN = "de-rDE-w360dp-h720dp-xxhdpi"

/** WHY (#391): at font scale 1.3, a common setting, these texts were broken inside words or cut off on a 1080 px phone. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = ENGLISH)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LargerTextTest {
    @get:Rule val stallWatch = StallWatch()

    // Before the activity starts: a sheet is a window of its own and takes the scale from the system.
    @get:Rule(order = 0) val largerText = object : ExternalResource() {
        override fun before() = RuntimeEnvironment.setFontScale(1.3f)
        override fun after() = RuntimeEnvironment.setFontScale(1f)
    }
    @get:Rule(order = 1) val compose = createComposeRule()

    private fun layoutOf(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onAllNodesWithText(text, useUnmergedTree = true).onLast().fetchSemanticsNode() // The image is in the header too.
            .config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
        return layouts.single().also { assertEquals("this test needs larger text", 1.3f, it.layoutInput.density.fontScale, 0.01f) }
    }

    private fun assertReadable(text: String, breaksAnywhere: Boolean = false) {
        val layout = layoutOf(text)
        val last = layout.lineCount - 1
        assertFalse("'$text' is cut off", layout.didOverflowHeight || layout.isLineEllipsized(last) || layout.getLineRight(last) > layout.size.width + 1)
        if (!breaksAnywhere) for (line in 0 until layout.lineCount - 1) {
            assertTrue("'$text' breaks inside a word", text[layout.getLineEnd(line) - 1].isWhitespace())
        }
    }

    private val plex = Container(
        id = "plex", name = "plex", image = "lscr.io/linuxserver/plex:latest", status = ContainerStatus.Running, autoStart = true,
        iconColorHex = null, iconUrl = null, cpu = 0.0, memMb = 0, ports = emptyList(), volumes = emptyList(),
        updateStatus = ContainerUpdateStatus.UpToDate, webUiUrl = null, networkIp = null,
    )
    private val stats = ContainerLiveStats(4.5, 3.6, "1.15GiB / 31.3GiB", "2.17GB / 912kB", "206.5MB / 0B")

    private fun showSheet() {
        compose.setContent {
            UnraidTheme {
                ContainerDetailSheet(
                    container = plex, serverBaseUrl = "", liveStats = stats, isUpdating = false, onFetchLogs = { null },
                    onRefresh = {}, onDismiss = {}, onStart = {}, onRestart = {}, onStop = {}, onUpdate = {},
                )
            }
        }
    }

    private fun assertImageRowIsReadable() {
        showSheet()
        assertReadable(appResources.getString(R.string.image))
        assertReadable(plex.image, breaksAnywhere = true)
    }

    @Test fun theEnglishImageRowIsReadable() = assertImageRowIsReadable()
    @Test @Config(qualifiers = RUSSIAN) fun theRussianImageRowIsReadable() = assertImageRowIsReadable()
    @Test @Config(qualifiers = GERMAN) fun theGermanImageRowIsReadable() = assertImageRowIsReadable()

    private fun assertTabsAreReadable() {
        showSheet()
        for (tab in listOf(R.string.container_info, R.string.container_logs, R.string.container_ports, R.string.container_volumes)) {
            assertReadable(appResources.getString(tab))
        }
    }

    @Test fun theEnglishTabsAreReadable() = assertTabsAreReadable()
    @Test @Config(qualifiers = RUSSIAN) fun theRussianTabsAreReadable() = assertTabsAreReadable()
    @Test @Config(qualifiers = GERMAN) fun theGermanTabsAreReadable() = assertTabsAreReadable()

    /** A number and its unit stay on one line. */
    private fun String.unbroken() = replace('_', '\u00A0')

    // WHY (#396): the German explanation of the app lock ran right up to its switch.
    @Test @Config(qualifiers = GERMAN) fun theAppLockTextKeepsAwayFromItsSwitch() {
        val store = SettingsStore(ApplicationProvider.getApplicationContext<Context>())
        val lock = AppLockViewModel(AppLock(store, CoroutineScope(Dispatchers.Unconfined)) { 0L })
        compose.setContent {
            UnraidTheme { CompositionLocalProvider(LocalAuthenticate provides { _, _ -> }) { AppLockSection(lock) } }
        }
        val text = compose.onNodeWithText(appResources.getString(R.string.app_lock_detail), useUnmergedTree = true).getBoundsInRoot()
        val toggle = compose.onNode(isToggleable()).getBoundsInRoot()
        assertTrue("the text ends at ${text.right}, the switch starts at ${toggle.left}", toggle.left - text.right >= 8.dp)
    }

    // WHY: the name of a passed-through graphics card is as long as an image name and squeezed its label the same way.
    @Test @Config(qualifiers = RUSSIAN) fun aLongGraphicsCardNameLeavesItsRussianLabelReadable() = assertGraphicsCardIsReadable()
    @Test @Config(qualifiers = GERMAN) fun aLongGraphicsCardNameLeavesItsGermanLabelReadable() = assertGraphicsCardIsReadable()

    private fun assertGraphicsCardIsReadable() {
        val card = "NVIDIA GeForce RTX 4090 Founders Edition"
        compose.setContent {
            UnraidTheme {
                VmDetailSheet(
                    vm = Vm("v1", "Windows 11", VmState.Running, 4, 8, card), onDismiss = {}, onStart = {}, onResume = {},
                    onPause = {}, onStop = {}, onForceStop = {}, onReboot = {}, onReset = {},
                )
            }
        }
        assertReadable(appResources.getString(R.string.gpu))
        assertReadable(card)
    }

    // WHY: Docker sends finished English text. The figures and GiB against GB must stay what it says.
    @Test @Config(qualifiers = RUSSIAN) fun containerSizesAreRussianInTheSheet() {
        showSheet()
        for (text in listOf("1,15_ГиБ", "из 31,3_ГиБ", "2,17_ГБ / 912_КБ", "206,5_МБ / 0_Б")) {
            compose.onNodeWithText(text.unbroken(), useUnmergedTree = true).assertExists()
        }
    }

    @Test @Config(qualifiers = GERMAN) fun containerSizesAreGermanInTheSheet() {
        showSheet()
        for (text in listOf("1,15_GiB", "von 31,3_GiB", "2,17_GB / 912_kB", "206,5_MB / 0_B")) {
            compose.onNodeWithText(text.unbroken(), useUnmergedTree = true).assertExists()
        }
    }

    @Test fun containerSizesStayEnglishInTheEnglishSheet() {
        showSheet()
        for (text in listOf("1.15_GiB", "of 31.3_GiB", "2.17_GB / 912_kB", "206.5_MB / 0_B")) {
            compose.onNodeWithText(text.unbroken(), useUnmergedTree = true).assertExists()
        }
    }

    @Test @Config(qualifiers = RUSSIAN) fun containerSizesAreRussianInTheList() {
        compose.setContent {
            UnraidTheme {
                DockerTab(
                    state = DomainState.Content(listOf(plex)), view = LayoutMode.List, query = "", onQueryChange = {},
                    onAddServer = {}, onOpenContainer = {}, onStart = {}, onRestart = {}, onStop = {}, onUpdateAll = {},
                    stats = mapOf(plex.id to stats),
                )
            }
        }
        compose.onNodeWithText("1,15_ГиБ".unbroken(), useUnmergedTree = true).assertExists()
    }

    // WHY: "Сохранить" did not fit beside Delete and Cancel and ran down the button in pieces.
    @Test @Config(qualifiers = RUSSIAN) fun theRussianServerFormButtonsDoNotBreakInsideAWord() = assertServerFormButtonsAreReadable()
    @Test @Config(qualifiers = GERMAN) fun theGermanServerFormButtonsDoNotBreakInsideAWord() = assertServerFormButtonsAreReadable()

    private fun showServerForm() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(ctx)
        val servers = ServerRepository(
            store, ApiKeyStore(ctx), AlertScheduler(ctx, store, SettingsAlertStateStore(store), AlertNotifier(ctx)),
        )
        val form = AddEditServerViewModel(servers, UnraidRepository(servers, ApolloClientFactory()))
        val tower = Server("not-stored", "Tower", "tower.example", "https://tower.example", "")
        val target = SheetTarget(tower)
        compose.setContent {
            UnraidTheme { AddEditServerSheet(target = target, onDismiss = {}, onSaved = {}, onDeleted = {}, vm = form) }
        }
    }

    private fun assertServerFormButtonsAreReadable() {
        showServerForm()
        val labels = listOf(R.string.delete, R.string.cancel, R.string.save).map { appResources.getString(it) }
        for (label in labels) {
            compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
            assertReadable(label)
        }
        // Save stays at the right edge of the form, also on a line of its own.
        assertEquals(340f, compose.onNodeWithText(labels.last()).getBoundsInRoot().right.value, 1f)
    }

    // WHY (#396): the explanation of the certificate switch ran right up to it, like the one of the app lock.
    @Test @Config(qualifiers = RUSSIAN) fun theRussianCertificateTextKeepsAwayFromItsSwitch() = assertCertificateTextKeepsAwayFromItsSwitch()
    @Test @Config(qualifiers = GERMAN) fun theGermanCertificateTextKeepsAwayFromItsSwitch() = assertCertificateTextKeepsAwayFromItsSwitch()

    private fun assertCertificateTextKeepsAwayFromItsSwitch() {
        showServerForm()
        val hint = appResources.getString(R.string.trust_self_signed_hint)
        assertTrue("this test needs a text that fills its lines", layoutOf(hint).lineCount > 1)
        val text = compose.onNodeWithText(hint, useUnmergedTree = true).getUnclippedBoundsInRoot() // It may be scrolled away.
        val toggle = compose.onAllNodes(isToggleable())[1].getUnclippedBoundsInRoot() // Between HTTPS of the two addresses.
        assertTrue("the switch is not the one beside the text", toggle.top < text.bottom && toggle.bottom > text.top)
        assertTrue("the text ends at ${text.right}, the switch starts at ${toggle.left}", toggle.left - text.right >= 8.dp)
    }

    @Test @Config(qualifiers = RUSSIAN) fun theRussianVersionRowDoesNotBreakInsideAWord() = assertVersionRowIsReadable()
    @Test @Config(qualifiers = GERMAN) fun theGermanVersionRowDoesNotBreakInsideAWord() = assertVersionRowIsReadable()

    private fun assertVersionRowIsReadable() {
        val label = appResources.getString(R.string.latest_version)
        val value = appResources.getString(R.string.up_to_date)
        compose.setContent {
            UnraidTheme {
                Box(Modifier.width(312.dp)) { // The width inside a settings card on this phone.
                    SettingRow(label) { Text(value, style = MaterialTheme.typography.labelLarge) }
                }
            }
        }
        assertReadable(label)
        assertReadable(value)
    }

    // WHY (#327): German words are the longest, and these buttons share a row or stand beside a heading.
    @Test @Config(qualifiers = GERMAN) fun theGermanVmButtonsAreReadable() {
        var state by mutableStateOf(VmState.Running)
        compose.setContent {
            UnraidTheme {
                VmDetailSheet(
                    vm = Vm("v1", "Windows 11", state, 4, 8, null), onDismiss = {}, onStart = {}, onResume = {},
                    onPause = {}, onStop = {}, onForceStop = {}, onReboot = {}, onReset = {},
                )
            }
        }
        for (label in listOf(R.string.pause, R.string.stop, R.string.reboot, R.string.reset, R.string.force_stop)) {
            assertReadable(appResources.getString(label))
        }
        compose.runOnIdle { state = VmState.Paused }
        assertReadable(appResources.getString(R.string.resume))
        compose.runOnIdle { state = VmState.Stopped }
        assertReadable(appResources.getString(R.string.start))
    }

    @Test @Config(qualifiers = GERMAN) fun theGermanArrayStatusIsReadable() {
        var array by mutableStateOf(DemoFixtures.array)
        compose.setContent {
            UnraidTheme {
                ArrayTab(
                    state = DomainState.Content(array), view = LayoutMode.List, onAddServer = {}, onStartArray = {}, onStopArray = {},
                    onStartParity = {}, onPauseParity = {}, onResumeParity = {}, onCancelParity = {},
                )
            }
        }
        assertReadable(appResources.getString(R.string.started))
        compose.runOnIdle { array = array.copy(state = ArrayState.Stopped) }
        assertReadable(appResources.getString(R.string.array_stopped_label))
        compose.runOnIdle { array = array.copy(state = ArrayState.Error) }
        assertReadable(appResources.getString(R.string.disk_error))
        compose.runOnIdle { array = array.copy(state = ArrayState.Parity, parity = ParityCheck(0.42f, 187.0, paused = false)) }
        for (label in listOf(R.string.parity_operation, R.string.parity_in_progress, R.string.pause, R.string.cancel)) {
            assertReadable(appResources.getString(label))
        }
    }

    // WHY: a dialog shows the longest titles and buttons, and what it asks cannot be undone.
    @Test @Config(qualifiers = GERMAN) fun theGermanDialogsAreReadable() {
        val dialogs = listOf(
            Triple(R.string.stop_array_title, R.string.stop_array_body, R.string.stop_array),
            Triple(R.string.stop_parity_title, R.string.stop_parity_body, R.string.stop_operation),
            Triple(R.string.reset_keys_title, R.string.reset_keys_warning, R.string.reset_keys_confirm),
            Triple(R.string.delete_archived_title, R.string.delete_archived_body, R.string.delete_all),
            Triple(R.string.delete_notification_title, R.string.delete_archived_body, R.string.delete),
            Triple(R.string.discard_title, R.string.discard_body, R.string.discard),
            Triple(R.string.force_stop_title, R.string.force_stop_body, R.string.force_stop),
        )
        fun text(id: Int) = appResources.getString(id, "Windows 11")
        var shown by mutableStateOf(dialogs.first())
        compose.setContent {
            UnraidTheme {
                ConfirmDialog(ConfirmRequest(text(shown.first), text(shown.second), text(shown.third), onConfirm = {}), onDismiss = {})
            }
        }
        for (dialog in dialogs) {
            compose.runOnIdle { shown = dialog }
            for (id in dialog.toList() + R.string.cancel) assertReadable(text(id))
        }
    }

    @Test @Config(qualifiers = GERMAN) fun theGermanTabBarIsReadable() {
        compose.setContent { UnraidTheme { TabBar(active = MainTab.Overview, onChange = {}) } }
        for (tab in MainTab.entries) assertReadable(appResources.getString(tab.label))
    }
}
