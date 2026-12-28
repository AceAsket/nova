package io.github.nofuturekid.nova.extensions.server

import io.github.nofuturekid.nova.data.alerts.CheckOutcome
import io.github.nofuturekid.nova.data.alerts.ProbeResult
import io.github.nofuturekid.nova.data.alerts.ServerProbe
import io.github.nofuturekid.nova.data.local.ServerSnapshot
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.Notifications
import io.github.nofuturekid.nova.data.model.Server
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerMonitorTest {
    private val first = Server("a", "One", "", "https://one.example", "")
    private val second = Server("b", "Two", "", "https://two.example", "")
    private val demo = Server("demo", "Tower", "", "", "", isDemo = true)
    private val snapshot = ServerSnapshot(
        listOf(first, demo, second), first.id, ConnectionMode.Local,
        mapOf(first.id to "pin-a", second.id to "pin-b"),
    )

    private class RecordingProbe(private val reply: suspend (Server) -> ProbeResult) : ServerProbe {
        val requests = mutableListOf<Pair<String, String?>>()
        override suspend fun probe(server: Server, pin: String?): ProbeResult {
            requests += server.id to pin
            return reply(server)
        }
    }

    @Test fun demoOrWrongActiveProfileNeverStartsAProbe() = runTest {
        val probe = RecordingProbe { error("must not be called") }
        val switched = snapshot.copy(activeId = second.id)
        val inDemo = snapshot.copy(activeId = demo.id)
        assertTrue(checkSavedProfiles(switched, first.id, probe).toList().isEmpty())
        assertTrue(checkSavedProfiles(inDemo, demo.id, probe).toList().isEmpty())
        assertTrue(probe.requests.isEmpty())
    }

    @Test fun eachRealProfileUsesItsOwnPinAndOnlyTheRequestedSummaryIsKept() = runTest {
        val probe = RecordingProbe {
            if (it == first) ProbeResult.Ok(Notifications(2, 1, items = emptyList()), null)
            else ProbeResult.Rejected("private diagnostic")
        }
        val checks = checkSavedProfiles(snapshot, first.id, probe)
        assertTrue(probe.requests.isEmpty())
        val health = checks.toList()
        assertEquals(listOf("a" to "pin-a", "b" to "pin-b"), probe.requests)
        assertEquals(ServerHealth("One", CheckOutcome.Ok, null, 3), health.first())
        assertEquals(ServerHealth("Two", CheckOutcome.Rejected), health.last())
        assertFalse(health.toString().contains("private diagnostic"))
    }

    @Test fun timeoutDoesNotBlockTheNextServer() = runTest {
        val probe = RecordingProbe {
            if (it == first) delay(100_000)
            ProbeResult.CertificateProblem
        }
        val health = checkSavedProfiles(snapshot, first.id, probe).toList()
        assertEquals(listOf(CheckOutcome.Unreachable, CheckOutcome.CertificateProblem), health.map { it.outcome })
    }

    @Test fun cancellationStopsBeforeTheNextServer() = runTest {
        val probe = RecordingProbe { throw CancellationException() }
        val result = runCatching { checkSavedProfiles(snapshot, first.id, probe).toList() }
        assertTrue(result.exceptionOrNull() is CancellationException)
        assertEquals(listOf("a" to "pin-a"), probe.requests)
    }
}
