package io.github.nofuturekid.nova.ui.screens

import androidx.compose.ui.platform.LocalResources
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.appResources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.nofuturekid.nova.data.repository.ErrorReason
import io.github.nofuturekid.nova.ui.components.BtnVariant
import io.github.nofuturekid.nova.ui.components.Tone
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.components.UnraidButton
import io.github.nofuturekid.nova.ui.screens.demo.LocalDemoEntry
import io.github.nofuturekid.nova.ui.theme.UnraidTheme

@Composable
fun LoadingState(modifier: Modifier = Modifier) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(40.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = t.accent)
        Spacer(Modifier.height(16.dp))
        Text(res.getString(R.string.connecting_server), color = t.muted, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * What a tab shows, for the error texts that name it: the noun in "can't read
 * {noun}" and the permission resource the server checks for it.
 */
enum class ErrorSubject(val noun: Int, val resource: String) {
    Array(R.string.subject_array, "ARRAY"),
    Docker(R.string.subject_containers, "DOCKER"),
    Vms(R.string.subject_vms, "VMS"),
    Shares(R.string.subject_shares, "SHARE"),
    ParityHistory(R.string.subject_parity_history, "ARRAY"),
}

/** The title and the explaining text of an error screen. */
data class ErrorTexts(val title: String, val body: String)

/**
 * The texts for [reason]. Resolved using the current app locale. [message] is the
 * server's own text and the body only for [ErrorReason.ServerError] (for [ErrorReason.Unreachable],
 * [ErrorReason.HttpError], [ErrorReason.Unreadable] and [ErrorReason.Redirected] it is the app's own sentence); the other
 * reasons explain what to do instead.
 * [subject] is null where a screen has none (generic wording).
 */
fun errorTexts(reason: ErrorReason, subject: ErrorSubject?, message: String): ErrorTexts = when (reason) {
    ErrorReason.Unreachable, ErrorReason.CertificateUnconfirmed ->
        ErrorTexts(appResources.getString(R.string.error_unreachable), message)
    // [message] names the status code and what it means (#393).
    ErrorReason.HttpError -> ErrorTexts(appResources.getString(R.string.error_http), message)
    ErrorReason.Unreadable -> ErrorTexts(appResources.getString(R.string.error_answer), message)
    ErrorReason.KeyRejected -> ErrorTexts(
        appResources.getString(R.string.error_key),
        appResources.getString(R.string.error_key_hint),
    )
    ErrorReason.Forbidden -> ErrorTexts(
        if (subject == null) appResources.getString(R.string.error_read_generic)
        else appResources.getString(R.string.error_read, appResources.getString(subject.noun)),
        (if (subject != null) appResources.getString(R.string.error_permission, subject.resource) + " " else "") +
            appResources.getString(R.string.error_viewer),
    )
    ErrorReason.ApiTooOld -> ErrorTexts(
        appResources.getString(R.string.error_old_api),
        appResources.getString(R.string.error_old_api_hint),
    )
    ErrorReason.ServiceOff -> when (subject) {
        ErrorSubject.Docker -> ErrorTexts(
            appResources.getString(R.string.error_docker_off),
            appResources.getString(R.string.error_docker_hint),
        )
        ErrorSubject.Vms -> ErrorTexts(
            appResources.getString(R.string.error_vms_off),
            appResources.getString(R.string.error_vms_hint),
        )
        // Only Docker and VMs can be switched off; anything else is the server's own error.
        else -> ErrorTexts(if (subject == null) appResources.getString(R.string.error_load_generic)
            else appResources.getString(R.string.error_load, appResources.getString(subject.noun)), message)
    }
    // [message] names the target ("The server redirects to https://...") and is already the advice.
    ErrorReason.Redirected -> ErrorTexts(appResources.getString(R.string.error_redirect), message)
    ErrorReason.ServerError -> ErrorTexts(if (subject == null) appResources.getString(R.string.error_load_generic)
            else appResources.getString(R.string.error_load, appResources.getString(subject.noun)), message)
}

/** Asks for the certificate question again; null outside [CertificateHost]. */
val LocalReviewCertificate = staticCompositionLocalOf<(() -> Unit)?> { null }

/** The way back to the certificate question (#395); shows nothing for any other [reason]. */
@Composable
fun ReviewCertificateButton(reason: ErrorReason, modifier: Modifier = Modifier) {
    val review = LocalReviewCertificate.current ?: return
    if (reason != ErrorReason.CertificateUnconfirmed) return
    UnraidButton(
        onClick = review,
        label = LocalResources.current.getString(R.string.review_certificate),
        modifier = modifier,
        variant = BtnVariant.Tonal,
        tone = Tone.Accent,
    )
}

@Composable
fun ErrorState(
    message: String,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    /** Raw technical text behind a "Show details" toggle; null when [message] is already the whole story. */
    detail: String? = null,
    /** Why the load failed; the default is the original "Can't reach the server" screen. */
    reason: ErrorReason = ErrorReason.Unreachable,
    /** What the tab shows; names it in the texts of the reasons that need it. */
    subject: ErrorSubject? = null,
) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    val texts = errorTexts(reason, subject, message)
    var showDetail by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(40.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        UC.Alert(36.dp, t.danger)
        Spacer(Modifier.height(8.dp))
        Text(
            text = texts.title,
            color = t.text,
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = texts.body,
            color = t.muted,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        if (detail != null) {
            Spacer(Modifier.height(4.dp))
            UnraidButton(
                onClick = { showDetail = !showDetail },
                label = if (showDetail) res.getString(R.string.hide_details) else res.getString(R.string.show_details),
                variant = BtnVariant.Text,
                tone = Tone.Accent,
            )
            if (showDetail) {
                Text(
                    text = detail,
                    color = t.muted,
                    style = MaterialTheme.typography.labelSmall,
                    textAlign = TextAlign.Center,
                )
            }
        }
        ReviewCertificateButton(reason, Modifier.padding(top = 16.dp))
        if (onRetry != null) {
            Spacer(Modifier.height(16.dp))
            UnraidButton(
                onClick = onRetry,
                label = res.getString(R.string.retry),
                variant = BtnVariant.Tonal,
                tone = Tone.Accent,
                leadingIcon = { UC.Refresh(14.dp, t.accent) },
            )
        }
    }
}

@Composable
fun NoServerState(onAdd: () -> Unit, modifier: Modifier = Modifier) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(40.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        UC.Cloud(36.dp, t.muted)
        Spacer(Modifier.height(8.dp))
        Text(res.getString(R.string.no_servers), color = t.text, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            text = res.getString(R.string.add_first),
            color = t.muted,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        UnraidButton(
            onClick = onAdd,
            label = res.getString(R.string.add_server),
            variant = BtnVariant.Filled,
            leadingIcon = { UC.Plus(14.dp, androidx.compose.ui.graphics.Color(0xFF06120E)) },
        )
        // The demo (ADR-0050): a second, quieter choice for whoever has no server to add.
        LocalDemoEntry.current?.let { tryDemo ->
            Spacer(Modifier.height(8.dp))
            UnraidButton(onClick = tryDemo, label = res.getString(R.string.try_demo), variant = BtnVariant.Text)
            Text(
                text = res.getString(R.string.demo_hint),
                color = t.muted,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun OfflineEmpty(label: String, modifier: Modifier = Modifier) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(60.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        UC.Cloud(36.dp, t.muted)
        Spacer(Modifier.height(8.dp))
        Text(res.getString(R.string.offline), color = t.text, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            text = res.getString(R.string.offline_label, label),
            color = t.muted,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
    }
}
