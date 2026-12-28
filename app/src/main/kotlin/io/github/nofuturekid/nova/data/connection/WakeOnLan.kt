package io.github.nofuturekid.nova.data.connection

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.nofuturekid.nova.data.local.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import javax.inject.Inject

private val macPattern = Regex("""[0-9a-fA-F]{2}([:-]?)[0-9a-fA-F]{2}(?:\1[0-9a-fA-F]{2}){4}""")

/** Six octets with consistent separators. A server NIC needs a nonzero, individual address. */
internal fun normalizeWakeMac(input: String): String? {
    val value = input.trim()
    if (!macPattern.matches(value)) return null
    val hex = value.replace(":", "").replace("-", "").uppercase()
    if (hex.all { it == '0' } || (hex.take(2).toInt(16) and 1) != 0) return null
    return hex.chunked(2).joinToString(":")
}

/** Only the MAC goes on the wire. The limited broadcast cannot be forwarded by routers. */
internal fun wakePacket(input: String): DatagramPacket? {
    val mac = normalizeWakeMac(input)?.split(':')?.map { it.toInt(16).toByte() } ?: return null
    val bytes = ByteArray(6 + 16 * mac.size) { i -> if (i < 6) 0xFF.toByte() else mac[(i - 6) % mac.size] }
    val broadcast = InetAddress.getByAddress(byteArrayOf(-1, -1, -1, -1))
    return DatagramPacket(bytes, bytes.size, broadcast, 9)
}

internal enum class WakeResult { Sent, NoLan, Failed }

class WakeOnLan internal constructor(
    private val store: SettingsStore,
    private val transmit: (DatagramPacket) -> Boolean,
) {
    @Inject constructor(store: SettingsStore, @ApplicationContext context: Context) :
        this(store, { packet -> broadcastOnLan(context, packet) })

    internal val addresses = store.wakeAddresses

    internal suspend fun save(serverId: String, address: String?): Boolean = try {
        store.setWakeAddress(serverId, address)
    } catch (_: IOException) {
        false
    }

    /** Re-check the saved, non-demo target after the user presses Send. Never retry a broadcast. */
    internal suspend fun send(serverId: String, address: String): WakeResult = withContext(Dispatchers.IO) {
        try {
            if (addresses.first()[serverId] != address) return@withContext WakeResult.Failed
            val packet = wakePacket(address) ?: return@withContext WakeResult.Failed
            if (transmit(packet)) WakeResult.Sent else WakeResult.NoLan
        } catch (_: IOException) {
            WakeResult.Failed
        } catch (_: SecurityException) {
            WakeResult.Failed
        }
    }
}

internal fun isWakeNetwork(hasTransport: (Int) -> Boolean): Boolean =
    !hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
        !hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) &&
        (hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))

private fun broadcastOnLan(context: Context, packet: DatagramPacket): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val network = manager.activeNetwork ?: return false
    val caps = manager.getNetworkCapabilities(network) ?: return false
    if (!isWakeNetwork(caps::hasTransport)) return false

    DatagramSocket().use { socket ->
        // Pin the socket to the checked network even if the default changes before send().
        network.bindSocket(socket)
        socket.broadcast = true
        socket.send(packet)
    }
    return true
}
