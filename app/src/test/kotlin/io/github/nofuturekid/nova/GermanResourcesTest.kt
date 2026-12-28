package io.github.nofuturekid.nova

import android.app.NotificationManager
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.alerts.ALERTS_CHANNEL_ID
import io.github.nofuturekid.nova.data.alerts.AlertNotifier
import io.github.nofuturekid.nova.data.alerts.AlertScheduler
import io.github.nofuturekid.nova.data.alerts.SettingsAlertStateStore
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.alerts.WARNINGS_CHANNEL_ID
import io.github.nofuturekid.nova.data.alerts.foldedSummaryText
import io.github.nofuturekid.nova.data.api.ApolloClientFactory
import io.github.nofuturekid.nova.data.demo.DemoFixtures
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.ArrayState
import io.github.nofuturekid.nova.data.model.AttentionSnapshot
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.ParityCheck
import io.github.nofuturekid.nova.data.model.attentionItems
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.data.repository.UnraidRepository
import io.github.nofuturekid.nova.ui.nav.SheetTarget
import io.github.nofuturekid.nova.ui.screens.NoServerState
import io.github.nofuturekid.nova.ui.screens.main.connectionLabel
import io.github.nofuturekid.nova.ui.screens.overview.arrayFigures
import io.github.nofuturekid.nova.ui.screens.overview.cpuValue
import io.github.nofuturekid.nova.ui.screens.server.AddEditServerSheet
import io.github.nofuturekid.nova.ui.screens.server.AddEditServerViewModel
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import io.github.nofuturekid.nova.ui.util.durationLabel
import io.github.nofuturekid.nova.ui.util.formatBytesPerSec
import io.github.nofuturekid.nova.ui.util.notificationSummary
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "de-rDE-w360dp-h720dp")
class GermanResourcesTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    // WHY (#396): the library's German says "Tabelle schließen" (close table) for a bottom sheet. The app
    // overrides the library's string by its name, which a library update could rename.
    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    @Test fun closingASheetIsNotCalledClosingATable() {
        compose.setContent {
            UnraidTheme { androidx.compose.material3.ModalBottomSheet(onDismissRequest = {}) { androidx.compose.material3.Text("x") } }
        }
        compose.onNodeWithContentDescription("Ansicht schließen").assertExists()
        compose.onNodeWithContentDescription("Tabelle schließen").assertDoesNotExist()
    }

    @Test fun firstLaunchUsesGerman() {
        compose.setContent { UnraidTheme { NoServerState(onAdd = {}) } }
        compose.onNodeWithText("Kein Server eingerichtet").assertIsDisplayed()
        compose.onNodeWithText("Server hinzufügen").assertIsDisplayed()
    }

    @Test fun countsUseGermanPluralRules() {
        fun count(id: Int, n: Int) = appResources.getQuantityString(id, n, n)
        assertEquals("0 Laufwerke", count(R.plurals.disk_count, 0))
        assertEquals("1 Laufwerk", count(R.plurals.disk_count, 1))
        assertEquals("21 Laufwerke", count(R.plurals.disk_count, 21))
        assertEquals("1 ungelesener Alarm", count(R.plurals.unread_alerts, 1))
        assertEquals("2 ungelesene Alarme", count(R.plurals.unread_alerts, 2))
        assertEquals("1 Alarm · 0 Warnungen · 2 Infos", notificationSummary(1, 0, 2))
        assertEquals("und 3 weitere auf Tower", foldedSummaryText("Tower", 3))
    }

    // WHY: German writes a decimal comma and a space before the percent sign; that space must not end a line.
    @Test fun numbersAndUnitsAreGerman() {
        assertEquals("3,3 kB/s", formatBytesPerSec(3300.0))
        assertEquals("23,8\u00A0%", cpuValue(23.8))
        val full = arrayFigures(DemoFixtures.array.copy(totalTb = 30.0, usedTb = 15.0))
        assertEquals("15,0 / 30 TB belegt", "${full.usedText} ${full.totalText}")
        assertEquals("50\u00A0% belegt", full.percentText)
        assertEquals("15,0 TB frei", full.freeText)
        assertEquals("3 Tg. 4 Std.", durationLabel(Duration.ofHours(76)))
        val checking = DemoFixtures.array.copy(state = ArrayState.Parity, parity = ParityCheck(0.42f, 187.0, paused = false))
        assertEquals("42\u00A0% erledigt.", attentionItems(AttentionSnapshot(checking, null, null)).single().detail)
        assertEquals("Kein Server", connectionLabel(DomainState.NoServer, ConnectionMode.Local))
    }

    // WHY: the hint names the two channels as Android lists them; a different word would send the user searching.
    @Test fun channelsAreGermanAndNamedInTheHint() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AlertNotifier(context).ensureChannels()
        val manager = context.getSystemService(NotificationManager::class.java)
        val alerts = manager.getNotificationChannel(ALERTS_CHANNEL_ID).name.toString()
        val warnings = manager.getNotificationChannel(WARNINGS_CHANNEL_ID).name.toString()
        assertEquals("Serveralarme", alerts)
        assertEquals("Serverwarnungen", warnings)
        val hint = appResources.getString(R.string.channels_blocked)
        assertTrue(hint, "„$alerts“" in hint && "„$warnings“" in hint)
    }

    // WHY (#327): the result was worded once and kept, so it stayed in the old language while the form was open.
    @Test fun aTestResultFollowsALanguageChangeWhileTheFormIsOpen() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsStore(context)
        val alerts = AlertScheduler(context, settings, SettingsAlertStateStore(settings), AlertNotifier(context))
        val servers = ServerRepository(settings, ApiKeyStore(context), alerts)
        val form = AddEditServerViewModel(servers, UnraidRepository(servers, ApolloClientFactory()))
        val target = SheetTarget(null)
        fun show() = compose.runOnUiThread {
            compose.activity.setContent {
                UnraidTheme { AddEditServerSheet(target = target, onDismiss = {}, onSaved = {}, onDeleted = {}, vm = form) }
            }
        }
        show()
        compose.runOnIdle {
            form.setLocalHost("192.0.2.10")
            form.testLocal() // Without a key it fails at once and asks for one.
        }
        compose.onNodeWithText("Gib zuerst den API-Key ein").performScrollTo().assertIsDisplayed()
        try {
            RuntimeEnvironment.setQualifiers("+en-rUS")
            show()
            compose.onNodeWithText("Enter the API key first").performScrollTo().assertIsDisplayed()
        } finally {
            RuntimeEnvironment.setQualifiers("+de-rDE")
        }
    }
}
