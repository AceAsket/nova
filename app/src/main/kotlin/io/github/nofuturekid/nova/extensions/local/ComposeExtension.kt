package io.github.nofuturekid.nova.extensions.local

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.model.Access
import io.github.nofuturekid.nova.data.model.ContainerStatus
import io.github.nofuturekid.nova.data.repository.UnraidGateway
import io.github.nofuturekid.nova.extensions.ExtensionActions
import io.github.nofuturekid.nova.extensions.ExtensionData
import io.github.nofuturekid.nova.extensions.NovaExtension
import io.github.nofuturekid.nova.ui.components.BtnVariant
import io.github.nofuturekid.nova.ui.components.Tone
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.components.UnraidButton
import io.github.nofuturekid.nova.ui.components.ViewOnly
import io.github.nofuturekid.nova.ui.components.ViewOnlyNote
import io.github.nofuturekid.nova.ui.screens.docker.ComposeGroup
import io.github.nofuturekid.nova.ui.screens.docker.groupByComposeProject
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch

internal class ComposeExtension(
    private val dispatch: suspend (ProjectBatch, Target) -> Unit,
) : NovaExtension {
    @Inject constructor(gateway: UnraidGateway) : this({ plan, target ->
        val api = gateway.actionsFor(plan.serverId)
        when (plan.operation) {
            ProjectOperation.Start -> api.startContainer(target.id, paused = target.status == ContainerStatus.Paused)
            ProjectOperation.Stop -> api.stopContainer(target.id)
        }
    })

    override val id = "compose"
    override val titleRes = R.string.ext_local_compose
    override val descriptionRes = R.string.ext_local_compose_description

    // The registry keeps this instance through grid recycling, navigation and activity recreation.
    // Keep only a summary per profile. No command or container ID can be replayed on resume.
    private val interruptions = mutableStateMapOf<String, Interruption>()

    @Composable
    override fun Observe(data: ExtensionData) {
        val notice = interruptions[data.serverId] ?: return
        val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
        if (!state.isAtLeast(Lifecycle.State.RESUMED)) return
        val t = UnraidTheme.colors
        val title = when (notice.operation) {
            ProjectOperation.Start -> R.string.ext_local_start_interrupted
            ProjectOperation.Stop -> R.string.ext_local_stop_interrupted
        }
        fun dismiss() {
            if (interruptions[data.serverId] === notice) interruptions.remove(data.serverId)
        }
        AlertDialog(
            onDismissRequest = ::dismiss,
            containerColor = t.surface2,
            titleContentColor = t.text,
            textContentColor = t.muted,
            title = { Text(stringResource(title, notice.project), maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = { Text(stringResource(R.string.ext_local_interrupted, notice.attempted, notice.total)) },
            confirmButton = {
                UnraidButton(::dismiss, stringResource(R.string.close), variant = BtnVariant.Text)
            },
        )
    }

    @Composable
    override fun Card(data: ExtensionData, actions: ExtensionActions) {
        val groups = remember(data.containers) { data.containers?.let(::groupByComposeProject) }
        var selection by remember(data.serverId) { mutableStateOf<Selection?>(null) }
        LocalPanel(
            title = stringResource(R.string.ext_local_compose),
            icon = { UC.Docker(18.dp, UnraidTheme.colors.accent) },
            onClick = actions.openDocker,
        ) {
            when {
                groups == null -> PanelMessage(stringResource(R.string.live_unavailable))
                groups.isEmpty() -> PanelMessage(stringResource(R.string.no_containers))
                else -> PreviewList(data.serverId, groups) { group ->
                    ProjectRow(group) { selection = Selection(group.project) }
                }
            }
        }
        selection?.let { selected ->
            val group = groups?.firstOrNull { it.project == selected.project }
            if (group != null) key(data.serverId, selected) {
                ProjectDialog(
                    group, data, actions, dispatch,
                    onInterrupted = { interruptions[data.serverId] = it },
                    onDismiss = { selection = null },
                )
            }
        }
    }
}

// A null project is a valid group (containers without a Compose label).
private data class Selection(val project: String?)

private data class Interruption(
    val project: String,
    val operation: ProjectOperation,
    val attempted: Int,
    val total: Int,
)

@Composable
private fun ProjectRow(group: ComposeGroup, onClick: () -> Unit) {
    val t = UnraidTheme.colors
    val running = group.containers.count { it.status == ContainerStatus.Running }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                group.title, color = t.text, style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(R.string.ext_local_running, running, group.containers.size),
                color = if (running == group.containers.size) t.accent else t.muted,
                style = MaterialTheme.typography.labelMedium,
            )
        }
        UC.ChevR(18.dp, t.muted)
    }
}

@Composable
private fun ProjectDialog(
    group: ComposeGroup,
    data: ExtensionData,
    actions: ExtensionActions,
    dispatch: suspend (ProjectBatch, Target) -> Unit,
    onInterrupted: (Interruption) -> Unit,
    onDismiss: () -> Unit,
) {
    val t = UnraidTheme.colors
    val latest by rememberUpdatedState(data)
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<ProjectBatch?>(null) }
    var running by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<BatchResult?>(null) }
    val batch = pending
    LifecycleStartEffect(scope) {
        onStopOrDispose {
            scope.coroutineContext.cancelChildren()
            pending = null
        }
    }
    fun confirm(plan: ProjectBatch) {
        if (running || pending != plan) return
        running = true
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var attempted = 0
            try {
                result = plan.execute({ latest }) { target ->
                    attempted++
                    dispatch(plan, target)
                }
            } catch (cancelled: CancellationException) {
                // A cancelled in-flight request may have reached Unraid. Do not count successes.
                onInterrupted(Interruption(plan.project, plan.operation, attempted, plan.targets.size))
                onDismiss()
                throw cancelled
            } finally {
                pending = null
                running = false
            }
        }
    }

    Dialog(
        onDismissRequest = {
            if (!running) {
                if (batch == null) onDismiss() else pending = null
            }
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            Modifier.padding(16.dp).widthIn(max = 480.dp).fillMaxWidth()
                .then(if (running) Modifier.keepScreenOn() else Modifier),
            shape = MaterialTheme.shapes.extraLarge, color = t.surface,
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    group.title, color = t.text, style = MaterialTheme.typography.titleLarge,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (batch != null) {
                    val start = batch.operation == ProjectOperation.Start
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            val message = when {
                                running -> R.string.ext_local_working
                                start -> R.string.ext_local_confirm_start
                                else -> R.string.ext_local_confirm_stop
                            }
                            PanelMessage(stringResource(message, batch.targets.size))
                        }
                        items(batch.targets) { Text(it.name, color = t.text, style = MaterialTheme.typography.bodyMedium) }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (running) {
                            UnraidButton(
                                onClick = { scope.coroutineContext.cancelChildren() },
                                label = stringResource(R.string.ext_local_cancel_remaining),
                                variant = BtnVariant.Text,
                            )
                        } else {
                            UnraidButton({ pending = null }, stringResource(R.string.cancel), variant = BtnVariant.Text)
                            UnraidButton(
                                onClick = { confirm(batch) },
                                label = stringResource(if (start) R.string.start else R.string.stop),
                                tone = if (start) Tone.Accent else Tone.Danger,
                                enabled = data.dockerAccess != Access.Denied,
                            )
                        }
                    }
                } else {
                    LazyColumn(Modifier.weight(1f, fill = false)) {
                        item {
                            when (val outcome = result) {
                                BatchResult.Finished -> PanelMessage(stringResource(R.string.ext_local_finished))
                                BatchResult.Changed -> PanelMessage(stringResource(R.string.ext_local_changed))
                                is BatchResult.Failed -> Text(
                                    stringResource(
                                        R.string.ext_local_failed, outcome.name,
                                        outcome.reason ?: stringResource(R.string.action_failed),
                                    ),
                                    color = t.danger,
                                )
                                null -> Unit
                            }
                            if (data.dockerAccess == Access.Denied) ViewOnlyNote(ViewOnly.Containers)
                        }
                        items(group.containers) { container ->
                            ContainerRow(container, data.stats[container.id]) {
                                onDismiss()
                                actions.openContainer(container)
                            }
                        }
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (operation in ProjectOperation.entries) {
                            val plan = data.plan(group.project, operation) ?: continue
                            val start = operation == ProjectOperation.Start
                            UnraidButton(
                                onClick = { pending = plan },
                                label = stringResource(
                                    if (start) R.string.ext_local_start_count else R.string.ext_local_stop_count,
                                    plan.targets.size,
                                ),
                                tone = if (start) Tone.Accent else Tone.Danger,
                            )
                        }
                        UnraidButton(onDismiss, stringResource(R.string.close), variant = BtnVariant.Text)
                    }
                }
            }
        }
    }
}
