package io.github.nofuturekid.nova.data.connection

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.Server
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class WakeOnLanTest {
    @get:Rule val folder = TemporaryFolder()
    @get:Rule val stallWatch = StallWatch()

    private val a = Server("a", "Tower", "tower", "https://tower", "")
    private val b = a.copy(id = "b")
    private val demo = a.copy(id = "demo", isDemo = true)
    private val mac = "00:11:22:33:44:55"

    private suspend fun withStore(block: suspend (SettingsStore) -> Unit) {
        val job = Job()
        try {
            val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
                File(folder.root, "wake.preferences_pb")
            }
            block(SettingsStore(store))
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test fun onlyExplicitRequestsForSavedRealServersCanSend() = runBlocking {
        var sends = 0
        withStore { settings ->
            settings.setServers(listOf(a, b, demo))
            val wake = WakeOnLan(settings) { sends++; true }
            assertFalse(wake.save(demo.id, mac))
            assertFalse(wake.save(b.id, "invalid"))
            assertTrue(wake.save(a.id, "001122334455"))
            assertEquals(0, sends)
        }
        withStore { settings ->
            val wake = WakeOnLan(settings) { sends++; true }
            assertEquals(mapOf(a.id to mac), wake.addresses.first())
            assertEquals(WakeResult.Failed, wake.send(demo.id, mac))
            assertEquals(WakeResult.Failed, wake.send(b.id, mac))
            assertEquals(WakeResult.Failed, wake.send(a.id, "00:11:22:33:44:00"))
            assertEquals(WakeResult.Sent, wake.send(a.id, mac))
            assertTrue(wake.save(b.id, mac))
            settings.setServers(listOf(b, demo))
            assertFalse(wake.save(a.id, mac))
            assertEquals(WakeResult.Failed, wake.send(a.id, mac))
            settings.setServers(listOf(a, b))
            assertEquals(mapOf(b.id to mac), wake.addresses.first())
            assertTrue(wake.save(b.id, null))
            assertTrue(wake.addresses.first().isEmpty())
            assertEquals(1, sends)
        }
    }

    @Test fun noLanAndTransmissionErrorsAreReportedWithoutRetries() = runBlocking {
        withStore { settings ->
            settings.setServers(listOf(a))
            settings.setWakeAddress(a.id, mac)
            var attempts = 0
            val wake = WakeOnLan(settings) {
                when (++attempts) {
                    1 -> false
                    2 -> throw IOException()
                    else -> throw SecurityException()
                }
            }
            assertEquals(WakeResult.NoLan, wake.send(a.id, mac))
            assertEquals(WakeResult.Failed, wake.send(a.id, mac))
            assertEquals(WakeResult.Failed, wake.send(a.id, mac))
            assertEquals(3, attempts)
        }
    }
}
