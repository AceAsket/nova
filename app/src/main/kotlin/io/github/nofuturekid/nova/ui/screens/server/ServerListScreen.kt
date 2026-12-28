package io.github.nofuturekid.nova.ui.screens.server

import androidx.compose.ui.platform.LocalResources
import io.github.nofuturekid.nova.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import io.github.nofuturekid.nova.data.connection.WakeOnLan
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.model.endpoint
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.ui.components.Pill
import io.github.nofuturekid.nova.ui.screens.demo.LocalDemoEntry
import io.github.nofuturekid.nova.ui.components.Tone
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.components.UnraidCard
import io.github.nofuturekid.nova.ui.components.UnraidIconButton
import io.github.nofuturekid.nova.ui.theme.JetBrainsMono
import io.github.nofuturekid.nova.ui.theme.UnraidAlpha
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import javax.inject.Inject

data class ServerListUi(
    val servers: List<Server>,
    val activeId: String?,
    val mode: ConnectionMode = ConnectionMode.Local,
    val wakeAddresses: Map<String, String> = emptyMap(),
)

@HiltViewModel
class ServerListViewModel @Inject constructor(
    private val repo: ServerRepository,
    private val wake: WakeOnLan,
) : ViewModel() {

    val state: StateFlow<ServerListUi> = combine(
        repo.servers, repo.activeServer, repo.connectionMode, wake.addresses,
    ) { all, active, mode, addresses ->
        ServerListUi(all, active?.id, mode, addresses)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ServerListUi(emptyList(), null))

    suspend fun pick(id: String) = repo.setActive(id)
    suspend fun enterDemo() = repo.enterDemo()
    internal suspend fun saveWakeAddress(id: String, mac: String?) = wake.save(id, mac)
    internal suspend fun sendWakePacket(id: String, mac: String) = wake.send(id, mac)
}

@Composable
fun ServerListScreen(
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (Server) -> Unit,
    vm: ServerListViewModel = hiltViewModel(),
) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    val ui by vm.state.collectAsState()
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(t.bg)
            .windowInsetsPadding(WindowInsets.systemBars),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            UnraidIconButton(icon = { UC.ChevL(20.dp, t.text) }, onClick = onBack, contentDescription = res.getString(R.string.back))
            Text(
                text = res.getString(R.string.servers),
                color = t.text,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f),
            )
            UnraidIconButton(icon = { UC.Plus(20.dp, t.accent) }, onClick = onAdd, tone = Tone.Accent, contentDescription = res.getString(R.string.add_server))
        }

        val d = UnraidTheme.tokens
        val tryDemo = LocalDemoEntry.current
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = d.screenPad, end = d.screenPad, top = 8.dp, bottom = 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(d.gap),
        ) {
            items(ui.servers, key = { it.id }) { s ->
                val active = s.id == ui.activeId
                UnraidCard(
                    onClick = {
                        scope.launch {
                            vm.pick(s.id)
                            onBack()
                        }
                    },
                    background = if (active) t.accent.copy(alpha = UnraidAlpha.selectedRowFill) else t.surface,
                    borderColor = if (active) t.accent else t.border,
                    padding = 14.dp,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) t.accentDim else t.muted.copy(alpha = UnraidAlpha.tonalFill)),
                            contentAlignment = Alignment.Center,
                        ) {
                            UC.Server(20.dp, if (active) t.accent else t.muted)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                itemVerticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(s.name, color = t.text, style = MaterialTheme.typography.titleSmall)
                                if (s.isDemo) Pill(res.getString(R.string.demo), tone = Tone.Warn, dot = true)
                                if (active) Pill(res.getString(R.string.active), tone = Tone.Accent, dot = true)
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = if (s.isDemo) res.getString(R.string.demo_data) else s.endpoint(ui.mode).url,
                                color = t.muted,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                            )
                            if (!s.isDemo) {
                                WakeAction(
                                    serverName = s.name,
                                    address = ui.wakeAddresses[s.id],
                                    onSave = { vm.saveWakeAddress(s.id, it) },
                                    onSend = { vm.sendWakePacket(s.id, it) },
                                )
                            }
                        }
                        UnraidIconButton(
                            icon = { if (s.isDemo) UC.Trash(16.dp, t.muted) else UC.Edit(16.dp, t.muted) },
                            onClick = { onEdit(s) },
                            size = 32.dp,
                            contentDescription = if (s.isDemo) res.getString(R.string.remove_demo_server) else res.getString(R.string.edit_named, s.name),
                        )
                    }
                }
            }
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(UnraidTheme.tokens.rad))
                        .border(1.dp, t.border, RoundedCornerShape(UnraidTheme.tokens.rad))
                        .clickable(onClick = onAdd)
                        .padding(14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        UC.Plus(18.dp, t.muted)
                        Text(res.getString(R.string.add_another), color = t.muted, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            // The demo (ADR-0050), offered until it is in the list.
            if (tryDemo != null && ui.servers.none { it.isDemo }) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(UnraidTheme.tokens.rad))
                            .border(1.dp, t.border, RoundedCornerShape(UnraidTheme.tokens.rad))
                            .clickable {
                                scope.launch {
                                    vm.enterDemo()
                                    onBack()
                                }
                            }
                            .padding(14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            UC.Server(18.dp, t.muted)
                            Text(res.getString(R.string.try_demo), color = t.muted, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
    }
}
