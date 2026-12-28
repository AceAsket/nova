package io.github.nofuturekid.nova.data.connection

import android.content.Context
import android.os.SystemClock
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.nofuturekid.nova.data.api.TlsTrust
import io.github.nofuturekid.nova.data.api.trustFor
import io.github.nofuturekid.nova.data.local.ServerSnapshot
import io.github.nofuturekid.nova.data.local.SettingsStore
import io.github.nofuturekid.nova.data.model.AutoStatus
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.Server
import io.github.nofuturekid.nova.data.model.endpoint
import io.github.nofuturekid.nova.data.model.localIsEncrypted
import io.github.nofuturekid.nova.data.repository.ServerRepository
import io.github.nofuturekid.nova.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** The local address of one server entry, with the trust that belongs to it. A new pin or address is a new target. */
internal data class LocalTarget(val serverId: String, val url: String, val trust: TlsTrust)

/**
 * What has to be checked before automatic mode can use this server's local address. Null for a
 * plain-http address: nothing could tell the server from another machine with the same address,
 * so automatic mode never uses it (ADR-0053).
 */
internal fun Server.localTarget(pin: String?): LocalTarget? =
    if (localIsEncrypted) LocalTarget(id, localUrl, trustFor(ConnectionMode.Local, trustSelfSignedLocal, localUrl, pin))
    else null

/**
 * Decides for automatic mode whether the active server's local address is used (ADR-0053).
 *
 * The local address is probed, without the API key, when the app comes to the foreground, the
 * network changes, the server (or its address or pin) changes, or a request failed to connect.
 * Nothing runs in the background and there is no timer while the connection works.
 *
 * Against flapping, on one and the same network: the local address is left only after two failed
 * probes, and taken up again no sooner than [HOLD_MS] after it was left. On another network, or for
 * another server, the old answers say nothing and one probe decides.
 */
@Singleton
class AddressSelector internal constructor(
    scope: CoroutineScope,
    snapshots: Flow<ServerSnapshot>,
    foreground: Flow<Boolean>,
    network: Flow<NetworkId?>,
    private val probe: suspend (LocalTarget) -> ProbeAnswer,
    private val now: () -> Long,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @ApplicationScope scope: CoroutineScope,
        store: SettingsStore,
        foreground: AppForeground,
        probe: LocalProbe,
    ) : this(
        scope, store.serverSnapshot, foreground.visible, defaultNetwork(context),
        probe::ask, SystemClock::elapsedRealtime,
    )

    private data class Decision(
        val target: LocalTarget,
        val network: NetworkId?,
        val status: AutoStatus,
        /** When the local address was given up on this [network]; null if it was not. */
        val leftLocalAt: Long?,
    )

    private val decision = MutableStateFlow<Decision?>(null)
    private val failures = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    // Last in the property list: the launched job reads every property above.
    init {
        scope.launch {
            foreground.distinctUntilChanged().collectLatest { visible ->
                if (!visible) return@collectLatest
                val target = snapshots.map { snap ->
                    ServerRepository.resolveActiveServer(snap.servers, snap.activeId)
                        ?.takeIf { snap.automatic && it.endpoint(snap.mode).canSwitch }
                        ?.let { it.localTarget(snap.pins[it.id]) }
                }.distinctUntilChanged()
                // collectLatest: a probe for the previous server or network is dropped with its answer.
                combine(target, network.distinctUntilChanged(), ::Pair).collectLatest { (t, net) -> if (t != null) watch(t, net) }
            }
        }
    }

    /** The answer for [target]; [AutoStatus.Checking] until its first probe has ended. */
    internal fun status(target: LocalTarget): Flow<AutoStatus> =
        decision.map { if (it?.target == target) it.status else AutoStatus.Checking }.distinctUntilChanged()

    /** A request to the address in use could not connect: check the local address again, soon. */
    fun connectionFailed() { failures.tryEmit(Unit) }

    private fun known(target: LocalTarget) = decision.value?.takeIf { it.target == target }

    private suspend fun watch(target: LocalTarget, network: NetworkId?) {
        val known = known(target)
        if (known != null && network == null) return // offline: neither address can answer
        if (known != null && known.network != network) delay(SETTLE_MS)
        check(target, network)
        failures.collect {
            check(target, network)
            delay(FAILURE_PAUSE_MS)
        }
    }

    private suspend fun check(target: LocalTarget, network: NetworkId?) {
        val known = known(target)?.takeIf { it.network == network }
        val onLocal = known?.status == AutoStatus.Local
        var answer = probe(target)
        if (onLocal && answer != ProbeAnswer.Answers) {
            delay(CONFIRM_MS)
            answer = probe(target)
        }
        val holdLeft = known?.leftLocalAt?.let { it + HOLD_MS - now() } ?: 0
        if (!onLocal && answer == ProbeAnswer.Answers && holdLeft > 0) {
            delay(holdLeft)
            answer = probe(target)
        }
        val status = when (answer) {
            ProbeAnswer.Answers -> AutoStatus.Local
            ProbeAnswer.NotTrusted -> AutoStatus.LocalNotTrusted
            ProbeAnswer.Silent -> AutoStatus.Remote
        }
        val leavesLocal = onLocal && status != AutoStatus.Local
        decision.value = Decision(target, network, status, if (leavesLocal) now() else known?.leftLocalAt)
    }

    internal companion object {
        /** A new network is often announced before it carries traffic. */
        const val SETTLE_MS = 1_000L

        /** Between the first failed probe and the one that confirms it. */
        const val CONFIRM_MS = 2_000L

        /** How long the local address stays unused on a network where it was given up. */
        const val HOLD_MS = 60_000L

        /** Least time between two probes caused by failed requests; the screens poll every few seconds. */
        const val FAILURE_PAUSE_MS = 15_000L
    }
}
