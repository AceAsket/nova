package io.github.nofuturekid.nova.ui.lock

import android.app.Activity
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.nofuturekid.nova.R

/** Asks the user to authenticate under this title and runs the callback after a success, else nothing. */
val LocalAuthenticate = staticCompositionLocalOf<(title: String, onSuccess: () -> Unit) -> Unit> {
    error("Provided by MainActivity")
}

/**
 * Biometrics, or the phone's PIN, pattern or password, with the platform's own means (ADR-0052):
 *
 * - Android 11 and later: one system prompt offers both.
 * - Android 9 and 10: the system prompt knows biometrics only (10 has a flag for the rest, but this
 *   way both behave the same); its button and every failure of the sensor lead to the screen below.
 * - Android 8: Android's own "confirm your PIN, pattern or password" screen.
 *
 * Create it in `onCreate`. [onAuthenticated] hears of every success, also of one whose caller is gone
 * because the activity was recreated meanwhile.
 */
class DeviceAuth(private val activity: ComponentActivity, private val onAuthenticated: () -> Unit) {
    /** Behave as on Android 8, whose PIN screen a test can answer for. */
    @VisibleForTesting internal var credentialScreenOnly = false

    private var onSuccess: (() -> Unit)? = null
    private var prompt: CancellationSignal? = null

    /** Android's PIN screen is an activity: ours is stopped behind it, but the user has not left. */
    var showsCredentialScreen = false
        private set

    private val credentialScreen = activity.registerForActivityResult(StartActivityForResult()) { result ->
        showsCredentialScreen = false
        if (result.resultCode == Activity.RESULT_OK) succeed() else onSuccess = null
    }

    fun authenticate(title: String, onSuccess: () -> Unit) {
        if (prompt != null || showsCredentialScreen) return
        this.onSuccess = onSuccess
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && !credentialScreenOnly) {
            showPrompt(title)
        } else {
            showCredentialScreen(title)
        }
    }

    /** The user left while the prompt was open. */
    fun cancel() {
        val open = prompt ?: return
        prompt = null
        onSuccess = null
        open.cancel()
    }

    private fun succeed() {
        val then = onSuccess
        onSuccess = null
        onAuthenticated()
        then?.invoke()
    }

    @Suppress("DEPRECATION") // The only way before Android 11, and it still works after.
    private fun showCredentialScreen(title: String) {
        // Null when the phone has no screen lock (any more).
        val intent = activity.getSystemService(KeyguardManager::class.java)
            .createConfirmDeviceCredentialIntent(title, null)
        if (intent == null) {
            onSuccess = null
            return
        }
        showsCredentialScreen = true
        credentialScreen.launch(intent)
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private fun showPrompt(title: String) {
        val signal = CancellationSignal()
        prompt = signal
        val builder = BiometricPrompt.Builder(activity).setTitle(title)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL)
        } else {
            builder.setNegativeButton(activity.getString(R.string.use_screen_lock), activity.mainExecutor) { _, _ ->
                if (prompt === signal) {
                    prompt = null
                    showCredentialScreen(title)
                }
            }
        }
        builder.build().authenticate(
            signal, activity.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                    if (prompt !== signal) return
                    prompt = null
                    succeed()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                    if (prompt !== signal) return
                    prompt = null
                    if (endsTheAttempt(errorCode)) onSuccess = null else showCredentialScreen(title)
                }
            },
        )
    }
}

/**
 * Whether a prompt that ended with [errorCode] was given up. Everything else means that the sensor
 * cannot be used (none there, nothing enrolled, locked after too many tries): then the PIN is asked for.
 */
internal fun endsTheAttempt(errorCode: Int): Boolean = errorCode in setOf(
    BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED,
    BiometricPrompt.BIOMETRIC_ERROR_CANCELED,
    BiometricPrompt.BIOMETRIC_ERROR_TIMEOUT,
)
