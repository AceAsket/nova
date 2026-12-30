package io.github.nofuturekid.nova.extensions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.extensions.local.LocalPanel
import io.github.nofuturekid.nova.extensions.local.PanelMessage
import io.github.nofuturekid.nova.ui.components.Sparkline
import io.github.nofuturekid.nova.ui.components.UnraidButton
import io.github.nofuturekid.nova.ui.components.UnraidField
import io.github.nofuturekid.nova.ui.components.UnraidProgress
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import java.text.NumberFormat
import java.util.Locale
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun ImportedCard(manifest: CardManifest, data: ExtensionData) = key(data.serverId, manifest) {
    val t = UnraidTheme.colors
    val locale = LocalResources.current.configuration.locales[0]
    var document by remember { mutableStateOf<JsonElement?>(null) }
    var requestNumber by remember { mutableIntStateOf(0) }
    var addressVersion by remember { mutableIntStateOf(0) }
    LocalPanel(
        title = manifest.title.localized(locale),
        icon = { Text("JSON", color = t.accent, style = MaterialTheme.typography.labelSmall) },
    ) {
        if (manifest.source == "https") {
            if (data.isDemo) {
                PanelMessage(stringResource(R.string.ext_offline))
                return@LocalPanel
            }
            val vm: JsonCardViewModel = hiltViewModel()
            val saved by remember(vm) { vm.address(data.serverId, manifest) }
                .collectAsStateWithLifecycle(initialValue = null)
            val address = saved
            if (address == null) {
                PanelMessage(stringResource(R.string.loading))
                return@LocalPanel
            }
            JsonAddressField(
                saved = address,
                save = { vm.save(data.serverId, manifest, it) },
                fetch = { vm.read(data.serverId, manifest, address) },
                onEdit = { document = null; addressVersion++ },
                onResult = { document = it; requestNumber++ },
            )
        }
        for (row in manifest.rows) {
            val value = if (manifest.source == "https") document?.let { readNumber(it, row.metric) }
                else localMetrics[row.metric]?.invoke(data)?.toDouble()?.takeIf(Double::isFinite)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(row.label.localized(locale), Modifier.weight(1f), color = t.muted)
                Text(value?.let { formatReading(it, row.decimals, row.unit, locale) } ?: "—", color = t.text)
            }
            if (value != null && row.display == "bar") {
                UnraidProgress((value / row.max).coerceIn(0.0, 1.0).toFloat(), Modifier.fillMaxWidth())
            }
            if (row.display == "chart") {
                var history by remember(addressVersion) { mutableStateOf(emptyList<Float>()) }
                LaunchedEffect(value, addressVersion, requestNumber) {
                    if (value != null) {
                        val sample = (value / row.max).coerceIn(0.0, 1.0).toFloat()
                        history = history.takeLast(59) + sample
                    }
                }
                if (history.size >= 2 && value != null) {
                    Sparkline(history, t.accent, Modifier.fillMaxWidth(), height = 48.dp, maxValue = 1f)
                }
            }
        }
    }
}

/** The locale decides whether a space stands before the percent sign, as on the other cards (#414). */
internal fun formatReading(value: Double, decimals: Int, unit: String, locale: Locale): String {
    val percent = unit == "%"
    val format = if (percent) NumberFormat.getPercentInstance(locale) else NumberFormat.getNumberInstance(locale)
    format.maximumFractionDigits = decimals
    format.minimumFractionDigits = decimals
    return if (percent) format.format(value / 100) else format.format(value) + unit
}

@Composable
internal fun JsonAddressField(
    saved: String,
    save: suspend (String?) -> Unit,
    fetch: suspend () -> String,
    onEdit: () -> Unit,
    onResult: (JsonElement?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var url by remember(saved) { mutableStateOf(saved) }
    var pending by remember { mutableStateOf(false) }
    var error by remember(saved) { mutableStateOf<Int?>(null) }
    var receivedAt by remember(saved) { mutableStateOf<ZonedDateTime?>(null) }
    val edited = url.trim()
    val valid = remember(edited) { runCatching { safeJsonUrl(edited) }.isSuccess }
    val changed = edited != saved
    val clearing = changed && edited.isEmpty()
    UnraidField(
        label = stringResource(R.string.ext_data_url),
        value = url,
        onChange = {
            if (!pending) {
                url = it
                error = null
                receivedAt = null
                onEdit()
            }
        },
        keyboardType = KeyboardType.Uri,
        helper = stringResource(if (edited.isNotEmpty() && !valid) R.string.ext_url_hint else R.string.ext_data_hint),
        isError = edited.isNotEmpty() && !valid,
        modifier = Modifier.fillMaxWidth(),
    )
    val action = when {
        pending -> R.string.loading
        clearing -> R.string.ext_forget_url
        changed || saved.isEmpty() -> R.string.ext_save_url
        else -> R.string.ext_fetch
    }
    UnraidButton(
        label = stringResource(action),
        enabled = !pending && (valid || clearing),
        onClick = {
            pending = true
            error = null
            scope.launch {
                try {
                    if (changed) {
                        save(edited.ifEmpty { null })
                    } else {
                        val text = fetch()
                        val result = withContext(Dispatchers.Default) {
                            checkNesting(text)
                            Json.parseToJsonElement(text)
                        }
                        receivedAt = ZonedDateTime.now()
                        onResult(result)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    if (!changed) {
                        receivedAt = null
                        onResult(null)
                    }
                    error = if (changed) R.string.ext_write_error else R.string.ext_fetch_error
                } finally {
                    pending = false
                }
            }
        },
    )
    receivedAt?.let { at ->
        val locale = LocalResources.current.configuration.locales[0]
        val timestamp = remember(at, locale) {
            DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT, FormatStyle.MEDIUM).withLocale(locale).format(at)
        }
        Text(stringResource(R.string.ext_received_at, timestamp), color = UnraidTheme.colors.muted)
    }
    error?.let { Text(stringResource(it), color = UnraidTheme.colors.danger) }
}
