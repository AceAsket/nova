package io.github.nofuturekid.nova

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.alerts.foldedSummaryText
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.ui.screens.NoServerState
import io.github.nofuturekid.nova.ui.screens.main.connectionLabel
import io.github.nofuturekid.nova.ui.screens.overview.cpuValue
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import io.github.nofuturekid.nova.ui.util.formatBytesPerSec
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "ru-rRU-w360dp-h720dp")
class RussianResourcesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun firstLaunchUsesRussian() {
        compose.setContent { UnraidTheme { NoServerState(onAdd = {}) } }
        compose.onNodeWithText("Нет настроенных серверов").assertIsDisplayed()
        compose.onNodeWithText("Добавить сервер").assertIsDisplayed()
    }

    @Test fun countsUseRussianPluralRules() {
        val examples = mapOf(0 to "дисков", 1 to "диск", 2 to "диска", 5 to "дисков",
            11 to "дисков", 12 to "дисков", 21 to "диск", 22 to "диска", 111 to "дисков")
        for ((n, noun) in examples) {
            assertEquals("$n $noun", appResources.getQuantityString(R.plurals.disk_count, n, n))
        }
    }

    @Test fun backgroundAndFormattingUseRussianToo() {
        assertEquals("и ещё 3 события на Tower", foldedSummaryText("Tower", 3))
        assertEquals("3,3 КБ/с", formatBytesPerSec(3300.0))
        assertEquals("23,8%", cpuValue(23.8))
        assertEquals("Свободно 15,0 ТБ", appResources.getString(R.string.tb_free, 15.0))
        assertEquals("Нет сервера", connectionLabel(DomainState.NoServer, ConnectionMode.Local))
        assertEquals("Занято 52%", appResources.getString(R.string.used_percent, 52))
    }
}
