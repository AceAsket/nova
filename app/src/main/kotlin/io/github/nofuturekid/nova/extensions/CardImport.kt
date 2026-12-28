package io.github.nofuturekid.nova.extensions

import android.content.ContentResolver
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal const val MAX_RESPONSE_BYTES = 128 * 1024

internal fun InputStream.readBounded(limit: Int): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    while (true) {
        val n = read(buffer)
        if (n == -1) break
        require(n > 0 && n <= limit - output.size())
        output.write(buffer, 0, n)
    }
    return output.toByteArray().decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
}

internal suspend fun readCards(resolver: ContentResolver, uri: Uri): List<CardManifest> = withContext(Dispatchers.IO) {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    val text = requireNotNull(resolver.openInputStream(uri)).use { it.readBounded(MAX_MANIFEST_BYTES) }
    parseCards(text)
}

internal fun safeJsonUrl(raw: String): HttpUrl {
    require(raw.length in 1..2048 && raw.startsWith("https://", ignoreCase = true))
    require(raw.none { it.isWhitespace() || it.isISOControl() || it == '\\' || it == '@' })
    val url = requireNotNull(raw.toHttpUrlOrNull())
    require(url.isHttps && url.username.isEmpty() && url.password.isEmpty())
    require(url.query == null && url.fragment == null)
    return url
}

// Deliberately separate from every authenticated client, including NOVA's certificate pins.
internal val publicJsonClient by lazy {
    OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .connectTimeout(6, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS).build()
}

internal suspend fun fetchJson(raw: String, limit: Int, client: OkHttpClient = publicJsonClient): String {
    val request = Request.Builder().url(safeJsonUrl(raw.trim())).header("Accept", "application/json").build()
    return suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                val text = try {
                    response.use {
                        require(it.isSuccessful && it.body.contentLength() <= limit)
                        it.body.byteStream().readBounded(limit)
                    }
                } catch (e: Exception) {
                    continuation.resumeWithException(e)
                    return
                }
                continuation.resume(text)
            }
        })
    }
}
