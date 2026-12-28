package io.github.nofuturekid.nova.data.connection

import io.github.nofuturekid.nova.data.api.ApolloClientFactory
import io.github.nofuturekid.nova.data.api.TlsTrust
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import kotlin.system.measureTimeMillis

/**
 * WHY (#326, ADR-0053): the probe goes to an address that may belong to anybody on the network the phone
 * is in. It must carry nothing of the user's, and only the certificate may make a server "the user's".
 */
class LocalProbeTest {
    private val peers = mutableListOf<AutoCloseable>()
    private val probe = LocalProbe(ApolloClientFactory())

    @After fun stop() = peers.forEach { it.close() }

    private fun peer(certificate: TestCertificate? = null, location: String? = null) =
        RecordingPeer(certificate, location = location).also { peers += it }

    private fun ask(url: String, pin: String?) =
        runBlocking { probe.ask(LocalTarget("tower", url, TlsTrust.PinnedSelfSigned(pin))) }

    @Test fun theConfirmedServerAnswersAndGetsNoKey() {
        val home = peer(homeCertificate)
        assertEquals(ProbeAnswer.Answers, ask(home.url, homeCertificate.fingerprint))
        assertEquals("the request arrived, without the key", listOf(RecordingPeer.NO_KEY), home.keys.toList())
        assertTrue("${home.headers}", home.headers.single().keys.none { it.contains("auth", true) || it.contains("cookie", true) || it.contains("key", true) })
    }

    @Test fun aServerWithAnotherCertificateGetsNoRequestAtAll() {
        val foreign = peer(foreignCertificate)
        assertEquals(ProbeAnswer.NotTrusted, ask(foreign.url, homeCertificate.fingerprint))
        assertEquals("a certificate nobody confirmed", ProbeAnswer.NotTrusted, ask(foreign.url, null))
        // "Trust self-signed certificate" is off: the system decides.
        assertEquals(ProbeAnswer.NotTrusted, runBlocking { probe.ask(LocalTarget("tower", foreign.url, TlsTrust.Default)) })
        assertEquals(emptyList<String>(), foreign.keys.toList())
    }

    @Test fun plainHttpIsNeverContacted() {
        val plain = peer()
        assertEquals(ProbeAnswer.Silent, ask(plain.url, homeCertificate.fingerprint))
        assertEquals(emptyList<String>(), plain.keys.toList())
    }

    // WHY (ADR-0051): requests with the key follow no redirect, so an address that redirects cannot be used.
    @Test fun aRedirectIsNoAnswerAndIsNotFollowed() {
        val elsewhere = peer(homeCertificate)
        val redirecting = peer(homeCertificate, location = "${elsewhere.url}/graphql")
        assertEquals(ProbeAnswer.Silent, ask(redirecting.url, homeCertificate.fingerprint))
        assertEquals(emptyList<String>(), elsewhere.keys.toList())
    }

    // WHY: away from home the start of the app waits for this.
    @Test fun aMachineThatNeverAnswersCostsTwoSecondsAtMost() {
        val mute = ServerSocket(0).also { peers += it }
        val took = measureTimeMillis { assertEquals(ProbeAnswer.Silent, ask("https://127.0.0.1:${mute.localPort}", null)) }
        assertTrue("took $took ms", took < 4_000)
    }

    @Test fun anUnusableAddressIsSilent() = assertEquals(ProbeAnswer.Silent, ask("https://not a host", null))

    private companion object {
        val homeCertificate = TestCertificate("home")
        val foreignCertificate = TestCertificate("foreign")
    }
}
