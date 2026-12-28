package io.github.nofuturekid.nova.data.connection

import io.github.nofuturekid.nova.data.api.ApolloClientFactory
import io.github.nofuturekid.nova.data.repository.isCertificateRefused
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import javax.inject.Inject
import kotlin.coroutines.resume

internal enum class ProbeAnswer {
    /** The server answered, and its certificate proved that it is the one the user entered. */
    Answers,

    /** Something answered with a certificate that is not trusted for this address, or not confirmed yet. */
    NotTrusted,

    /** No usable answer in time. */
    Silent,
}

/**
 * Asks a local address whether the user's server is there, WITHOUT the API key (ADR-0053). The
 * request has nothing in it that belongs to the user, and it is sent only after the same certificate
 * check that every request with the key has to pass.
 */
class LocalProbe @Inject constructor(private val clients: ApolloClientFactory) {
    internal suspend fun ask(target: LocalTarget): ProbeAnswer {
        val request = try {
            Request.Builder().url(target.url.trimEnd('/') + "/graphql").build()
        } catch (_: IllegalArgumentException) {
            return ProbeAnswer.Silent // not a usable address
        }
        val call = clients.probeHttpClient(target.trust).newCall(request)
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                // Any status is an answer. Only a redirect is not: no request with the key would follow it (ADR-0051).
                override fun onResponse(call: Call, response: Response) =
                    response.use { cont.resume(if (it.isRedirect) ProbeAnswer.Silent else ProbeAnswer.Answers) }

                override fun onFailure(call: Call, e: IOException) =
                    cont.resume(if (e.isCertificateRefused()) ProbeAnswer.NotTrusted else ProbeAnswer.Silent)
            })
        }
    }
}
