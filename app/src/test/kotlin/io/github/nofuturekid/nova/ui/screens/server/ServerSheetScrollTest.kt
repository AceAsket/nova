package io.github.nofuturekid.nova.ui.screens.server

import android.content.Context
import android.view.View
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.apollographql.apollo.ApolloClient
import com.apollographql.apollo.api.http.HttpRequest
import com.apollographql.apollo.api.http.HttpResponse
import com.apollographql.apollo.network.http.HttpEngine
import io.github.nofuturekid.nova.data.alerts.AlertNotifier
import io.github.nofuturekid.nova.data.alerts.AlertScheduler
import io.github.nofuturekid.nova.data.alerts.SettingsAlertStateStore
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.api.ApolloClientFactory
import io.github.nofuturekid.nova.data.api.TlsTrust
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.local.FakeAndroidKeyStore
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.data.repository.UnraidRepository
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.IOException

/**
 * WHY (#379): on a 1080x2160 phone the filled-in sheet was taller than the screen and did not scroll, so
 * a server could be neither saved nor deleted by touch. This is the tallest state a user meets: both
 * addresses, a stored certificate, the key hint and two finished connection tests.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS-w360dp-h720dp-xxhdpi")
class ServerSheetScrollTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val compose = createComposeRule()

    private lateinit var servers: ServerRepository
    private lateinit var form: AddEditServerViewModel
    private var saved = false
    private var deleted = false
    private var dismissed = false

    private val tower = Server(
        "tower", "Tower", "tower.example", "https://tower.example", "https://remote.example", trustSelfSignedLocal = true,
    )

    @Before fun openTheTallSheet() {
        FakeAndroidKeyStore.install()
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(ctx)
        servers = ServerRepository(
            store, ApiKeyStore(ctx), AlertScheduler(ctx, store, SettingsAlertStateStore(store), AlertNotifier(ctx)),
        )
        runBlocking { servers.upsert(tower, apiKey = "example", localCertPin = "AA:BB") }
        val offline = object : HttpEngine {
            override suspend fun execute(request: HttpRequest): HttpResponse = throw IOException("No route to host")
            override fun close() = Unit
        }
        val factory = object : ApolloClientFactory() {
            override fun build(baseUrl: String, apiKey: String, trust: TlsTrust) =
                ApolloClient.Builder().serverUrl("$baseUrl/graphql").httpEngine(offline).build()
        }
        form = AddEditServerViewModel(servers, UnraidRepository(servers, factory))
        compose.setContent {
            UnraidTheme {
                AddEditServerSheet(
                    server = tower, onDismiss = { dismissed = true }, onSaved = { saved = true },
                    onDeleted = { deleted = true }, vm = form,
                )
            }
        }
        until { form.state.value.hasStoredPin && form.state.value.apiKey.isNotBlank() }
        compose.runOnIdle { form.testLocal(); form.testRemote() }
        until { form.state.value.localTest == TestState.Fail && form.state.value.remoteTest == TestState.Fail }
        button("Save").assertIsNotDisplayed() // otherwise this window proves nothing
    }

    @After fun tearDown() {
        runBlocking { servers.delete(tower.id) }
        FakeAndroidKeyStore.uninstall()
    }

    private fun until(what: () -> Boolean) = compose.waitUntil(10_000) { compose.waitForIdle(); what() }
    private fun button(label: String) = compose.onNodeWithText(label)

    // The stored servers outlive a test class, so entries of other tests may be there too: look only at this one.
    private fun storedName() = runBlocking { servers.servers.first().find { it.id == tower.id }?.name }

    @Test fun saveIsReachableAndSaves() {
        compose.runOnIdle { form.setName("Renamed") }
        button("Save").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        until { saved }
        assertEquals("Renamed", storedName())
    }

    @Test fun deleteIsReachableAndDeletes() {
        button("Delete").performScrollTo().assertIsDisplayed().performClick()
        until { deleted }
        assertNull(storedName())
    }

    @Test fun bothConnectionTestsAreReachable() {
        val results = compose.onAllNodesWithText("Failed to connect")
        results.assertCountEquals(2)
        repeat(2) { results[it].performScrollTo().assertIsDisplayed() }
    }

    // WHY: the sheet itself reacts to vertical drags. Reaching the buttons and going back up must
    // scroll the form; it must not pull the sheet closed and throw away what was typed.
    @Test fun aFingerScrollsToTheButtonsAndBackWithoutClosingTheSheet() {
        val sheet = compose.onNode(isDialog())
        swipeUntilShown("Save") { sheet.performTouchInput { swipeUp(centerY, centerY - 600f) } }
        button("Delete").assertIsDisplayed()
        swipeUntilShown("Edit server") { sheet.performTouchInput { swipeDown(centerY, centerY + 600f) } }
        assertFalse("the drag closed the sheet", dismissed)
    }

    private fun swipeUntilShown(label: String, swipe: () -> Unit) {
        repeat(8) { if (!button(label).isDisplayed()) { swipe(); compose.waitForIdle() } }
        button(label).assertIsDisplayed()
    }

    // WHY: with the keyboard open less than half of the window is left; the buttons must come to rest
    // above it, not behind it.
    @Test fun theButtonsStayAboveTheKeyboard() {
        val keyboard = 300
        val root = ShadowDialog.getShownDialogs().last().window!!.decorView
        compose.runOnIdle { openKeyboard(root, keyboard * 3) }
        for (label in listOf("Save", "Delete")) {
            button(label).performScrollTo().assertIsDisplayed()
            assertTrue("$label is behind the keyboard: ${button(label).bottom()}", button(label).bottom() <= (720 - keyboard).dp)
        }
    }

    private fun SemanticsNodeInteraction.bottom() = getBoundsInRoot().bottom

    private fun openKeyboard(view: View, heightPx: Int) {
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, heightPx))
            .setVisible(WindowInsetsCompat.Type.ime(), true)
            .build()
        ViewCompat.dispatchApplyWindowInsets(view, insets)
    }
}
