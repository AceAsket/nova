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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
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

@Composable
internal fun ImportedCard(manifest: CardManifest, data: ExtensionData) = key(data.serverId, manifest) {
    val t = UnraidTheme.colors
    val locale = LocalResources.current.configuration.locales[0]
    val remote = manifest.source == "https"
    var document by remember { mutableStateOf<JsonElement?>(null) }
    var requestNumber by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var url by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LocalPanel(
        title = manifest.title.localized(locale),
        icon = { Text("JSON", color = t.accent, style = MaterialTheme.typography.labelSmall) },
    ) {
        if (remote) {
            if (data.isDemo) {
                PanelMessage(stringResource(R.string.ext_offline))
                return@LocalPanel
            }
            UnraidField(
                label = stringResource(R.string.ext_data_url),
                value = url,
                onChange = {
                    if (!pending) {
                        url = it.take(2048)
                        failed = false
                        document = null
                    }
                },
                keyboardType = KeyboardType.Uri,
                helper = stringResource(R.string.ext_url_hint),
                modifier = Modifier.fillMaxWidth(),
            )
            UnraidButton(
                label = stringResource(if (pending) R.string.loading else R.string.ext_fetch),
                enabled = !pending && url.isNotBlank(),
                onClick = {
                    pending = true
                    failed = false
                    scope.launch {
                        try {
                            val text = fetchJson(url, MAX_RESPONSE_BYTES)
                            document = withContext(Dispatchers.Default) {
                                checkNesting(text)
                                Json.parseToJsonElement(text)
                            }
                            requestNumber++
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            document = null
                            failed = true
                        } finally {
                            pending = false
                        }
                    }
                },
            )
            if (failed) Text(stringResource(R.string.ext_fetch_error), color = t.danger)
        }
        for (row in manifest.rows) {
            val value = if (remote) document?.let { readNumber(it, row.metric) }
                else localMetrics[row.metric]?.invoke(data)?.toDouble()?.takeIf(Double::isFinite)
            val formatter = remember(locale, row.decimals) {
                NumberFormat.getNumberInstance(locale).apply {
                    maximumFractionDigits = row.decimals
                    minimumFractionDigits = row.decimals
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(row.label.localized(locale), Modifier.weight(1f), color = t.muted)
                Text(value?.let { formatter.format(it) + row.unit } ?: "—", color = t.text)
            }
            if (value != null && row.display == "bar") {
                UnraidProgress((value / row.max).coerceIn(0.0, 1.0).toFloat(), Modifier.fillMaxWidth())
            }
            if (row.display == "chart") {
                var history by remember(url) { mutableStateOf(emptyList<Float>()) }
                LaunchedEffect(value, url, requestNumber) {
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
