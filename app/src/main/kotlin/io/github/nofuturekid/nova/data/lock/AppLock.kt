package io.github.nofuturekid.nova.data.lock

import android.app.KeyguardManager
import android.content.Context
import android.os.SystemClock
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** This long in the background, and NOVA asks again. */
const val LOCK_AFTER_MS = 60_000L

enum class LockState {
    /** The setting is not read yet. Nothing may be shown: it could be on. */
    Loading,

    /** The app lock is switched off. */
    Off,

    /** Switched on, and the user has authenticated. */
    Unlocked,

    /** Switched on, and the user has to authenticate first. */
    Locked,
}

/** Whether the phone has a PIN, pattern or password. Biometrics need one too. */
fun Context.hasScreenLock(): Boolean = getSystemService(KeyguardManager::class.java).isDeviceSecure

/**
 * The optional app lock (ADR-0052): when NOVA is locked, and nothing else. The main activity reports
 * its lifecycle, shows what [state] says and does the authentication. One instance per process, so a
 * new process always starts locked. Call everything but [state] on the main thread.
 */
@Singleton
class AppLock internal constructor(
    private val store: SettingsStore,
    private val scope: CoroutineScope,
    private val elapsedMs: () -> Long,
) {
    // Time since boot: it goes on while the phone sleeps, and setting the clock does not change it.
    @Inject
    constructor(store: SettingsStore, @ApplicationScope scope: CoroutineScope) :
        this(store, scope, SystemClock::elapsedRealtime)

    private val _state = MutableStateFlow(LockState.Loading)
    val state: StateFlow<LockState> = _state.asStateFlow()

    private var started = 0
    private var leftAt: Long? = null
    private var promptDue = true

    init {
        scope.launch {
            val initial = if (store.appLockEnabled.first()) LockState.Locked else LockState.Off
            _state.compareAndSet(LockState.Loading, initial)
        }
    }

    /** The app was opened anew, not brought back: the process may still be there from the last time. */
    fun onFreshStart() = lock()

    fun onStart() {
        lockIfOverdue()
        started++
        leftAt = null
    }

    fun onStop() {
        if (--started == 0) leftAt = elapsedMs()
    }

    /** Also for a new intent, which can arrive before the activity is started again. */
    fun lockIfOverdue() {
        val left = leftAt ?: return
        if (elapsedMs() - left >= LOCK_AFTER_MS) lock()
    }

    private fun lock() {
        if (_state.compareAndSet(LockState.Unlocked, LockState.Locked)) promptDue = true
    }

    /** The user has authenticated, for whatever reason they were asked. */
    fun onAuthenticated() {
        leftAt = null
        _state.compareAndSet(LockState.Locked, LockState.Unlocked)
    }

    /** True once per lock: a cancelled prompt must not come back by itself, the button is there for that. */
    fun takePrompt(): Boolean = promptDue.also { promptDue = false }

    /** The user left the locked app: ask by itself again when they come back. */
    fun promptAgain() {
        promptDue = true
    }

    /** Only after a successful authentication, in both directions. */
    fun setEnabled(enabled: Boolean) {
        scope.launch {
            store.setAppLockEnabled(enabled)
            _state.value = if (enabled) LockState.Unlocked else LockState.Off
        }
    }
}
