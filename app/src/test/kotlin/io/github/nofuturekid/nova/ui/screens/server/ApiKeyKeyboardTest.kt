package io.github.nofuturekid.nova.ui.screens.server

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.alerts.AlertNotifier
import io.github.nofuturekid.nova.data.alerts.AlertScheduler
import io.github.nofuturekid.nova.data.alerts.SettingsAlertStateStore
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.api.ApolloClientFactory
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.data.repository.UnraidRepository
import io.github.nofuturekid.nova.ui.nav.SheetTarget
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * WHY (#389): the key was masked on screen, but the keyboard was told it is ordinary text, so its
 * suggestion bar showed the key and could learn it. These tests read what the keyboard really gets.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h720dp-xxhdpi")
class ApiKeyKeyboardTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val compose = createComposeRule()

    private lateinit var form: AddEditServerViewModel
    private var keyboard: EditorInfo? = null

    @Before fun openAnEmptyForm() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(ctx)
        val servers = ServerRepository(
            store, ApiKeyStore(ctx), AlertScheduler(ctx, store, SettingsAlertStateStore(store), AlertNotifier(ctx)),
        )
        val target = SheetTarget(null)
        form = AddEditServerViewModel(servers, UnraidRepository(servers, ApolloClientFactory()))
        compose.setContent {
            InterceptPlatformTextInput(
                interceptor = { request, _ ->
                    keyboard = EditorInfo().also { request.createInputConnection(it) }
                    awaitCancellation()
                },
            ) {
                UnraidTheme { AddEditServerSheet(target = target, onDismiss = {}, onSaved = {}, onDeleted = {}, vm = form) }
            }
        }
        compose.waitForIdle()
    }

    private fun field(label: String) = compose.onNodeWithContentDescription(label)

    private fun openKeyboardOn(label: String): EditorInfo {
        keyboard = null
        field(label).performScrollTo().performClick()
        compose.waitUntil(5_000) { keyboard != null }
        return keyboard!!
    }

    private fun EditorInfo.textVariation() = inputType and (InputType.TYPE_MASK_CLASS or InputType.TYPE_MASK_VARIATION)
    private fun EditorInfo.learns() = imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0

    private fun assertSecret(info: EditorInfo) {
        assertEquals(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, info.textVariation())
        assertEquals("autocorrect", 0, info.inputType and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT)
        assertTrue("the keyboard may learn the key", !info.learns())
    }

    @Test fun theKeyboardTreatsTheKeyAsAPassword() = assertSecret(openKeyboardOn("API Key"))

    // WHY: with the key made visible it is still a key.
    @Test fun alsoWhileTheKeyIsShown() {
        compose.runOnIdle { form.setApiKey("example"); form.toggleKeyVisible() }
        assertSecret(openKeyboardOn("API Key"))
    }

    // WHY: a server name is ordinary text; suggestions help there.
    @Test fun otherFieldsKeepTheNormalKeyboard() {
        val info = openKeyboardOn("Server name")
        assertNotEquals(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, info.textVariation())
        assertTrue(info.learns())
    }

    // WHY: nobody types a 64 character key. Pasting it, or letting a password manager set it, must work.
    @Test fun theKeyCanBePastedOrFilledIn() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", "pasted-key"))
        openKeyboardOn("API Key")
        field("API Key").performSemanticsAction(SemanticsActions.PasteText)
        compose.waitUntil(5_000) { form.state.value.apiKey == "pasted-key" }
        field("API Key").performTextReplacement("filled-key")
        compose.runOnIdle { assertEquals("filled-key", form.state.value.apiKey) }
    }
}
