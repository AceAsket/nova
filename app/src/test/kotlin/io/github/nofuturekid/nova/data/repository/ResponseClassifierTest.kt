package io.github.nofuturekid.nova.data.repository

import com.apollographql.apollo.api.http.HttpHeader
import com.apollographql.apollo.exception.ApolloHttpException
import com.apollographql.apollo.exception.ApolloNetworkException
import io.github.nofuturekid.nova.data.api.CertIssue
import io.github.nofuturekid.nova.data.api.CertificateChangedException
import io.github.nofuturekid.nova.data.api.CertificateUntrustedException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@org.junit.runner.RunWith(androidx.test.ext.junit.runners.AndroidJUnit4::class)
@org.robolectric.annotation.Config(sdk = [35], qualifiers = "en-rUS")
class ResponseClassifierTest {

    // WHY: Apollo Kotlin 5 returns TLS failures in response.exception (it no
    // longer throws). A self-signed cert must be recognised as a Cert case —
    // even when our typed exception is nested under the platform exception —
    // so the prompt can be surfaced. This is the exact bug that shipped in beta1.
    @Test fun exception_withUntrustedCertInCauseChain_isCert() {
        val ex = ApolloNetworkException(
            message = "TLS failed",
            platformCause = IOException("handshake", CertificateUntrustedException("AA:BB")),
        )
        assertEquals(
            RespClass.Cert(CertIssue.Untrusted("AA:BB")),
            classifyResponse(ex, hasErrors = false, errorMessage = null, dataIsNull = true),
        )
    }

    @Test fun exception_withChangedCert_isCert() {
        val ex = ApolloNetworkException("TLS", platformCause = CertificateChangedException("OLD", "NEW"))
        assertEquals(
            RespClass.Cert(CertIssue.Changed("OLD", "NEW")),
            classifyResponse(ex, hasErrors = false, errorMessage = null, dataIsNull = true),
        )
    }

    // WHY: a non-cert network error must surface as a real failure message,
    // not be masked as "Empty GraphQL response" (the beta1 misclassification).
    @Test fun exception_nonCert_isFailedWithMessage() {
        val ex = ApolloNetworkException("Unable to resolve host")
        assertEquals(
            RespClass.Failed("Unable to resolve host"),
            classifyResponse(ex, hasErrors = false, errorMessage = null, dataIsNull = true),
        )
    }

    // WHY: Apollo wraps every parsing failure as "Error while reading JSON
    // response" and keeps the reason only in the cause. #217 could not be
    // diagnosed because the app showed just that wrapper text.
    @Test fun exception_withCause_showsRootCause() {
        val ex = ApolloNetworkException(
            message = "Error while reading JSON response",
            platformCause = IllegalStateException("wrapped", java.io.EOFException("End of input at path $.data")),
        )
        assertEquals(
            RespClass.Failed("Error while reading JSON response (EOFException: End of input at path $.data)"),
            classifyResponse(ex, hasErrors = false, errorMessage = null, dataIsNull = true),
        )
    }

    // WHY: a cause without a message still names its type, so the report says
    // what failed even then.
    @Test fun failureMessage_causeWithoutMessage_namesType() {
        val ex = ApolloNetworkException("Error while reading JSON response", platformCause = NullPointerException())
        assertEquals(
            "Error while reading JSON response (NullPointerException)",
            ex.failureMessage("Network error"),
        )
    }

    // WHY: a long cause (e.g. a whole HTML page) must not flood the error card.
    @Test fun failureMessage_longCause_isCapped() {
        val ex = ApolloNetworkException("Error while reading JSON response", platformCause = IllegalStateException("x".repeat(500)))
        assertEquals(
            "Error while reading JSON response (IllegalStateException: ${"x".repeat(200)})",
            ex.failureMessage("Network error"),
        )
    }

    // WHY: GraphQL-body errors (e.g. bad query) are a failure, distinct from transport.
    @Test fun graphqlErrors_isFailed() {
        assertEquals(
            RespClass.Failed("bad field"),
            classifyResponse(exception = null, hasErrors = true, errorMessage = "bad field", dataIsNull = false),
        )
    }

    // WHY: no exception, no errors, but null data → genuinely empty response.
    @Test fun noExceptionNullData_isEmpty() {
        assertEquals(RespClass.Empty, classifyResponse(null, hasErrors = false, errorMessage = null, dataIsNull = true))
    }

    @Test fun data_isOk() {
        assertEquals(RespClass.Ok, classifyResponse(null, hasErrors = false, errorMessage = null, dataIsNull = false))
    }

    // Same simple name as android.system.GaiException, which is not on the JVM test classpath.
    private class GaiException(message: String) : RuntimeException(message)

    // WHY (#266): with no DNS answer the tab showed the raw exception text
    // ("Failed to execute GraphQL http network request (GaiException: ...)").
    // The user must read a plain sentence; the raw text stays in `detail` for
    // diagnosis. If the mapping regresses, `message` is the technical text again.
    @Test fun unreachableServer_getsPlainSentenceAndKeepsRawDetail() {
        val ex = ApolloNetworkException(
            message = "Failed to execute GraphQL http network request",
            platformCause = GaiException("android_getaddrinfo failed: EAI_NODATA (No address associated with hostname)"),
        )
        val err = ex.toQueryError("Network error")
        assertEquals(UNREACHABLE_MESSAGE, err.message)
        assertEquals(
            "Failed to execute GraphQL http network request " +
                "(GaiException: android_getaddrinfo failed: EAI_NODATA (No address associated with hostname))",
            err.detail,
        )
    }

    @Test fun refusedConnectionAndTimeout_areUnreachableToo() {
        assertEquals(
            UNREACHABLE_MESSAGE,
            ApolloNetworkException("x", platformCause = java.net.ConnectException("refused")).toQueryError("n").message,
        )
        assertEquals(
            UNREACHABLE_MESSAGE,
            ApolloNetworkException("x", platformCause = java.net.SocketTimeoutException("timeout")).toQueryError("n").message,
        )
    }

    // WHY (#266, #393): a TLS failure is not "check that the server is online"; it has its own
    // sentence, and the technical text, which is the diagnosis, stays behind "Show details".
    @Test fun tlsFailure_hasItsOwnSentenceAndKeepsRawDetail() {
        val ex = ApolloNetworkException(
            message = "TLS handshake failed",
            platformCause = javax.net.ssl.SSLHandshakeException("Connection closed by peer"),
        )
        val err = ex.toQueryError("Network error")
        assertEquals("A secure connection could not be set up. Check the address and the SSL (HTTPS) setting of this server.", err.message)
        assertEquals("TLS handshake failed (SSLHandshakeException: Connection closed by peer)", err.detail)
    }

    // WHY (#393): an HTTP status proves that something answered. The user must learn which status, and
    // for a refusal that a proxy can be behind it, because the key may be fine.
    @Test fun httpStatusError_namesTheStatusAndWhoRefused() {
        fun error(status: Int) = redirect(status, null).toQueryError("Network error")
        for (status in listOf(401, 403)) {
            assertEquals(
                "The server or a proxy in front of it refused access (HTTP $status). Check the API key and the proxy settings.",
                error(status).message,
            )
        }
        for (status in listOf(502, 503, 504)) {
            assertEquals(
                "The server or a proxy in front of it answered, but the Unraid API behind it is not available (HTTP $status). " +
                    "Try again in a few minutes.",
                error(status).message,
            )
        }
        for (status in listOf(400, 404, 500)) {
            assertEquals(
                "The server answered with HTTP $status instead of data. Check that the address leads to your Unraid server.",
                error(status).message,
            )
        }
        assertEquals("the raw text stays behind Show details", "HTTP error 401", error(401).detail)
    }

    // WHY: #217 — a body that is not JSON arrives as a network exception whose cause is the reason; it must
    // not be hidden behind the unreachable sentence, and the cause must stay readable in the details.
    @Test fun unparsableResponse_keepsItsRootCauseAsDetail() {
        val ex = ApolloNetworkException(
            message = "Error while reading JSON response",
            platformCause = java.io.EOFException("End of input at path $.data"),
        )
        val err = ex.toQueryError("Network error")
        assertEquals("The connection broke off, or the server's answer could not be read. Try again.", err.message)
        assertEquals("Error while reading JSON response (EOFException: End of input at path $.data)", err.detail)
    }

    private fun redirect(status: Int, location: String?, name: String = "Location") = ApolloHttpException(
        status, listOfNotNull(location?.let { HttpHeader(name, it) }), null, "HTTP error $status", null,
    )

    // WHY: a redirect is what Unraid sends to an http request when SSL is Yes or Strict (nginx `return 302`).
    // The user must be told where it points, as the address to enter; the message names the target and
    // the advice.
    @Test fun redirect_namesTheTargetAndTheAdvice() {
        val err = redirect(302, "https://192-168-1-100.abc123.myunraid.net:8443/graphql?x=1").toQueryError("Network error")
        assertEquals(ErrorReason.Redirected, err.reason)
        assertEquals(
            "The server redirects to https://192-168-1-100.abc123.myunraid.net:8443. Edit the server and enter that address.",
            err.message,
        )
        assertEquals("the raw text stays behind Show details", "HTTP error 302", err.detail)
    }

    // WHY: only the origin is shown. A path says nothing the user can act on, a query can carry tokens, and a
    // Location with user:password@ must never be echoed onto the screen.
    @Test fun redirect_showsOnlySchemeHostAndNonDefaultPort() {
        assertEquals(
            "The server redirects to https://tower.example.net. Edit the server and enter that address.",
            redirect(302, "https://tower.example.net:443/graphql").redirectMessage(),
        )
        assertEquals(
            "The server redirects to http://[::1]:8080. Edit the server and enter that address.",
            redirect(307, "http://[::1]:8080/a?token=secret#frag").redirectMessage(),
        )
        val withCredentials = redirect(308, "https://admin:hunter2@tower.example.net/graphql").redirectMessage()!!
        assertTrue(withCredentials, !withCredentials.contains("hunter2") && !withCredentials.contains("admin"))
        assertTrue(withCredentials, withCredentials.contains("https://tower.example.net."))
    }

    // WHY: a proxy on the saved address can send /graphql to a login page. Entering the same
    // address again cannot fix it, and the login URL can carry credentials.
    @Test fun redirect_onTheSameOrigin_explainsWhatToCheckWithoutEchoingTheLocation() {
        val expected = "The server address is unchanged. Check the redirect rules for /graphql on the server or proxy."
        val request = "https://tower.example.net/graphql"
        for (location in listOf(
            "https://admin:secret@TOWER.example.net:443/login?token=private#fragment",
            "/login?token=private",
            "../sign-in",
            "//tower.example.net/login",
            request,
        )) {
            val error = redirect(302, location).toQueryError("Network error", request)
            assertEquals(ErrorReason.Redirected, error.reason)
            assertEquals(expected, error.message)
            assertEquals("HTTP error 302", error.detail)
        }
        val original = "https://127.0.0.1:18489"
        val moved = redirect(307, "$original/unused")
        val failure = assertThrows(ActionFailedException::class.java) {
            checkActionResponse(moved, hasErrors = false, errorMessage = null, requestUrl = original)
        }
        assertEquals(expected.replaceFirstChar { it.lowercase() }, failure.message)
    }

    // WHY: Unraid can redirect to https, another port, or a different hostname. Keep giving
    // the new address in those cases, without credentials, path, query or fragment.
    @Test fun redirect_changingSchemeHostOrPort_stillSuggestsTheNewAddress() {
        val request = "http://tower.example.net:8080/graphql"
        for (target in listOf("https://tower.example.net:8080", "http://tower.example.net:8081", "http://other.example.net:8080")) {
            assertEquals(
                "The server redirects to $target. Edit the server and enter that address.",
                redirect(302, "$target/login?token=private#anchor").redirectMessage(request),
            )
        }
        val unknown = redirect(302, null).redirectMessage()
        for (location in listOf(null, " ", "javascript:alert(1)", "//other.example.net:8080/login")) {
            assertEquals(unknown, redirect(302, location).redirectMessage(request))
        }
    }

    // WHY: a redirect without a usable target still must be a redirect (not "HTTP error 302"), and the text
    // must not invent a host. The header name is case-insensitive in HTTP.
    @Test fun redirect_withoutUsableTarget_saysSoWithoutInventingOne() {
        val unknown = "The server redirects to another address, but doesn't say which. Check the address in this server's settings."
        assertEquals(unknown, redirect(302, null).redirectMessage())
        assertEquals("relative", unknown, redirect(302, "/login").redirectMessage())
        assertEquals("not http", unknown, redirect(302, "javascript:alert(1)").redirectMessage())
        assertEquals(
            "The server redirects to https://tower.example.net. Edit the server and enter that address.",
            redirect(302, "https://tower.example.net/", name = "location").redirectMessage(),
        )
    }

    // WHY: only the statuses OkHttp used to follow are redirects; a 304 or an error is not.
    @Test fun otherStatuses_areNotRedirects() {
        listOf(200, 304, 400, 401, 404, 500).forEach {
            assertNull("$it", redirect(it, "https://tower.example.net/").redirectMessage())
        }
        assertNull(ApolloNetworkException("down").redirectMessage())
        assertEquals(ErrorReason.HttpError, redirect(404, null).toQueryError("Network error").reason)
    }

    // WHY: the classifier's redirect text is what the pre-probe Test path showed; the Test button itself now goes
    // through the capability probe (TestConnectionOutcomeTest.testConnectionNamesTheRedirectTarget covers it).
    @Test fun redirect_classifiesAsFailedWithTheTarget() {
        val c = classifyResponse(redirect(302, "https://tower.example.net/"), hasErrors = false, errorMessage = null, dataIsNull = true)
        assertEquals(
            RespClass.Failed("The server redirects to https://tower.example.net. Edit the server and enter that address."),
            c,
        )
    }

    // WHY: an action (start a container) that meets a redirect did not run; the snackbar says why instead of
    // "the server answered HTTP 302".
    @Test fun redirect_failsAnAction_withTheTarget() {
        val e = assertThrows(ActionFailedException::class.java) {
            checkActionResponse(redirect(307, "https://tower.example.net/graphql"), hasErrors = false, errorMessage = null)
        }
        assertEquals("the server redirects to https://tower.example.net. Edit the server and enter that address.", e.message)
    }

    private fun actionFailure(exception: com.apollographql.apollo.exception.ApolloException) =
        assertThrows(ActionFailedException::class.java) {
            checkActionResponse(exception, hasErrors = false, errorMessage = null)
        }.message

    // WHY (#393): a tapped button that a proxy refused says so; any other status is still named.
    @Test fun httpStatus_failsAnAction_withTheStatus() {
        assertEquals(
            "the server or a proxy in front of it refused access (HTTP 403). Check the API key and the proxy settings.",
            actionFailure(redirect(403, null)),
        )
        assertEquals("the server answered HTTP 502", actionFailure(redirect(502, null)))
    }

    // WHY (#393): a web page instead of an answer is Apollo's "Malformed JSON at path []".
    @Test fun anUnreadableAnswer_failsAnAction_withoutTechnicalText() {
        assertEquals(
            "something answered at this address, but not with data NOVA can read. A login page in front of the server can be the cause.",
            actionFailure(com.apollographql.apollo.exception.JsonEncodingException("Malformed JSON at path []")),
        )
    }

    // WHY (#393): the snackbar of a failed action showed the raw certificate exception, later "can't reach the
    // server". Neither says what to do; the tabs and the connection test do, so the action uses their text.
    @Test fun aCertificateProblem_failsAnAction_withTheTextOfTheTabs() {
        for (own in listOf(CertificateChangedException("OLD", "NEW"), CertificateUntrustedException("NEW"))) {
            assertEquals(
                "certificate not trusted — confirm it to connect",
                actionFailure(ApolloNetworkException("TLS", platformCause = own)),
            )
        }
        val android = javax.net.ssl.SSLHandshakeException("handshake").apply {
            initCause(java.security.cert.CertPathValidatorException("Trust anchor for certification path not found."))
        }
        assertEquals(
            "this device does not trust the server's certificate, or it was issued for another address. " +
                "A self-signed certificate works only for the local address.",
            actionFailure(ApolloNetworkException("TLS", platformCause = android)),
        )
    }
}
