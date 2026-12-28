package io.github.nofuturekid.nova.extensions

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.model.OverviewCard
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.ui.components.BtnVariant
import io.github.nofuturekid.nova.ui.components.Tone
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.components.UnraidButton
import io.github.nofuturekid.nova.ui.components.UnraidCard
import io.github.nofuturekid.nova.ui.components.UnraidField
import io.github.nofuturekid.nova.ui.components.UnraidIconButton
import io.github.nofuturekid.nova.ui.components.unraidSwitchColors
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ExtensionsScreen(onBack: () -> Unit, vm: ExtensionsViewModel = hiltViewModel()) {
    val catalog by vm.catalog.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val t = UnraidTheme.colors
    Column(
        Modifier.fillMaxSize().background(t.bg).systemBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UnraidIconButton({ UC.ChevL(20.dp, t.text) }, onBack, stringResource(R.string.back))
            Text(stringResource(R.string.extensions_title), color = t.text, style = MaterialTheme.typography.titleLarge)
        }
        val server = catalog?.server
        val state = catalog?.extensions
        if (server == null || state == null) {
            Text(stringResource(if (catalog == null) R.string.loading else R.string.no_server), color = t.muted)
        } else key(server.id) {
            CatalogContent(server, state, error == server.id, vm)
        }
    }
}

@Composable
private fun CatalogContent(server: Server, state: ExtensionState, failed: Boolean, vm: ExtensionsViewModel) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    var remove by remember { mutableStateOf<ExtensionEntry.Imported?>(null) }
    Column(
        Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(R.string.ext_enabled, server.name, state.active.size, state.entries.size),
            style = MaterialTheme.typography.titleMedium, color = t.accent,
        )
        Text(stringResource(R.string.ext_hint), style = MaterialTheme.typography.bodyMedium, color = t.muted)
        ImportSection(server, state.entries.filterIsInstance<ExtensionEntry.Imported>()) { vm.install(server.id, it) }
        if (failed) Text(stringResource(R.string.ext_write_error), color = t.danger)
        for (imported in listOf(true, false)) {
            val entries = state.entries.filter { (it is ExtensionEntry.Imported) == imported }
            if (entries.isEmpty()) continue
            Text(
                stringResource(if (imported) R.string.ext_installed else R.string.ext_builtin),
                style = MaterialTheme.typography.titleSmall, color = t.muted,
            )
            for (entry in entries) key(entry.id) {
                val card = OverviewCard.extension(entry.id)
                val enabled = card in state.active
                UnraidCard(Modifier.fillMaxWidth(), padding = 0.dp) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f).toggleable(enabled, role = Role.Switch) {
                                vm.enable(server.id, entry.id, it)
                            }.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(entry.title(res), color = t.text, style = MaterialTheme.typography.titleMedium)
                                Text(entry.description(res), color = t.muted, style = MaterialTheme.typography.bodyMedium)
                                if (card in state.layout.hidden) Text(
                                    stringResource(R.string.ext_hidden), color = t.accent,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            Switch(checked = enabled, onCheckedChange = null, colors = unraidSwitchColors())
                        }
                        if (entry is ExtensionEntry.Imported) UnraidIconButton(
                            { UC.Trash(20.dp, t.danger) }, { remove = entry },
                            stringResource(R.string.ext_remove, entry.title(res)),
                        )
                    }
                }
            }
        }
    }
    remove?.let { entry ->
        CardDialog(stringResource(R.string.ext_remove, entry.title(res)), { remove = null }) {
            Text(stringResource(R.string.ext_remove_body), color = t.muted)
            UnraidButton(
                { vm.uninstall(server.id, entry.id); remove = null },
                stringResource(R.string.delete), tone = Tone.Danger, fullWidth = true,
            )
        }
    }
}

@Composable
private fun ImportSection(server: Server, installed: List<ExtensionEntry.Imported>, install: (CardManifest) -> Unit) {
    val t = UnraidTheme.colors
    val context = LocalContext.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<ExtensionEntry.Imported?>(null) }
    var choices by remember { mutableStateOf(emptyList<CardManifest>()) }
    var link by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }
    var pickerFor by rememberSaveable { mutableStateOf<String?>(null) }

    fun load(read: suspend () -> List<CardManifest>) {
        busy = true
        invalid = false
        scope.launch {
            try {
                val cards = read()
                if (cards.size == 1) preview = ExtensionEntry.Imported(cards.single())
                else choices = cards
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                invalid = true
            } finally {
                busy = false
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && pickerFor == server.id) load { readCards(context.contentResolver, uri) }
        pickerFor = null
    }
    UnraidCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.ext_add), color = t.text, style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                UnraidButton(
                    {
                        pickerFor = server.id
                        picker.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                    },
                    stringResource(R.string.ext_file), enabled = !busy,
                )
                if (!server.isDemo) UnraidButton(
                    { link = true }, stringResource(R.string.ext_link), enabled = !busy,
                )
                UnraidButton(
                    {
                        load {
                            withContext(Dispatchers.IO) {
                                context.assets.open("extensions/quick-check.json").use {
                                    parseCards(it.readBounded(MAX_MANIFEST_BYTES))
                                }
                            }
                        }
                    },
                    stringResource(R.string.ext_sample), variant = BtnVariant.Outline, enabled = !busy,
                )
            }
            if (server.isDemo) Text(stringResource(R.string.ext_offline), color = t.muted, style = MaterialTheme.typography.bodySmall)
            if (busy) Text(stringResource(R.string.loading), color = t.muted)
            if (invalid) Text(stringResource(R.string.ext_invalid), color = t.danger)
        }
    }
    if (link) CardDialog(stringResource(R.string.ext_link), { link = false }) {
        UnraidField(
            stringResource(R.string.ext_manifest_url), url, { url = it.take(2048) },
            Modifier.fillMaxWidth(), placeholder = "https://", helper = stringResource(R.string.ext_url_hint),
            keyboardType = KeyboardType.Uri,
        )
        UnraidButton(
            {
                link = false
                load {
                    val text = fetchJson(url, MAX_MANIFEST_BYTES)
                    withContext(Dispatchers.Default) { parseCards(text) }
                }
            },
            stringResource(R.string.ext_preview), fullWidth = true, enabled = url.isNotBlank(),
        )
    }
    if (choices.isNotEmpty() && preview == null) CardDialog(
        stringResource(R.string.ext_add), { choices = emptyList() },
    ) {
        for (card in choices) {
            val entry = ExtensionEntry.Imported(card)
            UnraidCard(Modifier.fillMaxWidth(), onClick = { preview = entry }) {
                Column {
                    Text(entry.title(res), color = t.text, style = MaterialTheme.typography.titleMedium)
                    Text(entry.description(res), color = t.muted)
                }
            }
        }
    }
    preview?.let { entry ->
        val manifest = entry.manifest
        val previous = installed.find { it.id == entry.id }
        val problem = when {
            previous != null && previous.manifest.revision >= manifest.revision -> R.string.ext_stale
            previous == null && installed.size >= MAX_INSTALLED -> R.string.ext_limit
            else -> null
        }
        CardDialog(stringResource(R.string.ext_preview), { preview = null }) {
            Text(entry.title(res), style = MaterialTheme.typography.titleMedium, color = t.text)
            Text(manifest.id + " · " + entry.description(res), color = t.accent)
            for (row in manifest.rows) {
                Text(row.label.localized(res.configuration.locales[0]) + " · " + row.metric, color = t.text)
            }
            Text(stringResource(R.string.ext_permission), color = t.muted)
            if (manifest.source == "https") Text(stringResource(R.string.ext_manual), color = t.muted)
            if (problem != null) Text(stringResource(problem), color = t.danger)
            else UnraidButton(
                { install(manifest); preview = null; choices = emptyList() },
                stringResource(if (previous == null) R.string.ext_install else R.string.ext_upgrade),
                variant = BtnVariant.Filled, fullWidth = true,
            )
        }
    }
}

@Composable
private fun CardDialog(title: String, dismiss: () -> Unit, body: @Composable () -> Unit) {
    val t = UnraidTheme.colors
    Dialog(onDismissRequest = dismiss) {
        Surface(Modifier.widthIn(max = 460.dp).fillMaxWidth().imePadding(), shape = MaterialTheme.shapes.large, color = t.surface) {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = t.text)
                body()
                UnraidButton(dismiss, stringResource(R.string.cancel), variant = BtnVariant.Text, tone = Tone.Neutral, fullWidth = true)
            }
        }
    }
}
