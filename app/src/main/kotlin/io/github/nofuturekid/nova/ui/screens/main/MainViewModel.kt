package io.github.nofuturekid.nova.ui.screens.main

import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.appResources
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import io.github.nofuturekid.nova.BuildConfig
import io.github.nofuturekid.nova.data.alerts.AlertScheduler
import io.github.nofuturekid.nova.data.alerts.NavigationRequest
import io.github.nofuturekid.nova.data.alerts.PendingNavigation
import io.github.nofuturekid.nova.data.demo.DemoFixtures
import io.github.nofuturekid.nova.data.local.LayoutMode
import io.github.nofuturekid.nova.data.model.ApiFeature
import io.github.nofuturekid.nova.data.model.AppSettings
import io.github.nofuturekid.nova.data.model.AttentionTarget
import io.github.nofuturekid.nova.data.model.ArrayInfo
import io.github.nofuturekid.nova.data.model.AutoStatus
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.OverviewLayout
import io.github.nofuturekid.nova.extensions.ExtensionRegistry
import io.github.nofuturekid.nova.data.model.endpoint
import io.github.nofuturekid.nova.data.model.DisplayThresholds
import io.github.nofuturekid.nova.data.model.NotifType
import io.github.nofuturekid.nova.data.model.Container
import io.github.nofuturekid.nova.data.model.ContainerLiveStats
import io.github.nofuturekid.nova.data.model.ContainerStatus
import io.github.nofuturekid.nova.data.model.LiveMetrics
import io.github.nofuturekid.nova.data.model.NetworkThroughput
import io.github.nofuturekid.nova.data.model.Notifications
import io.github.nofuturekid.nova.data.model.ParityHistoryEntry
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.model.ServerCapabilities
import io.github.nofuturekid.nova.data.model.ServerInfo
import io.github.nofuturekid.nova.data.model.Support
import io.github.nofuturekid.nova.data.model.Temperature
import io.github.nofuturekid.nova.data.model.UpdateStatus
import io.github.nofuturekid.nova.data.model.UserShare
import io.github.nofuturekid.nova.data.model.Vm
import io.github.nofuturekid.nova.data.repository.ActionFailedException
import io.github.nofuturekid.nova.data.repository.CapabilityRepository
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.data.repository.SettingsRepository
import io.github.nofuturekid.nova.data.repository.UnraidGateway
import io.github.nofuturekid.nova.data.repository.UnraidRepository
import io.github.nofuturekid.nova.data.update.UpdateTracker
import io.github.nofuturekid.nova.ui.screens.array.ArraySection
import javax.inject.Inject

data class MainUi(
    val activeServer: Server?,
    val connectionMode: ConnectionMode,
    val settings: AppSettings,
    val dockerView: LayoutMode,
    val vmsView: LayoutMode,
    val arrayView: LayoutMode,
    /** Set when NOVA chose [connectionMode] (ADR-0053). */
    val auto: AutoStatus? = null,
    val dockerFavorites: Set<String> = emptySet(),
) {
    private val displayedUrl = activeServer?.let {
        if (it.isDemo) DemoFixtures.BASE_URL else it.endpoint(connectionMode).url
    }

    // The title and the domain flows reach Compose independently. Never attach the new
    // server's callbacks to a previous server's content, even for one frame.
    internal fun <T> forDisplayedServer(state: DomainState<T>) =
        MainViewModel.resetIfForeignServer(state, activeServer?.id, displayedUrl, activeServer.ownAddresses())
}

/** Both addresses of a server entry. */
private fun Server?.ownAddresses(): Set<String> =
    if (this == null) emptySet() else setOf(localUrl, remoteUrl).filterTo(mutableSetOf()) { it.isNotBlank() }

@HiltViewModel
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MainViewModel @Inject constructor(
    private val servers: ServerRepository,
    private val unraid: UnraidGateway,
    private val settings: SettingsRepository,
    private val updateTracker: UpdateTracker,
    private val caps: CapabilityRepository,
    private val alertScheduler: AlertScheduler,
    private val pendingNavigation: PendingNavigation,
    private val extensions: ExtensionRegistry = ExtensionRegistry(emptySet()),
) : ViewModel() {

    // ── Resilient action seam (triage #19, ADR-0037) ──────────────────
    //
    // Every user-initiated mutation (notification archive/delete, docker /
    // VM / array / parity start-stop, …) used to be a bare
    // `viewModelScope.launch { unraid.<action>() }` with NO try/catch and
    // NO global handler. A failing action over a flaky link (network drop,
    // GraphQL error) was an uncaught throwable in viewModelScope — it could
    // crash the whole app on a routine tap, with zero user feedback.
    //
    // Fix: route ALL such launchers through the single [launchAction] seam
    // below. On any Throwable it (a) re-throws CancellationException so
    // structured-concurrency cancellation is never swallowed, and (b) for
    // any other failure surfaces ONE transient, non-fatal message via
    // [userMessages] and returns — it never propagates to crash. The
    // established action→nudge/refetch convergence (UnraidRepository) still
    // reconciles the UI to server truth on the next poll, so the user's
    // intent is not silently lost — only the crash is.

    private val _userMessages = MutableSharedFlow<String>(extraBufferCapacity = 1)

    /** Transient, non-fatal action-failure messages for the UI to show in
     *  a snackbar. Lossless `tryEmit` via extraBufferCapacity; replay 0 so
     *  a returning subscriber doesn't re-show a stale error. */
    val userMessages: SharedFlow<String> = _userMessages.asSharedFlow()

    /**
     * Defense-in-depth safety net (ADR-0037 §3). [launchAction] already
     * handles the expected failure path; this catches anything that still
     * slips through (a throwing launcher that bypassed the seam, a bug in
     * the seam itself) so it can never tear down the process. It does NOT
     * replace [launchAction] — a handled action still gets a user signal.
     */
    private val actionExceptionHandler = CoroutineExceptionHandler { _, e ->
        if (e is CancellationException) return@CoroutineExceptionHandler
        _userMessages.tryEmit(ACTION_FAILED_MESSAGE)
    }

    /**
     * Run a throwing repository action without ever crashing the app.
     * CancellationException is re-thrown (structured concurrency must keep
     * working — e.g. the scope being cleared). Any other Throwable is
     * caught: a brief [message] is emitted and the coroutine ends normally.
     * The repository's post-action nudge/refetch still converges the UI to
     * server truth on the next poll. [before]/[finally] mirror the prior
     * call sites' pre/post bookkeeping (e.g. the updating-pill set).
     */
    private fun launchAction(
        serverId: String?,
        message: String = ACTION_FAILED_MESSAGE,
        before: () -> Unit = {},
        finally: () -> Unit = {},
        action: suspend (UnraidGateway.Actions) -> Unit,
    ): Job {
        before()
        return viewModelScope.launch(actionExceptionHandler) {
            runResilientAction(
                message = message,
                emit = { _userMessages.tryEmit(it) },
                onFinally = finally,
                action = { action(unraid.actionsFor(serverId)) },
            )
        }
    }

    // ── Server identity + settings (cheap, always on) ─────────────────

    // kotlinx combine has typed overloads only up to 5 flows; fold the
    // three per-view layout flows into one Triple so the outer combine
    // stays at 5 args.
    private val layoutModes: kotlinx.coroutines.flow.Flow<Triple<LayoutMode, LayoutMode, LayoutMode>> =
        combine(settings.dockerView, settings.vmsView, settings.arrayView) { d, v, a -> Triple(d, v, a) }

    val ui: StateFlow<MainUi> = combine(
        servers.activeServer,
        servers.connection,
        settings.settings,
        layoutModes,
        settings.dockerFavorites,
    ) { active, connection, s, layouts, favorites ->
        MainUi(
            active, connection.mode, s, layouts.first, layouts.second, layouts.third, connection.auto,
            dockerFavorites = active?.let { favorites[it.id] }.orEmpty(),
        )
    }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = MainUi(
                null, ConnectionMode.Local, AppSettings(),
                LayoutMode.List, LayoutMode.List, LayoutMode.List,
            ),
        )

    // ── UI-driven gates ───────────────────────────────────────────────

    private val _selectedTab = MutableStateFlow(MainTab.Overview)
    val selectedTab: StateFlow<MainTab> = _selectedTab.asStateFlow()
    fun setSelectedTab(tab: MainTab) { _selectedTab.value = tab }

    // A tap on an alert notification (ADR-0048): the server is switched here, where the selection
    // lives; the screen is told where to land, once, through [openTargets].
    private val openTargetEvents = Channel<AttentionTarget>(Channel.BUFFERED)

    /** Where the screen should land after a notification tap. Each event is delivered once. */
    val openTargets: Flow<AttentionTarget> = openTargetEvents.receiveAsFlow()

    private suspend fun handleNavigation(request: NavigationRequest) {
        try {
            // A server that was deleted since the notification was posted is ignored.
            if (servers.servers.first().none { it.id == request.serverId }) return
            if (servers.activeServer.first()?.id != request.serverId) servers.setActive(request.serverId)
            openTargetEvents.send(request.target)
        } finally {
            pendingNavigation.consume(request)
        }
    }

    private val _dockerSheetOpen = MutableStateFlow(false)
    fun setDockerSheetOpen(open: Boolean) { _dockerSheetOpen.value = open }

    private val _appVisible = MutableStateFlow(true)
    fun setAppVisible(visible: Boolean) {
        // Every ON_START, including a fresh MainViewModel after the activity was finished while the
        // process lived: the user may have changed the key's permissions in the Unraid web UI (ADR-0047).
        // refresh() joins a detection that is already running, so the first start does not probe twice.
        if (visible) {
            caps.refresh()
            // The one update check of a visit: app start and every return from the background (a
            // ViewModel that outlived the background would otherwise keep offering the answer from
            // before a release was published). A check already running is joined, not repeated.
            checkForUpdate()
        }
        _appVisible.value = visible
    }

    /**
     * The API version of the active server and what its API key may do (ADR-0047). Unknown until
     * detected, and unknown is never "denied". Nothing reads it yet; the screens take it up in
     * follow-up changes.
     */
    val capabilities: StateFlow<ServerCapabilities> = caps.capabilities

    // ── Per-domain polling state (gated, lifecycle-aware) ─────────────
    //
    // Each StateFlow polls only while its gate is true. When the gate
    // closes, the upstream Flow is dropped (emptyFlow), but stateIn's
    // cached last value remains visible — re-entering a tab shows the
    // last-known data instantly, while a fresh poll runs in the background.

    private fun overviewOnly(): Flow<Boolean> =
        combine(_selectedTab, _appVisible) { tab, visible -> visible && tab == MainTab.Overview }

    private fun overviewOr(tab: MainTab): Flow<Boolean> =
        combine(_selectedTab, _appVisible) { current, visible ->
            visible && (current == MainTab.Overview || current == tab)
        }

    private fun dockerGate(): Flow<Boolean> =
        combine(_selectedTab, _dockerSheetOpen, _appVisible) { tab, sheet, visible ->
            visible && (tab == MainTab.Overview || tab == MainTab.Docker || sheet)
        }

    // Triage #3: the previous server's last Content survives in stateIn's
    // cache (and in any in-flight poll) across an active-server switch. We
    // must never show server A's data under server B's name. The cold
    // domainStream can't emit Loading on switch without also flashing a
    // skeleton on every same-server tab toggle — the screen always collects
    // every *State, so the gate flip alone re-collects the cold flow on each
    // tab change (no stateIn timeout is involved), and an extra Loading there
    // would regress ADR-0017's no-skeleton-flash-on-re-entry. So we reset on
    // SERVER IDENTITY here instead: any Content or Error tagged with a server id or
    // serverBaseUrl that isn't the current active server's is replaced with
    // Loading until a matching state arrives. A same-server tab switch keeps
    // the cached state (its tags still match) — no new flash.
    //
    // stateIn also keeps that last value while nobody collects (Settings, the
    // server list). When the screen returns, combine stays silent until BOTH
    // inputs have emitted, and a live stream of a server that does not answer
    // can take seconds or never emit: the identity check never ran and the
    // previous server's figures stayed (#380). So every new collection starts
    // from the last state the stream delivered and is checked at once.
    private fun <T> gatedStream(
        gate: Flow<Boolean>,
        stream: Flow<DomainState<T>>,
    ): StateFlow<DomainState<T>> =
        guardedStream(gate, stream, servers.activeServer.map { it?.id }, unraid.activeBaseUrl, servers.activeServer.map { it.ownAddresses() })
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DomainState.Loading)

    val infoState: StateFlow<DomainState<ServerInfo>> =
        gatedStream(overviewOnly(), unraid.infoStream())

    val metricsState: StateFlow<DomainState<LiveMetrics>> =
        gatedStream(overviewOnly(), unraid.metricsStream())

    val networkThroughputState: StateFlow<DomainState<NetworkThroughput>> =
        gatedStream(overviewOnly(), unraid.networkThroughputStream())

    val temperatureState: StateFlow<DomainState<Temperature>> =
        gatedStream(overviewOnly(), unraid.temperatureStream())

    val arrayState: StateFlow<DomainState<ArrayInfo>> =
        gatedStream(overviewOr(MainTab.Array), unraid.arrayStream())

    // The two sections at the end of the Array tab. They start closed and load only while open,
    // so a visit to the tab costs no extra request. Which ones are open outlives a tab switch.
    private val _openArraySections = MutableStateFlow(emptySet<ArraySection>())
    val openArraySections: StateFlow<Set<ArraySection>> = _openArraySections.asStateFlow()
    fun toggleArraySection(section: ArraySection) =
        _openArraySections.update { if (section in it) it - section else it + section }

    private fun arraySectionGate(section: ArraySection): Flow<Boolean> =
        combine(_selectedTab, _openArraySections, _appVisible) { tab, open, visible ->
            visible && tab == MainTab.Array && section in open
        }

    val sharesState: StateFlow<DomainState<List<UserShare>>> =
        gatedStream(arraySectionGate(ArraySection.Shares), unraid.sharesStream())

    val parityHistoryState: StateFlow<DomainState<List<ParityHistoryEntry>>> =
        gatedStream(arraySectionGate(ArraySection.ParityHistory), unraid.parityHistoryStream())

    val dockerState: StateFlow<DomainState<List<Container>>> =
        gatedStream(dockerGate(), unraid.dockerStream())

    /** The live per-container overlay. The screen unwraps it to a plain map (empty
     *  unless this is Content) and DockerContent overlays that onto the polled
     *  container list via [joinContainerStats]. Kept SEPARATE from [dockerState]
     *  so the poll transport stays byte-identical (spec §C). */
    val dockerStatsState: StateFlow<DomainState<Map<String, ContainerLiveStats>>> =
        gatedStream(dockerGate(), unraid.dockerStatsStream())

    val vmsState: StateFlow<DomainState<List<Vm>>> =
        gatedStream(overviewOr(MainTab.Vms), unraid.vmsStream())

    // Bell is global (not tab-bound) — gate only on app visibility.
    val notificationsState: StateFlow<DomainState<Notifications>> =
        gatedStream(_appVisible, unraid.notificationsStream())

    // Global display thresholds — needed by Overview (CPU card) and Array tab
    // (disk coloring). Gated on overview-or-array so it polls whenever either
    // of those tabs is active. Display settings change rarely → 60 s poll.
    val displayState: StateFlow<DomainState<DisplayThresholds>> =
        gatedStream(overviewOr(MainTab.Array), unraid.displayStream())

    // ── In-flight container updates (ADR-0016) ────────────────────────
    //
    // The Update mutation runs server-side for 30s–several minutes (image
    // pull + recreate). We track which container IDs are currently being
    // updated so the UI can show an "Updating…" pill instead of the normal
    // action buttons. The set is cleared in `finally` so a failed or
    // cancelled mutation doesn't leave the UI stuck.
    private val _updatingContainerIds = MutableStateFlow<Set<String>>(emptySet())
    val updatingContainerIds: StateFlow<Set<String>> = _updatingContainerIds.asStateFlow()

    // ── Update check (the app only reports; the user downloads and
    //    installs the file in the browser, ADR-0046) ───────────────────

    val updateStatus: StateFlow<UpdateStatus> = updateTracker.status
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UpdateStatus())

    val dismissedUpdateTag: StateFlow<String?> = settings.dismissedUpdateTag
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // ── Certificate trust (TOFU, ADR-0041) ───────────────────────────

    val certPrompt: StateFlow<UnraidRepository.CertPrompt?> =
        unraid.certPrompt.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun trustCertificate(serverId: String, sha256: String) = viewModelScope.launch {
        unraid.trustLocalCertificate(serverId, sha256)
    }

    fun dismissCertPrompt() = unraid.dismissCertPrompt()

    fun reviewCertificate() = unraid.reviewCertificate()

    init {
        // Alerts outside the app (ADR-0048): repair a cancelled schedule. With alerts off this only
        // reads one setting; WorkManager is not touched.
        viewModelScope.launch { alertScheduler.reconcileQuietly() }
        viewModelScope.launch(actionExceptionHandler) {
            pendingNavigation.request.filterNotNull().collect { handleNavigation(it) }
        }

        // Clear an id from `updatingContainerIds` as soon as the snapshot
        // poll says the container is explicitly UpToDate. The update mutation
        // can keep the HTTP connection open for the full duration of the
        // image pull + container recreate (minutes), so relying on the
        // `finally` block alone keeps the "Updating…" pill visible long
        // after the user-observable result is achieved. The snapshot is the
        // earlier observable signal — clear on that.
        viewModelScope.launch {
            dockerState.collect { state ->
                val containers = (state as? DomainState.Content<List<Container>>)?.value
                    ?: return@collect
                _updatingContainerIds.update { current ->
                    if (current.isEmpty()) return@update current
                    current.filter { id ->
                        // Drop only when the container is explicitly UpToDate.
                        // Unknown / not-found / still-hasUpdate → keep the
                        // pill visible.
                        val status = containers.firstOrNull { it.id == id }?.updateStatus
                        status != io.github.nofuturekid.nova.data.model.ContainerUpdateStatus.UpToDate
                    }.toSet()
                }
            }
        }
    }

    fun checkForUpdate() = viewModelScope.launch {
        if (!BuildConfig.HAS_UPDATER) return@launch
        updateTracker.check()
    }

    fun dismissUpdate(tag: String) = viewModelScope.launch {
        settings.setDismissedUpdateTag(tag)
    }

    /** [mode] null = automatic. */
    fun chooseConnection(mode: ConnectionMode?) = viewModelScope.launch { servers.setConnectionMode(mode) }

    /** Pull-to-refresh: nudges every active stream to refetch now and
     *  returns when the refreshed data has arrived (or failed). */
    suspend fun refresh() {
        caps.refresh()
        unraid.refreshAll()
    }

    fun startArray(serverId: String?) = launchAction(serverId) { it.startArray() }
    fun stopArray(serverId: String?)  = launchAction(serverId) { it.stopArray() }

    /** Start for a stopped container, resume (`unpause`) for a paused one (#345). */
    fun startContainer(serverId: String?, c: Container) = launchAction(serverId) {
        it.startContainer(c.id, paused = c.status == ContainerStatus.Paused)
    }
    fun stopContainer(serverId: String?, id: String)    = launchAction(serverId) { it.stopContainer(id) }
    fun restartContainer(serverId: String?, id: String) = launchAction(serverId) {
        // Unknown API version stays on stop + start: only a known 4.36.0+ server gets `docker.restart`.
        it.restartContainer(id, atomic = capabilities.value.supports(ApiFeature.DockerRestart) == Support.Yes)
    }
    fun pauseContainer(serverId: String?, id: String)   = launchAction(serverId) { it.pauseContainer(id) }

    fun updateContainer(serverId: String?, id: String) {
        launchAction(
            serverId,
            before = { _updatingContainerIds.update { it + id } },
            finally = { _updatingContainerIds.update { it - id } },
        ) {
            it.updateContainer(id)
        }
    }

    /** Bulk update: marks every container that currently reports
     *  hasUpdate() as updating and fires the server-side
     *  `updateAllContainers` mutation. The snapshot poll clears the
     *  pills individually as each container transitions to UpToDate
     *  (see the dockerState collector in init {}). */
    fun updateAllContainers(serverId: String?) {
        val ids = (dockerState.value as? DomainState.Content<List<Container>>)
            ?.value
            ?.filter {
                it.updateStatus == io.github.nofuturekid.nova.data.model.ContainerUpdateStatus.UpdateAvailable ||
                    it.updateStatus == io.github.nofuturekid.nova.data.model.ContainerUpdateStatus.RebuildReady
            }
            ?.map { it.id }
            ?: return
        if (ids.isEmpty()) return
        launchAction(
            serverId,
            before = { _updatingContainerIds.update { it + ids } },
            finally = { _updatingContainerIds.update { it - ids.toSet() } },
        ) {
            it.updateAllContainers()
        }
    }

    fun startVm(serverId: String?, id: String)            = launchAction(serverId) { it.startVm(id) }
    fun stopVm(serverId: String?, id: String, force: Boolean) = launchAction(serverId) { it.stopVm(id, force) }
    fun pauseVm(serverId: String?, id: String)            = launchAction(serverId) { it.pauseVm(id) }
    fun resumeVm(serverId: String?, id: String)           = launchAction(serverId) { it.resumeVm(id) }
    fun rebootVm(serverId: String?, id: String)           = launchAction(serverId) { it.rebootVm(id) }
    fun resetVm(serverId: String?, id: String)            = launchAction(serverId) { it.resetVm(id) }

    // ── Notification actions ──────────────────────────────────────────
    // The repository nudges the notifications stream after each action, so
    // notificationsState (and the bell badge derived from it) refreshes
    // automatically — no local state mutation needed here.
    fun archiveNotification(serverId: String?, id: String) = launchAction(serverId) { it.archiveNotification(id) }
    fun unreadNotification(serverId: String?, id: String)  = launchAction(serverId) { it.unreadNotification(id) }
    fun deleteNotification(serverId: String?, id: String, type: NotifType) =
        launchAction(serverId) { it.deleteNotification(id, type) }
    fun archiveAllNotifications(serverId: String?)       = launchAction(serverId) { it.archiveAllNotifications() }
    fun deleteAllArchivedNotifications(serverId: String?) = launchAction(serverId) { it.deleteArchivedNotifications() }

    fun startParityCheck(serverId: String?, correct: Boolean) = launchAction(serverId) { it.startParityCheck(correct) }
    fun pauseParityCheck(serverId: String?)  = launchAction(serverId) { it.pauseParityCheck() }
    fun resumeParityCheck(serverId: String?) = launchAction(serverId) { it.resumeParityCheck() }
    fun cancelParityCheck(serverId: String?) = launchAction(serverId) { it.cancelParityCheck() }

    val hasExtensions get() = extensions.hasCatalog
    fun extensionState(serverId: String) = settings.extensions(serverId).map(extensions::resolve)
    fun setOverviewLayout(serverId: String, layout: OverviewLayout) = viewModelScope.launch(actionExceptionHandler) {
        settings.setOverviewLayout(serverId, layout)
    }

    fun setDockerView(view: LayoutMode) = viewModelScope.launch { settings.setDockerView(view) }
    fun toggleDockerFavorite(serverId: String?, name: String) = viewModelScope.launch(actionExceptionHandler) {
        if (serverId != null) settings.toggleDockerFavorite(serverId, name)
    }
    fun setVmsView(view: LayoutMode)    = viewModelScope.launch { settings.setVmsView(view) }
    fun setArrayView(view: LayoutMode)  = viewModelScope.launch { settings.setArrayView(view) }

    /** `null` = the fetch failed (keep showing the last good logs). */
    suspend fun containerLogs(id: String): List<io.github.nofuturekid.nova.data.model.LogLine>? =
        unraid.containerLogs(id)

    internal companion object {
        /** Fallback signal for a failed user action whose cause is not known
         *  (an unexpected throwable). Failures the repository detects carry
         *  their own text ([ActionFailedException]); the next poll reconciles
         *  the actual state either way. */
        val ACTION_FAILED_MESSAGE: String get() = appResources.getString(R.string.action_failed)

        /**
         * The resilient-action control flow, extracted as a pure suspend
         * function so the production [launchAction] and the triage-#19 unit
         * test drive the *same* logic (no stale copy) — same-module
         * `internal` test-seam convention here (cf.
         * [io.github.nofuturekid.nova.data.repository.UnraidRepository.Companion.runNotificationActionFlow],
         * `pollDomainForTest`, `UpdateRepository.parseVersion`).
         *
         * Contract (triage #19, ADR-0037 — the FIXED intent):
         *  - [action] runs; on success nothing else happens (the
         *    repository's own post-action nudge/refetch still converges the
         *    UI on the next poll — that path is unchanged);
         *  - a [CancellationException] is RE-THROWN unchanged so structured
         *    concurrency (scope clear, parent cancel) keeps working;
         *  - an [ActionFailedException] is CAUGHT and its own cause-carrying
         *    text ("Action failed: ...") is [emit]ted once for the snackbar;
         *  - ANY other [Throwable] is CAUGHT — it does NOT propagate (so it
         *    can never crash viewModelScope / the app) — and exactly one
         *    transient [message] is [emit]ted for the snackbar;
         *  - [onFinally] always runs (success, failure, or cancellation) so
         *    pre/post bookkeeping (the updating-pill set) is never stranded.
         */
        internal suspend fun runResilientAction(
            message: String = ACTION_FAILED_MESSAGE,
            emit: (String) -> Unit,
            onFinally: () -> Unit = {},
            action: suspend () -> Unit,
        ) {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ActionFailedException) {
                // The server (or the link) refused the action: say why.
                emit(appResources.getString(R.string.action_error, e.message.orEmpty()))
            } catch (e: Throwable) {
                emit(message)
            } finally {
                onFinally()
            }
        }

        /**
         * The flow behind [gatedStream], without the `stateIn` (internal for the unit test).
         * Collecting it again starts with the last state [stream] delivered, so the check
         * against the active server does not wait for [stream] to emit (#380).
         */
        internal fun <T> guardedStream(
            gate: Flow<Boolean>,
            stream: Flow<DomainState<T>>,
            activeId: Flow<String?>,
            activeUrl: Flow<String?>,
            ownAddresses: Flow<Set<String>> = flowOf(emptySet()),
        ): Flow<DomainState<T>> {
            var last: DomainState<T> = DomainState.Loading
            return combine(
                gate
                    .distinctUntilChanged()
                    .flatMapLatest { active -> if (active) stream else emptyFlow() }
                    .onEach { last = it }
                    .onStart { emit(last) },
                activeId,
                activeUrl,
                ownAddresses,
            ) { state, id, url, own -> resetIfForeignServer(state, id, url, own) }
        }

        /**
         * Server-identity guard for [gatedStream] (triage #3). A [state]
         * that is [DomainState.Content] or [DomainState.Error] tagged with a server id or base URL other
         * than the currently [activeId] and [activeUrl] belongs to a server we just switched
         * away from — surface [DomainState.Loading] instead so server A's
         * data and failures are never shown under server B's name (#390).
         * [NoServer]/[Loading] and a state already matching the
         * active server pass through unchanged (so a same-server tab switch
         * keeps its cached state with no skeleton flash). So do figures that came over the
         * other one of the entry's [ownAddresses]: it is the same server, and a change of the address
         * must not blank the screen (ADR-0053). A failure belongs to the address it happened on.
         */
        fun <T> resetIfForeignServer(
            state: DomainState<T>,
            activeId: String?,
            activeUrl: String?,
            ownAddresses: Set<String> = emptySet(),
        ): DomainState<T> {
            val foreign = when (state) {
                is DomainState.Content<T> -> state.serverId != activeId ||
                    (state.serverBaseUrl != activeUrl && state.serverBaseUrl !in ownAddresses)
                is DomainState.Error -> state.serverId != activeId || state.serverBaseUrl != activeUrl
                DomainState.Loading, DomainState.NoServer -> false
            }
            return if (foreign) DomainState.Loading else state
        }

        /**
         * Overlay live per-container [stats] onto the polled [containers] BY ID,
         * WITHOUT mutating [Container] (keeps the poll and WS transports decoupled,
         * spec §C). A LEFT join: every polled container is kept in its original order;
         * a container with no stats frame yet (or after a WS failure) gets `null`
         * stats so the row simply omits live numbers (no zero noise). The stats map's
         * own iteration order is irrelevant — output order is the polled list's order.
         * Called by DockerContent over [dockerStatsState]; unit-tested in
         * ContainerStatsJoinTest.
         */
        fun joinContainerStats(
            containers: List<Container>,
            stats: Map<String, ContainerLiveStats>,
        ): List<Pair<Container, ContainerLiveStats?>> =
            containers.map { c -> c to stats[c.id] }
    }
}
