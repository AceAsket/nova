package io.github.nofuturekid.nova.data.local

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.model.Server
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class DockerFavoritesStoreTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val folder = TemporaryFolder()

    // Two entries can have different keys for exactly the same server address.
    private val a = Server("a", "Tower", "tower", "https://tower", "https://remote")
    private val b = a.copy(id = "b")
    private lateinit var job: Job
    private lateinit var store: SettingsStore

    @Before fun openStore() {
        job = Job()
        val scope = CoroutineScope(Dispatchers.IO + job)
        store = SettingsStore(PreferenceDataStoreFactory.create(scope = scope) {
            folder.root.resolve("docker.preferences_pb")
        })
    }

    @After fun closeStore() = runBlocking { job.cancelAndJoin() }

    @Test fun exactNamesAreLocalToEachEntryAndSurviveReopening() = runBlocking {
        store.setServers(listOf(a, b))
        store.toggleDockerFavorite(a.id, "plex")
        store.toggleDockerFavorite(a.id, "Plex")
        store.toggleDockerFavorite(a.id, "Plex")
        job.cancelAndJoin()
        openStore()
        assertEquals(mapOf("a" to setOf("plex"), "b" to emptySet<String>()), store.dockerFavorites.first())
    }

    @Test fun deletionForgetsOnlyThatEntryAndALateTapDoesNotRestoreIt() = runBlocking {
        store.setServers(listOf(a, b))
        store.toggleDockerFavorite(a.id, "plex")
        store.toggleDockerFavorite(b.id, "plex")
        store.setServers(listOf(b))
        store.toggleDockerFavorite(a.id, "db")
        store.setServers(listOf(a, b))
        assertEquals(mapOf("a" to emptySet<String>(), "b" to setOf("plex")), store.dockerFavorites.first())
    }

    @Test fun concurrentTogglesDoNotOverwriteOneAnother() = runBlocking {
        store.setServers(listOf(a))
        val names = (1..10).map { "container-$it" }
        names.map { launch { store.toggleDockerFavorite(a.id, it) } }.forEach { it.join() }
        assertEquals(names.toSet(), store.dockerFavorites.first()[a.id])
    }
}
