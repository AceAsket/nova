package io.github.nofuturekid.nova.extensions.local

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.ui.components.BtnVariant
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.components.UnraidButton
import io.github.nofuturekid.nova.ui.components.UnraidCard
import io.github.nofuturekid.nova.ui.theme.UnraidTheme

@Composable
internal fun LocalPanel(
    title: String,
    icon: @Composable () -> Unit,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val t = UnraidTheme.colors
    UnraidCard(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                icon()
                Text(title, Modifier.weight(1f), color = t.text, style = MaterialTheme.typography.titleSmall)
                if (onClick != null) UC.ChevR(18.dp, t.muted)
            }
            content()
        }
    }
}

@Composable
internal fun PanelMessage(message: String) {
    Text(message, color = UnraidTheme.colors.muted, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun <T> PreviewList(serverId: String, items: List<T>, row: @Composable (T) -> Unit) {
    var expanded by rememberSaveable(serverId) { mutableStateOf(false) }
    val limit = 3
    for (item in if (expanded) items else items.take(limit)) row(item)
    if (items.size > limit) {
        UnraidButton(
            onClick = { expanded = !expanded },
            label = if (expanded) stringResource(R.string.hide_details)
                else stringResource(R.string.ext_local_show_all, items.size),
            variant = BtnVariant.Text,
            fullWidth = true,
        )
    }
}
