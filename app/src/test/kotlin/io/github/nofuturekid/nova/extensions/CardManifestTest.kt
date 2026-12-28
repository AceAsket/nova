package io.github.nofuturekid.nova.extensions

import io.github.nofuturekid.nova.data.local.ExtensionPreferences
import io.github.nofuturekid.nova.data.model.OverviewCard
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.util.Locale

class CardManifestTest {
    private val source = listOf(File("src/main/assets"), File("app/src/main/assets"))
        .first { it.isDirectory }.resolve("extensions/quick-check.json").readText()

    @Test fun sampleHasLocalizedTitlesAndFallback() {
        val card = parseManifest(source)
        assertEquals("Быстрая проверка", card.title.localized(Locale.forLanguageTag("ru-RU")))
        assertEquals("Schnellcheck", card.title.localized(Locale.GERMANY))
        assertEquals("Quick check", card.title.localized(Locale.JAPAN))
        assertEquals("json.quick-check", card.key)
        assertNull(localMetrics.getValue("docker.running")(ExtensionData("tower", false)))
    }

    @Test fun manifestCannotContainCodeEndpointsCredentialsOrUnknownMetrics() {
        val invalid = listOf(
            source.replaceFirst("{", """{"script":"test","""),
            source.replaceFirst("{", """{"url":"https://example.org","""),
            source.replace("cpu.percent", "apiKey"),
            source.replace("quick-check", "ext.disks"),
            source.replace("chart", "webview"),
            source.replace("\"schema\": 1", "\"schema\": 2"),
            source.replace("\"revision\": 1", "\"revision\": -1"),
            source.replace("en\"", "fr\""),
            source.replace("Quick check", "spoof\\u202e"),
            source.replace("Quick check", "x".repeat(73)),
            source + " ".repeat(MAX_MANIFEST_BYTES),
        )
        invalid.forEach { assertThrows(IllegalArgumentException::class.java) { parseManifest(it) } }
    }

    @Test fun nestingLimitCountsContainersButIgnoresQuotedBrackets() {
        fun nested(levels: Int) = "[".repeat(levels) + "\"[{\"" + "]".repeat(levels)
        checkNesting(nested(24))
        assertThrows(IllegalArgumentException::class.java) { checkNesting(nested(25)) }
    }

    @Test fun repositoryIsSelfContainedAndRejectsDuplicateIds() {
        val example = listOf(File("examples"), File("../examples")).first { it.isDirectory }
            .resolve("extensions/repository.json").readText()
        val cards = parseCards(example)
        assertEquals(listOf("nova", "https"), cards.map { it.source })
        assertEquals(listOf(parseManifest(source)), parseCards(source))
        for (invalid in listOf("[]", "[$source,$source]", "[$source,{}]")) {
            assertThrows(IllegalArgumentException::class.java) { parseCards(invalid) }
        }
    }

    @Test fun pathsSelectOnlyFiniteNumbers() {
        val root = Json.parseToJsonElement("""{"a":[{"b":2.5,"t":"secret","nan":"NaN"}]}""")
        assertEquals(2.5, readNumber(root, "a.0.b"))
        for (path in listOf("a", "a.0", "a.1.b", "a.-1", "a.0.t", "a.0.nan", "a.0.absent")) {
            assertNull(readNumber(root, path))
        }
    }

    @Test fun onlyDirectHttpsWithoutCredentialsOrParametersIsAccepted() {
        assertEquals("example.org", safeJsonUrl("https://example.org:8443/card.json").host)
        for (url in listOf("http://host", "file:///test", "https://a:b@host", "https://host?q=x",
            "https://host#fragment", "https://host\n", "https://host/a b")) {
            assertThrows(IllegalArgumentException::class.java) { safeJsonUrl(url) }
        }
    }

    @Test fun readLimitIsEnforcedOnActualBytes() {
        val bytes = "тест".toByteArray()
        assertEquals("тест", bytes.inputStream().readBounded(8))
        assertThrows(IllegalArgumentException::class.java) { bytes.inputStream().readBounded(7) }
        assertThrows(Exception::class.java) { byteArrayOf(0xc0.toByte()).inputStream().readBounded(1) }
    }

    @Test fun removingLastVisibleCardDoesNotRevealHiddenNetworkCards() {
        val ups = OverviewCard.extension("ups")
        val available = OverviewCard.entries + ups
        val saved = available.joinToString(",") { "-" + it.id } + ",ext.disks"
        val decoded = io.github.nofuturekid.nova.data.model.OverviewLayout.decode(saved, available)
        assertEquals(OverviewCard.entries, decoded.visible)
        assertEquals(setOf(ups), decoded.hidden)
    }

    @Test fun unknownAndInactiveExtensionsNeverReachTheDashboard() {
        val card = parseManifest(source)
        val registry = ExtensionRegistry(emptySet())
        val prefs = ExtensionPreferences(setOf(card.key, "unknown"), listOf(card), "ext.unknown,ext.json.quick-check,cpu")
        val enabled = registry.resolve(prefs)
        assertEquals(1, enabled.active.size)
        assertEquals(OverviewCard.extension(card.key), enabled.layout.order.first())
        val off = registry.resolve(prefs.copy(enabled = emptySet()))
        assertEquals(OverviewCard.Cpu, off.layout.order.first())
        assertEquals(OverviewCard.entries.toSet(), off.layout.order.toSet())
    }
}
