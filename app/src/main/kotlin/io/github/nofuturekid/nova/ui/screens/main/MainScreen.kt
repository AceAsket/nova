package io.github.nofuturekid.nova.ui.screens.main

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.appResources
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import kotlinx.coroutines.launch
import io.github.nofuturekid.nova.BuildConfig
import io.github.nofuturekid.nova.data.model.ArrayState
import io.github.nofuturekid.nova.data.model.AttentionTarget
import io.github.nofuturekid.nova.data.model.Container
import io.github.nofuturekid.nova.data.model.KeyAction
import io.github.nofuturekid.nova.data.model.AutoStatus
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.NotifType
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.model.UpdateState
import io.github.nofuturekid.nova.data.model.Vm
import io.github.nofuturekid.nova.data.model.endpoint
import io.github.nofuturekid.nova.data.model.localIsEncrypted
import io.github.nofuturekid.nova.data.model.hasUpdate
import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.data.repository.ErrorReason
import io.github.nofuturekid.nova.data.repository.UnraidRepository
import io.github.nofuturekid.nova.ui.components.BtnVariant
import io.github.nofuturekid.nova.ui.components.ConfirmDialog
import io.github.nofuturekid.nova.ui.components.ConfirmRequest
import io.github.nofuturekid.nova.ui.components.Pill
import io.github.nofuturekid.nova.ui.screens.LocalReviewCertificate
import io.github.nofuturekid.nova.data.model.EndpointUrl
import io.github.nofuturekid.nova.ui.components.Tone
import io.github.nofuturekid.nova.ui.components.UC
import io.github.nofuturekid.nova.ui.components.UnraidButton
import io.github.nofuturekid.nova.ui.components.UnraidIconButton
import io.github.nofuturekid.nova.ui.screens.array.ArraySections
import io.github.nofuturekid.nova.ui.screens.array.ArrayTab
import io.github.nofuturekid.nova.ui.screens.container.ContainerDetailSheet
import io.github.nofuturekid.nova.ui.screens.docker.DockerTab
import io.github.nofuturekid.nova.ui.screens.notifications.NotificationsSheet
import io.github.nofuturekid.nova.ui.screens.overview.OverviewTab
import io.github.nofuturekid.nova.extensions.ExtensionHost
import io.github.nofuturekid.nova.extensions.ExtensionData
import io.github.nofuturekid.nova.extensions.ExtensionActions
import io.github.nofuturekid.nova.data.model.Access
import io.github.nofuturekid.nova.ui.screens.update.UpdateBanner
import io.github.nofuturekid.nova.ui.screens.update.UpdateDialog
import io.github.nofuturekid.nova.ui.screens.vms.VmDetailSheet
import io.github.nofuturekid.nova.ui.screens.vms.VmsTab
import io.github.nofuturekid.nova.ui.theme.JetBrainsMono
import io.github.nofuturekid.nova.ui.theme.UnraidDims
import io.github.nofuturekid.nova.ui.theme.UnraidTheme

enum class MainTab(val id: String, val label: Int) {
    Overview("overview", R.string.overview),
    Array("array", R.string.array),
    Docker("docker", R.string.docker),
    Vms("vms", R.string.vms),
}

@Composable
fun MainScreen(
    onOpenServerList: () -> Unit,
    onOpenSettings: () -> Unit,
    onAddServer: () -> Unit,
    vm: MainViewModel = hiltViewModel(),
    onOpenExtensions: () -> Unit = {},
) {
    // What the error screen of any tab calls to see the certificate question again (#395).
    CompositionLocalProvider(LocalReviewCertificate provides { vm.reviewCertificate() }) {
        MainContent(onOpenServerList, onOpenSettings, onAddServer, vm, onOpenExtensions)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainContent(
    onOpenServerList: () -> Unit,
    onOpenSettings: () -> Unit,
    onAddServer: () -> Unit,
    vm: MainViewModel,
    onOpenExtensions: () -> Unit,
) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    val ui by vm.ui.collectAsStateWithLifecycle()
    val tab by vm.selectedTab.collectAsStateWithLifecycle()
    val infoState = ui.forDisplayedServer(vm.infoState.collectAsStateWithLifecycle().value)
    val metricsState = ui.forDisplayedServer(vm.metricsState.collectAsStateWithLifecycle().value)
    val networkState = ui.forDisplayedServer(vm.networkThroughputState.collectAsStateWithLifecycle().value)
    val temperatureState = ui.forDisplayedServer(vm.temperatureState.collectAsStateWithLifecycle().value)
    val dockerStatsState = ui.forDisplayedServer(vm.dockerStatsState.collectAsStateWithLifecycle().value)
    val dockerLiveStats = (dockerStatsState as? DomainState.Content)?.value.orEmpty()
    val arrayState = ui.forDisplayedServer(vm.arrayState.collectAsStateWithLifecycle().value)
    val arraySections = ArraySections(
        shares = ui.forDisplayedServer(vm.sharesState.collectAsStateWithLifecycle().value),
        parityHistory = ui.forDisplayedServer(vm.parityHistoryState.collectAsStateWithLifecycle().value),
        open = vm.openArraySections.collectAsStateWithLifecycle().value,
        onToggle = vm::toggleArraySection,
    )
    val dockerState = ui.forDisplayedServer(vm.dockerState.collectAsStateWithLifecycle().value)
    val vmsState = ui.forDisplayedServer(vm.vmsState.collectAsStateWithLifecycle().value)
    val notificationsState = ui.forDisplayedServer(vm.notificationsState.collectAsStateWithLifecycle().value)
    val displayState = ui.forDisplayedServer(vm.displayState.collectAsStateWithLifecycle().value)
    val displayThresholds = (displayState as? DomainState.Content)?.value
    // What the API key may do. Every surface below gets one Access value and hides its controls
    // only for Denied; unknown access keeps them, as before (ADR-0047, #315).
    val capabilities by vm.capabilities.collectAsStateWithLifecycle()
    val dockerAccess = capabilities.access(KeyAction.ControlDocker)
    val vmsAccess = capabilities.access(KeyAction.ControlVms)
    val arrayAccess = capabilities.access(KeyAction.ControlArray)
    val scope = rememberCoroutineScope()

    // Pause polling when app is backgrounded (ADR-0017). Bound to the
    // hosting LifecycleOwner — when user navigates to Settings the polls
    // also pause, since this composable's lifecycle event sequence stops.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> vm.setAppVisible(true)
                androidx.lifecycle.Lifecycle.Event.ON_STOP  -> vm.setAppVisible(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Capture a value, not the live UI state, in every action callback. A notification
    // can switch servers while a sheet or confirmation is still on screen.
    val serverId = ui.activeServer?.id
    val extensionState = androidx.compose.runtime.key(serverId) {
        serverId?.let { id ->
            remember(id) { vm.extensionState(id) }.collectAsStateWithLifecycle(initialValue = null).value
        }
    }
    androidx.compose.runtime.DisposableEffect(vm, serverId) {
        onDispose { vm.setDockerSheetOpen(false) }
    }
    var openContainer by remember(serverId) { mutableStateOf<Container?>(null) }
    // Set the Docker-poll gate synchronously with the state change. A
    // LaunchedEffect(openContainer) ran one frame late, briefly leaving
    // dockerGate() stale and needlessly cancelling/restarting the poll.
    val setOpenContainer: (Container?) -> Unit = {
        openContainer = it
        vm.setDockerSheetOpen(it != null)
    }
    // The Docker search text lives here, not in DockerTab: the tab leaves the
    // composition on every tab switch, and rememberSaveable keeps the text
    // through rotation and process restarts too.
    var dockerQuery by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var dockerFavoritesOnly by androidx.compose.runtime.saveable.rememberSaveable(serverId) { mutableStateOf(false) }
    var openVm by remember(serverId) { mutableStateOf<Vm?>(null) }
    var showNotifications by remember { mutableStateOf(false) }
    var alertTaps by remember { mutableIntStateOf(0) }
    var confirm by remember(serverId) { mutableStateOf<ConfirmRequest?>(null) }
    val pullState = rememberPullToRefreshState()
    var refreshing by remember { mutableStateOf(false) }

    val updateStatus by vm.updateStatus.collectAsStateWithLifecycle()
    val dismissedTag by vm.dismissedUpdateTag.collectAsStateWithLifecycle()
    var showUpdateDialog by remember { mutableStateOf(false) }

    // Transient action-failure signal (triage #19, ADR-0037). A failed
    // user action no longer crashes the app — the resilient launcher in
    // MainViewModel emits a brief message here; we surface it in the
    // existing Material 3 idiom (snackbar) and let the polling streams
    // reconcile the actual state.
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        vm.userMessages.collect { msg -> snackbarHostState.showSnackbar(msg) }
    }

    // A tap on an alert notification: the view model has switched to the server, we land on the
    // tab or open the sheet it names (ADR-0048).
    LaunchedEffect(Unit) {
        vm.openTargets.collect { target ->
            when (target) {
                AttentionTarget.Array -> {
                    showNotifications = false
                    vm.setSelectedTab(MainTab.Array)
                }
                AttentionTarget.Notifications -> {
                    alertTaps++
                    showNotifications = true
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(t.bg)
            .windowInsetsPadding(WindowInsets.systemBars),
    ) {
        // TopBar's offline-pill reflects whatever the *current tab's* primary
        // domain stream is doing. We pick the most relevant per tab; Overview
        // bundles the worst of array/docker/vms.
        val topBarState: DomainState<*> = when (tab) {
            MainTab.Overview -> firstErrorOrAny(infoState, arrayState, dockerState, vmsState)
            MainTab.Array    -> arrayState
            MainTab.Docker   -> dockerState
            MainTab.Vms      -> vmsState
        }
        TopBar(
            server = ui.activeServer,
            connection = ui.connectionMode,
            state = topBarState,
            onOpenServerList = onOpenServerList,
            onMenu = onOpenSettings,
            onToggleConnection = { vm.chooseConnection(it) },
            auto = ui.auto,
            notificationBadge = (notificationsState as? DomainState.Content)?.value?.badgeCount ?: 0,
            onOpenNotifications = { showNotifications = true },
        )

        if (BuildConfig.HAS_UPDATER) {
            val notice = updateStatus.notice(dismissedTag)
            if (notice != null) {
                UpdateBanner(
                    info = notice,
                    onTap = { showUpdateDialog = true },
                    onDismiss = { vm.dismissUpdate(notice.tag) },
                )
            }
        }

        PullToRefreshBox(
            isRefreshing = refreshing,
            state = pullState,
            onRefresh = {
                if (refreshing) return@PullToRefreshBox
                refreshing = true
                scope.launch {
                    try {
                        vm.refresh()
                    } finally {
                        refreshing = false
                    }
                }
            },
            modifier = Modifier.weight(1f),
        ) {
            AnimatedContent(targetState = tab, label = "tab") { current ->
                when (current) {
                    MainTab.Overview -> androidx.compose.runtime.key(serverId) {
                        if (serverId != null && extensionState == null) {
                            io.github.nofuturekid.nova.ui.screens.LoadingState()
                        } else {
                            OverviewTab(
                                infoState = infoState,
                                metricsState = metricsState,
                                arrayState = arrayState,
                                dockerState = dockerState,
                                vmsState = vmsState,
                                server = ui.activeServer,
                                onAddServer = onAddServer,
                                networkThroughput = (networkState as? DomainState.Content)?.value,
                                temperature = (temperatureState as? DomainState.Content)?.value,
                                cpuWarnC = displayThresholds?.cpuWarnC,
                                cpuCritC = displayThresholds?.cpuCritC,
                                notifications = (notificationsState as? DomainState.Content)?.value,
                                displayThresholds = displayThresholds,
                                layout = extensionState?.layout,
                                extensions = if (vm.hasExtensions && extensionState != null && serverId != null) ExtensionHost(
                                    extensionState,
                                    ExtensionData(
                                        serverId = serverId, isDemo = ui.activeServer?.isDemo == true,
                                        info = (infoState as? DomainState.Content)?.value,
                                        metrics = (metricsState as? DomainState.Content)?.value,
                                        array = (arrayState as? DomainState.Content)?.value,
                                        containers = (dockerState as? DomainState.Content)?.value,
                                        dockerFailure = (dockerState as? DomainState.Error)?.reason,
                                        vms = (vmsState as? DomainState.Content)?.value,
                                        network = (networkState as? DomainState.Content)?.value,
                                        temperature = (temperatureState as? DomainState.Content)?.value,
                                        thresholds = displayThresholds,
                                        notifications = (notificationsState as? DomainState.Content)?.value,
                                        favorites = ui.dockerFavorites, stats = dockerLiveStats,
                                        dockerAccess = if (capabilities.target?.serverId == serverId) dockerAccess else Access.Unknown,
                                    ),
                                    ExtensionActions(
                                        openDocker = { vm.setSelectedTab(MainTab.Docker) },
                                        openArray = { vm.setSelectedTab(MainTab.Array) },
                                        openContainer = { setOpenContainer(it) },
                                        openServers = onOpenServerList,
                                    ),
                                    onOpenExtensions,
                                ) else null,
                                onSaveLayout = { layout -> if (serverId != null) vm.setOverviewLayout(serverId, layout) },
                                onOpenAttention = { target ->
                                    when (target) {
                                        AttentionTarget.Array -> vm.setSelectedTab(MainTab.Array)
                                        AttentionTarget.Notifications -> showNotifications = true
                                    }
                                },
                            )
                        }
                    }
                    MainTab.Array    -> ArrayTab(
                        state = arrayState,
                        view = ui.arrayView,
                        onAddServer = onAddServer,
                        onStartArray = {
                            confirm = ConfirmRequest(
                                title = res.getString(R.string.start_array_title),
                                body = res.getString(R.string.start_array_body),
                                confirmLabel = res.getString(R.string.start_array),
                                tone = Tone.Accent,
                                icon = { UC.Play(22.dp, t.accent) },
                                onConfirm = { vm.startArray(serverId); confirm = null },
                            )
                        },
                        onStopArray = {
                            confirm = ConfirmRequest(
                                title = res.getString(R.string.stop_array_title),
                                body = res.getString(R.string.stop_array_body),
                                confirmLabel = res.getString(R.string.stop_array),
                                tone = Tone.Danger,
                                icon = { UC.Power(22.dp, t.danger) },
                                onConfirm = { vm.stopArray(serverId); confirm = null },
                            )
                        },
                        onStartParity = {
                            confirm = ConfirmRequest(
                                title = res.getString(R.string.check_parity_title),
                                body = res.getString(R.string.check_parity_body),
                                confirmLabel = res.getString(R.string.check_parity),
                                tone = Tone.Accent,
                                icon = { UC.Shield(22.dp, t.accent) },
                                onConfirm = { vm.startParityCheck(serverId, correct = false); confirm = null },
                            )
                        },
                        onPauseParity = { vm.pauseParityCheck(serverId) },
                        onResumeParity = { vm.resumeParityCheck(serverId) },
                        onCancelParity = {
                            confirm = ConfirmRequest(
                                title = res.getString(R.string.stop_parity_title),
                                body = res.getString(R.string.stop_parity_body),
                                confirmLabel = res.getString(R.string.stop_operation),
                                tone = Tone.Danger,
                                icon = { UC.Stop(22.dp, t.danger) },
                                onConfirm = { vm.cancelParityCheck(serverId); confirm = null },
                            )
                        },
                        globalDiskWarnC = displayThresholds?.diskWarnC,
                        globalDiskCritC = displayThresholds?.diskCritC,
                        control = arrayAccess,
                        sections = arraySections,
                    )
                    MainTab.Docker   -> DockerTab(
                        state = dockerState,
                        view = ui.dockerView,
                        query = dockerQuery,
                        onQueryChange = { dockerQuery = it },
                        favorites = ui.dockerFavorites,
                        favoritesOnly = dockerFavoritesOnly,
                        onFavoritesOnlyChange = { dockerFavoritesOnly = it },
                        onToggleFavorite = { vm.toggleDockerFavorite(serverId, it) },
                        onAddServer = onAddServer,
                        stats = dockerLiveStats,
                        onOpenContainer = { setOpenContainer(it) },
                        onStart = { c -> vm.startContainer(serverId, c) },
                        onRestart = { c ->
                            confirm = ConfirmRequest(
                                title = res.getString(R.string.restart_title, c.name),
                                body = res.getString(R.string.restart_body),
                                confirmLabel = res.getString(R.string.restart),
                                tone = Tone.Info,
                                icon = { UC.Restart(22.dp, t.info) },
                                onConfirm = { vm.restartContainer(serverId, c.id); confirm = null },
                            )
                        },
                        onStop = { c ->
                            confirm = ConfirmRequest(
                                title = res.getString(R.string.stop_title, c.name),
                                body = res.getString(R.string.stop_body),
                                confirmLabel = res.getString(R.string.stop),
                                tone = Tone.Danger,
                                icon = { UC.Stop(22.dp, t.danger) },
                                onConfirm = { vm.stopContainer(serverId, c.id); confirm = null },
                            )
                        },
                        onUpdateAll = {
                            val n = (dockerState as? DomainState.Content<List<Container>>)
                                ?.value
                                ?.count { it.updateStatus.hasUpdate() }
                                ?: 0
                            confirm = ConfirmRequest(
                                title = res.getQuantityString(R.plurals.update_confirm, n, n),
                                body = res.getString(R.string.update_all_body),
                                confirmLabel = res.getString(R.string.update_all),
                                tone = Tone.Info,
                                icon = { UC.Refresh(22.dp, t.info) },
                                onConfirm = { vm.updateAllContainers(serverId); confirm = null },
                            )
                        },
                        control = dockerAccess,
                    )
                    MainTab.Vms      -> VmsTab(
                        state = vmsState,
                        view = ui.vmsView,
                        onAddServer = onAddServer,
                        onStart  = { v -> vm.startVm(serverId, v.id) },
                        onResume = { v -> vm.resumeVm(serverId, v.id) },
                        onPause  = { v -> vm.pauseVm(serverId, v.id) },
                        onOpenVm = { openVm = it },
                        control = vmsAccess,
                    )
                }
            }
        }

        TabBar(active = tab, onChange = { vm.setSelectedTab(it) })
    }

    if (openContainer != null) {
        val dockerContent = dockerState as? DomainState.Content<List<Container>>
        // Show the LIVE container from the latest snapshot, not the
        // frozen one captured on tap. Otherwise the "Update" button keeps
        // showing (and just flickers as isUpdating toggles) after a
        // successful update, because the snapshot's updateStatus never
        // refreshes. Match by id, fall back to name in case a recreate
        // changed the id, snapshot as last resort.
        val shown = dockerContent?.value?.firstOrNull { it.id == openContainer!!.id }
            ?: dockerContent?.value?.firstOrNull { it.name == openContainer!!.name }
            ?: openContainer!!
        val baseUrl = dockerContent?.serverBaseUrl.orEmpty()
        val updatingIds by vm.updatingContainerIds.collectAsStateWithLifecycle()
        ContainerDetailSheet(
            container = shown,
            serverBaseUrl = baseUrl,
            // Reactive overlay: dockerLiveStats is collected above, so the open
            // sheet recomposes live as new dockerContainerStats frames arrive.
            liveStats = dockerLiveStats[shown.id],
            isUpdating = shown.id in updatingIds,
            onFetchLogs = { id -> vm.containerLogs(id) },
            onRefresh = { vm.refresh() },
            onDismiss = { setOpenContainer(null) },
            onStart   = { vm.startContainer(serverId, it); setOpenContainer(null) },
            onRestart = { c ->
                confirm = ConfirmRequest(
                    title = res.getString(R.string.restart_title, c.name),
                    body = res.getString(R.string.restart_body),
                    confirmLabel = res.getString(R.string.restart),
                    tone = Tone.Info,
                    icon = { UC.Restart(22.dp, t.info) },
                    onConfirm = { vm.restartContainer(serverId, c.id); confirm = null },
                )
            },
            onStop    = { c ->
                confirm = ConfirmRequest(
                    title = res.getString(R.string.stop_title, c.name),
                    body = res.getString(R.string.stop_body),
                    confirmLabel = res.getString(R.string.stop),
                    tone = Tone.Danger,
                    icon = { UC.Stop(22.dp, t.danger) },
                    onConfirm = { vm.stopContainer(serverId, c.id); confirm = null; setOpenContainer(null) },
                )
            },
            onUpdate  = { c ->
                confirm = ConfirmRequest(
                    title = res.getString(R.string.update_title, c.name),
                    body = res.getString(R.string.update_body),
                    confirmLabel = res.getString(R.string.update),
                    tone = Tone.Info,
                    icon = { UC.Refresh(22.dp, t.info) },
                    onConfirm = { vm.updateContainer(serverId, c.id); confirm = null },
                )
            },
            control = dockerAccess,
        )
    }

    if (openVm != null) {
        VmDetailSheet(
            vm = openVm!!,
            onDismiss = { openVm = null },
            onStart  = { vm.startVm(serverId, it.id); openVm = null },
            onResume = { vm.resumeVm(serverId, it.id); openVm = null },
            onPause  = { vm.pauseVm(serverId, it.id); openVm = null },
            onStop   = { v ->
                confirm = ConfirmRequest(
                    title = res.getString(R.string.stop_title, v.name),
                    body = res.getString(R.string.stop_vm_body),
                    confirmLabel = res.getString(R.string.stop),
                    tone = Tone.Danger,
                    icon = { UC.Stop(22.dp, t.danger) },
                    onConfirm = { vm.stopVm(serverId, v.id, force = false); confirm = null; openVm = null },
                )
            },
            onForceStop = { v ->
                confirm = ConfirmRequest(
                    title = res.getString(R.string.force_stop_title, v.name),
                    body = res.getString(R.string.force_stop_body),
                    confirmLabel = res.getString(R.string.force_stop),
                    tone = Tone.Danger,
                    icon = { UC.Power(22.dp, t.danger) },
                    onConfirm = { vm.stopVm(serverId, v.id, force = true); confirm = null; openVm = null },
                )
            },
            onReboot = { v ->
                confirm = ConfirmRequest(
                    title = res.getString(R.string.reboot_title, v.name),
                    body = res.getString(R.string.reboot_body),
                    confirmLabel = res.getString(R.string.reboot),
                    tone = Tone.Info,
                    icon = { UC.Restart(22.dp, t.info) },
                    onConfirm = { vm.rebootVm(serverId, v.id); confirm = null; openVm = null },
                )
            },
            onReset  = { v ->
                confirm = ConfirmRequest(
                    title = res.getString(R.string.reset_title, v.name),
                    body = res.getString(R.string.reset_body),
                    confirmLabel = res.getString(R.string.reset),
                    tone = Tone.Danger,
                    icon = { UC.Power(22.dp, t.danger) },
                    onConfirm = { vm.resetVm(serverId, v.id); confirm = null; openVm = null },
                )
            },
            control = vmsAccess,
        )
    }

    if (showNotifications) {
        NotificationsSheet(
            state = notificationsState,
            alertTaps = alertTaps,
            onDismiss = { showNotifications = false },
            onArchive = { vm.archiveNotification(serverId, it) },
            onUnread = { vm.unreadNotification(serverId, it) },
            onArchiveAll = { vm.archiveAllNotifications(serverId) },
            onDeleteAllArchivedRequest = {
                confirm = ConfirmRequest(
                    title = res.getString(R.string.delete_archived_title),
                    body = res.getString(R.string.delete_archived_body),
                    confirmLabel = res.getString(R.string.delete_all),
                    tone = Tone.Danger,
                    onConfirm = { vm.deleteAllArchivedNotifications(serverId); confirm = null },
                )
            },
            onDeleteRequest = { n ->
                confirm = ConfirmRequest(
                    title = res.getString(R.string.delete_notification_title),
                    body = res.getString(R.string.delete_notification_body, n.title),
                    confirmLabel = res.getString(R.string.delete),
                    tone = Tone.Danger,
                    onConfirm = { vm.deleteNotification(serverId, n.id, n.type ?: NotifType.Unread); confirm = null },
                )
            },
            update = capabilities.access(KeyAction.UpdateNotifications),
            delete = capabilities.access(KeyAction.DeleteNotifications),
        )
    }

    ConfirmDialog(
        request = confirm?.let { request ->
            ui.activeServer?.let { server -> request.copy(body = "${server.name}\n\n${request.body}") }
        },
        onDismiss = { confirm = null },
    )

    val certPrompt by vm.certPrompt.collectAsStateWithLifecycle()
    certPrompt?.let { p ->
        val t = UnraidTheme.colors
        AlertDialog(
            onDismissRequest = { vm.dismissCertPrompt() },
            shape = RoundedCornerShape(UnraidDims.radDialog),
            containerColor = t.surface2,
            titleContentColor = t.text,
            textContentColor = t.muted,
            title = {
                Text(
                    text = if (p.previousSha256 == null) res.getString(R.string.trust_title) else res.getString(R.string.certificate_changed),
                    style = MaterialTheme.typography.titleLarge,
                )
            },
            text = {
                Column {
                    Text(
                        text = if (p.previousSha256 == null)
                            res.getString(R.string.trust_local, p.serverName)
                        else
                            res.getString(R.string.trust_changed, p.serverName),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    if (p.previousSha256 != null) {
                        Text(
                            text = res.getString(R.string.previous_fingerprint, p.previousSha256),
                            style = MaterialTheme.typography.labelSmall,
                            color = t.muted,
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        text = res.getString(R.string.fingerprint, p.presentedSha256),
                        style = MaterialTheme.typography.labelSmall,
                        color = t.muted,
                    )
                }
            },
            confirmButton = {
                UnraidButton(
                    onClick = { vm.trustCertificate(p.serverId, p.presentedSha256) },
                    label = if (p.previousSha256 == null) res.getString(R.string.trust) else res.getString(R.string.trust_new),
                    variant = BtnVariant.Text,
                    tone = Tone.Accent,
                )
            },
            dismissButton = {
                UnraidButton(
                    onClick = { vm.dismissCertPrompt() },
                    label = res.getString(R.string.cancel),
                    variant = BtnVariant.Text,
                    tone = Tone.Neutral,
                )
            },
        )
    }

    if (BuildConfig.HAS_UPDATER) {
        val u = updateStatus.latest
        if (showUpdateDialog && u is UpdateState.Available) {
            UpdateDialog(
                info = u.info,
                onDismiss = { showUpdateDialog = false },
            )
        }
    }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.systemBars)
                .padding(bottom = 72.dp),
        )
    }
}

/**
 * Compare a handful of domain states and prefer a connection problem over
 * Loading/Content. Used by [TopBar]'s offline-indicator on the Overview tab
 * (which would otherwise need to invent its own meta-state across five
 * separate domain streams). Only NoServer and an Error that says the server
 * cannot be used ([ErrorReason.isConnectionProblem]) win: a domain that is
 * merely turned off (VMs, Docker) must not make a reachable server look
 * offline (#217), so such an Error ranks after Content.
 */
internal fun firstErrorOrAny(vararg states: DomainState<*>): DomainState<*> {
    states.firstOrNull { it is DomainState.NoServer }?.let { return it }
    states.firstOrNull { it.isConnectionError() }?.let { return it }
    states.firstOrNull { it is DomainState.Content<*> }?.let { return it }
    states.firstOrNull { it is DomainState.Error }?.let { return it }
    return DomainState.Loading
}

private fun DomainState<*>.isConnectionError(): Boolean =
    this is DomainState.Error && reason.isConnectionProblem

/**
 * Label of the connection pill. When the server cannot be reached the mode
 * stays visible ("Local · Offline"): a bare "Offline" hid which address
 * was failing (#217). With two addresses the pill is also a switch. A
 * rejected key says so ("Local · Key rejected"), and so does a server that
 * answers with an HTTP error, something unreadable (#393) or a redirect (#396); any other failure of one
 * domain leaves the pill alone, because the server itself answered.
 */

internal fun connectionLabel(state: DomainState<*>, connection: ConnectionMode): String {
    val mode = if (connection == ConnectionMode.Remote) appResources.getString(R.string.remote) else appResources.getString(R.string.local)
    return when (state) {
        is DomainState.NoServer -> appResources.getString(R.string.no_server)
        is DomainState.Error -> when (state.reason) {
            ErrorReason.Unreachable, ErrorReason.CertificateUnconfirmed ->
                appResources.getString(R.string.mode_offline, mode)
            ErrorReason.Redirected -> appResources.getString(R.string.mode_redirect, mode)
            ErrorReason.HttpError -> appResources.getString(R.string.mode_http, mode)
            ErrorReason.Unreadable -> appResources.getString(R.string.mode_answer, mode)
            ErrorReason.KeyRejected -> appResources.getString(R.string.mode_rejected, mode)
            else -> mode
        }
        else -> mode
    }
}

/** [connectionLabel] without the mode, for a top bar too narrow for both; null when there is nothing to leave out. */
private fun shortConnectionLabel(state: DomainState<*>): String? =
    when ((state as? DomainState.Error)?.reason) {
        ErrorReason.Unreachable, ErrorReason.CertificateUnconfirmed -> appResources.getString(R.string.mode_offline_short)
        ErrorReason.Redirected -> appResources.getString(R.string.mode_redirect_short)
        ErrorReason.HttpError -> appResources.getString(R.string.mode_http_short)
        ErrorReason.Unreadable -> appResources.getString(R.string.mode_answer_short)
        ErrorReason.KeyRejected -> appResources.getString(R.string.mode_rejected_short)
        else -> null
    }

@Composable
internal fun TopBar(
    server: Server?,
    connection: ConnectionMode,
    state: DomainState<*>,
    onOpenServerList: () -> Unit,
    onMenu: () -> Unit,
    /** The user's choice in the menu of the status; null = automatic. */
    onToggleConnection: (ConnectionMode?) -> Unit,
    notificationBadge: Int,
    onOpenNotifications: () -> Unit,
    /** Set when NOVA chose [connection] (ADR-0053). */
    auto: AutoStatus? = null,
) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    val offline = state is DomainState.NoServer || state.isConnectionError()
    val endpoint = server?.endpoint(connection)
    val mode = endpoint?.mode ?: connection
    val connTone: Tone = when {
        offline -> Tone.Danger
        mode == ConnectionMode.Remote -> Tone.Info
        else -> Tone.Accent
    }
    val connLabel = connectionLabel(state, mode)
    val isDemo = server?.isDemo == true
    val fullLabel = when {
        isDemo -> res.getString(R.string.demo)
        auto == AutoStatus.Checking -> res.getString(R.string.auto_mode)
        else -> connLabel
    }
    // The letter A takes the place of the dot; screen readers get it in words.
    val autoIcon: (@Composable (Color) -> Unit)? = if (auto != null) { { UC.Auto(AUTO_ICON, it) } } else null
    val spokenLabel = if (auto != null && auto != AutoStatus.Checking) res.getString(R.string.auto_spoken, connLabel) else fullLabel
    val statusWidth = with(LocalDensity.current) {
        rememberTextMeasurer().measure(fullLabel, MaterialTheme.typography.labelMedium, maxLines = 1).size.width.toDp()
    } + STATUS_PILL_CHROME + if (auto != null) AUTO_ICON - 6.dp else 0.dp // in place of the 6 dp dot

    BoxWithConstraints {
        // The bell and the settings icon always keep their full size (#381): the status gets what they
        // and the start of the server name leave. If that is too little, first the server symbol
        // gives way, then the mode in the status, and last the status is cut off.
        val statusRoom = maxWidth - TOP_BAR_FIXED
        val showSymbol = statusWidth <= statusRoom - SERVER_SYMBOL
        val shortLabel = if (isDemo || statusWidth <= statusRoom) null else shortConnectionLabel(state)
        val pillModifier = Modifier
            .widthIn(max = statusRoom.coerceAtLeast(0.dp))
            // What is left out on screen is still read out.
            .then(if (shortLabel != null || auto != null) Modifier.semantics { contentDescription = spokenLabel } else Modifier)
        val statusLabel = shortLabel ?: fullLabel

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .clickable(
                        onClick = onOpenServerList,
                        role = Role.Button,
                        onClickLabel = res.getString(R.string.switch_server),
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(),
                    )
                    .sizeIn(minHeight = UnraidDims.touchMin)
                    .padding(start = 6.dp, top = 6.dp, end = 12.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (showSymbol) Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(t.accentDim),
                    contentAlignment = Alignment.Center,
                ) { UC.Server(18.dp, t.accent) }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = server?.name ?: res.getString(R.string.pick_server),
                            modifier = Modifier.weight(1f, fill = false),
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            color = t.text,
                            style = MaterialTheme.typography.titleSmall,
                        )
                        UC.ChevD(14.dp, t.muted)
                    }
                    if (server != null) {
                        Text(
                            // The address in use, as in the server list (ADR-0053); the demo has none.
                            text = EndpointUrl.normalizeHost(endpoint?.url.orEmpty()).ifEmpty { server.hostname },
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            color = t.muted,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMono),
                        )
                    }
                }
            }
            if (isDemo) {
                Pill(label = statusLabel, tone = Tone.Warn, dot = true, modifier = pillModifier, maxLines = 1)
            } else if (endpoint?.canSwitch != true) {
                Pill(label = statusLabel, tone = connTone, dot = true, modifier = pillModifier, maxLines = 1)
            } else Box {
                var choosing by remember { mutableStateOf(false) }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(
                            onClick = { choosing = true },
                            role = Role.Button,
                            onClickLabel = res.getString(R.string.switch_connection, spokenLabel),
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(),
                        )
                        .sizeIn(minHeight = UnraidDims.touchMin),
                    contentAlignment = Alignment.Center,
                ) {
                    Pill(label = statusLabel, tone = connTone, dot = true, modifier = pillModifier, maxLines = 1, icon = autoIcon)
                }
                ConnectionMenu(choosing, server, connection, auto, onDismiss = { choosing = false }, onChoose = onToggleConnection)
            }
            Box {
                UnraidIconButton(
                    icon = { UC.Bell(20.dp, t.text) },
                    onClick = onOpenNotifications,
                    contentDescription = if (notificationBadge > 0)
                        res.getQuantityString(R.plurals.unread_badge, notificationBadge, notificationBadge)
                    else res.getString(R.string.notifications),
                )
                if (notificationBadge > 0) {
                    Badge(
                        // Grows with the text, into the gap before the settings icon and without moving it.
                        modifier = Modifier
                            .matchParentSize()
                            .wrapContentSize(Alignment.TopStart, unbounded = true)
                            .offset(x = 30.dp, y = 2.dp),
                        containerColor = t.danger,
                        contentColor = Color.White,
                    ) {
                        Text(
                            text = if (notificationBadge > 9) "9+" else "$notificationBadge",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                        )
                    }
                }
            }
            UnraidIconButton(
                icon = { UC.Settings(20.dp, t.text) },
                onClick = onMenu,
                contentDescription = res.getString(R.string.settings),
            )
        }
        HorizontalDivider(color = t.border, thickness = 1.dp)
    }
    }
}

/** Automatic, Local or Remote, with the reason when automatic mode leaves the local address out (ADR-0053). */
@Composable
private fun ConnectionMenu(
    expanded: Boolean,
    server: Server,
    connection: ConnectionMode,
    auto: AutoStatus?,
    onDismiss: () -> Unit,
    onChoose: (ConnectionMode?) -> Unit,
) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    val autoHint = when {
        !server.localIsEncrypted -> R.string.auto_hint_http
        auto == AutoStatus.LocalNotTrusted -> R.string.auto_hint_untrusted
        else -> R.string.auto_hint
    }
    val choices = listOf(
        Triple(null, R.string.auto_mode, autoHint),
        Triple(ConnectionMode.Local, R.string.local, null),
        Triple(ConnectionMode.Remote, R.string.remote, null),
    )
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, containerColor = t.surface) {
        choices.forEach { (mode, label, hint) ->
            val isSelected = if (mode == null) auto != null else auto == null && mode == connection
            DropdownMenuItem(
                text = {
                    Column(Modifier.widthIn(max = 240.dp).padding(vertical = 8.dp)) {
                        Text(res.getString(label), color = t.text, style = MaterialTheme.typography.bodyLarge)
                        if (hint != null) Text(res.getString(hint), color = t.muted, style = MaterialTheme.typography.bodySmall)
                    }
                },
                trailingIcon = { if (isSelected) UC.Check(20.dp, t.accent) },
                onClick = { onDismiss(); onChoose(mode) },
                modifier = Modifier.semantics { role = Role.RadioButton; selected = isSelected },
            )
        }
    }
}

private val AUTO_ICON = 14.dp

/** What the status pill needs besides its text: padding, dot and the gap between them (see [Pill]). */
private val STATUS_PILL_CHROME = 33.dp

/** The server symbol in the top bar and the gap after it. */
private val SERVER_SYMBOL = 46.dp

/**
 * Width of the top bar that the status may never take: the outer padding (24), three gaps (24), the
 * two icon buttons, and the padding (18) and first letters (44) of the server name.
 */
private val TOP_BAR_FIXED = 24.dp + 24.dp + UnraidDims.touchMin * 2 + 18.dp + 44.dp

@Composable
internal fun TabBar(active: MainTab, onChange: (MainTab) -> Unit) {
    val res = LocalResources.current
    val t = UnraidTheme.colors
    Column {
        HorizontalDivider(color = t.border, thickness = 1.dp)
        // M3 NavigationBar: built-in selected-state semantics ("tab, x of 4,
        // selected"), 48dp targets, ripple, active indicator. Parent Column
        // already consumes systemBars, so zero the bar's own insets to avoid
        // double bottom padding.
        NavigationBar(
            containerColor = t.bg,
            tonalElevation = 0.dp,
            windowInsets = androidx.compose.foundation.layout.WindowInsets(0.dp, 0.dp, 0.dp, 0.dp),
        ) {
            val itemColors = NavigationBarItemDefaults.colors(
                selectedIconColor = t.accent,
                selectedTextColor = t.text,
                indicatorColor = t.accentDim,
                unselectedIconColor = t.muted,
                unselectedTextColor = t.muted,
            )
            MainTab.values().forEach { tab ->
                NavigationBarItem(
                    selected = tab == active,
                    onClick = { onChange(tab) },
                    colors = itemColors,
                    icon = {
                        // UC.* pass tint=Color.Unspecified, which disables
                        // Icon tinting entirely (it does NOT fall back to
                        // LocalContentColor), so NavigationBarItem's icon
                        // colour never reaches them — they render near-black
                        // and vanish on the dark nav background. Pass the
                        // selected/unselected tint explicitly, mirroring
                        // itemColors.
                        val tint = if (tab == active) t.accent else t.muted
                        when (tab) {
                            MainTab.Overview -> UC.Dashboard(20.dp, tint)
                            MainTab.Array    -> UC.Disk(20.dp, tint)
                            MainTab.Docker   -> UC.Docker(20.dp, tint)
                            MainTab.Vms      -> UC.Vm(20.dp, tint)
                        }
                    },
                    label = {
                        Text(
                            text = res.getString(tab.label),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    },
                )
            }
        }
    }
}
