package io.github.nofuturekid.nova.extensions.services

import io.github.nofuturekid.nova.R
import io.github.nofuturekid.nova.data.local.ApiKeyResult
import io.github.nofuturekid.nova.data.local.ServerSnapshot
import io.github.nofuturekid.nova.data.model.ConnectionMode
import io.github.nofuturekid.nova.data.model.Server
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.FormBody
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ServiceApiTest {
    private val address = "https://media.example:8443/home/"
    private val config = ServiceConnection(address, "sample-key")

    @Test
    fun acceptsHttpsBaseWithPrefixAndRejectsCredentialsOrAmbiguousAddresses() {
        assertEquals(address, serviceUrl(address.dropLast(1)).toString())
        assertEquals(address + "web/", Service.PLEX.webUrl(address))
        assertEquals(address, Service.SAB.webUrl(address))
        listOf(
            "http://host", "file:///tmp", "https:///host", "https://", "https://host@other",
            "https://name:password@host", "https://host/?apikey=sample", "https://host/path#x",
            "https://one\\other", "https://host\npath",
        ).forEach { url ->
            assertNull(url, serviceUrl(url))
            assertNull(url, Service.JELLYFIN.webUrl(url))
        }
        assertFalse(ServiceConnection(address, "bad\r\nHost: test").validFor(Service.PLEX))
        assertFalse(ServiceConnection(address, "test\"").validFor(Service.JELLYFIN))
        assertFalse(ServiceConnection(address, "password", "username").validFor(Service.SAB))
        assertTrue(ServiceConnection(address, "пароль 123 &", "username").validFor(Service.QB))
    }

    @Test
    fun storageIsScopedAndSerializesTheWholeConnectionWithStableClientId() {
        val slots = listOf("server-one", "server-two").flatMap { id -> Service.entries.map { it.slot(id) } }
        assertEquals(2 * Service.entries.size, slots.toSet().size)
        assertFalse("server-one" in slots)
        val restored = Json.decodeFromString<ServiceConnection>(Json.encodeToString(config))
        assertEquals(config.address, restored.address)
        assertEquals(config.secret, restored.secret)
        assertEquals(config.clientId, restored.clientId)
        assertFalse(restored.toString().contains(config.secret))
    }

    @Test
    fun credentialsAreOnlyInTheRequiredHeaderOrFormAndNeverInWebOrApiUrls() {
        Service.entries.forEach { service ->
            val request = config.readRequest(service)
            assertFalse(request.url.toString().contains(config.secret))
            assertFalse(requireNotNull(service.webUrl(config.address)).contains(config.secret))
            assertTrue(request.url.toString().startsWith(address))
            assertEquals("application/json", request.header("Accept"))
            assertNull(request.header("Cookie"))
            when (service) {
                Service.QB -> {
                    assertEquals("Bearer sample-key", request.header("Authorization"))
                    assertEquals("downloading", request.url.queryParameter("filter"))
                    assertEquals("/home/api/v2/torrents/info", request.url.encodedPath)
                }
                Service.SAB -> {
                    assertEquals("/home/api", request.url.encodedPath)
                    assertEquals("POST", request.method)
                    val form = request.body as FormBody
                    val values = (0 until form.size).associate { form.name(it) to form.value(it) }
                    assertEquals("queue", values["mode"])
                    assertEquals(config.secret, values["apikey"])
                    assertFalse(request.headers.toString().contains(config.secret))
                }
                Service.SONARR, Service.RADARR -> {
                    assertEquals("/home/api/v3/queue", request.url.encodedPath)
                    assertEquals(config.secret, request.header("X-Api-Key"))
                }
                Service.JELLYFIN -> {
                    assertEquals("/home/Items", request.url.encodedPath)
                    assertTrue(request.header("Authorization")!!.contains("Token=\"sample-key\""))
                    assertEquals("DateCreated", request.url.queryParameter("SortBy"))
                }
                Service.PLEX -> {
                    assertEquals("/home/library/all", request.url.encodedPath)
                    assertEquals(config.secret, request.header("X-Plex-Token"))
                    assertEquals("addedAt:desc", request.url.queryParameter("sort"))
                    assertEquals(config.clientId, request.header("X-Plex-Client-Identifier"))
                }
            }
        }
    }

    // Application interceptor always returns a synthetic response, never opens a socket.
    private fun responses(
        code: Int = 200,
        loginCode: Int = code,
        includeSession: Boolean = true,
        reply: (Request) -> String,
    ) =
        ServiceApi.http.newBuilder().addInterceptor { chain ->
            val request = chain.request()
            val status = if (request.url.encodedPath.endsWith("/auth/login")) loginCode else code
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(status).message("mock")
                .addHeader("Location", "https://another.example/")
                .apply { if (includeSession) addHeader("Set-Cookie", "QBT_SID_8080=session; Path=/home/; Secure") }
                .addHeader("Set-Cookie", "private=other; Path=/home/api/v2/auth; Secure")
                .addHeader("Set-Cookie", "expired=old; Max-Age=0; Path=/; Secure")
                .body(reply(request).toResponseBody()).build()
        }.build()

    @Test
    fun qbtLoginReusesOnlyMatchingCookieForThatOneRead() = runBlocking {
        val seen = mutableListOf<Request>()
        val http = responses { request ->
            seen.add(request)
            if (request.method == "POST") "Ok." else "[]"
        }
        ServiceApi.fetch(Service.QB, ServiceConnection(address, "pass &", "user"), http)
        ServiceApi.fetch(Service.QB, config, http)
        assertEquals(3, seen.size)
        assertEquals("/home/api/v2/auth/login", seen[0].url.encodedPath)
        assertEquals("pass &", (seen[0].body as FormBody).value(1))
        assertEquals(address, seen[0].header("Referer"))
        assertEquals("QBT_SID_8080=session", seen[1].header("Cookie"))
        assertNull(seen[1].header("Authorization"))
        assertNull(seen[2].header("Cookie"))
    }

    @Test
    fun qbtNoContentLoginRequiresAnEmptyBodyAndAMatchingCookie() {
        val password = ServiceConnection(address, "pass", "user")
        val seen = mutableListOf<Request>()
        fun login(body: String, includeSession: Boolean = true) = runBlocking {
            ServiceApi.fetch(Service.QB, password, responses(loginCode = 204, includeSession = includeSession) { request ->
                seen.add(request)
                if (request.method == "POST") body else "[]"
            })
        }
        assertTrue(login("").isEmpty())
        assertEquals("QBT_SID_8080=session", seen[1].header("Cookie"))
        assertThrows(ServiceDenied::class.java) { login("", includeSession = false) }
        assertThrows(ServiceReplyInvalid::class.java) { login("Ok.") }
        assertEquals(listOf("POST", "GET", "POST", "POST"), seen.map { it.method })
    }

    @Test
    fun refusesFailedOrUnexpectedLoginBodyEvenWhenHttp200SetsACookie() {
        val password = ServiceConnection(address, "pass", "user")
        val seen = mutableListOf<String>()
        fun login(body: String) = runBlocking {
            ServiceApi.fetch(Service.QB, password, responses { request ->
                seen.add(request.method)
                if (request.method == "POST") body else "[]"
            })
        }
        assertThrows(ServiceDenied::class.java) { login("Fails.\r\n") }
        assertThrows(ServiceReplyInvalid::class.java) { login("") }
        assertThrows(ServiceReplyInvalid::class.java) { login("<html>sign in</html>") }
        assertThrows(ServiceReplyInvalid::class.java) { login("Ok." + " ".repeat(128)) }
        assertEquals(listOf("POST", "POST", "POST", "POST"), seen)
    }

    private val profiles = listOf(
        Server("A", "A", "a", "", ""),
        Server("B", "B", "b", "", ""),
        Server("demo", "Demo", "", "", "", isDemo = true),
    )
    @Volatile private var selected = "A"
    private val stored = mutableMapOf(Service.QB.slot("A") to Json.encodeToString(config))
    private val methods = mutableListOf<String>()

    private fun connections(afterRead: () -> Unit = {}, afterRequest: () -> Unit = {}) = ServiceConnections(
        snapshot = { ServerSnapshot(profiles, selected, ConnectionMode.Local, emptyMap()) },
        readKey = { slot ->
            afterRead()
            stored[slot]?.let { ApiKeyResult.Present(it) } ?: ApiKeyResult.Absent
        },
        saveKey = { slot, value -> stored[slot] = value },
        removeKey = { slot -> stored.remove(slot) },
        calls = {
            responses { request ->
                methods.add(request.method)
                afterRequest()
                if (request.method == "POST") "Ok." else "[]"
            }
        },
    )

    @Test
    fun onlyTheActiveNonDemoProfileCanReadConnectOrDisconnect() = runBlocking {
        var reads = 0
        val connections = connections(afterRead = { reads++ })
        val original = stored.toMap()
        listOf("B" to "A", "demo" to "demo").forEach { (active, caller) ->
            selected = active
            assertEquals(ServiceState.New, connections.load(caller, Service.QB))
            assertTrue(connections.connect(caller, Service.QB, config) is ServiceState.Failed)
            assertTrue(connections.disconnect(caller, Service.QB) is ServiceState.Failed)
        }
        assertEquals(0, reads)
        assertTrue(methods.isEmpty())
        assertEquals(original, stored)
        selected = "removed"
        // ServerRepository falls back to the first saved profile when the selection is stale.
        assertTrue(connections.load("A", Service.QB) is ServiceState.Ready)
        assertEquals(listOf("GET"), methods)
    }

    @Test
    fun switchingAfterDecryptionBlocksTheRequest() = runBlocking {
        val connections = connections(afterRead = { selected = "B" })
        assertFalse(connections.load("A", Service.QB) is ServiceState.Ready)
        assertTrue(methods.isEmpty())
    }

    @Test
    fun switchingDuringLoginBlocksTheQueueAndChangingDuringProbeBlocksSaving() = runBlocking {
        val connections = connections(afterRequest = { selected = "B" })
        val original = stored.toMap()
        val password = ServiceConnection(address, "pass", "user")
        assertTrue(connections.connect("A", Service.QB, password) is ServiceState.Failed)
        assertEquals(listOf("POST"), methods)
        selected = "A"
        val replacement = ServiceConnection(address, "new-key")
        assertTrue(connections.connect("A", Service.QB, replacement) is ServiceState.Failed)
        assertEquals(listOf("POST", "GET"), methods)
        assertEquals(original, stored)
    }

    @Test
    fun rejectsRedirectsUnauthorizedRepliesAndOversizedData() {
        assertFalse(ServiceApi.http.followRedirects)
        assertFalse(ServiceApi.http.followSslRedirects)
        assertFalse(ServiceApi.http.retryOnConnectionFailure)
        assertThrows(IOException::class.java) {
            runBlocking { ServiceApi.fetch(Service.QB, config, responses(302) { "[]" }) }
        }
        assertThrows(ServiceDenied::class.java) {
            runBlocking { ServiceApi.fetch(Service.QB, config, responses(401) { "[]" }) }
        }
        assertThrows(ServiceReplyInvalid::class.java) {
            runBlocking { ServiceApi.fetch(Service.QB, config, responses { " ".repeat(1_048_576) + "[]" }) }
        }
    }

    @Test
    fun decodesQueueProgressAndHandlesMissingMetrics() {
        val qb = """[{"name":"ISO","state":"downloading","progress":0.381,"dlspeed":1200}]"""
        assertEquals(ServiceItem("ISO", "downloading", 38, 1200.0), serviceItems(Service.QB, qb).single())
        val sab = """{"queue":{"slots":[{"filename":"Maps","mb":"200","mbleft":"120","status":"Paused"}]}}"""
        assertEquals(ServiceItem("Maps", "Paused", 40), serviceItems(Service.SAB, sab).single())
        val arr = """{"records":[{"title":"Episode","size":8,"sizeleft":2},{"title":"Movie","size":0}]}"""
        listOf(Service.SONARR, Service.RADARR).forEach {
            assertEquals(listOf(75, null), serviceItems(it, arr).map { row -> row.percent })
        }
        assertNull(serviceItems(Service.QB, """[{"name":"File","progress":2}]""").single().percent)
    }

    @Test
    fun readsLibraryEntriesAndCapsLargeReplies() {
        val jelly = """{"Items":[{"Name":"Pilot","SeriesName":"Trails"}]}"""
        assertEquals(ServiceItem("Pilot", "Trails"), serviceItems(Service.JELLYFIN, jelly).single())
        val plex = """{"MediaContainer":{"Metadata":[{"title":"Archive","year":2024}]}}"""
        assertEquals(ServiceItem("Archive", "2024"), serviceItems(Service.PLEX, plex).single())
        assertTrue(serviceItems(Service.PLEX, """{"MediaContainer":{"size":0}}""").isEmpty())
        val many = List(40) { """{"name":"ISO"}""" }.joinToString(",", "[", "]")
        assertEquals(SERVICE_LIMIT, serviceItems(Service.QB, many).size)
    }

    @Test
    fun rejectsFalseSuccessAndMalformedRows() {
        assertThrows(ServiceDenied::class.java) {
            serviceItems(Service.SAB, """{"status":false,"error":"denied"}""")
        }
        assertThrows(ServiceReplyInvalid::class.java) { serviceItems(Service.PLEX, "{}") }
        assertThrows(ServiceReplyInvalid::class.java) { serviceItems(Service.QB, "[{}]") }
    }

    @Test
    fun localizesQueueCodesAndPreservesLibraryNamesAndUnknownStatuses() {
        assertEquals(R.string.ext_services_queued, Service.QB.statusLabel("queuedDL"))
        assertEquals(R.string.ext_services_paused, Service.SAB.statusLabel("Paused"))
        assertNull(Service.JELLYFIN.statusLabel("Paused"))
        assertNull(Service.RADARR.statusLabel("new-status"))
    }

    @Test
    fun demoUsesOnlyLocalEntriesAndProvidesNoExternalLinks() {
        Service.entries.forEach { service ->
            val state = demoState(service)
            assertTrue(state.items.isNotEmpty())
            assertNull(state.address)
        }
    }
}
