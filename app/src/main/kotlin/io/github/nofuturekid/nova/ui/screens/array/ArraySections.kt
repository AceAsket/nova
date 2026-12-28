package io.github.nofuturekid.nova.ui.screens.array

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.model.ParityHistoryEntry
import io.github.nofuturekid.nova.data.model.ParityOutcome
import io.github.nofuturekid.nova.data.model.UserShare
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.ui.components.ExpandIndicator
import io.github.nofuturekid.nova.ui.components.Pill
import io.github.nofuturekid.nova.ui.components.Tone
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.components.UnraidCard
import io.github.nofuturekid.nova.ui.components.UnraidProgress
import io.github.nofuturekid.nova.ui.screens.ErrorSubject
import io.github.nofuturekid.nova.ui.screens.errorTexts
import io.github.nofuturekid.nova.ui.theme.UnraidTheme
import io.github.nofuturekid.nova.ui.util.durationLabel
import io.github.nofuturekid.nova.ui.util.formatArrayCapacity
import java.time.Duration
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** The collapsible sections below the disks (#324). A closed one is not loaded. */
enum class ArraySection(@StringRes val title: Int, val subject: ErrorSubject) {
    Shares(R.string.shares, ErrorSubject.Shares),
    ParityHistory(R.string.parity_history, ErrorSubject.ParityHistory),
}

@Immutable
data class ArraySections(
    val shares: DomainState<List<UserShare>>,
    val parityHistory: DomainState<List<ParityHistoryEntry>>,
    val open: Set<ArraySection>,
    val onToggle: (ArraySection) -> Unit,
)

internal fun LazyListScope.arraySections(s: ArraySections) {
    section(ArraySection.Shares, s, s.shares, empty = R.string.shares_empty) { shares ->
        item(key = "shares-note") { SharesNote() }
        items(shares, key = { "share-${it.name}" }) { ShareCard(it) }
    }
    section(ArraySection.ParityHistory, s, s.parityHistory, empty = R.string.parity_history_empty) { runs ->
        items(runs) { ParityRunCard(it) }
    }
}

/** The header and, while open, the content or one short note in its place: a failure stays in here. */
private fun <T> LazyListScope.section(
    section: ArraySection,
    s: ArraySections,
    state: DomainState<List<T>>,
    @StringRes empty: Int,
    content: LazyListScope.(List<T>) -> Unit,
) {
    val open = section in s.open
    item(key = "section-$section") { SectionHeader(section, open) { s.onToggle(section) } }
    if (!open) return
    when (state) {
        is DomainState.Content ->
            if (state.value.isEmpty()) item(key = "empty-$section") { SectionNote(LocalResources.current.getString(empty)) }
            else content(state.value)
        is DomainState.Error -> item(key = "error-$section") {
            val texts = errorTexts(state.reason, section.subject, state.message)
            SectionNote(texts.body, title = texts.title)
        }
        DomainState.Loading, DomainState.NoServer -> item(key = "loading-$section") { SectionLoading() }
    }
}

@Composable
private fun SectionHeader(section: ArraySection, open: Boolean, onToggle: () -> Unit) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    val state = res.getString(if (open) R.string.expanded else R.string.collapsed)
    UnraidCard(
        modifier = Modifier.semantics {
            role = Role.Button
            stateDescription = state
        },
        padding = 0.dp,
        onClick = onToggle,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = UnraidTheme.tokens.pad, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (section) {
                ArraySection.Shares -> UC.Disk(18.dp, t.muted)
                ArraySection.ParityHistory -> UC.Shield(18.dp, t.muted)
            }
            Text(
                res.getString(section.title),
                color = t.text,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            ExpandIndicator(expanded = open)
        }
    }
}

@Composable
private fun SectionNote(text: String, title: String? = null) {
    val t = UnraidTheme.colors
    UnraidCard {
        Column(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            if (title != null) {
                Text(title, color = t.text, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(2.dp))
            }
            Text(text, color = t.muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun SectionLoading() {
    val t = UnraidTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(UnraidTheme.tokens.pad),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(Modifier.size(20.dp), color = t.accent, strokeWidth = 2.dp)
        Text(LocalResources.current.getString(R.string.loading), color = t.muted, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Several shares on the same disks show the same numbers; without this line that reads like a fault. */
@Composable
private fun SharesNote() {
    Text(
        LocalResources.current.getString(R.string.shares_note),
        color = UnraidTheme.colors.muted,
        style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun ShareCard(share: UserShare) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    val totalTb = share.usedTb + share.freeTb
    UnraidCard {
        Column(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            Text(share.name, color = t.text, style = MaterialTheme.typography.titleSmall)
            if (share.comment != null) {
                Text(share.comment, color = t.muted, style = MaterialTheme.typography.bodySmall)
            }
            if (totalTb > 0) {
                val space = formatArrayCapacity(share.usedTb, totalTb, res)
                Spacer(Modifier.height(10.dp))
                // The line below says the same in words.
                UnraidProgress((share.usedTb / totalTb).toFloat(), Modifier.clearAndSetSemantics {}, height = 5.dp)
                Spacer(Modifier.height(6.dp))
                Text(
                    res.getString(R.string.share_space, space.used, space.total, space.free),
                    color = t.muted,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun ParityRunCard(run: ParityHistoryEntry) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    val errors = run.errors ?: 0
    val date = run.finishedAt?.let {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(res.configuration.locales[0]).withZone(ZoneId.systemDefault()).format(it)
    } ?: res.getString(R.string.date_unknown)
    val (label, tone) = when (run.outcome) {
        ParityOutcome.Completed -> R.string.parity_completed to if (errors > 0) Tone.Warn else Tone.Accent
        ParityOutcome.Cancelled -> R.string.parity_cancelled to Tone.Neutral
        ParityOutcome.Failed -> R.string.parity_failed to Tone.Danger
    }
    val errorText = when {
        errors > 0 -> res.getQuantityString(R.plurals.parity_error_count, errors, errors)
        // Only a run that reached the end can say that there are none.
        run.errors == 0 && run.outcome == ParityOutcome.Completed -> res.getString(R.string.parity_no_errors)
        else -> null
    }
    val figures = listOfNotNull(
        run.durationS?.let { durationLabel(Duration.ofSeconds(it)) },
        run.speedMbps?.let { res.getString(R.string.speed_mb, it) },
        errorText,
    )
    UnraidCard {
        Column(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(date, color = t.text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                Pill(res.getString(label), tone = tone)
            }
            if (figures.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(figures.joinToString(" · "), color = t.muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
