package io.github.nofuturekid.nova.data.repository

import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.appResources
import com.apollographql.apollo.api.ApolloResponse
import com.apollographql.apollo.api.Error
import com.apollographql.apollo.api.Operation
import com.apollographql.apollo.exception.ApolloException
import com.apollographql.apollo.exception.ApolloHttpException
import com.apollographql.apollo.exception.ApolloNetworkException
import io.github.nofuturekid.nova.data.api.CertIssue
import io.github.nofuturekid.nova.data.api.certIssue
import io.github.nofuturekid.nova.data.model.Access
import io.github.nofuturekid.nova.data.model.ApiVersion
import io.github.nofuturekid.nova.data.model.KeyAction
import io.github.nofuturekid.nova.data.model.Detection
import io.github.nofuturekid.nova.data.model.ServerCapabilities
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.InterruptedIOException
import java.net.SocketException
import java.net.UnknownHostException
import java.security.cert.CertPathValidatorException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * Classification of an Apollo response. Apollo Kotlin 5's `execute()` does NOT
 * throw on network/TLS errors — it returns them in `ApolloResponse.exception`
 * (with `data == null`), and `hasErrors()` reflects only GraphQL-body errors.
 * This pure function centralises that handling so both [UnraidRepository.fetch]
 * and [UnraidRepository.testConnection] surface a self-signed cert correctly.
 */
sealed interface RespClass {
    data class Cert(val issue: CertIssue) : RespClass
    data class Failed(val message: String) : RespClass
    data object Empty : RespClass
    data object Ok : RespClass
}

/**
 * @param exception   ApolloResponse.exception (null when no transport error)
 * @param hasErrors   ApolloResponse.hasErrors() (GraphQL-body errors)
 * @param errorMessage joined GraphQL error messages, if any
 * @param dataIsNull  ApolloResponse.data == null
 */
fun classifyResponse(
    exception: ApolloException?,
    hasErrors: Boolean,
    errorMessage: String?,
    dataIsNull: Boolean,
    requestUrl: String? = null,
): RespClass = when {
    exception != null -> {
        val issue = exception.certIssue()
        if (issue != null) RespClass.Cert(issue)
        else RespClass.Failed(exception.redirectMessage(requestUrl) ?: exception.failureMessage(appResources.getString(R.string.network_error)))
    }
    hasErrors -> RespClass.Failed(errorMessage ?: appResources.getString(R.string.graphql_error))
    dataIsNull -> RespClass.Empty
    else -> RespClass.Ok
}

/**
 * Why a domain query failed, by the response it got. The first matching rule wins
 * (the bodies behind them were recorded from Unraid 7.4.0, API 4.37.11):
 *  1. a transport exception: [ErrorReason.Unreachable], [ErrorReason.Redirected] when the
 *     server answered with a redirect, which the clients do not follow (ADR-0051),
 *     [ErrorReason.HttpError] for any other HTTP status without a GraphQL body, or
 *     [ErrorReason.Unreadable] for a complete answer that is not the expected data (#393);
 *  2. `UNAUTHENTICATED`: [ErrorReason.KeyRejected];
 *  3. `GRAPHQL_VALIDATION_FAILED` or "Cannot query field": [ErrorReason.ApiTooOld];
 *  4. `FORBIDDEN`: [ErrorReason.Forbidden];
 *  5. "Docker socket unavailable" or "VMs are not available": [ErrorReason.ServiceOff];
 *  6. anything else: [ErrorReason.ServerError].
 * Rules 2 to 4 are [classifyErrors], shared with the capability probe so the two
 * cannot disagree about what an `errors` array means.
 */
fun classifyErrorReason(exception: ApolloException?, errors: List<Error>?): ErrorReason {
    if (exception != null) {
        return when {
            exception is ApolloHttpException && exception.statusCode in REDIRECT_STATUSES -> ErrorReason.Redirected
            exception is ApolloHttpException -> ErrorReason.HttpError
            exception is ApolloNetworkException -> ErrorReason.Unreachable
            // The answer arrived complete; Apollo could not parse it (see [plainMessage]).
            else -> ErrorReason.Unreadable
        }
    }
    val list = errors.orEmpty()
    return when (classifyErrors(list)) {
        ErrorClass.KeyRejected -> ErrorReason.KeyRejected
        ErrorClass.ValidationFailed -> ErrorReason.ApiTooOld
        ErrorClass.Forbidden -> ErrorReason.Forbidden
        ErrorClass.Other ->
            if (list.any { e -> SERVICE_OFF_MARKERS.any { e.message.contains(it) } }) ErrorReason.ServiceOff
            else ErrorReason.ServerError
    }
}

/**
 * The [DomainState.Error] for a query the server answered with GraphQL `errors`.
 * [message] is the joined server text. When the screen replaces it with the
 * reason's own wording, the server text stays in [DomainState.Error.detail]
 * ("Show details"); for [ErrorReason.ServerError] it is the screen text itself.
 */
fun graphQlError(message: String, errors: List<Error>?): DomainState.Error {
    val reason = classifyErrorReason(exception = null, errors = errors)
    return DomainState.Error(
        message = message,
        detail = if (reason == ErrorReason.ServerError) null else message,
        reason = reason,
    )
}

/** What Unraid's resolvers throw when the service behind a domain is off (Docker: missing socket; VMs: no hypervisor). */
private val SERVICE_OFF_MARKERS = listOf("Docker socket unavailable", "VMs are not available")

/** The statuses OkHttp follows by default; the clients here follow none of them (ADR-0051). */
private val REDIRECT_STATUSES = setOf(300, 301, 302, 303, 307, 308)

/** The server or a proxy in front of it turned the request away. */
private val REFUSED_STATUSES = setOf(401, 403)

/**
 * The sentence for a server that answered with a redirect, or null when this failure is not one.
 * The clients do not follow redirects (the API key would go with them, ADR-0051), so a 3xx
 * arrives here as an [ApolloHttpException] with its `Location` header. The target is shown as
 * `scheme://host[:port]` only: the path says nothing the user can act on, a query may carry
 * tokens, and `user:password@` must never be echoed. A redirect within the same origin
 * cannot be fixed by entering that address again. Resolve relative paths for comparison
 * only, and never suggest an address from a relative reference.
 */
fun ApolloException.redirectMessage(requestUrl: String? = null): String? {
    if (this !is ApolloHttpException || statusCode !in REDIRECT_STATUSES) return null
    val location = headers.firstOrNull { it.name.equals("Location", ignoreCase = true) }?.value
        ?.trim()?.takeIf { it.isNotEmpty() } ?: return appResources.getString(R.string.redirect_unknown)
    val source = requestUrl?.toHttpUrlOrNull()
    val absolute = location.toHttpUrlOrNull()
    val destination = absolute ?: source?.resolve(location)
    if (source != null && destination != null && source.scheme == destination.scheme &&
        source.host == destination.host && source.port == destination.port
    ) {
        return appResources.getString(R.string.redirect_same_origin)
    }
    val target = absolute?.newBuilder()
        ?.username("")?.password("")?.encodedPath("/")?.query(null)?.fragment(null)
        ?.build()?.toString()?.removeSuffix("/")
    return if (target != null) {
        appResources.getString(R.string.redirect_target, target)
    } else {
        appResources.getString(R.string.redirect_unknown)
    }
}

/**
 * The sentence for a server that answered with an HTTP error status (#393). A plain 401 or 403 is
 * not Unraid's own answer to a wrong key (that is GraphQL `UNAUTHENTICATED`), so the text names the
 * proxy too. 502, 503 and 504 are what a proxy, Unraid's own nginx included, says when nothing
 * answers behind it: the address is right and waiting can help.
 */
internal fun ApolloHttpException.statusMessage(): String = appResources.getString(
    when (statusCode) {
        in REFUSED_STATUSES -> R.string.http_refused
        502, 503, 504 -> R.string.http_unavailable
        else -> R.string.http_error
    },
    statusCode,
)

/**
 * The technical text of a failed request: the exception's own message plus its
 * innermost cause. Apollo reports any parsing failure as "Error while reading
 * JSON response" and keeps the actual reason (a body that is not JSON, a null
 * in a non-null field, ...) only in the cause; without it such reports cannot
 * be told apart (#217).
 */
fun Throwable.failureMessage(fallback: String): String {
    val own = message ?: fallback
    var root: Throwable = this
    while (true) {
        val next = root.cause ?: break
        if (next === root) break
        root = next
    }
    if (root === this) return own
    val name = root::class.simpleName ?: "Exception"
    val rootText = root.message?.take(MAX_CAUSE_CHARS)?.let { "$name: $it" } ?: name
    return if (own.contains(rootText)) own else "$own ($rootText)"
}

private const val MAX_CAUSE_CHARS = 200

/** Plain sentence shown under "Can't reach the server" when the transport itself failed (#266). */
val UNREACHABLE_MESSAGE: String get() = appResources.getString(R.string.unreachable)

/**
 * True when this failure means the server could not be reached at all: an
 * [ApolloNetworkException] whose cause chain holds a connectivity error (no
 * DNS answer, refused or unroutable connection, timeout). TLS and parsing
 * failures are deliberately not matched: "check that the server is online"
 * would be wrong for them, [connectionMessage] has their own sentences.
 */
fun Throwable.isServerUnreachable(): Boolean {
    if (this !is ApolloNetworkException) return false
    val chain = generateSequence<Throwable>(this) { it.cause }.take(MAX_CAUSE_DEPTH).toList()
    if (chain.any { it is SSLException || it is CertificateException }) return false
    return chain.any {
        it is UnknownHostException || it is SocketException || it is InterruptedIOException ||
            it::class.simpleName == "GaiException" // android.system.GaiException, not on the JVM test classpath
    }
}

private const val MAX_CAUSE_DEPTH = 10

/**
 * True when the certificate check refused the server. [certIssue] knows only the exceptions of the
 * app's own pinning check, which runs for a local address with "Trust self-signed certificate". Every
 * other connection, the remote one always, is checked by Android, which throws its own (#391).
 */
internal fun Throwable.isCertificateRefused(): Boolean =
    generateSequence(this) { it.cause }.take(MAX_CAUSE_DEPTH).any {
        it is CertificateException || it is CertPathValidatorException || it is SSLPeerUnverifiedException
    }

/**
 * The sentence for a connection that failed (#393). What is neither "no connection" nor TLS broke
 * off on the way or could not be parsed; Apollo reports both alike, so the text names both.
 */
private fun ApolloNetworkException.connectionMessage(): String = when {
    isServerUnreachable() -> UNREACHABLE_MESSAGE
    isCertificateRefused() -> appResources.getString(R.string.certificate_refused)
    generateSequence<Throwable>(this) { it.cause }.take(MAX_CAUSE_DEPTH).any { it is SSLException } ->
        appResources.getString(R.string.tls_failed)
    else -> appResources.getString(R.string.connection_broken)
}

/** The translated sentence for a request that got no usable answer, or null when there is none for this failure. */
internal fun Throwable.plainMessage(requestUrl: String? = null): String? = when (this) {
    is ApolloHttpException -> redirectMessage(requestUrl) ?: statusMessage()
    is ApolloNetworkException -> connectionMessage()
    // What is left are answers Apollo could not parse, for example a login page with status 200.
    is ApolloException -> appResources.getString(R.string.answer_unreadable)
    else -> null
}

/**
 * The [DomainState.Error] for a failed query: the [plainMessage] with the raw
 * text ([failureMessage], the diagnosis for reports like #217) kept in
 * [DomainState.Error.detail]. A failure without a plain sentence shows the raw text.
 */
fun Throwable.toQueryError(fallback: String, requestUrl: String? = null): DomainState.Error {
    val text = failureMessage(fallback)
    val plain = plainMessage(requestUrl) ?: return DomainState.Error(text)
    return DomainState.Error(
        plain, detail = text, reason = classifyErrorReason(this as? ApolloException, null),
        certificateRefused = isCertificateRefused(),
    )
}

/**
 * A mutation (or other one-shot action) the server did not accept. [message]
 * is the honest, cause-carrying text ([failureMessage] for transport errors,
 * the joined GraphQL error messages otherwise) and is what the user sees.
 */
class ActionFailedException(
    message: String,
    cause: Throwable? = null,
    /** The server's own wording when [message] replaces it with plain words (a refused permission); else null. */
    val detail: String? = null,
) : Exception(message, cause)

/**
 * The plain sentence for an action the server refused because of the key (#315, ADR-0047), or
 * null for any other failure. `FORBIDDEN` names the permission the control needs when
 * [operationName] is one of NOVA's mutations ([KeyAction.forOperation]); `UNAUTHENTICATED` says
 * the key was not accepted. This is the fallback path: while the key's access is unknown the
 * buttons are shown, and the server's refusal is explained here instead of "Forbidden resource".
 */
fun actionRefusalMessage(errors: List<Error>?, operationName: String?): String? {
    val list = errors.orEmpty()
    return when {
        list.any { it.code() == "UNAUTHENTICATED" } -> appResources.getString(R.string.action_key_rejected)
        list.any { it.code() == "FORBIDDEN" } -> {
            val needs = operationName?.let { KeyAction.forOperation(it) }?.permission
            if (needs == null) appResources.getString(R.string.action_forbidden)
            else appResources.getString(R.string.alert_need_permission, needs)
        }
        else -> null
    }
}

/**
 * Throws [ActionFailedException] for a failed action response, using the same
 * classification as the query paths ([classifyResponse]). Apollo Kotlin 5's
 * `execute()` never throws for transport or GraphQL errors, so a caller that
 * does not look at the response sees every failure as success (ADR-0037).
 */
fun checkActionResponse(
    exception: ApolloException?,
    hasErrors: Boolean,
    errorMessage: String?,
    errors: List<Error>? = null,
    operationName: String? = null,
    requestUrl: String? = null,
) {
    when (val c = classifyResponse(exception, hasErrors, errorMessage, dataIsNull = false, requestUrl = requestUrl)) {
        is RespClass.Cert -> throw ActionFailedException(
            appResources.getString(R.string.cert_untrusted).replaceFirstChar { it.lowercase() }, exception,
        )
        is RespClass.Failed -> {
            val refusal = if (exception == null) actionRefusalMessage(errors, operationName) else null
            throw ActionFailedException(
                refusal ?: when (exception) {
                    // Plain wording for the snackbar; the technical cause stays on the exception.
                    is ApolloHttpException -> when {
                        exception.statusCode in REDIRECT_STATUSES -> c.message.replaceFirstChar { it.lowercase() }
                        exception.statusCode in REFUSED_STATUSES ->
                            exception.plainMessage()!!.replaceFirstChar { it.lowercase() }
                        else -> appResources.getString(R.string.action_http, exception.statusCode)
                    }
                    is ApolloNetworkException ->
                        if (exception.isCertificateRefused()) exception.plainMessage()!!.replaceFirstChar { it.lowercase() }
                        else appResources.getString(R.string.action_unreachable)
                    else -> exception?.plainMessage()?.replaceFirstChar { it.lowercase() } ?: c.message
                },
                exception,
                detail = if (refusal != null) c.message else null,
            )
        }
        RespClass.Empty, RespClass.Ok -> Unit
    }
}

/** Returns this response, or throws [ActionFailedException] if it carries a transport or GraphQL error. */
fun <D : Operation.Data> ApolloResponse<D>.orThrow(requestUrl: String? = null): ApolloResponse<D> {
    checkActionResponse(exception, hasErrors(), errors?.joinToString { it.message }, errors, operation.name(), requestUrl)
    return this
}

/** What the tested key may do, in the words of the Add server sheet. [text] is null when it is not known. */
sealed interface TestControl {
    val text: String?

    data object Unknown : TestControl { override val text: String? = null }

    data object ViewOnly : TestControl { override val text: String get() = appResources.getString(R.string.access_readonly) }

    data object Full : TestControl { override val text: String get() = appResources.getString(R.string.access_full) }

    /** Some controls: [areas] are the ones the key may use, e.g. "Docker", "VMs". */
    data class Some(val areas: List<Int>) : TestControl {
        override val text: String get() = appResources.getString(R.string.access_partial, areas.joinToString(", ") { appResources.getString(it) })
    }

    companion object {
        /**
         * The summary of [caps]. Unknown as soon as one control's access is unknown: a half-known
         * key is not described, because a wrong "view only" would be worse than saying nothing.
         */
        fun of(caps: ServerCapabilities): TestControl {
            val all = KeyAction.entries.associateWith { caps.access(it) }
            return when {
                all.values.any { it == Access.Unknown } -> Unknown
                all.values.all { it == Access.Denied } -> ViewOnly
                all.values.all { it == Access.Allowed } -> Full
                else -> {
                    fun ok(a: KeyAction) = all[a] == Access.Allowed
                    Some(
                        listOfNotNull(
                            R.string.array.takeIf { ok(KeyAction.ControlArray) },
                            R.string.docker.takeIf { ok(KeyAction.ControlDocker) },
                            R.string.vms.takeIf { ok(KeyAction.ControlVms) },
                            when {
                                ok(KeyAction.UpdateNotifications) && ok(KeyAction.DeleteNotifications) -> R.string.notifications
                                ok(KeyAction.UpdateNotifications) -> R.string.access_archive
                                ok(KeyAction.DeleteNotifications) -> R.string.access_delete
                                else -> null
                            },
                        ),
                    )
                }
            }
        }
    }
}

/** Structured result of a connection test (consumed by the Add/Edit sheet). */
sealed interface TestOutcome {
    /**
     * The server answered and accepted the key (or could not say it did not). Carries what the
     * capability probe learned, so the Add server sheet can say what the key can do (#315).
     */
    data class Ok(
        val unraidVersion: String? = null,
        val apiVersionText: String? = null,
        val apiTooOld: Boolean = false,
        val control: TestControl = TestControl.Unknown,
    ) : TestOutcome {
        /** "Connected · Unraid 7.4.0 · API 4.37.11"; the parts that are not known are left out. */
        val title: String
            get() = listOfNotNull(
                appResources.getString(R.string.connected),
                unraidVersion?.takeIf { it.isNotBlank() }?.let { "Unraid $it" },
                apiVersionText?.takeIf { it.isNotBlank() }?.let { "API ${ApiVersion.parse(it) ?: it}" },
            ).joinToString(" · ")

        /** The second line: the API warning if the server is too old, else what the key can do, else a plain "ready". */
        val detail: String
            get() = when {
                apiTooOld ->
                    appResources.getString(R.string.connected_api_old)
                else -> control.text ?: appResources.getString(R.string.ready_to_save)
            }
    }
    /** [message] is worded each time it is read, so the form can show it again after a language change. */
    class Failed(
        /** The certificate check refused the server; the form can name a way out for a local address (#395). */
        val certificateRefused: Boolean = false,
        private val words: () -> String,
    ) : TestOutcome {
        constructor(message: String) : this(words = { message })

        val message: String get() = words()
        override fun equals(other: Any?) = other is Failed && other.message == message
        override fun hashCode() = message.hashCode()
        override fun toString() = "Failed(message=$message)"
    }
    data class CertUntrusted(val sha256: String) : TestOutcome
    data class CertChanged(val pinned: String, val presented: String) : TestOutcome
}

/**
 * The connection-test result for a capability probe (ADR-0047). A rejected key fails the test with
 * the server's own wording; a transport failure keeps its certificate handling (an untrusted or
 * changed certificate opens the trust dialog, anything else is the [plainMessage] the tabs show too); a server
 * that answered with an error NOVA does not classify shows that error's text.
 */
internal fun testOutcomeOf(probe: ProbeOutcome, requestUrl: String? = null): TestOutcome = when (probe.detection) {
    Detection.KeyRejected -> TestOutcome.Failed { appResources.getString(R.string.test_key_rejected) }
    Detection.Failed -> {
        val cause = probe.cause
        when (val issue = cause?.certIssue()) {
            is CertIssue.Untrusted -> TestOutcome.CertUntrusted(issue.sha256)
            is CertIssue.Changed -> TestOutcome.CertChanged(issue.pinned, issue.presented)
            // The same sentence the tabs show, a redirect's target included (ADR-0051, #393).
            null -> TestOutcome.Failed(certificateRefused = cause?.isCertificateRefused() == true) {
                cause?.plainMessage(requestUrl)
                    ?: cause?.failureMessage(appResources.getString(R.string.network_error))
                    ?: probe.failureText
                    ?: appResources.getString(R.string.no_response)
            }
        }
    }
    // Idle and Detecting are never returned by a probe; treat them as an answer without information.
    Detection.Done, Detection.Idle, Detection.Detecting -> {
        val caps = probe.toCapabilities(target = null)
        TestOutcome.Ok(
            unraidVersion = probe.unraidVersion,
            apiVersionText = probe.apiVersionText,
            apiTooOld = caps.apiTooOld,
            control = TestControl.of(caps),
        )
    }
}
