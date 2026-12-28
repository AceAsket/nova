package io.github.nofuturekid.nova.extensions

import com.sun.net.httpserver.Headers
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.GZIPOutputStream

class JsonFetchTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val requests = CopyOnWriteArrayList<Headers>()

    // Keep URL validation, redirect policy and transparent gzip decoding. Only the test peer uses HTTP.
    private val client = publicJsonClient.newBuilder().addInterceptor { chain ->
        val request = chain.request()
        val loopback = request.url.newBuilder().scheme("http").build()
        chain.proceed(request.newBuilder().url(loopback).build())
    }.build()

    @After fun stop() = server.stop(0)

    private fun serve(body: ByteArray, redirect: Boolean = false, compressed: Boolean = false) {
        server.createContext("/") { exchange ->
            requests += exchange.requestHeaders
            val move = redirect && exchange.requestURI.path == "/data"
            if (move) exchange.responseHeaders.add("Location", "/elsewhere")
            if (compressed) exchange.responseHeaders.add("Content-Encoding", "gzip")
            exchange.sendResponseHeaders(if (move) 302 else 200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
    }

    private fun read(limit: Int) = runBlocking {
        fetchJson("https://127.0.0.1:${server.address.port}/data", limit, client)
    }

    @Test fun exactByteLimitIsAllowedAndServerReceivesNoCredentials() {
        val value = """{"room":21}"""
        val bytes = value.toByteArray()
        serve(bytes)
        assertEquals(value, read(bytes.size))
        val headers = requests.single()
        assertEquals("application/json", headers.getFirst("Accept"))
        for (header in listOf("x-api-key", "Authorization", "Cookie")) assertNull(headers.getFirst(header))
        assertThrows(IllegalArgumentException::class.java) { read(bytes.size - 1) }
    }

    @Test fun redirectIsRejectedWithoutRequestingTheDestination() {
        serve("{}".toByteArray(), redirect = true)
        assertThrows(IllegalArgumentException::class.java) { read(MAX_MANIFEST_BYTES) }
        assertEquals(1, requests.size)
    }

    @Test fun limitAppliesAfterDecompressionEvenWithASmallContentLength() {
        val encoded = ByteArrayOutputStream()
        GZIPOutputStream(encoded).use { it.write(" ".repeat(MAX_RESPONSE_BYTES + 1).toByteArray()) }
        serve(encoded.toByteArray(), compressed = true)
        assertThrows(IllegalArgumentException::class.java) { read(MAX_RESPONSE_BYTES) }
        assertEquals(1, requests.size)
    }
}
