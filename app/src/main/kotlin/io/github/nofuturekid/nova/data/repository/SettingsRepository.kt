package io.github.nofuturekid.nova.data.repository

import kotlinx.coroutines.flow.Flow
import io.github.nofuturekid.nova.data.alerts.AlertSettings
import io.github.nofuturekid.nova.data.alerts.ServerAlertState
import io.github.nofuturekid.nova.data.local.LayoutMode
import io.github.nofuturekid.nova.data.local.ServerSnapshot
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.AppSettings
import io.github.nofuturekid.nova.data.model.OverviewLayout
import io.github.nofuturekid.nova.ui.theme.Density
import io.github.nofuturekid.nova.ui.theme.ThemeMode
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepository @Inject constructor(
    private val store: SettingsStore,
) {
    val settings: Flow<AppSettings> = store.settings
    val dockerView: Flow<LayoutMode> = store.dockerView
    val dockerFavorites: Flow<Map<String, Set<String>>> = store.dockerFavorites
    val vmsView: Flow<LayoutMode> = store.vmsView
    val arrayView: Flow<LayoutMode> = store.arrayView
    val includePrereleases: Flow<Boolean> = store.includePrereleases
    val lastUpdateCheck: Flow<Long?> = store.lastUpdateCheck
    val dismissedUpdateTag: Flow<String?> = store.dismissedUpdateTag

    // Read side of the alerts section. Writing goes through AlertScheduler, which also schedules.
    val alertSettings: Flow<AlertSettings> = store.alertSettings
    val alertStates: Flow<Map<String, ServerAlertState>> = store.alertStates
    val serverSnapshot: Flow<ServerSnapshot> = store.serverSnapshot

    fun overviewLayout(serverId: String) = store.overviewLayout(serverId)
    fun extensions(serverId: String) = store.extensions(serverId)
    suspend fun setOverviewLayout(serverId: String, layout: OverviewLayout) = store.setOverviewLayout(serverId, layout)

    suspend fun setAccent(hex: Long)         = store.setAccent(hex)
    suspend fun setThemeMode(mode: ThemeMode) = store.setThemeMode(mode)
    suspend fun setDensity(density: Density) = store.setDensity(density)
    suspend fun setDockerView(view: LayoutMode) = store.setDockerView(view)
    suspend fun toggleDockerFavorite(serverId: String, name: String) = store.toggleDockerFavorite(serverId, name)
    suspend fun setVmsView(view: LayoutMode) = store.setVmsView(view)
    suspend fun setArrayView(view: LayoutMode) = store.setArrayView(view)
    suspend fun setIncludePrereleases(value: Boolean) = store.setIncludePrereleases(value)
    suspend fun setLastUpdateCheck(epochMs: Long) = store.setLastUpdateCheck(epochMs)
    suspend fun setDismissedUpdateTag(tag: String?) = store.setDismissedUpdateTag(tag)
}
