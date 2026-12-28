package io.github.nofuturekid.nova.data.connection

import android.app.Activity
import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Which network the phone uses, as far as "is it still the same one?" goes. [transports] is part of
 * it because an always-on VPN stays one network while Wi-Fi comes and goes underneath. No network
 * name and no address: reading those would need the location permission.
 */
internal data class NetworkId(val handle: Long, val transports: Set<Int>)

/** The default network now and after every change; null while there is none. */
internal fun defaultNetwork(context: Context): Flow<NetworkId?> = callbackFlow {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val callback = object : ConnectivityManager.NetworkCallback() {
        // Follows every onAvailable, and also comes when a VPN gets another network underneath.
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            trySend(networkId(network, capabilities))
        }
        override fun onLost(network: Network) { trySend(null) }
    }
    // The callback says nothing while there is no network, so the first value is read here.
    trySend(manager.activeNetwork?.let { n -> manager.getNetworkCapabilities(n)?.let { networkId(n, it) } })
    manager.registerDefaultNetworkCallback(callback)
    awaitClose { manager.unregisterNetworkCallback(callback) }
}

private val TRANSPORTS = listOf(
    NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_CELLULAR,
    NetworkCapabilities.TRANSPORT_ETHERNET, NetworkCapabilities.TRANSPORT_VPN,
)

private fun networkId(network: Network, capabilities: NetworkCapabilities) =
    NetworkId(network.networkHandle, TRANSPORTS.filter(capabilities::hasTransport).toSet())

/** Whether any screen of the app is visible. Registered by the application, before the first activity starts. */
@Singleton
class AppForeground @Inject constructor() : Application.ActivityLifecycleCallbacks {
    private var started = 0
    private val state = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = state.asStateFlow()

    override fun onActivityStarted(activity: Activity) { state.value = ++started > 0 }
    override fun onActivityStopped(activity: Activity) { state.value = --started > 0 }
    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
