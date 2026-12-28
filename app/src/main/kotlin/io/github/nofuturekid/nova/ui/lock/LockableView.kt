package io.github.nofuturekid.nova.ui.lock

import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup.LayoutParams
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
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
 *
 * For a dialog, sheet or menu that alone comes too late on the way back. Unlike the activity's own window
 * they can draw before `onStart`, and one that has drawn stays on screen until the opening animation ends,
 * even if it is removed at once. So they must have nothing to draw from the moment the activity stops:
 * [hide] in `onStop`, [unhide] in `onStart`.
 */
class LockableView(private val activity: ComponentActivity) {
    private val view = ComposeView(activity)
    private val saved = activity.savedStateRegistry
    private var kept: Map<String, List<Any?>>? = null
    private var live: SaveableStateRegistry? = null
    private var hidden = emptyList<View>()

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

    /**
     * Leaves the windows on top of the activity's own nothing to draw, until [unhide]. Android 8 and 9 have
     * no public way to find them, and need none: there they were never seen to draw before `onStart` (ADR-0052).
     */
    fun hide() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        hidden = windows().filter { it.visibility == View.VISIBLE }
        hidden.forEach { it.visibility = View.INVISIBLE }
    }

    fun unhide() {
        hidden.forEach { it.visibility = View.VISIBLE }
        hidden = emptyList()
    }

    /**
     * The dialogs, sheets and menus of this activity, not those of a second instance of it. A dialog
     * carries the token of its activity, a menu that of the window it belongs to, which comes before it
     * in the list.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun windows(): List<View> {
        fun ownerOf(window: View) = (window.layoutParams as? WindowManager.LayoutParams)?.token
        val own = activity.window.decorView
        val owners = mutableSetOf(ownerOf(own))
        return WindowInspector.getGlobalWindowViews().filter { window ->
            (ownerOf(window) in owners).also { ours -> if (ours) window.windowToken?.let(owners::add) }
        } - own
    }

    private fun capture() {
        live?.let { kept = it.performSave() }
    }

    private fun swap(content: @Composable () -> Unit) {
        view.disposeComposition()
        view.setContent(content)
    }
}
