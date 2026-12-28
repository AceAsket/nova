package io.github.nofuturekid.nova.extensions

import io.github.nofuturekid.nova.data.model.ContainerStatus
import io.github.nofuturekid.nova.data.model.VmState
import io.github.nofuturekid.nova.data.model.hasUpdate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import java.util.Locale

@Serializable
data class CardManifest(
    val schema: Int,
    val id: String,
    val title: Map<String, String>,
    val rows: List<MetricRow>,
    val source: String = "nova",
    val revision: Int = 1,
) {
    val key get() = "json.$id"
}

@Serializable
data class MetricRow(
    val label: Map<String, String>,
    val metric: String,
    val unit: String = "",
    val display: String = "value",
    val max: Double = 100.0,
    val decimals: Int = 0,
)

internal fun Map<String, String>.localized(locale: Locale) = get(locale.language) ?: getValue("en")

internal const val MAX_MANIFEST_BYTES = 32768
internal const val MAX_INSTALLED = 16
private val cardId = Regex("[a-z][a-z0-9_-]{1,39}")
private val jsonPath = Regex("[a-zA-Z0-9_-]{1,48}(\\.[a-zA-Z0-9_-]{1,48}){0,5}")
private val unsafeText = Regex("[\\p{Cc}\\p{Cf}]")
private val language = Regex("[a-z]{2,3}")

private fun Map<String, String>.checkText() {
    require("en" in keys && size <= 32)
    for ((tag, text) in this) {
        require(language.matches(tag) && text.isNotBlank() && text.length <= 72 && !unsafeText.containsMatchIn(text))
    }
}

/** Cap nesting before parsing a document from another application or a server. */
internal fun checkNesting(text: String) {
    var depth = 0
    var quoted = false
    var escaped = false
    for (c in text) {
        if (escaped) escaped = false
        else if (quoted && c == '\\') escaped = true
        else if (c == '"') quoted = !quoted
        else if (!quoted && (c == '[' || c == '{')) require(++depth <= 24)
        else if (!quoted && (c == ']' || c == '}')) require(--depth >= 0)
    }
    require(!quoted && depth == 0)
}

/** A repository is a single self-contained JSON array. No chained downloads or repository credentials. */
internal fun parseCards(text: String): List<CardManifest> {
    require(text.toByteArray().size <= MAX_MANIFEST_BYTES)
    if (!text.trimStart().startsWith("[")) return listOf(parseManifest(text))
    checkNesting(text)
    val definitions = Json.decodeFromString<JsonArray>(text)
    require(definitions.size in 1..MAX_INSTALLED)
    val cards = definitions.map { parseManifest(it.toString()) }
    require(cards.distinctBy { it.id }.size == cards.size)
    return cards
}

/** A manifest can select numeric fields only. It cannot supply an address, code or actions. */
fun parseManifest(text: String): CardManifest {
    require(text.toByteArray().size <= MAX_MANIFEST_BYTES)
    checkNesting(text)
    val manifest = Json.decodeFromString<CardManifest>(text)
    with(manifest) {
        require(schema == 1 && revision > 0 && cardId.matches(id))
        require(source == "nova" || source == "https")
        title.checkText()
        require(rows.size in 1..6)
        for (row in rows) {
            row.label.checkText()
            require(if (source == "nova") row.metric in localMetrics else jsonPath.matches(row.metric))
            require(row.display in setOf("value", "bar", "chart"))
            require(row.max.isFinite() && row.max > 0 && row.decimals in 0..2)
            require(row.unit.length <= 12 && !unsafeText.containsMatchIn(row.unit))
        }
    }
    return manifest
}

internal fun readNumber(root: JsonElement, path: String): Double? {
    var value = root
    for (segment in path.split('.')) {
        value = when (value) {
            is JsonObject -> value[segment]
            is JsonArray -> value.getOrNull(segment.toIntOrNull() ?: return null)
            else -> null
        } ?: return null
    }
    return (value as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }
}

internal val localMetrics = mapOf<String, (ExtensionData) -> Number?>(
    "cpu.percent" to { it.metrics?.cpuPercent },
    "memory.usedGb" to { it.metrics?.memUsedGb },
    "memory.totalGb" to { it.metrics?.memTotalGb?.takeIf { n -> n > 0 } ?: it.info?.memTotalGb?.takeIf { n -> n > 0 } },
    "array.usedTb" to { it.array?.usedTb },
    "array.totalTb" to { it.array?.totalTb },
    "array.percent" to { it.array?.let { a -> if (a.totalTb > 0) 100 * a.usedTb / a.totalTb else null } },
    "disks.spinning" to { it.array?.disks?.count { d -> d.isSpinning } },
    "disks.errors" to { it.array?.disks?.sumOf { d -> d.numErrors } },
    "network.rx" to { it.network?.rxBytesPerSec },
    "network.tx" to { it.network?.txBytesPerSec },
    "docker.running" to { it.containers?.count { c -> c.status == ContainerStatus.Running } },
    "docker.updates" to { it.containers?.count { c -> c.updateStatus.hasUpdate() } },
    "docker.favorites" to { d -> d.containers?.count { it.name in d.favorites } },
    "vms.running" to { it.vms?.count { v -> v.state == VmState.Running } },
    "notifications.unread" to { it.notifications?.unreadTotal },
)
