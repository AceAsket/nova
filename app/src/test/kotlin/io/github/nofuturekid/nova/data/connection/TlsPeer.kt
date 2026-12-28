package io.github.nofuturekid.nova.data.connection

import com.sun.net.httpserver.HttpServer
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import io.github.nofuturekid.nova.data.api.sha256Hex
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext

/** A throwaway self-signed certificate, made by the JDK's own keytool so that no key is stored in the repository. */
internal class TestCertificate(name: String) {
    private val password = "changeit".toCharArray()
    private val store: KeyStore

    init {
        val dir = Files.createTempDirectory("nova-cert").toFile()
        try {
            val file = File(dir, "store.p12")
            val run = ProcessBuilder(
                File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-alias", "server", "-keyalg", "RSA",
                "-keysize", "2048", "-dname", "CN=$name", "-validity", "30", "-storetype", "PKCS12",
                "-keystore", file.path, "-storepass", String(password),
            ).redirectErrorStream(true).start()
            val output = run.inputStream.bufferedReader().readText()
            check(run.waitFor() == 0) { output }
            store = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, password) } }
        } finally {
            dir.deleteRecursively()
        }
    }

    val fingerprint: String get() = sha256Hex(store.getCertificate("server") as X509Certificate)

    fun context(): SSLContext = SSLContext.getInstance("TLS").apply {
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, password) }
        init(keys.keyManagers, null, null)
    }
}

/**
 * A server on this machine that records every request that gets through to it, with its `x-api-key`.
 * With a [certificate] it speaks https. [location] makes it answer with a redirect.
 */
internal class RecordingPeer(certificate: TestCertificate? = null, port: Int = 0, location: String? = null) : AutoCloseable {
    val keys = CopyOnWriteArrayList<String>()
    val headers = CopyOnWriteArrayList<Map<String, List<String>>>()
    private val pool = Executors.newCachedThreadPool()
    private val scheme = if (certificate == null) "http" else "https"
    private val server: HttpServer = InetSocketAddress("127.0.0.1", port).let { at ->
        if (certificate == null) HttpServer.create(at, 0)
        else HttpsServer.create(at, 0).apply { httpsConfigurator = HttpsConfigurator(certificate.context()) }
    }

    init {
        server.executor = pool
        server.createContext("/") { exchange ->
            headers += exchange.requestHeaders.toMap()
            keys += exchange.requestHeaders.getFirst("x-api-key") ?: NO_KEY
            exchange.requestBody.readBytes()
            val body = """{"data":null}""".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            location?.let { exchange.responseHeaders.add("Location", it) }
            exchange.sendResponseHeaders(if (location == null) 200 else 302, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
    }

    val port: Int get() = server.address.port
    val url: String get() = "$scheme://127.0.0.1:$port"
    override fun close() { server.stop(0); pool.shutdownNow() }

    companion object { const val NO_KEY = "(none)" }
}
