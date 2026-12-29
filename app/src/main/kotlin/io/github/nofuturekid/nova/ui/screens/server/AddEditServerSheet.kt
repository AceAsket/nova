package io.github.nofuturekid.nova.ui.screens.server

import androidx.compose.ui.platform.LocalResources
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.appResources
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import io.github.nofuturekid.nova.data.local.ApiKeyStore
import io.github.nofuturekid.nova.data.model.EndpointUrl
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.data.repository.TestOutcome
import io.github.nofuturekid.nova.data.repository.UnraidRepository
import io.github.nofuturekid.nova.ui.components.BtnVariant
import io.github.nofuturekid.nova.ui.components.ConfirmDialog
import io.github.nofuturekid.nova.ui.components.ConfirmRequest
import io.github.nofuturekid.nova.ui.components.PERMISSIONS_HELP_URL
import io.github.nofuturekid.nova.ui.components.Tone
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.components.UnraidButton
import io.github.nofuturekid.nova.ui.components.UnraidField
import io.github.nofuturekid.nova.ui.components.UnraidIconButton
import io.github.nofuturekid.nova.ui.nav.SheetTarget
import io.github.nofuturekid.nova.ui.theme.UnraidAlpha
import io.github.nofuturekid.nova.ui.theme.UnraidDims
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import javax.inject.Inject

enum class TestState { Idle, Testing, Ok, Fail }

data class AddEditUiState(
    val name: String = "",
    val localHost: String = "",
    val localSsl: Boolean = false,
    val remoteHost: String = "",
    val remoteSsl: Boolean = true,
    val trustSelfSignedLocal: Boolean = false,
    val hasStoredPin: Boolean = false,
    val apiKey: String = "",
    val showKey: Boolean = false,
    val localTest: TestState = TestState.Idle,
    // The results are worded when shown, so they follow a language change while the form is open.
    val localTestMsg: (() -> String)? = null,
    // The first line of a successful test ("Connected · Unraid 7.4.0 · API 4.37.11"); the second is the message.
    val localTestTitle: (() -> String)? = null,
    val remoteTest: TestState = TestState.Idle,
    val remoteTestMsg: (() -> String)? = null,
    val remoteTestTitle: (() -> String)? = null,
    // Fingerprint captured at Test, pinned on save (null until confirmed).
    val pendingLocalCertSha256: String? = null,
    // When non-null, the sheet shows the cert-trust confirm dialog.
    val certDialogSha256: String? = null,
    val certDialogPrevious: String? = null,
    // Shown above the buttons when Save fails.
    @StringRes val saveError: Int? = null,
    // True when the failure was in the device's key storage: offers "Reset key storage".
    val keyStorageFailed: Boolean = false,
    val showKeyResetDialog: Boolean = false,
)

@HiltViewModel
class AddEditServerViewModel @Inject constructor(
    private val servers: ServerRepository,
    private val unraid: UnraidRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(AddEditUiState())
    val state: StateFlow<AddEditUiState> = _state.asStateFlow()

    /** The opening whose server the form shows and writes to; null once that is saved or deleted. */
    private var opened: SheetTarget? = null
    private var loaded = AddEditUiState()
    private var loadJob: Job? = null
    private var localTestJob: Job? = null
    private var remoteTestJob: Job? = null

    private val _writing = MutableStateFlow(false)

    /** True while a save, delete or key reset runs. */
    val writing: StateFlow<Boolean> = _writing.asStateFlow()

    /** Fills the form, once per opening: the app lock brings the sheet back with what was typed. */
    fun open(target: SheetTarget) {
        if (target === opened) return
        opened = target
        load(target.server)
    }

    private fun load(server: Server?) {
        // The same ViewModel serves successive sheet openings, even Add → Add.
        loadJob?.cancel()
        localTestJob?.cancel()
        remoteTestJob?.cancel()
        loaded = AddEditUiState()
        _state.value = loaded
        loadJob = viewModelScope.launch {
            val local = EndpointUrl.parse(server?.localUrl.orEmpty(), defaultSsl = false)
            val remote = EndpointUrl.parse(server?.remoteUrl.orEmpty(), defaultSsl = true)
            val pin = server?.id?.let { servers.pinFor(it) }
            val key = server?.id?.let { servers.apiKeyFor(it) }.orEmpty()
            ensureActive()
            loaded = AddEditUiState(
                name = server?.name.orEmpty(),
                localHost = local.host,
                localSsl = local.ssl,
                remoteHost = remote.host,
                remoteSsl = remote.ssl,
                trustSelfSignedLocal = server?.trustSelfSignedLocal ?: false,
                hasStoredPin = pin != null,
                pendingLocalCertSha256 = pin,
                apiKey = key,
            )
            _state.value = loaded
        }
    }

    /** What Save would store. */
    private fun AddEditUiState.input() = listOf(
        name, localHost, localSsl, remoteHost, remoteSsl, trustSelfSignedLocal, apiKey, pendingLocalCertSha256,
    )

    /** True when closing the form now would lose something the user entered or confirmed. */
    fun hasUnsavedChanges(): Boolean = _state.value.input() != loaded.input()

    // Cancel the request itself so returning to the original URL after an
    // edit cannot revive its result or certificate prompt.
    private fun AddEditUiState.invalidateLocalTest(): AddEditUiState {
        localTestJob?.cancel()
        return copy(
            localTest = TestState.Idle, localTestMsg = null, localTestTitle = null,
            certDialogSha256 = null, certDialogPrevious = null,
        )
    }

    private fun AddEditUiState.invalidateRemoteTest(): AddEditUiState {
        remoteTestJob?.cancel()
        return copy(remoteTest = TestState.Idle, remoteTestMsg = null, remoteTestTitle = null)
    }

    fun setName(v: String)      { _state.value = _state.value.copy(name = v) }
    fun setLocalHost(v: String) { _state.value = _state.value.invalidateLocalTest().copy(localHost = v, pendingLocalCertSha256 = null) }
    fun setLocalSsl(v: Boolean) { _state.value = _state.value.invalidateLocalTest().copy(localSsl = v, pendingLocalCertSha256 = null) }
    fun setRemoteHost(v: String){ _state.value = _state.value.invalidateRemoteTest().copy(remoteHost = v) }
    fun setRemoteSsl(v: Boolean){ _state.value = _state.value.invalidateRemoteTest().copy(remoteSsl = v) }
    fun setTrustSelfSigned(v: Boolean) {
        _state.value = _state.value.invalidateLocalTest().copy(trustSelfSignedLocal = v, pendingLocalCertSha256 = null)
    }
    fun setApiKey(v: String)    { _state.value = _state.value.invalidateLocalTest().invalidateRemoteTest().copy(apiKey = v) }
    fun toggleKeyVisible()      { _state.value = _state.value.copy(showKey = !_state.value.showKey) }

    /** Forget the captured certificate for this server (deliberate rotation).
     *  The next local connect re-runs first-use and re-prompts. */
    fun resetCertificate() {
        val id = opened?.server?.id ?: return
        // State first: a Save tapped before the store write finishes must not re-pin.
        _state.value = afterCertReset(_state.value.invalidateLocalTest())
        loaded = afterCertReset(loaded) // Stored at once, so it is not an unsaved change.
        viewModelScope.launch { servers.clearLocalCertPin(id) }
    }

    private fun keyMissing(s: AddEditUiState): Boolean =
        s.apiKey.isBlank() || s.apiKey.all { it == '•' }

    fun testLocal() {
        val s = _state.value.invalidateLocalTest()
        val url = EndpointUrl.compose(s.localHost, s.localSsl)
        if (url.isBlank()) return
        if (keyMissing(s)) {
            _state.value = s.copy(localTest = TestState.Fail, localTestMsg = { appResources.getString(R.string.enter_key) })
            return
        }
        _state.value = s.copy(localTest = TestState.Testing, localTestMsg = null)
        localTestJob = viewModelScope.launch {
            val allowSelfSigned = s.localSsl && s.trustSelfSignedLocal
            val out = unraid.testConnection(url, s.apiKey, allowSelfSigned, s.pendingLocalCertSha256)
            ensureActive()
            when (out) {
                is TestOutcome.Ok -> _state.value = _state.value.copy(
                    localTest = TestState.Ok, localTestTitle = { out.title }, localTestMsg = { out.detail },
                )
                is TestOutcome.Failed -> _state.value = _state.value.copy(
                    localTest = TestState.Fail,
                    // Without the switch a self-signed certificate is simply refused: name the switch (#395).
                    localTestMsg = if (out.certificateRefused && !s.trustSelfSignedLocal) {
                        { appResources.getString(R.string.certificate_refused_local, appResources.getString(R.string.trust_self_signed)) }
                    } else {
                        { out.message }
                    },
                )
                is TestOutcome.CertUntrusted -> _state.value = _state.value.copy(
                    localTest = TestState.Idle, certDialogSha256 = out.sha256, certDialogPrevious = null,
                )
                is TestOutcome.CertChanged -> _state.value = _state.value.copy(
                    localTest = TestState.Idle, certDialogSha256 = out.presented, certDialogPrevious = out.pinned,
                )
            }
        }
    }

    fun testRemote() {
        val s = _state.value.invalidateRemoteTest()
        val url = EndpointUrl.compose(s.remoteHost, s.remoteSsl)
        if (url.isBlank()) return
        if (keyMissing(s)) {
            _state.value = s.copy(remoteTest = TestState.Fail, remoteTestMsg = { appResources.getString(R.string.enter_key) })
            return
        }
        _state.value = s.copy(remoteTest = TestState.Testing, remoteTestMsg = null)
        remoteTestJob = viewModelScope.launch {
            // Remote always uses full CA validation (allowSelfSigned = false). A
            // self-signed remote cert therefore comes back as Failed, never a prompt.
            val out = unraid.testConnection(url, s.apiKey, allowSelfSigned = false)
            ensureActive()
            when (out) {
                is TestOutcome.Ok -> _state.value = _state.value.copy(
                    remoteTest = TestState.Ok, remoteTestTitle = { out.title }, remoteTestMsg = { out.detail },
                )
                is TestOutcome.Failed -> _state.value = _state.value.copy(remoteTest = TestState.Fail, remoteTestMsg = { out.message })
                is TestOutcome.CertUntrusted -> _state.value = _state.value.copy(remoteTest = TestState.Fail, remoteTestMsg = { appResources.getString(R.string.remote_untrusted) })
                is TestOutcome.CertChanged -> _state.value = _state.value.copy(remoteTest = TestState.Fail, remoteTestMsg = { appResources.getString(R.string.certificate_changed) })
            }
        }
    }

    /** User tapped "Trust" in the in-sheet cert dialog: remember the fingerprint
     *  (pinned on save) and re-run the local test, which now matches the pin. */
    fun confirmLocalCert() {
        val s = _state.value
        val fp = s.certDialogSha256 ?: return
        _state.value = s.copy(pendingLocalCertSha256 = fp, certDialogSha256 = null, certDialogPrevious = null)
        testLocal()
    }

    fun dismissCertDialog() {
        _state.value = _state.value.copy(certDialogSha256 = null, certDialogPrevious = null)
    }

    /**
     * Runs [block] for [target], unless the form shows another opening by now or something is being
     * written already: a second tap on Save would add a new server twice.
     */
    private fun write(target: SheetTarget, block: suspend () -> Unit) {
        if (_writing.value || target !== opened) return
        _writing.value = true
        viewModelScope.launch { try { block() } finally { _writing.value = false } }
    }

    /** A failure is of no interest to a form that was opened in the meantime. */
    private fun fail(target: SheetTarget, message: Int, keyStorage: Boolean = false) {
        if (target !== opened) return
        _state.value = _state.value.copy(saveError = message, keyStorageFailed = keyStorage)
    }

    private fun done(target: SheetTarget, onDone: () -> Unit) {
        // The buttons stay on the screen until the next frame; a tap there must find nothing to write to.
        if (target === opened) opened = null
        onDone()
    }

    fun save(target: SheetTarget, onDone: () -> Unit) {
        val s = _state.value
        if (s.name.isBlank()) return
        write(target) {
            _state.value = _state.value.copy(saveError = null, keyStorageFailed = false)
            trySave(target, s, onDone)
        }
    }

    private suspend fun trySave(target: SheetTarget, s: AddEditUiState, onDone: () -> Unit) {
        try {
            persist(target, s)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiKeyStore.KeyStorageException) {
            return fail(target, R.string.store_key_failed, keyStorage = true)
        } catch (_: Exception) {
            return fail(target, R.string.save_server_failed)
        }
        done(target, onDone)
    }

    fun requestKeyReset() { _state.value = _state.value.copy(showKeyResetDialog = true) }
    fun dismissKeyReset() { _state.value = _state.value.copy(showKeyResetDialog = false) }

    /** Explicit user-confirmed recovery: wipe all stored keys, then retry the save once. */
    fun confirmKeyReset(target: SheetTarget, onDone: () -> Unit) {
        val s = _state.value
        write(target) {
            _state.value = s.copy(showKeyResetDialog = false, saveError = null, keyStorageFailed = false)
            try {
                servers.resetKeyStorage()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return@write fail(target, R.string.reset_keys_failed)
            }
            trySave(target, s, onDone)
        }
    }

    private suspend fun persist(target: SheetTarget, s: AddEditUiState) {
        val localUrl = EndpointUrl.compose(s.localHost, s.localSsl)
        val remoteUrl = EndpointUrl.compose(s.remoteHost, s.remoteSsl)
        val hostname = EndpointUrl.normalizeHost(s.localHost).ifBlank { EndpointUrl.normalizeHost(s.remoteHost) }
        // If the user confirmed a self-signed cert at Test time, upsert stores that pin
        // in the same write as the entry (a separate write afterwards would let the new
        // server go active without it and prompt a second time). It also drops the pin
        // when trust is off.
        servers.upsert(
            Server(
                id = target.server?.id.orEmpty(),
                name = s.name.trim(),
                hostname = hostname,
                localUrl = localUrl,
                remoteUrl = remoteUrl,
                trustSelfSignedLocal = s.trustSelfSignedLocal,
            ),
            apiKey = s.apiKey,
            localCertPin = pinToPersist(s),
        )
    }

    fun delete(target: SheetTarget, onDone: () -> Unit) {
        val server = target.server ?: return
        write(target) {
            servers.delete(server.id)
            done(target, onDone)
        }
    }

    companion object {
        /** State after "Reset certificate": the in-flight fingerprint must go too,
         *  or Save re-pins it and Test matches it without prompting (internal for tests). */
        internal fun afterCertReset(s: AddEditUiState): AddEditUiState =
            s.copy(hasStoredPin = false, pendingLocalCertSha256 = null)

        /** The fingerprint Save persists, or null (internal for tests). */
        internal fun pinToPersist(s: AddEditUiState): String? =
            s.pendingLocalCertSha256.takeIf { s.trustSelfSignedLocal }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEditServerSheet(
    target: SheetTarget,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
    onDeleted: () -> Unit,
    vm: AddEditServerViewModel = hiltViewModel(),
) {
    val res = LocalResources.current
    val server = target.server
    // The ViewModel is shared by all openings, so it is told which one this is. The server and the identity
    // of the opening are one object: an old identity cannot come with another server.
    LaunchedEffect(target) { vm.open(target) }
    val state by vm.state.collectAsState()
    val writing by vm.writing.collectAsState()
    var askDelete by remember { mutableStateOf(false) }
    var askDiscard by remember { mutableStateOf(false) }
    val requestClose = { if (vm.hasUnsavedChanges()) askDiscard = true else onDismiss() }
    // A tap beside the sheet asks here before it hides the sheet.
    val mayChangeTo = remember(vm) {
        { value: SheetValue ->
            val ask = value == SheetValue.Hidden && vm.hasUnsavedChanges()
            if (ask) askDiscard = true
            !ask
        }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = mayChangeTo)
    val t = UnraidTheme.colors

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = t.surface2,
        dragHandle = null,
        // Dragging only scrolls the form: a sheet that follows the finger closes and loses the input (#388).
        sheetGesturesEnabled = false,
        // The sheet's own back handling hides it without asking.
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false),
    ) {
        BackHandler(onBack = requestClose)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // Keep connection checks and Save reachable in landscape and above the keyboard.
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (server != null) res.getString(R.string.edit_server) else res.getString(R.string.add_server),
                    color = t.text,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                UnraidIconButton(icon = { UC.X(20.dp, t.text) }, onClick = requestClose, contentDescription = res.getString(R.string.close))
            }
            Spacer(Modifier.height(12.dp))

            UnraidField(
                label = res.getString(R.string.server_name),
                value = state.name,
                onChange = vm::setName,
                placeholder = res.getString(R.string.server_example),
                leadingIcon = { UC.Server(18.dp, t.muted) },
            )

            // Local endpoint
            UnraidField(
                label = res.getString(R.string.local_host),
                value = state.localHost,
                onChange = vm::setLocalHost,
                placeholder = "192.168.11.2",
                leadingIcon = { UC.Wifi(18.dp, t.muted) },
                helper = res.getString(R.string.local_host_hint),
                keyboardType = KeyboardType.Uri,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
                Text(
                    res.getString(R.string.use_ssl),
                    color = t.text,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = state.localSsl, onCheckedChange = vm::setLocalSsl)
            }
            if (state.localSsl) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            res.getString(R.string.trust_self_signed),
                            color = t.text,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            res.getString(R.string.trust_self_signed_hint),
                            color = t.muted,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                    Switch(checked = state.trustSelfSignedLocal, onCheckedChange = vm::setTrustSelfSigned)
                }
                if (state.trustSelfSignedLocal && state.hasStoredPin) {
                    UnraidButton(
                        onClick = vm::resetCertificate,
                        label = res.getString(R.string.reset_certificate),
                        variant = BtnVariant.Text,
                        tone = Tone.Neutral,
                        leadingIcon = { UC.Refresh(14.dp, t.muted) },
                    )
                }
            }

            // Remote endpoint
            UnraidField(
                label = res.getString(R.string.remote_host),
                value = state.remoteHost,
                onChange = vm::setRemoteHost,
                placeholder = res.getString(R.string.remote_example),
                leadingIcon = { UC.Cloud(18.dp, t.muted) },
                helper = res.getString(R.string.remote_host_hint),
                keyboardType = KeyboardType.Uri,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            ) {
                Text(
                    res.getString(R.string.use_ssl),
                    color = t.text,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = state.remoteSsl, onCheckedChange = vm::setRemoteSsl)
            }

            UnraidField(
                label = res.getString(R.string.api_key),
                value = state.apiKey,
                onChange = vm::setApiKey,
                leadingIcon = { UC.Lock(18.dp, t.muted) },
                keyboardType = KeyboardType.Password,
                obscured = !state.showKey,
                trailing = {
                    UnraidIconButton(
                        icon = { if (state.showKey) UC.EyeOff(18.dp, t.muted) else UC.Eye(18.dp, t.muted) },
                        onClick = vm::toggleKeyVisible,
                        size = 32.dp,
                        contentDescription = if (state.showKey) res.getString(R.string.hide_key) else res.getString(R.string.show_key),
                    )
                },
                helper = res.getString(R.string.key_hint),
            )
            val uriHandler = LocalUriHandler.current
            UnraidButton(
                onClick = { runCatching { uriHandler.openUri(PERMISSIONS_HELP_URL) } },
                label = res.getString(R.string.permissions_help),
                variant = BtnVariant.Text,
                tone = Tone.Accent,
            )

            if (state.localHost.isNotBlank()) {
                TestConnectionPanel(
                    title = res.getString(R.string.test_local),
                    state = state.localTest,
                    onTest = vm::testLocal,
                    message = state.localTestMsg?.invoke(),
                    okTitle = state.localTestTitle?.invoke(),
                )
                Spacer(Modifier.height(8.dp))
            }
            if (state.remoteHost.isNotBlank()) {
                TestConnectionPanel(
                    title = res.getString(R.string.test_remote),
                    state = state.remoteTest,
                    onTest = vm::testRemote,
                    message = state.remoteTestMsg?.invoke(),
                    okTitle = state.remoteTestTitle?.invoke(),
                )
            }

            Spacer(Modifier.height(8.dp))

            state.saveError?.let {
                Text(text = res.getString(it), color = t.danger, style = MaterialTheme.typography.labelSmall)
                if (state.keyStorageFailed) {
                    UnraidButton(
                        onClick = vm::requestKeyReset,
                        label = res.getString(R.string.reset_keys),
                        variant = BtnVariant.Text,
                        tone = Tone.Danger,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }

            // With larger text or longer words Cancel and Save move below Delete instead of breaking inside a word.
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (server != null) {
                    UnraidButton(
                        onClick = { askDelete = true },
                        enabled = !writing,
                        label = res.getString(R.string.delete),
                        variant = BtnVariant.Tonal,
                        tone = Tone.Danger,
                        leadingIcon = { UC.Trash(14.dp, t.danger) },
                    )
                }
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                UnraidButton(
                    onClick = requestClose,
                    label = res.getString(R.string.cancel),
                    variant = BtnVariant.Text,
                    tone = Tone.Neutral,
                )
                Spacer(Modifier.width(4.dp))
                val canSave = state.name.isNotBlank() &&
                    (state.localHost.isNotBlank() || state.remoteHost.isNotBlank()) &&
                    state.apiKey.isNotBlank()
                UnraidButton(
                    onClick = { vm.save(target, onSaved) },
                    label = res.getString(R.string.save),
                    variant = BtnVariant.Filled,
                    enabled = canSave && !writing,
                )
                }
            }
            Spacer(Modifier.height(24.dp))

            ConfirmDialog(
                request = if (askDelete && server != null) ConfirmRequest(
                    title = res.getString(R.string.delete_server_title, server.name),
                    body = res.getString(R.string.delete_server_body),
                    confirmLabel = res.getString(R.string.delete),
                    tone = Tone.Danger,
                    icon = { UC.Trash(22.dp, t.danger) },
                    onConfirm = { askDelete = false; vm.delete(target, onDeleted) },
                ) else null,
                onDismiss = { askDelete = false },
            )

            ConfirmDialog(
                request = if (askDiscard) ConfirmRequest(
                    title = res.getString(R.string.discard_title),
                    body = res.getString(R.string.discard_body),
                    confirmLabel = res.getString(R.string.discard),
                    tone = Tone.Danger,
                    onConfirm = onDismiss,
                ) else null,
                onDismiss = { askDiscard = false },
            )

            ConfirmDialog(
                request = if (state.showKeyResetDialog) ConfirmRequest(
                    title = res.getString(R.string.reset_keys_title),
                    body = res.getString(R.string.reset_keys_warning),
                    confirmLabel = res.getString(R.string.reset_keys_confirm),
                    tone = Tone.Danger,
                    onConfirm = { vm.confirmKeyReset(target, onSaved) },
                ) else null,
                onDismiss = vm::dismissKeyReset,
            )

            state.certDialogSha256?.let { fp ->
                AlertDialog(
                    onDismissRequest = vm::dismissCertDialog,
                    shape = RoundedCornerShape(UnraidDims.radDialog),
                    containerColor = t.surface2,
                    titleContentColor = t.text,
                    textContentColor = t.muted,
                    title = {
                        Text(
                            text = if (state.certDialogPrevious == null) res.getString(R.string.trust_title) else res.getString(R.string.certificate_changed),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    text = {
                        Column {
                            Text(
                                text = if (state.certDialogPrevious == null)
                                    res.getString(R.string.self_signed)
                                else
                                    res.getString(R.string.changed_warning),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(8.dp))
                            state.certDialogPrevious?.let {
                                Text(res.getString(R.string.previous_fingerprint, it), style = MaterialTheme.typography.labelSmall, color = t.muted)
                                Spacer(Modifier.height(4.dp))
                            }
                            Text(res.getString(R.string.fingerprint, fp), style = MaterialTheme.typography.labelSmall, color = t.muted)
                        }
                    },
                    confirmButton = {
                        UnraidButton(
                            onClick = vm::confirmLocalCert,
                            label = if (state.certDialogPrevious == null) res.getString(R.string.trust) else res.getString(R.string.trust_new),
                            variant = BtnVariant.Text,
                            tone = Tone.Accent,
                        )
                    },
                    dismissButton = {
                        UnraidButton(
                            onClick = vm::dismissCertDialog,
                            label = res.getString(R.string.cancel),
                            variant = BtnVariant.Text,
                            tone = Tone.Neutral,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun TestConnectionPanel(
    title: String,
    state: TestState,
    onTest: () -> Unit,
    message: String?,
    /** First line after a successful test: the server's version. */
    okTitle: String? = null,
) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    val bg = when (state) {
        TestState.Ok   -> t.accent.copy(alpha = UnraidAlpha.softFill)
        TestState.Fail -> t.danger.copy(alpha = UnraidAlpha.softFill)
        else           -> t.muted.copy(alpha = UnraidAlpha.softFill)
    }
    val border = when (state) {
        TestState.Ok   -> t.accent.copy(alpha = UnraidAlpha.testStateBorder)
        TestState.Fail -> t.danger.copy(alpha = UnraidAlpha.testStateBorder)
        else           -> t.border
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(14.dp))
            .border(1.dp, border, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = when (state) {
                    TestState.Idle    -> title
                    TestState.Testing -> res.getString(R.string.connecting)
                    TestState.Ok      -> okTitle ?: res.getString(R.string.connected)
                    TestState.Fail    -> res.getString(R.string.connection_failed)
                },
                color = t.text,
                style = MaterialTheme.typography.labelLarge,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = when (state) {
                    TestState.Idle    -> res.getString(R.string.verify_before_save)
                    TestState.Testing -> res.getString(R.string.testing_graphql)
                    TestState.Ok      -> message ?: res.getString(R.string.ready_to_save)
                    TestState.Fail    -> message ?: res.getString(R.string.check_key)
                },
                color = t.muted,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        when (state) {
            TestState.Ok      -> UC.Check(20.dp, t.accent)
            TestState.Testing -> UC.Refresh(18.dp, t.accent)
            TestState.Fail, TestState.Idle -> UnraidButton(
                onClick = onTest,
                label = res.getString(R.string.test),
                variant = BtnVariant.Text,
            )
        }
    }
}
