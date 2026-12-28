package io.github.nofuturekid.nova.extensions.server

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.data.repository.ErrorReason
import io.github.nofuturekid.nova.extensions.local.PanelMessage
import io.github.nofuturekid.nova.ui.components.BtnVariant
import io.github.nofuturekid.nova.ui.components.UnraidButton
import io.github.nofuturekid.nova.ui.theme.UnraidTheme

@Composable
internal fun ServerDialog(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    // Drop transient logs, filter text and all in-flight manual probes when the host stops.
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    if (!state.isAtLeast(Lifecycle.State.STARTED)) return
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(12.dp).widthIn(max = 680.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = UnraidTheme.colors.surface,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), color = UnraidTheme.colors.text, style = MaterialTheme.typography.titleMedium)
                    UnraidButton(onClick = onClose, label = stringResource(R.string.close), variant = BtnVariant.Text)
                }
                content()
            }
        }
    }
}

@Composable
internal fun ReadMessage(state: DomainState<*>, permission: String) {
    val message = when {
        state == DomainState.Loading -> stringResource(R.string.loading)
        state is DomainState.Error -> when (state.reason) {
            ErrorReason.Forbidden -> stringResource(R.string.error_permission, permission)
            ErrorReason.KeyRejected -> stringResource(R.string.error_key)
            ErrorReason.ApiTooOld -> stringResource(R.string.error_old_api)
            else -> stringResource(R.string.ext_server_unavailable)
        }
        else -> stringResource(R.string.ext_server_unavailable)
    }
    PanelMessage(message)
}
