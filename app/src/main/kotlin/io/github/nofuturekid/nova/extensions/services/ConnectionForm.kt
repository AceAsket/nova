package io.github.nofuturekid.nova.extensions.services

import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.extensions.local.PanelMessage
import io.github.nofuturekid.nova.ui.components.BtnVariant
import io.github.nofuturekid.nova.ui.components.Tone
import io.github.nofuturekid.nova.ui.components.UnraidButton
import io.github.nofuturekid.nova.ui.components.UnraidField
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import kotlinx.coroutines.launch

@Composable
internal fun ConnectionForm(
    id: String,
    service: Service,
    state: ServiceState,
    connections: ServiceConnections,
    onChanged: (ServiceState) -> Unit,
) {
    val scope = rememberCoroutineScope()
    // Never prefill a secret, including when only the URL changes. Nothing in saved instance state.
    var address by remember { mutableStateOf(state.addressOrNull.orEmpty()) }
    var username by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }

    fun submit(work: suspend () -> ServiceState) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            val result = work()
            busy = false
            if (result is ServiceState.Failed) {
                confirm = false
                error = result.message
            } else {
                onChanged(result)
            }
        }
    }

    if (busy) {
        LinearProgressIndicator()
        PanelMessage(stringResource(if (confirm) R.string.loading else R.string.ext_services_checking))
        return
    }
    if (confirm) {
        PanelMessage(stringResource(R.string.ext_services_confirm_disconnect))
        UnraidButton(
            onClick = { submit { connections.disconnect(id, service) } },
            label = stringResource(R.string.delete), tone = Tone.Danger, fullWidth = true,
        )
        return
    }

    PanelMessage(stringResource(R.string.ext_services_credentials, service.displayName))
    UnraidField(
        label = stringResource(R.string.address), value = address, onChange = { address = it },
        helper = stringResource(R.string.ext_services_https), placeholder = "https://server.example/",
        keyboardType = KeyboardType.Uri,
    )
    if (service == Service.QB) {
        UnraidField(
            label = stringResource(R.string.ext_services_username), value = username, onChange = { username = it },
            helper = stringResource(R.string.ext_services_qb_auth),
        )
    }
    val secretLabel = when {
        service == Service.PLEX -> R.string.ext_services_plex_token
        username.isNotBlank() -> R.string.ext_services_password
        else -> R.string.api_key
    }
    UnraidField(
        label = stringResource(secretLabel), value = secret, onChange = { secret = it },
        keyboardType = KeyboardType.Password, obscured = true,
    )
    error?.let { Text(stringResource(it), color = UnraidTheme.colors.danger, style = MaterialTheme.typography.bodyMedium) }
    UnraidButton(
        onClick = {
            val url = serviceUrl(address.trim())
            val config = url?.let { ServiceConnection(it.toString(), secret, username.trim()) }
            if (config == null || !config.validFor(service)) error = R.string.ext_services_invalid
            else submit { connections.connect(id, service, config) }
        },
        label = stringResource(R.string.ext_services_save), variant = BtnVariant.Filled,
        enabled = secret.isNotBlank() && address.isNotBlank(), fullWidth = true,
    )
    if (state != ServiceState.New) {
        UnraidButton(
            onClick = { confirm = true }, label = stringResource(R.string.ext_services_disconnect),
            variant = BtnVariant.Text, tone = Tone.Danger, fullWidth = true,
        )
    }
}
