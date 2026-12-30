package io.github.nofuturekid.nova.extensions.server

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.data.repository.ErrorReason
import io.github.nofuturekid.nova.extensions.local.PanelMessage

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
