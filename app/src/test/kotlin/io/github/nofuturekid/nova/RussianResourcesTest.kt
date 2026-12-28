package io.github.nofuturekid.nova

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.alerts.AlertNotifier
import io.github.nofuturekid.nova.data.alerts.AlertScheduler
import io.github.nofuturekid.nova.data.alerts.SettingsAlertStateStore
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.alerts.foldedSummaryText
import io.github.nofuturekid.nova.data.api.ApolloClientFactory
import io.github.nofuturekid.nova.data.demo.DemoFixtures
import io.github.nofuturekid.nova.data.demo.DemoState
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.NotifType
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
import io.github.nofuturekid.nova.ui.util.formatBytesPerSec
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "ru-rRU-w360dp-h720dp")
class RussianResourcesTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val compose = createComposeRule()

    @Test fun firstLaunchUsesRussian() {
        compose.setContent { UnraidTheme { NoServerState(onAdd = {}) } }
        compose.onNodeWithText("Нет настроенных серверов").assertIsDisplayed()
        compose.onNodeWithText("Добавить сервер").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "ru-rRU-w1024dp-h640dp-land-400dpi")
    fun serverActionsAreReachableInLandscape() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = SettingsStore(context)
        val alerts = AlertScheduler(context, settings, SettingsAlertStateStore(settings), AlertNotifier(context))
        val servers = ServerRepository(settings, ApiKeyStore(context), alerts)
        val target = SheetTarget(null)
        val vm = AddEditServerViewModel(servers, UnraidRepository(servers, ApolloClientFactory()))
        compose.setContent {
            UnraidTheme {
                AddEditServerSheet(target = target, onDismiss = {}, onSaved = {}, onDeleted = {}, vm = vm)
            }
        }
        compose.runOnIdle {
            vm.setName("Tower")
            vm.setLocalHost("192.0.2.10")
            vm.setApiKey("example")
        }
        compose.onNodeWithText("Проверить локальное подключение").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Сохранить").performScrollTo().assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("Отмена").assertIsDisplayed()
    }

    @Test fun changingLanguageKeepsTheDemoArchiveAndUpdatesItsText() {
        val demo = DemoState().archiveNotification("n1")
        assertEquals("Сегодня, 09:14", demo.notifications().archived.first().formattedTimestamp)
        try {
            RuntimeEnvironment.setQualifiers("+en-rUS")
            val archived = demo.notifications().archived.first()
            assertEquals("n1", archived.id)
            assertEquals(NotifType.Archive, archived.type)
            assertEquals("Today 09:14", archived.formattedTimestamp)
            assertEquals("Unraid Status", demo.notifications().unread.first().title)
        } finally {
            RuntimeEnvironment.setQualifiers("+ru-rRU")
        }
        assertEquals("Состояние Unraid", demo.notifications().unread.first().title)
    }

    @Test fun countsUseRussianPluralRules() {
        val examples = mapOf(0 to "дисков", 1 to "диск", 2 to "диска", 5 to "дисков",
            11 to "дисков", 12 to "дисков", 21 to "диск", 22 to "диска", 111 to "дисков")
        for ((n, noun) in examples) {
            assertEquals("$n $noun", appResources.getQuantityString(R.plurals.disk_count, n, n))
        }
    }

    @Test fun arrayCapacityUsesRussianUnits() {
        fun capacity(total: Double) = arrayFigures(DemoFixtures.array.copy(totalTb = total, usedTb = total / 2))
        val small = capacity(0.256)
        assertEquals("128 из 256 ГБ", "${small.usedText} ${small.totalText}")
        assertEquals("Свободно 128 ГБ", small.freeText)
        assertEquals("из 256 МБ", capacity(0.000256).totalText)
        assertEquals("Свободно 15,0 ТБ", capacity(30.0).freeText)
    }

    @Test fun backgroundAndFormattingUseRussianToo() {
        assertEquals("и ещё 3 события на Tower", foldedSummaryText("Tower", 3))
        assertEquals("3,3 КБ/с", formatBytesPerSec(3300.0))
        assertEquals("23,8%", cpuValue(23.8))
        assertEquals("Нет сервера", connectionLabel(DomainState.NoServer, ConnectionMode.Local))
        assertEquals("Занято 52%", appResources.getString(R.string.used_percent, 52))
    }
}
