package io.github.nofuturekid.nova.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.repository.UnraidGateway
import io.github.nofuturekid.nova.data.repository.UnraidRepository
import io.github.nofuturekid.nova.ui.components.BtnVariant
import io.github.nofuturekid.nova.ui.components.Tone
import io.github.nofuturekid.nova.ui.components.UnraidButton
import io.github.nofuturekid.nova.ui.theme.UnraidDims
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Certificate trust (TOFU, ADR-0041). */
@HiltViewModel
class CertificateViewModel @Inject constructor(private val unraid: UnraidGateway) : ViewModel() {
    val prompt: StateFlow<UnraidRepository.CertPrompt?> =
        unraid.certPrompt.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun trust(serverId: String, sha256: String) = viewModelScope.launch {
        unraid.trustLocalCertificate(serverId, sha256)
    }

    fun dismiss(shown: UnraidRepository.CertPrompt) = unraid.dismissCertPrompt(shown)

    fun review() = unraid.reviewCertificate()
}

/**
 * Asks "Trust this certificate?" over whichever screen is open, and gives every screen in [content]
 * the way back to that question ([ReviewCertificateButton]) (#395, #411).
 */
@Composable
fun CertificateHost(vm: CertificateViewModel = hiltViewModel(), content: @Composable () -> Unit) {
    val res = LocalResources.current
    CompositionLocalProvider(LocalReviewCertificate provides { vm.review() }, content = content)

    val certPrompt by vm.prompt.collectAsStateWithLifecycle()
    certPrompt?.let { p ->
        val t = UnraidTheme.colors
        AlertDialog(
            onDismissRequest = { vm.dismiss(p) },
            shape = RoundedCornerShape(UnraidDims.radDialog),
            containerColor = t.surface2,
            titleContentColor = t.text,
            textContentColor = t.muted,
            title = {
                Text(
                    text = if (p.previousSha256 == null) res.getString(R.string.trust_title) else res.getString(R.string.certificate_changed),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Column {
                    Text(
                        text = if (p.previousSha256 == null)
                            res.getString(R.string.trust_local, p.serverName)
                        else
                            res.getString(R.string.trust_changed, p.serverName),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    if (p.previousSha256 != null) {
                        Text(
                            text = res.getString(R.string.previous_fingerprint, p.previousSha256),
                            style = MaterialTheme.typography.labelSmall,
                            color = t.muted,
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        text = res.getString(R.string.fingerprint, p.presentedSha256),
                        style = MaterialTheme.typography.labelSmall,
                        color = t.muted,
                    )
                }
            },
            confirmButton = {
                UnraidButton(
                    onClick = { vm.trust(p.serverId, p.presentedSha256) },
                    label = if (p.previousSha256 == null) res.getString(R.string.trust) else res.getString(R.string.trust_new),
                    variant = BtnVariant.Text,
                    tone = Tone.Accent,
                )
            },
            dismissButton = {
                UnraidButton(
                    onClick = { vm.dismiss(p) },
                    label = res.getString(R.string.cancel),
                    variant = BtnVariant.Text,
                    tone = Tone.Neutral,
                )
            },
        )
    }
}
