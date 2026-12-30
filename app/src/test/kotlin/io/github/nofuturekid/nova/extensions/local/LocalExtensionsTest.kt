package io.github.nofuturekid.nova.extensions.local

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.nofuturekid.nova.data.demo.DemoFixtures
import io.github.nofuturekid.nova.data.model.Access
import io.github.nofuturekid.nova.data.model.ContainerStatus
import io.github.nofuturekid.nova.data.model.DiskStatus
import io.github.nofuturekid.nova.data.model.LiveMetrics
import io.github.nofuturekid.nova.data.model.NetworkThroughput
import io.github.nofuturekid.nova.data.repository.ActionFailedException
import io.github.nofuturekid.nova.extensions.ExtensionData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class LocalExtensionsTest {
    private val data = ExtensionData(
        serverId = DemoFixtures.SERVER_ID, isDemo = true, containers = DemoFixtures.containers,
        dockerAccess = Access.Allowed,
    )

    @Test fun temperatureWarningsCoverDisksOutsideTheHottestThreeAndSleepingErrorsStillCount() {
        val drive = DemoFixtures.disks.first()
        val report = summarizeDisks(
            listOf(
                drive.copy(tempC = 99, isSpinning = false, numErrors = 1),
                drive.copy(tempC = 46, numErrors = 2, status = DiskStatus.Error),
                drive.copy(tempC = 52), // global critical threshold is 55
                drive.copy(tempC = 40, criticalC = 40),
                drive.copy(tempC = 44, status = DiskStatus.Error),
            ),
            DemoFixtures.thresholds,
        )
        assertEquals(listOf(52, 46, 44), report.hottest.map { it.first.tempC })
        assertEquals(1, report.sleeping)
        assertEquals(3, report.errors)
        assertEquals(2, report.warnings)
        assertEquals(1, report.critical)
    }

    // WHY (#413): a drive without a reading was listed among the hottest with "0 °C".
    @Test fun anActiveDriveWithoutAReadingIsNeitherHotNorAsleep() {
        val drive = DemoFixtures.disks.first()
        val report = summarizeDisks(listOf(drive.copy(tempC = null), drive.copy(tempC = 29)), DemoFixtures.thresholds)
        assertEquals(listOf(29), report.hottest.map { it.first.tempC })
        assertEquals(0, report.sleeping)
        assertEquals(0, report.warnings + report.critical)
    }

    @Test fun historyKeepsUnknownValuesSeparateFromZeroAndUsesTheHardwareMemoryFallback() {
        val missing = data.sample(0)
        assertEquals(HistoryPoint(0, null, null, null, null), missing)
        val frame = data.copy(
            metrics = LiveMetrics(0.0, 0.0, 8.0, 1.0),
            info = DemoFixtures.info.copy(memTotalGb = 32.0),
            network = NetworkThroughput(123.0, 0.0),
        )
        assertEquals(HistoryPoint(1, 0.0, 25.0, 123.0, 0.0), frame.sample(1))
        assertNull(frame.copy(info = null).sample(2).ram)
        assertNull(frame.copy(network = NetworkThroughput(Double.NaN, 0.0)).sample(3).rx)
    }

    @Test fun onlyChangedDomainsAdvanceHistoryAndReplayedValuesNeverGetFreshTimestamps() {
        val cpu = data.copy(metrics = LiveMetrics(20.0, 8.0, 4.0, 0.0))
        val first = HistorySamples().update(data, cpu, 2_000)
        assertEquals(first, first.update(cpu, cpu, 10_000))
        val both = cpu.copy(network = NetworkThroughput(8.0, 4.0))
        val received = first.update(cpu, both, 12_000)
        assertEquals(listOf(HistoryPoint(2_000, 20.0, 50.0, null, null)), received.system)
        assertEquals(listOf(HistoryPoint(12_000, null, null, 8.0, 4.0)), received.network)
        val changed = both.copy(metrics = cpu.metrics!!.copy(cpuPercent = 30.0))
        val fresh = received.update(both, changed, 14_000)
        assertEquals(received.network, fresh.network)
        assertFalse(fresh.system.last().follows(fresh.system.first()))
        assertEquals(HistorySamples(), fresh.update(changed, changed, 920_000))
    }

    @Test fun historyWindowsUseElapsedTimeAndDoNotBridgeLifecycleGaps() {
        val points = (0..1000).fold(emptyList<HistoryPoint>()) { series, i ->
            series.appendSample(data.sample(i.toLong() * SAMPLE_MS))
        }
        assertEquals(451, points.size)
        assertEquals(151, points.within(5).size)
        assertEquals(31, points.within(1).size)
        val last = points.last()
        val resumed = data.sample(last.timeMs + 901_000)
        assertFalse(resumed.follows(last))
        assertTrue(last.follows(points[points.lastIndex - 1]))
        assertEquals(listOf(resumed), points.appendSample(resumed))
    }

    @Test fun batchFollowsLabelsAndAccessAndNeverStopsAPausedContainer() {
        val containers = DemoFixtures.containers.map {
            if (it.name == "plex") it.copy(status = ContainerStatus.Paused) else it
        }
        val current = data.copy(containers = containers)
        assertNull(current.plan(null, ProjectOperation.Stop))
        assertNull(current.plan(" ", ProjectOperation.Stop))
        assertNull(current.copy(dockerAccess = Access.Denied).plan("media", ProjectOperation.Stop))
        assertNull(current.copy(containers = null).plan("media", ProjectOperation.Start))
        assertEquals(listOf("plex", "jellyfin"), current.plan("media", ProjectOperation.Start)?.targets?.map { it.name })
        assertEquals(listOf("sonarr", "radarr"), current.plan("media", ProjectOperation.Stop)?.targets?.map { it.name })
    }

    @Test fun unknownAccessAllowsAConfirmedActionAndIdentifiesTheFailedTarget() = runTest {
        val unknown = data.copy(dockerAccess = Access.Unknown)
        val batch = checkNotNull(unknown.plan("media", ProjectOperation.Stop))
        val sent = mutableListOf<String>()
        val result = batch.execute({ unknown }) {
            sent += it.name
            if (it.name == "sonarr") throw ActionFailedException("Docker refused the request")
        }
        assertEquals(listOf("plex", "sonarr"), sent)
        assertEquals(BatchResult.Failed("sonarr", "Docker refused the request"), result)
    }

    @Test fun changedTargetsOrProfileInvalidateAConfirmation() = runTest {
        val batch = checkNotNull(data.plan("media", ProjectOperation.Stop))
        val moved = DemoFixtures.containers.map { if (it.name == "sonarr") it.copy(composeProject = "other") else it }
        for (next in listOf(data.copy(serverId = "other"), data.copy(containers = moved))) {
            assertEquals(BatchResult.Changed, batch.execute({ next }) { error("Unexpected dispatch") })
        }
    }

    @Test fun permissionLossAndFailedRequestsStopTheRestOfTheBatch() = runTest {
        val batch = checkNotNull(data.plan("media", ProjectOperation.Stop))
        var current = data
        val dispatched = mutableListOf<String>()
        val changed = batch.execute({ current }) {
            dispatched += it.name
            current = data.copy(dockerAccess = Access.Denied)
        }
        assertEquals(BatchResult.Changed, changed)
        assertEquals(listOf("plex"), dispatched)
        dispatched.clear()
        val failed = batch.execute({ data }) {
            dispatched += it.name
            throw IllegalStateException()
        }
        assertEquals(BatchResult.Failed("plex", null), failed)
        assertEquals(listOf("plex"), dispatched)
    }

    @Test fun updatedStatusForAnEarlierTargetDoesNotCancelUnchangedTargets() = runTest {
        val batch = checkNotNull(data.plan("media", ProjectOperation.Stop))
        var current = data
        val result = batch.execute({ current }) { target ->
            current = current.copy(containers = current.containers?.map {
                if (it.id == target.id) it.copy(status = ContainerStatus.Exited) else it
            })
        }
        assertEquals(BatchResult.Finished, result)
        assertNull(current.plan("media", ProjectOperation.Stop))
    }

    @Test(expected = CancellationException::class)
    fun cancellationPropagates() = runTest {
        checkNotNull(data.plan("media", ProjectOperation.Stop)).execute({ data }) { throw CancellationException() }
    }
}
