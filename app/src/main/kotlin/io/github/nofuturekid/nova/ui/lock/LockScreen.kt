package io.github.nofuturekid.nova.ui.lock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.ui.components.UnraidButton
import io.github.nofuturekid.nova.ui.theme.UnraidTheme

/**
 * Stands in for the whole app while it is locked. Asks by itself when [takePrompt] says so, otherwise
 * waits for the button. Without a screen lock on the phone nobody can be asked: NOVA then stays locked
 * and says what to do (ADR-0052).
 */
@Composable
fun LockScreen(
    hasScreenLock: () -> Boolean,
    takePrompt: () -> Boolean,
    onUnlock: () -> Unit,
    onOpenSecuritySettings: () -> Unit,
) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    var canAsk by remember { mutableStateOf(hasScreenLock()) }
    LifecycleResumeEffect(Unit) {
        canAsk = hasScreenLock() // It may have been set up in Android's settings just now.
        if (canAsk && takePrompt()) onUnlock()
        onPauseOrDispose { }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(t.bg)
            .windowInsetsPadding(WindowInsets.systemBars)
            .verticalScroll(rememberScrollState())
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        Icon(Icons.Outlined.Lock, contentDescription = null, tint = t.accent, modifier = Modifier.size(48.dp))
        Text(res.getString(R.string.app_locked), color = t.text, style = MaterialTheme.typography.titleLarge)
        if (canAsk) {
            UnraidButton(onClick = onUnlock, label = res.getString(R.string.unlock))
        } else {
            Text(
                res.getString(R.string.app_lock_no_screen_lock),
                color = t.muted,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            UnraidButton(onClick = onOpenSecuritySettings, label = res.getString(R.string.open_security_settings))
        }
    }
}
