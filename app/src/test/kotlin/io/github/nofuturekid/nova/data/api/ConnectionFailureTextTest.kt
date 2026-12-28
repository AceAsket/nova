package io.github.nofuturekid.nova.data.api

import io.github.nofuturekid.nova.data.repository.DomainState
import io.github.nofuturekid.nova.data.repository.ErrorReason
import io.github.nofuturekid.nova.data.repository.toQueryError
import io.github.nofuturekid.nova.graphql.GetVmsQuery
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * WHY (#393): in the Russian app a dropped connection and a plain HTTP 401 showed OkHttp's English
 * text. Which exception a broken connection turns into is up to OkHttp and Apollo, so this asks the
 * real client against a real socket instead of guessing exception types.
 */
@RunWith(androidx.test.ext.junit.runners.AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "ru-rRU")
class ConnectionFailureTextTest {
    private val sockets = mutableListOf<ServerSocket>()

    @After fun close() = sockets.forEach { it.close() }

    /** A server that reads the request, sends [answer] as it is and closes the connection. */
    private fun server(answer: String): Int {
        val socket = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1")).also { sockets += it }
        thread(isDaemon = true) {
            runCatching {
                while (true) socket.accept().use {
                    it.getInputStream().read(ByteArray(8_192))
                    it.getOutputStream().write(answer.toByteArray())
                }
            }
        }
        return socket.localPort
    }

    private fun failure(url: String): DomainState.Error = runBlocking {
        val response = ApolloClientFactory().build(url, "key").query(GetVmsQuery()).execute()
        response.exception!!.toQueryError("fallback")
    }

    private fun assertReadable(name: String, error: DomainState.Error, reason: ErrorReason = ErrorReason.Unreachable) {
        assertEquals(name, reason, error.reason)
        assertTrue("$name is not Russian: ${error.message}", error.message.first() in 'А'..'Я')
        assertFalse("$name shows technical text: ${error.message}", Regex("[Ee]xception|stream|JSON|[Ff]ailed").containsMatchIn(error.message))
        assertFalse("$name lost its technical text", error.detail.isNullOrBlank())
    }

    private fun http(status: String, body: String, length: Int = body.length) =
        "HTTP/1.1 $status\r\nContent-Type: text/html\r\nContent-Length: $length\r\nConnection: close\r\n\r\n$body"

    @Test fun aDroppedConnectionIsReadable() {
        assertReadable("no answer", failure("http://127.0.0.1:${server("")}"))
        assertReadable("cut off in the body", failure("http://127.0.0.1:${server(http("200 OK", "{\"data\":", length = 500))}"))
    }

    @Test fun aRefusedConnectionAndAFailedTlsHandshakeAreReadable() {
        val closed = ServerSocket(0).use { it.localPort }
        assertReadable("refused", failure("http://127.0.0.1:$closed"))
        assertReadable("https to an http port", failure("https://127.0.0.1:${server(http("400 Bad Request", "no"))}"))
    }

    // WHY: a login page of a proxy comes with status 200, so it is no HTTP error, and Apollo reports it
    // with another exception type than a broken connection.
    @Test fun aPageInsteadOfDataIsReadable() {
        assertReadable("web page", failure("http://127.0.0.1:${server(http("200 OK", "<html>Login</html>"))}"), ErrorReason.Unreadable)
    }

    @Test fun anHttpErrorNamesItsStatus() {
        val error = failure("http://127.0.0.1:${server(http("401 Unauthorized", "<html>Login</html>"))}")
        assertReadable("401", error, ErrorReason.HttpError)
        assertTrue(error.message, "HTTP 401" in error.message && "прокси" in error.message)
    }
}
