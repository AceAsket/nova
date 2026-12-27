package io.github.nofuturekid.nova.data.alerts

import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.NovaApp
import io.github.nofuturekid.nova.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class ChannelLocalizationTest {
    private val app = ApplicationProvider.getApplicationContext<NovaApp>()
    private val manager = app.getSystemService(NotificationManager::class.java)

    @Test fun startupRefreshRenamesAnOldChannelWithoutCreatingItsSibling() {
        manager.createNotificationChannel(
            NotificationChannel(WARNINGS_CHANNEL_ID, "Old name", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Old description"
            },
        )

        app.alertNotifier.refreshExistingChannels()

        val warnings = manager.getNotificationChannel(WARNINGS_CHANNEL_ID)
        assertEquals("Server warnings", warnings.name.toString())
        assertEquals("Warnings from your servers", warnings.description)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, warnings.importance)
        assertNull(manager.getNotificationChannel(ALERTS_CHANNEL_ID))
    }

    @Test fun languageChangeUpdatesBothLabelsAndDescriptionsWithoutUnblockingAlerts() {
        manager.createNotificationChannel(
            NotificationChannel(ALERTS_CHANNEL_ID, "Server alerts", NotificationManager.IMPORTANCE_NONE),
        )
        app.alertNotifier.ensureChannels()

        try {
            changeLanguage("+ru-rRU")
            val alerts = manager.getNotificationChannel(ALERTS_CHANNEL_ID)
            val warnings = manager.getNotificationChannel(WARNINGS_CHANNEL_ID)
            assertEquals("Тревоги сервера", alerts.name.toString())
            assertEquals("Предупреждения сервера", warnings.name.toString())
            assertEquals(app.getString(R.string.channel_alerts_description), alerts.description)
            assertEquals(app.getString(R.string.channel_warnings_description), warnings.description)
            val hint = app.getString(R.string.channels_blocked)
            assertTrue(hint.contains(alerts.name) && hint.contains(warnings.name))
            assertTrue(app.alertNotifier.blockedChannel())
        } finally {
            changeLanguage("+en-rUS")
        }

        assertEquals("Server alerts", manager.getNotificationChannel(ALERTS_CHANNEL_ID).name.toString())
        assertEquals("Server warnings", manager.getNotificationChannel(WARNINGS_CHANNEL_ID).name.toString())
        assertTrue(app.alertNotifier.blockedChannel())
    }

    private fun changeLanguage(qualifiers: String) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        app.onConfigurationChanged(app.resources.configuration)
    }
}
