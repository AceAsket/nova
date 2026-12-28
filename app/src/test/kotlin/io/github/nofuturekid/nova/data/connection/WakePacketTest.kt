package io.github.nofuturekid.nova.data.connection

import android.net.NetworkCapabilities.TRANSPORT_CELLULAR
import android.net.NetworkCapabilities.TRANSPORT_ETHERNET
import android.net.NetworkCapabilities.TRANSPORT_VPN
import android.net.NetworkCapabilities.TRANSPORT_WIFI
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WakePacketTest {
    @Test fun ordinaryMacFormatsProduceTheSameLimitedBroadcast() {
        val mac = byteArrayOf(0x02, 0x11, 0x22, 0x33, 0xAA.toByte(), 0xFF.toByte())
        val expected = ByteArray(102) { -1 }
        repeat(16) { mac.copyInto(expected, destinationOffset = 6 + it * 6) }
        for (input in listOf("02:11:22:33:AA:FF", "02-11-22-33-aa-Ff", " 02112233aaff ")) {
            assertEquals("02:11:22:33:AA:FF", normalizeWakeMac(input))
            val packet = checkNotNull(wakePacket(input))
            assertEquals("255.255.255.255", packet.address.hostAddress)
            assertEquals(9, packet.port)
            assertEquals(102, packet.length)
            assertArrayEquals(expected, packet.data)
        }
    }

    @Test fun malformedGroupAndEmptyAddressesNeverMakeAPacket() {
        listOf(
            "", "123", "00112233445566", "00:11:22:33:44:GG", "00:11-22:33:44:55", "00::1122334455",
            "00:00:00:00:00:00", "01:11:22:33:44:55", "FF:FF:FF:FF:FF:FF", "https://example.com",
        ).forEach { assertNull(it, wakePacket(it)) }
    }

    @Test fun aVpnCanAlsoReportItsUnderlyingWifi() {
        fun allowed(vararg transports: Int) = isWakeNetwork { it in transports }
        assertTrue(allowed(TRANSPORT_WIFI))
        assertTrue(allowed(TRANSPORT_ETHERNET))
        assertFalse(allowed())
        assertFalse(allowed(TRANSPORT_CELLULAR))
        assertFalse(allowed(TRANSPORT_VPN, TRANSPORT_WIFI))
        assertFalse(allowed(TRANSPORT_CELLULAR, TRANSPORT_WIFI))
    }
}
