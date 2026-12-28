package io.github.nofuturekid.nova.ui.lock

import android.os.Bundle
import android.view.ViewGroup.LayoutParams
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.platform.ComposeView
import androidx.core.os.BundleCompat

private const val KEY = "nova.lockable"

/**
 * The activity's one view, showing either the app or something in its place.
 *
 * Swapping the two inside one composition would take effect a frame late: on the way back from the
 * background the old content could be drawn once. So [replaceApp] throws the app's composition away on
 * the spot, together with its dialogs and sheets, which are windows of their own. What the app keeps
 * with `rememberSaveable` (the open screen, scroll positions) is held here and given back by [showApp];
 * view models are not touched. It is part of the activity's saved state, also while something else shows.
 */
class LockableView(activity: ComponentActivity) {
    private val view = ComposeView(activity)
    private val saved = activity.savedStateRegistry
    private var kept: Map<String, List<Any?>>? = null
    private var live: SaveableStateRegistry? = null

    init {
        saved.consumeRestoredStateForKey(KEY)?.let { bundle ->
            bundle.classLoader = activity.classLoader
            @Suppress("UNCHECKED_CAST")
            kept = BundleCompat.getSerializable(bundle, KEY, HashMap::class.java) as Map<String, List<Any?>>?
        }
        saved.registerSavedStateProvider(KEY) {
            capture()
            Bundle().apply { kept?.let { putSerializable(KEY, HashMap(it.mapValues { (_, v) -> ArrayList(v) })) } }
        }
        activity.setContentView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun showApp(content: @Composable () -> Unit) = swap {
        val outer = LocalSaveableStateRegistry.current
        val registry = remember { SaveableStateRegistry(kept) { outer?.canBeSaved(it) ?: true }.also { live = it } }
        CompositionLocalProvider(LocalSaveableStateRegistry provides registry, content)
    }

    fun replaceApp(content: @Composable () -> Unit) {
        capture()
        live = null
        swap(content)
    }

    private fun capture() {
        live?.let { kept = it.performSave() }
    }

    private fun swap(content: @Composable () -> Unit) {
        view.disposeComposition()
        view.setContent(content)
    }
}
