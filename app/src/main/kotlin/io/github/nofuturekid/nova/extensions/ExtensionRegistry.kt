package io.github.nofuturekid.nova.extensions

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalResources
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.local.ExtensionPreferences
import io.github.nofuturekid.nova.data.model.OverviewCard
import io.github.nofuturekid.nova.data.model.OverviewLayout
import javax.inject.Inject
import javax.inject.Singleton

sealed interface ExtensionEntry {
    val id: String
    fun title(res: Resources): String
    fun description(res: Resources): String

    data class Native(val implementation: NovaExtension) : ExtensionEntry {
        override val id get() = implementation.id
        override fun title(res: Resources) = res.getString(implementation.titleRes)
        override fun description(res: Resources) = res.getString(implementation.descriptionRes)
    }

    data class Imported(val manifest: CardManifest) : ExtensionEntry {
        override val id get() = manifest.key
        override fun title(res: Resources) = manifest.title.localized(res.configuration.locales[0])
        override fun description(res: Resources): String {
            val source = if (manifest.source == "nova") R.string.ext_nova_data else R.string.ext_endpoint_data
            return res.getString(R.string.ext_json_version, manifest.revision, res.getString(source))
        }
    }
}

data class ExtensionState(
    val entries: List<ExtensionEntry>,
    val active: Map<OverviewCard, ExtensionEntry>,
    val layout: OverviewLayout,
)

@dagger.Module
@dagger.hilt.InstallIn(dagger.hilt.components.SingletonComponent::class)
internal abstract class ExtensionBindings {
    @dagger.multibindings.Multibinds abstract fun cards(): Set<NovaExtension>
}

@Singleton
class ExtensionRegistry @Inject constructor(extensions: Set<@JvmSuppressWildcards NovaExtension>) {
    private val native = extensions.sortedBy { it.id }.map { ExtensionEntry.Native(it) }
    val hasCatalog: Boolean get() = true

    init {
        require(native.all { it.id.matches(Regex("[a-z][a-z0-9_-]{1,39}")) })
        require(native.distinctBy { it.id }.size == native.size)
    }

    fun resolve(preferences: ExtensionPreferences): ExtensionState {
        val entries = native + preferences.imported.map { ExtensionEntry.Imported(it) }
        val active = entries.filter { it.id in preferences.enabled }.associateBy { OverviewCard.extension(it.id) }
        val layout = OverviewLayout.decode(preferences.layout, OverviewCard.entries + active.keys)
        return ExtensionState(entries, active, layout)
    }
}

class ExtensionHost(
    private val state: ExtensionState,
    private val data: ExtensionData,
    private val actions: ExtensionActions,
    val openCatalog: () -> Unit,
) {
    @Composable fun titles(): Map<OverviewCard, String> {
        val res = LocalResources.current
        return state.active.mapValues { it.value.title(res) }
    }

    @Composable fun Observe() {
        for ((card, entry) in state.active) {
            if (entry is ExtensionEntry.Native && card !in state.layout.hidden) {
                key(data.serverId, card.id) { entry.implementation.Observe(data) }
            }
        }
    }

    @Composable fun Card(card: OverviewCard) {
        when (val entry = state.active[card]) {
            is ExtensionEntry.Native -> entry.implementation.Card(data, actions)
            is ExtensionEntry.Imported -> key(entry.manifest.revision) { ImportedCard(entry.manifest, data) }
            null -> Unit
        }
    }
}
