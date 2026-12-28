package io.github.nofuturekid.nova.data.connection

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities

/** WHY (#326): these are the signals automatic mode acts on; a missed one leaves the user on the wrong address. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
@OptIn(ExperimentalCoroutinesApi::class)
class DeviceSignalsTest {
    private fun capabilities(vararg transports: Int): NetworkCapabilities =
        ShadowNetworkCapabilities.newInstance().also { c -> transports.forEach { shadowOf(c).addTransportType(it) } }

    @Test fun theDefaultNetworkIsFollowedAndTheCallbackIsReturned() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = shadowOf(context.getSystemService(ConnectivityManager::class.java))
        val before = manager.networkCallbacks.toSet()
        val seen = mutableListOf<NetworkId?>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { defaultNetwork(context).collect { seen += it } }
        val callback = (manager.networkCallbacks - before).single()
        val network = ShadowNetwork.newInstance(42)

        callback.onCapabilitiesChanged(network, capabilities(NetworkCapabilities.TRANSPORT_CELLULAR, NetworkCapabilities.TRANSPORT_VPN))
        val onTheMove = seen.last()
        callback.onCapabilitiesChanged(network, capabilities(NetworkCapabilities.TRANSPORT_WIFI, NetworkCapabilities.TRANSPORT_VPN))
        assertEquals("the VPN is the same network", onTheMove!!.handle, seen.last()!!.handle)
        assertFalse("but not over the same connection", onTheMove == seen.last())
        callback.onLost(network)
        assertEquals(null, seen.last())

        job.cancel()
        testScheduler.advanceUntilIdle()
        assertEquals(before, manager.networkCallbacks.toSet())
    }

    @Test fun theAppIsVisibleWhileAnyActivityIs() {
        val foreground = AppForeground()
        val activity = Robolectric.buildActivity(Activity::class.java).get()
        assertFalse(foreground.visible.value)
        foreground.onActivityStarted(activity)
        foreground.onActivityStarted(activity)
        foreground.onActivityStopped(activity)
        assertTrue(foreground.visible.value)
        foreground.onActivityStopped(activity)
        assertFalse(foreground.visible.value)
    }
}
