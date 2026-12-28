package io.github.nofuturekid.nova.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.lock.AppLock
import io.github.nofuturekid.nova.data.lock.LockState
import io.github.nofuturekid.nova.data.lock.hasScreenLock
import io.github.nofuturekid.nova.ui.components.SectionLabel
import io.github.nofuturekid.nova.ui.components.UnraidCard
import io.github.nofuturekid.nova.ui.lock.LocalAuthenticate
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

@HiltViewModel
class AppLockViewModel @Inject constructor(private val lock: AppLock) : ViewModel() {
    val state: StateFlow<LockState> = lock.state
    fun setEnabled(enabled: Boolean) = lock.setEnabled(enabled)
}

/**
 * Settings, Security: the switch for the app lock (ADR-0052). It moves only after the user has
 * authenticated, so nobody can switch the lock off on a phone they were handed, or on by accident.
 */
@Composable
fun AppLockSection(vm: AppLockViewModel = hiltViewModel()) {
    val res = LocalResources.current
    val ctx = LocalContext.current
    val t = UnraidTheme.colors
    val state by vm.state.collectAsState()
    val on = state == LockState.Unlocked || state == LockState.Locked
    val authenticate = LocalAuthenticate.current
    var available by remember { mutableStateOf(ctx.hasScreenLock()) }
    LifecycleResumeEffect(Unit) {
        available = ctx.hasScreenLock()
        onPauseOrDispose { }
    }

    SectionLabel(res.getString(R.string.security))
    UnraidCard(padding = UnraidTheme.tokens.pad) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(res.getString(R.string.app_lock), color = t.text, style = MaterialTheme.typography.labelLarge)
                    Text(res.getString(R.string.app_lock_detail), color = t.muted, style = MaterialTheme.typography.bodySmall)
                }
                Toggle(
                    value = on,
                    enabled = available,
                    onChange = { enable ->
                        val title = if (enable) R.string.app_lock_turn_on else R.string.app_lock_turn_off
                        authenticate(res.getString(title)) { vm.setEnabled(enable) }
                    },
                )
            }
            Text(
                text = res.getString(if (available) R.string.app_lock_scope else R.string.app_lock_unavailable),
                color = if (available) t.muted else t.warn,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
