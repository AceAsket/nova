package io.github.nofuturekid.nova.ui.screens.server

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Surface
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.connection.WakeResult
import io.github.nofuturekid.nova.data.connection.normalizeWakeMac
import io.github.nofuturekid.nova.ui.components.BtnVariant
import io.github.nofuturekid.nova.ui.components.Tone
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.components.UnraidButton
import io.github.nofuturekid.nova.ui.components.UnraidField
import io.github.nofuturekid.nova.ui.components.UnraidIconButton
import io.github.nofuturekid.nova.ui.theme.UnraidDims
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import kotlinx.coroutines.launch

@Composable
internal fun WakeAction(
    serverName: String,
    address: String?,
    onSave: suspend (String?) -> Boolean,
    onSend: suspend (String) -> WakeResult,
) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    val title = res.getString(R.string.wake_named, serverName)
    var open by rememberSaveable { mutableStateOf(false) }
    UnraidButton(
        label = res.getString(R.string.wake_on_lan),
        variant = BtnVariant.Text,
        modifier = Modifier.semantics { contentDescription = title },
        onClick = { open = true },
    )
    if (!open) return

    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    var input by rememberSaveable { mutableStateOf(address.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Int?>(null) }
    val mac = normalizeWakeMac(input)
    val invalid = input.isNotBlank() && mac == null
    val changed = mac != address || invalid
    Dialog(
        onDismissRequest = { if (!busy) open = false },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.padding(12.dp).widthIn(max = 440.dp).fillMaxWidth(),
            shape = RoundedCornerShape(UnraidDims.radDialog),
            color = t.surface2,
            contentColor = t.muted,
        ) {
            val focus = LocalFocusManager.current
            Column(Modifier.padding(20.dp)) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(scroll)) {
                    Text(title, Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.titleLarge, color = t.text)
                    status?.let { message ->
                        val success = message == R.string.wake_sent || message == R.string.wake_saved ||
                            message == R.string.wake_forgotten
                        Text(
                            res.getString(message),
                            color = if (success) t.text else t.danger,
                            modifier = Modifier.padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }
                    Text(res.getString(R.string.wake_help), modifier = Modifier.padding(bottom = 12.dp))
                    UnraidField(
                        label = res.getString(R.string.wake_mac),
                        value = input,
                        onChange = {
                            if (!busy) {
                                input = it
                                status = null
                            }
                        },
                        keyboardType = KeyboardType.Ascii,
                        placeholder = "00:11:22:33:44:55",
                        isError = invalid,
                        helper = if (invalid) res.getString(R.string.wake_invalid) else null,
                        trailing = if (input.isEmpty()) null else {
                            {
                                UnraidIconButton(
                                    icon = { UC.X(18.dp, t.muted) },
                                    contentDescription = res.getString(R.string.wake_clear),
                                    onClick = { input = ""; status = null },
                                    enabled = !busy,
                                )
                            }
                        },
                    )
                    if (changed || address == null) {
                        val removing = input.isBlank() && address != null
                        UnraidButton(
                            label = res.getString(if (removing) R.string.wake_forget else R.string.save),
                            enabled = !busy && changed && !invalid,
                            onClick = {
                                if (busy) return@UnraidButton
                                busy = true
                                focus.clearFocus()
                                scope.launch {
                                    status = if (onSave(mac)) {
                                        input = mac.orEmpty()
                                        if (mac == null) R.string.wake_forgotten else R.string.wake_saved
                                    } else {
                                        R.string.wake_save_failed
                                    }
                                    busy = false
                                    scroll.scrollTo(0)
                                }
                            },
                        )
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, androidx.compose.ui.Alignment.End),
                ) {
                    UnraidButton(
                        label = res.getString(R.string.close), onClick = { open = false },
                        variant = BtnVariant.Text, tone = Tone.Neutral, enabled = !busy,
                    )
                    UnraidButton(
                        label = res.getString(R.string.wake_send),
                        enabled = !busy && address != null && !changed,
                        onClick = {
                            if (busy || address == null || changed) return@UnraidButton
                            busy = true
                            focus.clearFocus()
                            status = null
                            scope.launch {
                                status = when (onSend(address)) {
                                    WakeResult.Sent -> R.string.wake_sent
                                    WakeResult.NoLan -> R.string.wake_no_lan
                                    WakeResult.Failed -> R.string.wake_failed
                                }
                                busy = false
                                scroll.scrollTo(0)
                            }
                        },
                    )
                }
            }
        }
    }
}
