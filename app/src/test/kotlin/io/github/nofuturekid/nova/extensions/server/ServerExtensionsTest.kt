package io.github.nofuturekid.nova.extensions.server

import io.github.nofuturekid.nova.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerExtensionsTest {
    @Test fun upsHandlesGapsAndPreservesCombinedFlags() {
        val missing = UpsReading.from(" Rack ", "ONBATT LOWBATT", -1, 150, -60)
        assertNull(missing.charge)
        assertNull(missing.load)
        assertNull(missing.seconds)
        assertEquals("Rack", missing.name)
        assertNull(upsStatusLabel(missing.status))
        assertEquals(R.string.ext_server_ups_battery, upsStatusLabel("On Battery"))
        assertEquals(R.string.ext_server_ups_online, upsStatusLabel("ONLINE"))
        assertEquals(0, UpsReading.from("", "ONBATT", 0, 0, 0).seconds)
    }

    @Test fun lostCommunicationSuppressesDefaultsAndStaleMeasurements() {
        for (status in listOf("COMMLOST", "ONLINE commlost", "COMM LOST", "Communication Lost", "lost communications")) {
            val lost = UpsReading.from("Rack", status, 100, 25, 3600)
            assertEquals(R.string.ext_server_ups_communication_lost, upsStatusLabel(lost.status))
            assertEquals(UpsReading("Rack", "COMMLOST", null, null, null), lost)
            assertEquals(lost, UpsReading.from("Rack", status, 94, 31, 119))
        }
        for (status in listOf("", "UNKNOWN", "OFFLINE")) {
            assertEquals(UpsReading("Rack", status, null, null, null), UpsReading.from("Rack", status, 100, 25, 3600))
        }
    }

    @Test fun onlyTheWholeDefaultTripleIsAmbiguousWhileOnline() {
        assertTrue(UpsReading.from("Rack", "ONLINE", 100, 25, 3600).matchesDefaults)
        val full = UpsReading.from("Rack", "ONLINE", 100, 25, 3700)
        assertEquals(100, full.charge)
        assertEquals(25, full.load)
        assertFalse(full.matchesDefaults)
        assertFalse(UpsReading.from("Rack", "ONBATT", 98, 25, 3600).matchesDefaults)
    }

    @Test fun logTailIsBoundedNewestFirstAndFiltersLocally() {
        val content = (1..300).joinToString("\r\n") { "record $it" } +
            "\n\nTower kernel: warning disk\nTower nginx: [error] upstream timed out\n" +
            "Tower: failed to start nginx\nTower: forwarding requests\n" + "x".repeat(9000)
        val tail = logTail(content)
        assertEquals(LOG_LIMIT, tail.size)
        assertEquals("record 106", tail.last().text)
        assertTrue(tail.first().text.endsWith("…"))
        assertTrue(tail.first().text.length < 2100)
        assertEquals(3, tail.matching("", true).size)
        assertEquals(2, tail.matching(" NgInX ", true).size)
        assertEquals("Tower nginx: [error] upstream timed out", tail.matching("[error]", false).single().text)
        assertTrue(tail.matching("missing", false).isEmpty())
        assertTrue(logTail(" \n\t").isEmpty())
    }
}
