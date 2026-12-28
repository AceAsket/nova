package io.github.nofuturekid.nova.ui.screens.server

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.alerts.AlertNotifier
import io.github.nofuturekid.nova.data.alerts.AlertScheduler
import io.github.nofuturekid.nova.data.alerts.SettingsAlertStateStore
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.api.ApolloClientFactory
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.local.FakeAndroidKeyStore
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.data.repository.UnraidRepository
import io.github.nofuturekid.nova.ui.nav.ServerSheetViewModel
import io.github.nofuturekid.nova.ui.nav.SheetTarget
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What Save and Delete of the server form write, and to which server, when taps and openings overlap. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ServerFormWriteTest {
    @get:Rule val stallWatch = StallWatch()

    private lateinit var servers: ServerRepository
    private lateinit var form: AddEditServerViewModel
    private val a = Server("write-a", "Write A", "a.example", "https://a.example", "")
    private val b = Server("write-b", "Write B", "b.example", "https://b.example", "")

    @Before fun setUp() {
        FakeAndroidKeyStore.install()
        setUpForm()
        runBlocking { for (s in listOf(a, b)) servers.upsert(s, apiKey = "example") }
    }

    private fun setUpForm() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsStore(ctx)
        servers = ServerRepository(
            store, ApiKeyStore(ctx), AlertScheduler(ctx, store, SettingsAlertStateStore(store), AlertNotifier(ctx)),
        )
        form = AddEditServerViewModel(servers, UnraidRepository(servers, ApolloClientFactory()))
    }

    /** From here on no key can be stored: the phone's key storage is gone and nothing of it is in memory. */
    private fun breakTheKeyStorage() {
        FakeAndroidKeyStore.uninstall()
        setUpForm()
    }

    @After fun tearDown() {
        until { !form.writing.value }
        runBlocking { stored().forEach { servers.delete(it.id) } }
        FakeAndroidKeyStore.uninstall()
    }

    // The stored servers outlive a test class: look only at the ones of this one.
    private fun stored() = runBlocking { servers.servers.first() }.filter { it.name.startsWith("Write") }
    private fun names() = stored().map { it.name }.sorted()

    private fun until(cond: () -> Boolean) {
        val end = System.nanoTime() + 10_000_000_000
        while (!cond()) {
            assertTrue("timed out", System.nanoTime() < end)
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
    }

    /** Until nothing is being written, plus the time a write that should not have started would take. */
    private fun settle() {
        until { !form.writing.value }
        val quiet = System.nanoTime() + 500_000_000
        until { System.nanoTime() > quiet && !form.writing.value }
    }

    private fun open(server: Server?) = SheetTarget(server).also { target ->
        form.open(target)
        until { form.state.value.name == server?.name.orEmpty() && form.state.value.apiKey.isBlank() == (server == null) }
    }

    // WHY: a new server gets its id when it is stored, so two saves are two entries.
    @Test fun tappingSaveTwiceAddsOneServer() {
        val target = open(null)
        form.setName("Write new"); form.setLocalHost("new.example"); form.setApiKey("example")
        var closed = 0
        repeat(2) { form.save(target) { closed++ } }
        settle()
        // The button is still there until the next frame.
        form.save(target) { closed++ }
        settle()
        assertEquals(listOf("Write A", "Write B", "Write new"), names())
        assertEquals(1, closed)
    }

    // WHY: the two would change the stored list at the same time, and the one that ends last would win.
    @Test fun deleteDoesNothingWhileASaveRuns() {
        val target = open(a)
        form.setName("Write A2")
        var closed = 0
        form.save(target) { closed++ }
        form.delete(target) { closed++ }
        settle()
        assertEquals(listOf("Write A2", "Write B"), names())
        assertEquals(1, closed)
    }

    // WHY: a button of a form that is no longer the open one must not write the new form's input anywhere.
    @Test fun onlyTheOpenFormCanWrite() {
        val old = open(a)
        open(b)
        form.save(old) {}
        form.delete(old) {}
        until { !form.writing.value }
        assertEquals(listOf("Write A", "Write B"), names())
        assertEquals("https://a.example", stored().single { it.id == a.id }.localUrl)
    }

    // WHY: a save ends after its form was closed and another opened. It must neither close nor mark that one.
    @Test fun aLateEndOfASaveLeavesTheNextFormAlone() {
        val sheets = ServerSheetViewModel()
        sheets.open(a)
        val first = sheets.target.value!!
        breakTheKeyStorage()
        form.open(first)
        until { form.state.value.name == a.name }
        form.setApiKey("example")
        form.save(first) {}
        form.open(SheetTarget(null))
        until { !form.writing.value }
        assertNull(form.state.value.saveError)

        sheets.open(b)
        val second = sheets.target.value!!
        sheets.close(first)
        assertSame(second, sheets.target.value)
        sheets.close(second)
        assertNull(sheets.target.value)
    }

    // WHY: blocking a second save must not block the way out of a failed one.
    @Test fun aFailedSaveCanBeRepeatedAfterResettingTheKeyStorage() {
        breakTheKeyStorage()
        val target = SheetTarget(a)
        form.open(target)
        until { form.state.value.name == a.name }
        form.setApiKey("example")
        form.setName("Write A2")
        form.save(target) {}
        until { !form.writing.value }
        assertNotNull(form.state.value.saveError)
        FakeAndroidKeyStore.install()
        var closed = false
        form.confirmKeyReset(target) { closed = true }
        until { closed }
        assertEquals(listOf("Write A2", "Write B"), names())
    }
}
