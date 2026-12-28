package io.github.nofuturekid.nova.ui.screens.main

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import io.github.nofuturekid.nova.data.demo.DemoFixtures
import io.github.nofuturekid.nova.data.local.ApiKeyResult
import io.github.nofuturekid.nova.data.local.LayoutMode
import io.github.nofuturekid.nova.data.model.AppSettings
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.repository.ActiveServer
import io.github.nofuturekid.nova.data.repository.DomainState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Triage #3 — switching the active server must never show the previous
 * server's data under the new server's name.
 *
 * The bug: [io.github.nofuturekid.nova.data.repository.UnraidRepository.domainStream]
 * restarts its inner poll loop on server change, but until the new server's
 * first poll completes, the gated `stateIn` (and any in-flight emission)
 * keeps serving server A's last [DomainState.Content]. The UI then briefly
 * renders A's array / containers / VMs / metrics labelled as server B — a
 * privacy/correctness defect.
 *
 * The fix keys a reset on SERVER IDENTITY (the active server's resolved base
 * URL), not on the per-tab gate: [MainViewModel.resetIfForeignServer] maps
 * any [DomainState.Content] whose `serverBaseUrl` != the current active URL
 * to [DomainState.Loading] until a matching Content arrives. These tests
 * drive the exact production transformation:
 *
 *  - `activeBaseUrl` is rebuilt here precisely as
 *    `UnraidRepository.activeBaseUrl` (map → null when no server,
 *    then distinctUntilChanged).
 *  - the consumer applies the real [MainViewModel.resetIfForeignServer].
 *
 * Rule 9: the pre-fix reproduction (`withoutGuard_theBugReproduces`) is
 * asserted to STILL leak server A's Content under server B — so this suite
 * genuinely fails if the guard is removed or the identity key regresses.
 *
 * Collector style: launch into a list + advanceUntilIdle; JUnit + kotlinx-coroutines-test only, no new deps.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StaleCrossServerTest {

    private val urlA = "http://server-a.local"
    private val urlB = "http://server-b.local"

    private fun server(id: String, url: String) =
        Server(id = id, name = id, hostname = id, localUrl = url, remoteUrl = "")

    private fun active(id: String, url: String) = ActiveServer(
        server = server(id, url),
        mode = ConnectionMode.Local,
        apiKey = "key-$id",
        keyState = ApiKeyResult.Present("key-$id"),
    )

    private fun content(url: String, value: String) =
        DomainState.Content(value = value, serverBaseUrl = url, serverId = if (url == urlA) "A" else "B")

    @Test fun changingTheDisplayedServerHidesOldControlsBeforeTheNextPoll() {
        val ui = MainUi(
            server("B", urlB), ConnectionMode.Remote, AppSettings(),
            LayoutMode.List, LayoutMode.List, LayoutMode.List,
        )
        val old = content(urlA, "old")
        val current = content(urlB, "current")
        assertEquals(DomainState.Loading, ui.forDisplayedServer(old))
        // B has only a local address, even though the saved preference is Remote.
        assertEquals(current, ui.forDisplayedServer(current))
        val demo = ui.copy(activeServer = DemoFixtures.server)
        assertEquals(DomainState.Loading, demo.forDisplayedServer(current))
        val fixture = DomainState.Content("demo", DemoFixtures.BASE_URL, DemoFixtures.SERVER_ID)
        assertEquals(fixture, demo.forDisplayedServer(fixture))
    }

    // WHY (#380): two entries can share one address, for example a second one with another key.
    // The address alone would let the first entry's figures pass as the second one's.
    @Test fun contentOfAnotherEntryWithTheSameAddressIsForeign() {
        val old = content(urlA, "old")
        assertEquals(DomainState.Loading, MainViewModel.resetIfForeignServer(old, "second", urlA))
        assertEquals(old, MainViewModel.resetIfForeignServer(old, "A", urlA))
    }

    /** What the screen sees of [stream]: the production flow behind `gatedStream`, kept by the same `stateIn`. */
    private fun TestScope.screenState(
        stream: Flow<DomainState<String>>,
        active: Flow<ActiveServer?>,
    ) = MainViewModel.guardedStream(
        gate = flowOf(true), stream = stream,
        activeId = active.map { it?.server?.id }, activeUrl = active.map { it?.server?.localUrl },
    ).stateIn(backgroundScope, SharingStarted.WhileSubscribed(5_000), DomainState.Loading)

    /**
     * WHY (#380): the user leaves the Overview of A for the server list, adds B and comes back. That
     * takes longer than the 5 s `stateIn` keeps the flow alive, and its cache still holds A. A server
     * that cannot load sends nothing for seconds (live figures) or ever (network), so the reset must
     * not wait for its first answer.
     */
    @Test fun aServerThatNeverAnswersShowsNothingOfTheOneBefore() = runTest {
        for (second in listOf(active("B", urlB), active("same-address", urlA))) {
            val activeServer = MutableStateFlow<ActiveServer?>(active("A", urlA))
            val stream = activeServer.flatMapLatest { a ->
                if (a?.server?.id == "A") flowOf<DomainState<String>>(content(urlA, "A-data")) else flow { awaitCancellation() }
            }
            val shown = screenState(stream, activeServer)
            val firstVisit = launch { shown.collect {} }
            runCurrent()
            assertEquals(content(urlA, "A-data"), shown.value)
            firstVisit.cancel()
            advanceTimeBy(6_000)

            activeServer.value = second
            val secondVisit = launch { shown.collect {} }
            runCurrent()
            assertEquals("after switching to ${second.server.id}", DomainState.Loading, shown.value)
            secondVisit.cancel()
        }
    }

    /** WHY (ADR-0017): coming back to the SAME server shows the known figures at once, without a skeleton. */
    @Test fun returningToTheSameServerKeepsItsFiguresWithoutAFlash() = runTest {
        val activeServer = MutableStateFlow<ActiveServer?>(active("A", urlA))
        var visits = 0
        val stream = flow<DomainState<String>> {
            if (visits++ > 0) awaitCancellation() // the second poll is still on its way
            emit(content(urlA, "A-data"))
        }
        val shown = screenState(stream, activeServer)
        val firstVisit = launch { shown.collect {} }
        runCurrent()
        firstVisit.cancel()
        advanceTimeBy(6_000)

        val seen = mutableListOf<DomainState<String>>()
        val secondVisit = launch { shown.collect { seen += it } }
        runCurrent()
        assertEquals(2, visits)
        assertEquals(listOf(content(urlA, "A-data")), seen)
        secondVisit.cancel()
    }

    /** WHY (#390): the failure of A says nothing about B, also when both entries share one address. */
    @Test fun aFailureOfAnotherServerIsForeign() {
        val old = DomainState.Error("A is down", serverBaseUrl = urlA, serverId = "A")
        assertEquals(DomainState.Loading, MainViewModel.resetIfForeignServer(old, "B", urlB))
        assertEquals(DomainState.Loading, MainViewModel.resetIfForeignServer(old, "second", urlA))
        assertEquals("another address of the same entry", DomainState.Loading, MainViewModel.resetIfForeignServer(old, "A", urlB))
        assertEquals(old, MainViewModel.resetIfForeignServer(old, "A", urlA))
    }

    /** WHY (#390, ADR-0017): a tab switch on the SAME server keeps its error on screen while the next poll runs. */
    @Test fun aTabSwitchKeepsTheErrorOfTheSameServerWithoutAFlash() = runTest {
        val failure = DomainState.Error("A is down", serverBaseUrl = urlA, serverId = "A")
        val gate = MutableStateFlow(true)
        var visits = 0
        val stream = flow<DomainState<String>> {
            if (visits++ > 0) awaitCancellation() // the second poll is still on its way
            emit(failure)
        }
        val seen = mutableListOf<DomainState<String>>()
        val job = launch {
            MainViewModel.guardedStream(gate, stream, flowOf("A"), flowOf(urlA)).collect { seen += it }
        }
        runCurrent()
        val before = seen.size
        gate.value = false
        runCurrent()
        gate.value = true
        runCurrent()
        assertEquals(2, visits)
        assertEquals(failure, seen.last())
        assertFalse("flash of Loading", seen.drop(before).any { it == DomainState.Loading })
        job.cancel()
    }

    /** Exactly the derivation in `UnraidRepository.activeBaseUrl`. */
    private fun activeBaseUrl(src: MutableStateFlow<ActiveServer?>) = src
        .map { a -> a?.server?.localUrl }
        .distinctUntilChanged()

    /**
     * WHY: this is the core invariant. With server A producing Content,
     * then `activeWithKey` switching to server B, the consumer's stream for
     * B must NEVER surface A's Content — the first post-switch emission is
     * Loading (not A's stale data), and A's Content never reappears under B.
     */
    @Test
    fun switchingServers_neverSurfacesPreviousServersContent() = runTest {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val activeServer = MutableStateFlow<ActiveServer?>(active("A", urlA))
        // Stand-in for the gated domainStream: its last value persists in
        // stateIn across the switch (the bug's exact mechanism — the poller
        // for B hasn't produced a value yet, so A's Content is still cached).
        val domain = MutableStateFlow<DomainState<String>>(content(urlA, "A-data"))

        val emissions = mutableListOf<DomainState<String>>()
        val job = scope.launch {
            combine(domain, activeServer.map { it?.server?.id }, activeBaseUrl(activeServer)) { state, id, url ->
                MainViewModel.resetIfForeignServer(state, id, url)
            }.collect { emissions += it }
        }

        scope.testScheduler.advanceUntilIdle()
        assertEquals(content(urlA, "A-data"), emissions.last())

        // User switches the active server to B. B's poll has NOT completed
        // yet — domain still holds A's stale Content.
        activeServer.value = active("B", urlB)
        scope.testScheduler.advanceUntilIdle()

        // Server A's Content must NEVER have been emitted while B is active.
        // i.e. once B became active, the consumer dropped to Loading.
        assertEquals(DomainState.Loading, emissions.last())
        assertFalse(
            "A's Content must never appear under B",
            emissions.drop(1).any {
                it is DomainState.Content<String> && it.serverBaseUrl == urlA &&
                    emissions.indexOf(it) > emissions.indexOf(DomainState.Loading)
            },
        )

        // B's first poll finally lands.
        domain.value = content(urlB, "B-data")
        scope.testScheduler.advanceUntilIdle()
        assertEquals(content(urlB, "B-data"), emissions.last())

        job.cancel()
    }

    /**
     * WHY (hard constraint, ADR-0017): an ordinary same-server gate toggle
     * (tab switch / background-resume) must NOT introduce a Loading flash.
     * The guard is keyed on server identity only, so Content whose
     * serverBaseUrl already matches the active server passes through
     * untouched — no new skeleton.
     */
    @Test
    fun sameServerContentPassesThroughWithoutLoadingFlash() = runTest {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val activeServer = MutableStateFlow<ActiveServer?>(active("A", urlA))
        val domain = MutableStateFlow<DomainState<String>>(content(urlA, "A-1"))

        val emissions = mutableListOf<DomainState<String>>()
        val job = scope.launch {
            combine(domain, activeServer.map { it?.server?.id }, activeBaseUrl(activeServer)) { state, id, url ->
                MainViewModel.resetIfForeignServer(state, id, url)
            }.collect { emissions += it }
        }
        scope.testScheduler.advanceUntilIdle()

        // Same server, fresh poll value (what a tab re-entry / resume
        // produces) — must pass straight through, no Loading ever.
        domain.value = content(urlA, "A-2")
        scope.testScheduler.advanceUntilIdle()

        assertEquals(content(urlA, "A-2"), emissions.last())
        assertFalse(
            "no Loading flash for a same-server update",
            emissions.any { it == DomainState.Loading },
        )

        job.cancel()
    }

    /**
     * Rule 9 — pre-fix reproduction. WITHOUT the identity guard (raw gated
     * stream, which is what shipped before 0.1.31-beta8), switching to B
     * while the cache still holds A's Content surfaces A's data under B.
     * This asserts the bug exists absent the guard, so the tests above can
     * only pass because the guard is present and correct.
     */
    @Test
    fun withoutGuard_theBugReproduces() = runTest {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val activeServer = MutableStateFlow<ActiveServer?>(active("A", urlA))
        val domain = MutableStateFlow<DomainState<String>>(content(urlA, "A-data"))

        val emissions = mutableListOf<DomainState<String>>()
        val job = scope.launch {
            // No resetIfForeignServer — the pre-fix pipeline.
            combine(domain, activeBaseUrl(activeServer)) { state, _ -> state }
                .collect { emissions += it }
        }
        scope.testScheduler.advanceUntilIdle()

        activeServer.value = active("B", urlB)
        scope.testScheduler.advanceUntilIdle()

        // Pre-fix: B is active but the consumer still sees A's Content.
        val leaked = emissions.last()
        assertTrue(
            "pre-fix pipeline must still leak A's Content under B",
            leaked is DomainState.Content<String> && leaked.serverBaseUrl == urlA,
        )
        assertFalse(leaked == DomainState.Loading)

        job.cancel()
    }
}
