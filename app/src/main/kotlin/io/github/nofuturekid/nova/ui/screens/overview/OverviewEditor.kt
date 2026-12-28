package io.github.nofuturekid.nova.ui.screens.overview

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.model.OverviewCard
import io.github.nofuturekid.nova.data.model.OverviewLayout
import io.github.nofuturekid.nova.ui.components.BtnVariant
import io.github.nofuturekid.nova.ui.components.Tone
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.components.UnraidButton
import io.github.nofuturekid.nova.ui.components.UnraidIconButton
import io.github.nofuturekid.nova.ui.theme.UnraidTheme

@Composable
internal fun OverviewEditor(
    initial: OverviewLayout,
    onDismiss: () -> Unit,
    onSave: (OverviewLayout) -> Unit,
    extensions: Map<OverviewCard, String> = emptyMap(),
) {
    val available = OverviewCard.entries + extensions.keys
    val saver = Saver<OverviewLayout, String>(
        save = { it.encode() }, restore = { OverviewLayout.decode(it, available) },
    )
    var draft by rememberSaveable(available, stateSaver = saver) { mutableStateOf(initial) }
    val heights = remember { mutableMapOf<OverviewCard, Int>() }
    val res = LocalResources.current
    val t = UnraidTheme.colors
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.padding(12.dp).widthIn(max = 480.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = t.surface2,
        ) {
            Column(Modifier.padding(12.dp)) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                    Text(
                        res.getString(R.string.overview_customize), Modifier.padding(8.dp),
                        style = MaterialTheme.typography.titleLarge, color = t.text,
                    )
                    Text(
                        res.getString(R.string.overview_hint), Modifier.padding(8.dp),
                        style = MaterialTheme.typography.bodyMedium, color = t.muted,
                    )
                    draft.order.forEachIndexed { index, card ->
                        key(card) {
                            val label = extensions[card] ?: res.getString(card.title())
                            val checked = card !in draft.hidden
                            val enabled = !checked || draft.visible.size > 1
                            var offset by remember { mutableFloatStateOf(0f) }
                            Row(
                                modifier = Modifier.fillMaxWidth().onSizeChanged { heights[card] = it.height }
                                    .zIndex(if (offset == 0f) 0f else 1f)
                                    .graphicsLayer { translationY = offset }
                                    .background(t.surface2),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // Only the handle drags. A swipe elsewhere scrolls the editor.
                                Box(
                                    Modifier.size(48.dp).testTag("reorder-${card.id}").pointerInput(card) {
                                        detectVerticalDragGestures(
                                            onDragEnd = { offset = 0f },
                                            onDragCancel = { offset = 0f },
                                        ) { change, delta ->
                                            change.consume()
                                            offset += delta
                                            val step = if (offset > 0) 1 else -1
                                            // Subtract each crossed row's actual height, including wrapped labels.
                                            while (true) {
                                                val adjacent = draft.order.getOrNull(draft.order.indexOf(card) + step)
                                                val height = heights[adjacent] ?: break
                                                if (height <= 0 || step * offset <= height / 2f) break
                                                draft = draft.move(card, step)
                                                offset -= step * height
                                            }
                                        }
                                    },
                                    contentAlignment = Alignment.Center,
                                ) { UC.Menu(20.dp, t.muted) }
                                Row(
                                    Modifier.weight(1f).heightIn(min = 48.dp)
                                        .toggleable(checked, enabled = enabled, role = Role.Checkbox) {
                                            draft = draft.toggle(card)
                                        },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(checked, onCheckedChange = null, enabled = enabled)
                                    Text(
                                        label, Modifier.padding(start = 8.dp), color = if (checked) t.text else t.muted,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                UnraidIconButton(
                                    icon = { Box(Modifier.rotate(180f)) { UC.ChevD(tint = LocalContentColor.current) } },
                                    onClick = { draft = draft.move(card, -1) },
                                    contentDescription = res.getString(R.string.overview_up, label),
                                    enabled = index > 0,
                                )
                                UnraidIconButton(
                                    icon = { UC.ChevD(tint = LocalContentColor.current) },
                                    onClick = { draft = draft.move(card, 1) },
                                    contentDescription = res.getString(R.string.overview_down, label),
                                    enabled = index < draft.order.lastIndex,
                                )
                            }
                        }
                    }
                    UnraidButton(
                        onClick = { draft = OverviewLayout(available) },
                        label = res.getString(R.string.overview_reset),
                        variant = BtnVariant.Text,
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    UnraidButton(
                        onClick = onDismiss, label = res.getString(R.string.cancel),
                        variant = BtnVariant.Text, tone = Tone.Neutral,
                    )
                    UnraidButton(onClick = { onSave(draft) }, label = res.getString(R.string.save), variant = BtnVariant.Filled)
                }
            }
        }
    }
}

private fun OverviewCard.title() = when (this) {
    OverviewCard.Array -> R.string.array
    OverviewCard.Cpu -> R.string.cpu
    OverviewCard.Memory -> R.string.memory
    OverviewCard.Network -> R.string.network
    OverviewCard.Temperature -> R.string.temperature
    OverviewCard.Docker -> R.string.containers
    OverviewCard.Vms -> R.string.virtual_machines
    OverviewCard.System -> R.string.system
    else -> R.string.extensions_title
}
