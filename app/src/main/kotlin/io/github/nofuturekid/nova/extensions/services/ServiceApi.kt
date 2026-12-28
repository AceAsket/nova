package io.github.nofuturekid.nova.extensions.services

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

internal enum class Service(val displayName: String) {
    QB("qBittorrent"), SAB("SABnzbd"), SONARR("Sonarr"), RADARR("Radarr"), JELLYFIN("Jellyfin"), PLEX("Plex");

    val isLibrary get() = this == JELLYFIN || this == PLEX
}

/** Stored as a single encrypted value. Never forward a stored token to an edited URL. */
@Serializable
internal class ServiceConnection(
    val address: String,
    val secret: String,
    val username: String = "",
    val clientId: String = UUID.randomUUID().toString(),
) {
    fun validFor(service: Service): Boolean {
        if (serviceUrl(address) == null || secret.isBlank() || secret.length > 4096) return false
        if (username.isNotBlank()) return service == Service.QB && username.length <= 256
        return secret.all { it in '!'..'~' && it != '"' && it != '\\' }
    }
}

internal fun serviceUrl(input: String): HttpUrl? {
    if (input.length > 2048 || !input.startsWith("https://", ignoreCase = true)) return null
    if (input.any { it.isWhitespace() || it.isISOControl() || it in "\\?#@" }) return null
    if (input.substring(8).startsWith('/')) return null
    val url = input.toHttpUrlOrNull() ?: return null
    if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    return if (url.encodedPath.endsWith('/')) url else url.newBuilder().addPathSegment("").build()
}

internal fun Service.webUrl(address: String): String? {
    val base = serviceUrl(address) ?: return null
    return if (isLibrary) base.newBuilder().addPathSegments("web/").build().toString() else base.toString()
}

internal data class ServiceItem(
    val title: String,
    val status: String? = null,
    val percent: Int? = null,
    val rate: Double? = null,
)

internal class ServiceDenied : IOException()
internal class ServiceReplyInvalid : IOException()
internal const val SERVICE_LIMIT = 8
private const val MAX_BYTES = 1_048_576L

internal fun ServiceConnection.loginRequest(): Request = Request.Builder()
    .url(requireNotNull(serviceUrl(address)).newBuilder().addPathSegments("api/v2/auth/login").build())
    .header("Referer", address)
    .post(FormBody.Builder().add("username", username).add("password", secret).build())
    .build()

/** Fixed read-only paths below the configured reverse-proxy prefix. No keys in the query string. */
internal fun ServiceConnection.readRequest(service: Service): Request {
    require(validFor(service))
    val request = Request.Builder().header("Accept", "application/json")
    val url = requireNotNull(serviceUrl(address)).newBuilder()
    when (service) {
        Service.QB -> {
            url.addPathSegments("api/v2/torrents/info")
                .addQueryParameter("filter", "downloading")
                .addQueryParameter("sort", "dlspeed")
                .addQueryParameter("reverse", "true")
                .addQueryParameter("limit", SERVICE_LIMIT.toString())
            request.header("Referer", address)
            if (username.isBlank()) request.header("Authorization", "Bearer $secret")
        }
        Service.SAB -> {
            url.addPathSegment("api")
            request.post(FormBody.Builder().add("mode", "queue").add("output", "json")
                .add("limit", SERVICE_LIMIT.toString()).add("apikey", secret).build())
        }
        Service.SONARR, Service.RADARR -> {
            url.addPathSegments("api/v3/queue").addQueryParameter("page", "1")
                .addQueryParameter("pageSize", SERVICE_LIMIT.toString())
            request.header("X-Api-Key", secret)
        }
        Service.JELLYFIN -> {
            url.addPathSegment("Items").addQueryParameter("Recursive", "true")
                .addQueryParameter("IncludeItemTypes", "Movie,Episode")
                .addQueryParameter("SortBy", "DateCreated").addQueryParameter("SortOrder", "Descending")
                .addQueryParameter("Limit", SERVICE_LIMIT.toString()).addQueryParameter("EnableImages", "false")
            request.header("Authorization", "MediaBrowser Client=\"NOVA\", Device=\"Android\", " +
                "DeviceId=\"$clientId\", Version=\"1\", Token=\"$secret\"")
        }
        Service.PLEX -> {
            url.addPathSegments("library/all").addQueryParameter("sort", "addedAt:desc")
                .addQueryParameter("X-Plex-Container-Start", "0").addQueryParameter("X-Plex-Container-Size", SERVICE_LIMIT.toString())
            request.header("X-Plex-Client-Identifier", clientId).header("X-Plex-Token", secret)
                .header("X-Plex-Product", "NOVA")
        }
    }
    return request.url(url.build()).build()
}

private fun JsonObject.text(name: String): String? =
    (get(name) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }?.take(256)

private fun JsonObject.number(name: String) =
    (get(name) as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() && it >= 0 }

private fun JsonObject.percent(total: String, remaining: String): Int? {
    val size = number(total)?.takeIf { it > 0 } ?: return null
    val left = number(remaining)?.takeIf { it <= size } ?: return null
    return ((1 - left / size) * 100).roundToInt()
}

internal fun serviceItems(service: Service, raw: String): List<ServiceItem> {
    val root = Json.parseToJsonElement(raw)
    val rows = when (service) {
        Service.QB -> root.jsonArray
        Service.SAB -> {
            if (root.jsonObject.text("status") == "false" && "error" in root.jsonObject) throw ServiceDenied()
            root.jsonObject["queue"]?.jsonObject?.get("slots")?.jsonArray
        }
        Service.SONARR, Service.RADARR -> root.jsonObject["records"]?.jsonArray
        Service.JELLYFIN -> root.jsonObject["Items"]?.jsonArray
        Service.PLEX -> root.jsonObject["MediaContainer"]?.jsonObject?.let { library ->
            library["Metadata"]?.jsonArray ?: if (library.number("size") == 0.0) JsonArray(emptyList()) else null
        }
    } ?: throw ServiceReplyInvalid()
    return rows.take(SERVICE_LIMIT).map { record ->
        val item = record.jsonObject
        fun title(key: String) = item.text(key) ?: throw ServiceReplyInvalid()
        when (service) {
            Service.QB -> ServiceItem(title("name"), item.text("state"),
                item.number("progress")?.takeIf { it <= 1 }?.let { (it * 100).roundToInt() }, item.number("dlspeed"))
            Service.SAB -> ServiceItem(title("filename"), item.text("status"), item.percent("mb", "mbleft"))
            Service.SONARR, Service.RADARR ->
                ServiceItem(title("title"), item.text("status"), item.percent("size", "sizeleft"))
            Service.JELLYFIN -> ServiceItem(title("Name"), item.text("SeriesName") ?: item.text("ProductionYear"))
            Service.PLEX -> ServiceItem(title("title"), item.text("grandparentTitle") ?: item.text("year"))
        }
    }
}

/** Completely separate client from Unraid. Default platform trust, no redirects, retries or cookie jar. */
internal object ServiceApi {
    val http by lazy {
        OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(12, TimeUnit.SECONDS).build()
    }

    suspend fun fetch(
        service: Service,
        connection: ServiceConnection,
        calls: Call.Factory = http,
        beforeRequest: suspend () -> Unit = {},
    ): List<ServiceItem> = withContext(Dispatchers.IO) {
        val read = connection.readRequest(service)
        val authenticated = if (connection.username.isNotBlank()) {
            beforeRequest()
            val session = calls.request(connection.loginRequest()) { response ->
                // 5.2+ returns 204. Older versions can report failure with HTTP 200 and a proxy cookie.
                when (response.code) {
                    204 -> if (response.body.source().request(1)) throw ServiceReplyInvalid()
                    200 -> when (response.boundedBody(64).trim()) {
                        "Ok." -> Unit
                        "Fails." -> throw ServiceDenied()
                        else -> throw ServiceReplyInvalid()
                    }
                    else -> throw ServiceReplyInvalid()
                }
                val url = response.request.url
                Cookie.parseAll(url, response.headers).filter { it.matches(read.url) && it.expiresAt > System.currentTimeMillis() }
                    .joinToString("; ") { "${it.name}=${it.value}" }.ifBlank { throw ServiceDenied() }
            }
            read.newBuilder().header("Cookie", session).build()
        } else read
        beforeRequest()
        val raw = calls.request(authenticated) { it.boundedBody(MAX_BYTES) }
        try {
            serviceItems(service, raw)
        } catch (_: IllegalArgumentException) {
            throw ServiceReplyInvalid()
        }
    }

    private fun Response.boundedBody(limit: Long): String {
        if (body.source().request(limit + 1)) throw ServiceReplyInvalid()
        return body.string()
    }

    private suspend fun <T> Call.Factory.request(request: Request, read: (Response) -> T): T = suspendCancellableCoroutine { result ->
        val call = newCall(request)
        result.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = result.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                val value = try {
                    response.use {
                        if (it.code == 401 || it.code == 403) throw ServiceDenied()
                        if (!it.isSuccessful) throw IOException()
                        read(it)
                    }
                } catch (e: Exception) {
                    result.resumeWithException(e)
                    return
                }
                result.resume(value)
            }
        })
    }
}
