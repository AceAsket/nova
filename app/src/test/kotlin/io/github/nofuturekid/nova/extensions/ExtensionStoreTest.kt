package io.github.nofuturekid.nova.extensions

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.local.ExtensionPreferences
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.OverviewCard
import io.github.nofuturekid.nova.data.model.Server
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ExtensionStoreTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val folder = TemporaryFolder()

    private val a = Server("a", "Tower", "tower", "", "")
    private val b = a.copy(id = "b", name = "Vault")
    private val title = mapOf("en" to "Status")
    private val card = CardManifest(1, "status", title, listOf(MetricRow(title, "cpu.percent")))
    private val external = card.copy(source = "https")
    private val address = "https://sensor.example.org/readings"

    private suspend fun withStore(block: suspend (SettingsStore) -> Unit) =
        withPreferences { block(SettingsStore(it)) }

    private suspend fun withPreferences(block: suspend (DataStore<Preferences>) -> Unit) {
        val job = Job()
        val ds = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
            folder.root.resolve("extensions.preferences_pb")
        }
        try { block(ds) } finally { job.cancelAndJoin() }
    }

    @Test fun installationActivationLayoutAndRemovalSurviveRestart() = runBlocking {
        val key = OverviewCard.extension(card.key)
        withStore { store ->
            store.setServers(listOf(a, b))
            store.installExtension(a.id, card)
            assertTrue(store.extensions(a.id).first().enabled.isEmpty())
            store.enableExtension(a.id, card.key, true)
            val layout = store.overviewLayout(a.id).first().move(key, -8).toggle(key)
            store.setOverviewLayout(a.id, layout)
        }
        withStore { store ->
            assertEquals(ExtensionPreferences(), store.extensions(b.id).first())
            assertEquals(listOf(card), store.extensions(a.id).first().imported)
            assertEquals(setOf(key), store.overviewLayout(a.id).first().hidden)
            store.enableExtension(a.id, card.key, false)
            assertEquals(OverviewCard.entries, store.overviewLayout(a.id).first().visible)
            store.setOverviewLayout(a.id, store.overviewLayout(a.id).first().move(OverviewCard.Cpu, -1))
            store.enableExtension(a.id, card.key, true)
            assertEquals(key, store.overviewLayout(a.id).first().visible.first())
            assertEquals(OverviewCard.Cpu, store.overviewLayout(a.id).first().visible[1])
            store.uninstallExtension(a.id, card.key)
            store.enableExtension(a.id, card.key, true)
            val prefs = store.extensions(a.id).first()
            assertTrue(prefs.imported.isEmpty() && prefs.enabled.isEmpty() && key.id !in prefs.layout.orEmpty())
        }
    }

    @Test fun replacementRequiresNewerRevisionAndDisablesUpdatedCard() = runBlocking {
        withStore { store ->
            store.setServers(listOf(a, b))
            store.installExtension(a.id, card)
            store.enableExtension(a.id, card.key, true)
            assertTrue(runCatching { store.installExtension(a.id, card) }.exceptionOrNull() is IllegalArgumentException)
            assertEquals(setOf(card.key), store.extensions(a.id).first().enabled)
            val update = card.copy(revision = 2)
            store.installExtension(a.id, update)
            assertEquals(ExtensionPreferences(imported = listOf(update)), store.extensions(a.id).first())
            store.enableExtension(b.id, "history", true)
            store.setServers(listOf(b))
            store.enableExtension(a.id, "favorites", true)
            store.setServers(listOf(a, b))
            assertEquals(ExtensionPreferences(), store.extensions(a.id).first())
            assertEquals(setOf("history"), store.extensions(b.id).first().enabled)
        }
    }

    @Test fun dataAddressesSurviveRestartAndStayLocalToTheCardAndServer() = runBlocking {
        val other = external.copy(id = "other")
        withStore { store ->
            store.setServers(listOf(a, b))
            store.installExtension(a.id, external)
            store.installExtension(a.id, other)
            store.installExtension(b.id, external)
            store.setCardAddress(a.id, external, "  $address  ")
            store.setCardAddress(a.id, other, "$address/other")
            store.setCardAddress(b.id, external, "$address/b")
        }
        withStore { store ->
            assertEquals(address, store.cardAddress(a.id, external).first())
            assertEquals("$address/other", store.cardAddress(a.id, other).first())
            assertEquals("$address/b", store.cardAddress(b.id, external).first())
            assertEquals(listOf(other, external), store.extensions(a.id).first().imported)
            store.setCardAddress(a.id, external, null)
            assertEquals("", store.cardAddress(a.id, external).first())
            assertEquals("$address/other", store.cardAddress(a.id, other).first())
            assertEquals("$address/b", store.cardAddress(b.id, external).first())
        }
    }

    @Test fun updatesRemovalsAndLateEditsCannotResurrectAnOldDestination() = runBlocking {
        val newer = external.copy(revision = 2)
        withStore { store ->
            store.setServers(listOf(a))
            store.installExtension(a.id, external)
            store.setCardAddress(a.id, external, address)
            store.installExtension(a.id, newer)
            assertEquals("", store.cardAddress(a.id, external).first())
            assertEquals("", store.cardAddress(a.id, newer).first())
            assertTrue(runCatching { store.setCardAddress(a.id, external, address) }.isFailure)
            store.setCardAddress(a.id, newer, address)
            store.uninstallExtension(a.id, newer.key)
            assertTrue(runCatching { store.setCardAddress(a.id, newer, address) }.isFailure)
            store.installExtension(a.id, newer)
            assertEquals("", store.cardAddress(a.id, newer).first())
            store.setCardAddress(a.id, newer, address)
            store.setServers(emptyList())
            assertTrue(runCatching { store.setCardAddress(a.id, newer, address) }.isFailure)
            store.setServers(listOf(a))
            store.installExtension(a.id, newer)
            assertEquals("", store.cardAddress(a.id, newer).first())
        }
    }

    @Test fun deletingServerClearsOrphanedAddressesAndLeavesSimilarServerIdsAlone() = runBlocking {
        val sibling = b.copy(id = "ab")
        withPreferences { ds ->
            val store = SettingsStore(ds)
            store.setServers(listOf(a, sibling))
            for (server in listOf(a, sibling)) {
                store.installExtension(server.id, external)
                store.setCardAddress(server.id, external, address)
            }
            ds.edit { prefs ->
                prefs[stringSetPreferencesKey("imported_cards_a")] = setOf("""{"schema":999}""")
                prefs[stringPreferencesKey("card_address_a.retired.2")] = "$address/old"
            }
            assertTrue(store.extensions(a.id).first().imported.isEmpty())
            store.setServers(listOf(sibling))
            assertTrue(ds.data.first().asMap().keys.none { it.name.startsWith("card_address_a.") })
            assertEquals(address, store.cardAddress(sibling.id, external).first())
        }
    }

    @Test fun invalidDestinationsLeaveTheLastSavedAddressAlone() = runBlocking {
        val demo = b.copy(isDemo = true)
        withStore { store ->
            store.setServers(listOf(a, demo))
            store.installExtension(a.id, external)
            store.installExtension(demo.id, external)
            store.setCardAddress(a.id, external, address)
            for (url in listOf(
                "http://host", "https://user:pass@host", "$address?token=hidden", "$address#fragment",
                address + "a".repeat(2048), "", "file:///readings",
            )) {
                assertTrue(runCatching { store.setCardAddress(a.id, external, url) }.isFailure)
                assertEquals(address, store.cardAddress(a.id, external).first())
            }
            assertTrue(runCatching { store.setCardAddress(a.id, card, address) }.isFailure)
            assertTrue(runCatching { store.setCardAddress(demo.id, external, address) }.isFailure)
            assertEquals("", store.cardAddress(demo.id, external).first())
        }
    }

    @Test fun limitAppliesOnlyToNewCards() = runBlocking {
        withStore { store ->
            store.setServers(listOf(a))
            repeat(MAX_INSTALLED) { store.installExtension(a.id, card.copy(id = "card$it")) }
            assertTrue(runCatching { store.installExtension(a.id, card) }.exceptionOrNull() is IllegalArgumentException)
            store.installExtension(a.id, card.copy(id = "card0", revision = 2))
            assertEquals(MAX_INSTALLED, store.extensions(a.id).first().imported.size)
        }
    }
}
