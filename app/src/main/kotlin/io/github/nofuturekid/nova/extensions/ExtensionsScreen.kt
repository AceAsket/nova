package io.github.nofuturekid.nova.extensions

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.model.OverviewCard
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.components.UnraidCard
import io.github.nofuturekid.nova.ui.components.UnraidIconButton
import io.github.nofuturekid.nova.ui.components.unraidSwitchColors
import io.github.nofuturekid.nova.ui.theme.UnraidTheme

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
    Column(
        Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(R.string.ext_enabled, server.name, state.active.size, state.entries.size),
            style = MaterialTheme.typography.titleMedium, color = t.accent,
        )
        Text(stringResource(R.string.ext_hint), style = MaterialTheme.typography.bodyMedium, color = t.muted)
        if (failed) Text(stringResource(R.string.ext_write_error), color = t.danger)
        for (entry in state.entries) key(entry.id) {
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
                }
            }
        }
    }
}
