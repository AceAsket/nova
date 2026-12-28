package io.github.nofuturekid.nova

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import io.github.nofuturekid.nova.data.alerts.EXTRA_SERVER_ID
import io.github.nofuturekid.nova.data.alerts.EXTRA_TARGET
import io.github.nofuturekid.nova.data.alerts.NavigationRequest
import io.github.nofuturekid.nova.data.alerts.PendingNavigation
import io.github.nofuturekid.nova.data.lock.AppLock
import io.github.nofuturekid.nova.data.lock.LockState
import io.github.nofuturekid.nova.data.lock.hasScreenLock
import io.github.nofuturekid.nova.ui.UnraidApp
import io.github.nofuturekid.nova.ui.lock.DeviceAuth
import io.github.nofuturekid.nova.ui.lock.LocalAuthenticate
import io.github.nofuturekid.nova.ui.lock.LockScreen
import io.github.nofuturekid.nova.ui.lock.LockableView
import io.github.nofuturekid.nova.ui.nav.AppNavGraph
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var pendingNavigation: PendingNavigation
    @Inject lateinit var appLock: AppLock

    @VisibleForTesting internal lateinit var auth: DeviceAuth
    private lateinit var view: LockableView
    private var shown = LockState.Loading

    /** A tapped alert, until the app is on screen: a locked app must not switch servers yet. */
    private val alertTap = MutableStateFlow<NavigationRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { appLock.state.value == LockState.Loading }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(scrim = android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(scrim = android.graphics.Color.TRANSPARENT),
        )
        auth = DeviceAuth(this, onAuthenticated = appLock::onAuthenticated)
        view = LockableView(this)
        if (savedInstanceState == null) {
            appLock.onFreshStart()
            openFrom(intent)
        } else {
            // A recreated activity gets the intent it was first started with again; that tap is done,
            // unless it was still waiting behind the lock.
            alertTap.value = NavigationRequest.from(
                savedInstanceState.getString(EXTRA_SERVER_ID), savedInstanceState.getString(EXTRA_TARGET),
            )
        }
        lifecycleScope.launch { appLock.state.collect { showCurrent() } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        alertTap.value?.let {
            outState.putString(EXTRA_SERVER_ID, it.serverId)
            outState.putString(EXTRA_TARGET, it.target.name)
        }
    }

    override fun onStart() {
        appLock.onStart()
        showCurrent() // Now, not with the next frame: that one may still draw what was there before.
        view.unhide()
        super.onStart()
    }

    override fun onStop() {
        super.onStop()
        appLock.onStop()
        if (!auth.showsCredentialScreen) {
            if (appLock.state.value == LockState.Unlocked) view.hide()
            auth.cancel()
            appLock.promptAgain()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        appLock.lockIfOverdue()
        showCurrent()
        openFrom(intent)
    }

    /** A tap on an alert notification names a server and a place (ADR-0048). */
    private fun openFrom(intent: Intent?) {
        // Relaunched from the recents list: the old extras would navigate a second time.
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        NavigationRequest.from(intent)?.let { alertTap.value = it }
    }

    /** Shows what the app lock says (ADR-0052). Nothing of the app is composed unless it is open. */
    private fun showCurrent() {
        val state = appLock.state.value
        // Before the content: no screenshots, and an empty card in the recent apps. Dialogs inherit it.
        val secure = state == LockState.Unlocked || state == LockState.Locked
        window.setFlags(if (secure) FLAG_SECURE else 0, FLAG_SECURE)

        val before = shown
        shown = state
        when (state) {
            LockState.Loading -> Unit
            LockState.Locked -> if (before != LockState.Locked) showLockScreen()
            LockState.Off, LockState.Unlocked ->
                if (before == LockState.Loading || before == LockState.Locked) showApp()
        }
    }

    private fun showApp() = view.showApp {
        CompositionLocalProvider(LocalAuthenticate provides auth::authenticate) {
            UnraidApp {
                AppNavGraph()
                // After the graph, so that its own collector is there before the request is.
                LaunchedEffect(Unit) {
                    alertTap.filterNotNull().collect {
                        pendingNavigation.post(it)
                        alertTap.compareAndSet(it, null)
                    }
                }
            }
        }
    }

    private fun showLockScreen() = view.replaceApp {
        UnraidApp {
            LockScreen(
                hasScreenLock = ::hasScreenLock,
                takePrompt = appLock::takePrompt,
                onUnlock = ::unlock,
                onOpenSecuritySettings = ::openSecuritySettings,
            )
        }
    }

    private fun unlock() {
        if (appLock.state.value == LockState.Locked) auth.authenticate(getString(R.string.app_lock_unlock)) {}
    }

    private fun openSecuritySettings() {
        try {
            startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            // Nothing to open it with; the text says where to go.
        }
    }
}
