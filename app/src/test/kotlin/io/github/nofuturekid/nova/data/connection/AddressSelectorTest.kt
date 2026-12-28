package io.github.nofuturekid.nova.data.connection

import io.github.nofuturekid.nova.data.local.ServerSnapshot
import io.github.nofuturekid.nova.data.model.AutoStatus
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.Server
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WHY (#326, ADR-0053): automatic mode has to follow the user from home to elsewhere and back without
 * being told, must not jump between the addresses on one lost packet, and must not keep the phone busy.
 * Driven on the virtual clock with a fake network; the probe itself is tested in [LocalProbeTest].
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AddressSelectorTest {
    private val tower = Server("tower", "Tower", "tower", "https://tower.example", "https://remote.example")
    private val home = NetworkId(1, setOf(1))
    private val away = NetworkId(2, setOf(0))

    private inner class World(test: TestScope, start: NetworkId? = home) {
        val snapshots = MutableStateFlow(snapshot(tower))
        val foreground = MutableStateFlow(true)
        val network = MutableStateFlow(start)
        var answer: (LocalTarget) -> ProbeAnswer = { ProbeAnswer.Answers }
        var probeMs = 100L
        val probes = mutableListOf<LocalTarget>()
        val selector = AddressSelector(
            test.backgroundScope, snapshots, foreground, network,
            probe = { probes += it; delay(probeMs); answer(it) },
            now = { test.currentTime },
        )
        val seen = mutableListOf<AutoStatus>()

        init { test.backgroundScope.launch { selector.status(target(tower)).collect { seen += it } } }
        val status get() = seen.last()
        fun silent() { answer = { ProbeAnswer.Silent } }
        fun answers() { answer = { ProbeAnswer.Answers } }
    }

    private fun snapshot(server: Server, automatic: Boolean = true) =
        ServerSnapshot(listOf(server), server.id, ConnectionMode.Remote, emptyMap(), automatic)

    private fun target(server: Server) = server.localTarget(null)!!

    private fun TestScope.pass(ms: Long) { advanceTimeBy(ms); runCurrent() }

    @Test fun theLocalAddressIsUsedWhenItAnswers() = runTest {
        val w = World(this)
        runCurrent()
        assertEquals("nothing may be claimed before the first answer", AutoStatus.Checking, w.status)
        pass(150)
        assertEquals(AutoStatus.Local, w.status)
    }

    @Test fun theRemoteAddressIsUsedWhenTheLocalOneIsSilentOrUnknown() = runTest {
        for ((answer, status) in listOf(ProbeAnswer.Silent to AutoStatus.Remote, ProbeAnswer.NotTrusted to AutoStatus.LocalNotTrusted)) {
            val w = World(this)
            w.answer = { answer }
            pass(150)
            assertEquals(status, w.status)
            assertEquals("one probe decides at the start, or it takes twice as long to see anything", 1, w.probes.size)
        }
    }

    // WHY: without any network the first decision must still come, or the app would stay on "Automatic" for ever.
    @Test fun aStartWithoutANetworkStillDecides() = runTest {
        val w = World(this, start = null)
        w.silent()
        pass(150)
        assertEquals(AutoStatus.Remote, w.status)
        w.network.value = home; w.answers()
        pass(1_200)
        assertEquals(AutoStatus.Local, w.status)
    }

    @Test fun aNetworkChangeIsFollowedAwayAndBackHome() = runTest {
        val w = World(this)
        pass(150)
        w.silent(); w.network.value = away
        pass(1_200)
        assertEquals("one failed probe is enough on another network", AutoStatus.Remote, w.status)
        // Back within the hold time: that one is only for the network on which local was given up.
        w.answers(); w.network.value = home
        pass(1_200)
        assertEquals(listOf(AutoStatus.Checking, AutoStatus.Local, AutoStatus.Remote, AutoStatus.Local), w.seen)
    }

    // WHY: an always-on VPN stays the same network when the phone comes home; only its transports change.
    @Test fun wifiUnderAVpnCountsAsANetworkChange() = runTest {
        val w = World(this, start = NetworkId(7, setOf(0, 4)))
        w.silent()
        pass(150)
        w.answers(); w.network.value = NetworkId(7, setOf(1, 4))
        pass(1_200)
        assertEquals(AutoStatus.Local, w.status)
    }

    // WHY: a phone that hops between access points announces several networks in a second.
    @Test fun rapidNetworkChangesProbeOnce() = runTest {
        val w = World(this)
        pass(150)
        w.probes.clear()
        repeat(5) { w.network.value = NetworkId(10L + it, setOf(1)); pass(100) }
        pass(2_000)
        assertEquals(1, w.probes.size)
        assertEquals(listOf(AutoStatus.Checking, AutoStatus.Local), w.seen)
    }

    @Test fun oneFailedProbeOnTheSameNetworkChangesNothing() = runTest {
        val w = World(this)
        pass(150)
        var failing = true
        w.answer = { if (failing) ProbeAnswer.Silent.also { failing = false } else ProbeAnswer.Answers }
        w.selector.connectionFailed()
        pass(10_000)
        assertEquals(listOf(AutoStatus.Checking, AutoStatus.Local), w.seen)
    }

    @Test fun twoFailedProbesLeaveTheLocalAddress() = runTest {
        val w = World(this)
        pass(150)
        w.silent()
        w.selector.connectionFailed()
        pass(150)
        assertEquals("not after the first one", AutoStatus.Local, w.status)
        pass(AddressSelector.CONFIRM_MS + 100)
        assertEquals(AutoStatus.Remote, w.status)
    }

    // WHY: a server at the edge of the Wi-Fi answers every other time. The address must not follow each answer.
    @Test fun aLocalAddressThatComesAndGoesIsNotTakenUpAgainAtOnce() = runTest {
        val w = World(this)
        pass(150)
        w.silent()
        w.selector.connectionFailed()
        pass(3_000)
        assertEquals(AutoStatus.Remote, w.status)
        val left = currentTime

        w.answers()
        while (currentTime < left + AddressSelector.HOLD_MS - 5_000) {
            w.selector.connectionFailed()
            pass(1_000)
            assertEquals("back after ${currentTime - left} ms", AutoStatus.Remote, w.status)
        }
        pass(10_000)
        assertEquals("but it is not forgotten either", AutoStatus.Local, w.status)
    }

    @Test fun aWorkingConnectionIsNeverProbed() = runTest {
        val w = World(this)
        pass(150)
        pass(3_600_000)
        assertEquals(1, w.probes.size)
    }

    // WHY: with the server down every screen reports a failure every few seconds.
    @Test fun lastingFailuresProbeOnlyNowAndThen() = runTest {
        val w = World(this)
        w.silent()
        pass(150)
        w.probes.clear()
        repeat(600) { w.selector.connectionFailed(); pass(100) } // one minute
        assertTrue("${w.probes.size} probes in a minute", w.probes.size in 1..5)
    }

    @Test fun nothingRunsInTheBackgroundAndTheReturnChecksAgain() = runTest {
        val w = World(this)
        pass(150)
        w.foreground.value = false
        pass(100)
        w.probes.clear()
        w.silent()
        w.network.value = away
        w.selector.connectionFailed()
        pass(600_000)
        assertEquals(0, w.probes.size)
        assertEquals(AutoStatus.Local, w.status)
        w.foreground.value = true
        pass(1_200)
        assertEquals(AutoStatus.Remote, w.status)
    }

    // WHY: an answer that arrives late belongs to the server it was asked for, not to the one on screen.
    @Test fun aServerSwitchDropsTheAnswerForTheOneBefore() = runTest {
        val w = World(this)
        w.probeMs = 1_000
        val attic = tower.copy(id = "attic", localUrl = "https://attic.example")
        w.answer = { if (it.serverId == "attic") ProbeAnswer.Silent else ProbeAnswer.Answers }
        val atticSeen = mutableListOf<AutoStatus>()
        backgroundScope.launch { w.selector.status(target(attic)).collect { atticSeen += it } }
        pass(500)
        w.snapshots.value = snapshot(attic)
        pass(5_000)
        assertEquals(listOf(AutoStatus.Checking, AutoStatus.Remote), atticSeen)
        assertEquals("the tower's probe was cancelled", listOf(AutoStatus.Checking), w.seen)
    }

    // WHY: automatic mode has no business with a server the user fixed, one with a single address or a plain-http one.
    @Test fun serversWithoutAChoiceAreNotProbed() = runTest {
        for (snap in listOf(
            snapshot(tower, automatic = false),
            snapshot(tower.copy(remoteUrl = "")),
            snapshot(tower.copy(localUrl = "")),
            snapshot(tower.copy(localUrl = "http://tower.example")),
        )) {
            val w = World(this)
            w.snapshots.value = snap
            pass(5_000)
            assertEquals("$snap", 0, w.probes.size)
        }
    }
}
