package io.github.nofuturekid.nova.ui.screens.overview

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.alerts.StallWatch
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.OverviewCard
import io.github.nofuturekid.nova.data.model.OverviewLayout
import io.github.nofuturekid.nova.data.model.Server
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class OverviewLayoutTest {
    @get:Rule val stallWatch = StallWatch()
    @get:Rule val folder = TemporaryFolder()

    @Test fun unknownAndDuplicateIdsAreIgnoredAndMissingCardsAppended() {
        val layout = OverviewLayout.decode("-memory,legacy,memory,cpu,cpu")
        assertEquals(OverviewCard.Memory, layout.order.first())
        assertEquals(OverviewCard.Cpu, layout.visible.first())
        assertEquals(OverviewCard.entries.size, layout.order.size)
        assertEquals(OverviewCard.entries.toSet(), layout.order.toSet())
        assertEquals(layout, OverviewLayout.decode(layout.encode()))
        assertEquals(OverviewLayout(), OverviewLayout.decode(OverviewCard.entries.joinToString(",") { "-${it.id}" }))
    }

    @Test fun hiddenCardsKeepTheirPlaceAndTheLastCardStaysVisible() {
        val layout = OverviewLayout().move(OverviewCard.Cpu, -1)
        assertEquals(layout, layout.move(OverviewCard.Cpu, -1))
        assertEquals(layout, layout.toggle(OverviewCard.Cpu).toggle(OverviewCard.Cpu))
        val one = layout.order.fold(layout) { current, card -> current.toggle(card) }
        assertEquals(listOf(OverviewCard.System), one.visible)
    }

    @Test fun narrowWindowsAndLargerFontsReduceTheColumnCount() {
        assertEquals(1, overviewColumns(390f, 1f, 12f))
        assertEquals(1, overviewColumns(587f, 1f, 12f))
        assertEquals(2, overviewColumns(588f, 1f, 12f))
        assertEquals(2, overviewColumns(640f, 1f, 12f))
        assertEquals(2, overviewColumns(800f, 1f, 12f))
        assertEquals(1, overviewColumns(800f, 1.4f, 12f))
        assertEquals(2, overviewColumns(983f, 1f, 12f))
        assertEquals(3, overviewColumns(984f, 1f, 12f))
        assertEquals(3, overviewColumns(1200f, 1f, 12f))
        assertEquals(3, overviewColumns(1920f, 1f, 12f))
    }

    @Test fun tabletPortraitFitsTwoColumnsAtEveryDensityAndHonoursLargerText() {
        assertEquals(2, overviewColumns(640f - 2 * 12f, 1f, 8f))
        assertEquals(2, overviewColumns(640f - 2 * 16f, 1f, 11f))
        assertEquals(2, overviewColumns(640f - 2 * 22f, 1f, 15f))
        assertEquals(1, overviewColumns(640f - 2 * 16f, 1.3f, 11f))
        assertEquals(3, overviewColumns(1024f - 2 * 16f, 1f, 11f))
    }

    @Test fun restartResetAndDeleteAreIsolatedByServerId() = runBlocking {
        suspend fun withStore(block: suspend (SettingsStore) -> Unit) {
            val job = Job()
            val ds = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) {
                folder.root.resolve("overview.preferences_pb")
            }
            try { block(SettingsStore(ds)) } finally { job.cancelAndJoin() }
        }
        val a = Server("a", "Tower", "tower", "", "")
        val b = a.copy(id = "b")
        val edited = OverviewLayout().move(OverviewCard.Memory, -2).toggle(OverviewCard.Vms)
        withStore { store ->
            store.setServers(listOf(a, b))
            store.setOverviewLayout(a.id, edited)
        }
        withStore { store ->
            assertEquals(edited, store.overviewLayout(a.id).first())
            assertEquals(OverviewLayout(), store.overviewLayout(b.id).first())
            store.setOverviewLayout(b.id, edited)
            store.setServers(listOf(b))
            store.setOverviewLayout(a.id, edited) // Late callback from the deleted profile.
            store.setServers(listOf(a, b))
            assertEquals(OverviewLayout(), store.overviewLayout(a.id).first())
            assertEquals(edited, store.overviewLayout(b.id).first())
            store.setOverviewLayout(b.id, OverviewLayout())
            assertEquals(OverviewLayout(), store.overviewLayout(b.id).first())
        }
    }
}
