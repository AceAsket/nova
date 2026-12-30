package io.github.nofuturekid.nova.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.EntryPointAccessors
import io.github.nofuturekid.nova.data.alerts.AlertsEntryPoint
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.ui.screens.CertificateHost
import io.github.nofuturekid.nova.ui.screens.demo.DemoEntryViewModel
import io.github.nofuturekid.nova.ui.screens.demo.DemoServerSheet
import io.github.nofuturekid.nova.ui.screens.demo.LocalDemoEntry
import io.github.nofuturekid.nova.ui.screens.main.MainScreen
import io.github.nofuturekid.nova.ui.screens.network.NetworkScreen
import io.github.nofuturekid.nova.ui.screens.plugins.PluginsScreen
import io.github.nofuturekid.nova.ui.screens.server.AddEditServerSheet
import io.github.nofuturekid.nova.ui.screens.server.ServerListScreen
import io.github.nofuturekid.nova.ui.screens.settings.AboutLibrariesScreen
import io.github.nofuturekid.nova.ui.screens.settings.SettingsScreen
import kotlinx.coroutines.flow.filterNotNull

object Routes {
    const val Main       = "main"
    const val ServerList = "server_list"
    const val Settings   = "settings"
    const val AboutLibraries = "about_libraries"
    const val Plugins    = "plugins"
    const val Extensions = "extensions"
    const val Network    = "network"
}

@Composable
fun AppNavGraph() {
    val navController = rememberNavController()
    // Not `remember`: the app lock takes this composition away, and an open form must be back after it.
    val sheets = viewModel<ServerSheetViewModel>()

    val demo: DemoEntryViewModel = hiltViewModel()

    // A tap on an alert notification lands on the main screen, whichever screen is open (ADR-0048).
    val appContext = LocalContext.current.applicationContext
    LaunchedEffect(Unit) {
        EntryPointAccessors.fromApplication(appContext, AlertsEntryPoint::class.java)
            .pendingNavigation().request.filterNotNull()
            .collect { navController.popBackStack(Routes.Main, inclusive = false) }
    }

    CompositionLocalProvider(LocalDemoEntry provides demo::enter) {
    CertificateHost {
    NavHost(navController = navController, startDestination = Routes.Main) {
        composable(Routes.Main) {
            MainScreen(
                onOpenServerList = { navController.navigate(Routes.ServerList) },
                onOpenSettings = { navController.navigate(Routes.Settings) },
                onOpenExtensions = { navController.navigate(Routes.Extensions) },
                onAddServer = { sheets.open(null) },
            )
        }
        composable(Routes.ServerList) {
            ServerListScreen(
                onBack = { navController.popBackStack() },
                onAdd = { sheets.open(null) },
                onEdit = { sheets.open(it) },
            )
        }
        composable(Routes.Settings) {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenAboutLibraries = { navController.navigate(Routes.AboutLibraries) },
                onOpenPlugins = { navController.navigate(Routes.Plugins) },
                onOpenExtensions = { navController.navigate(Routes.Extensions) },
                onOpenNetwork = { navController.navigate(Routes.Network) },
            )
        }
        composable(Routes.AboutLibraries) {
            AboutLibrariesScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.Extensions) {
            io.github.nofuturekid.nova.extensions.ExtensionsScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.Plugins) {
            PluginsScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.Network) {
            NetworkScreen(onBack = { navController.popBackStack() })
        }
    }
    }
    }

    sheets.target.value?.let { target ->
        val close = { sheets.close(target) }
        if (target.server?.isDemo == true) DemoServerSheet(onDismiss = close, onRemoved = close, vm = demo)
        else AddEditServerSheet(target = target, onDismiss = close, onSaved = close, onDeleted = close)
    }
}

/** Which server form is open. Outlives the composition, but not the process. */
internal class ServerSheetViewModel : ViewModel() {
    val target = mutableStateOf<SheetTarget?>(null)

    fun open(server: Server?) { target.value = SheetTarget(server) }

    /** Closes [opened], but not a form that was opened after it: a save can end late. */
    fun close(opened: SheetTarget) { if (target.value === opened) target.value = null }
}

/** One opening of the server form, for [server] or, when null, a new one. Not a data class: every opening is its own. */
class SheetTarget(val server: Server?)
