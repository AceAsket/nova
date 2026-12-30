package io.github.nofuturekid.nova.extensions.server

import io.github.nofuturekid.nova.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerExtensionsTest {
    @Test fun upsShowsOverloadsAndRejectsImpossibleGaps() {
        val missing = UpsReading.from(" Rack ", "ONBATT LOWBATT", -1, 150, -60)
        assertNull(missing.charge)
        assertEquals(150, missing.load)
        assertNull(missing.seconds)
        assertEquals("Rack", missing.name)
        assertNull(UpsReading.from("", "ONLINE", 101, -1, 0).load)
        assertEquals(0, UpsReading.from("", "ONBATT", 0, 0, 0).seconds)
    }

    @Test fun translatesEachStatusFlagAndUsesTheWorstSeverity() {
        val battery = upsFlags("On Battery  LOWBATT")
        assertEquals(listOf(R.string.ext_server_ups_battery, R.string.ext_server_ups_low), battery.map { it.label })
        assertEquals(UpsSeverity.Danger, battery.maxOf { it.severity })
        val healthy = upsFlags("ONLINE SLAVE")
        assertEquals(listOf(R.string.ext_server_ups_online, R.string.ext_server_ups_slave), healthy.map { it.label })
        assertEquals(UpsSeverity.Normal, healthy.maxOf { it.severity })
        val replace = upsFlags("REPLACEBATT ONLINE")
        assertEquals(R.string.ext_server_ups_replace, replace.first().label)
        assertEquals(UpsSeverity.Danger, replace.maxOf { it.severity })
        val unknown = upsFlags("ONBATT newFlag")
        assertEquals(UpsSeverity.Warning, unknown.maxOf { it.severity })
        assertNull(unknown.last().label)
        assertEquals("newFlag", unknown.last().raw)
        assertEquals(R.string.ext_server_unknown, upsFlags("").single().label)
    }

    @Test fun lostCommunicationSuppressesDefaultsAndStaleMeasurements() {
        for (status in listOf("COMMLOST", "ONLINE commlost", "COMM LOST", "Communication Lost", "lost communications")) {
            val lost = UpsReading.from("Rack", status, 100, 25, 3600)
            assertEquals(R.string.ext_server_ups_communication_lost, upsFlags(lost.status).single().label)
            assertEquals(UpsReading("Rack", "COMMLOST", null, null, null), lost)
            assertEquals(lost, UpsReading.from("Rack", status, 94, 31, 119))
        }
        for (status in listOf("", "UNKNOWN", "OFFLINE", "OFFLINE SLAVE", "UNKNOWN ONBATT")) {
            assertEquals(UpsReading("Rack", status, null, null, null), UpsReading.from("Rack", status, 100, 25, 3600))
        }
    }

    @Test fun marksEachPossibleFallbackIndependently() {
        assertTrue(UpsReading.from("Rack", "ONLINE", 100, 25, 3600).matchesDefaults)
        val full = UpsReading.from("Rack", "ONLINE", 100, 25, 3700)
        assertEquals(100, full.charge)
        assertEquals(25, full.load)
        assertFalse(full.matchesDefaults)
        assertTrue(full.defaultCharge)
        assertTrue(full.defaultLoad)
        assertFalse(full.defaultRuntime)
        val onBattery = UpsReading.from("Rack", "ONBATT", 98, 30, 3600)
        assertFalse(onBattery.defaultCharge)
        assertFalse(onBattery.defaultLoad)
        assertTrue(onBattery.defaultRuntime)
        assertFalse(onBattery.matchesDefaults)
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
