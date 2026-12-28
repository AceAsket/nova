package io.github.nofuturekid.nova.extensions.server

/** The API reports runtime in seconds. Missing or out-of-range values are unknown, not zero. */
internal data class UpsReading(
    val name: String,
    val status: String,
    val charge: Int?,
    val load: Int?,
    val seconds: Int?,
) {
    companion object {
        fun from(name: String, status: String, charge: Int, load: Int, seconds: Int) = UpsReading(
            name = name.trim().take(120),
            status = status.trim().take(80),
            charge = charge.takeIf { it in 0..100 },
            load = load.takeIf { it in 0..100 },
            seconds = seconds.takeIf { it >= 0 },
        )
    }
}

internal const val LOG_LIMIT = 200
private const val LINE_LIMIT = 2048

// The API returns unstructured syslog text. Use keyword matches, not a purported severity field.
private val attention = Regex(
    """\b(?:warn(?:ing)?|err(?:or)?s?|fail(?:ed|ure)?|fatal|critical|panic|alert|emerg(?:ency)?)\b""",
    RegexOption.IGNORE_CASE,
)

internal data class SystemLogLine(val text: String, val needsAttention: Boolean)

internal fun logTail(content: String): List<SystemLogLine> {
    val lines = ArrayDeque<String>(LOG_LIMIT)
    // Keep only the requested tail even if an older server ignores the limit.
    content.lineSequence().filter { it.isNotBlank() }.forEach { line ->
        if (lines.size == LOG_LIMIT) lines.removeFirst()
        val limited = line.take(LINE_LIMIT).filterNot { it.isISOControl() && it != '\t' }
        lines.addLast(if (line.length > LINE_LIMIT) "$limited…" else limited)
    }
    return lines.reversed().map { SystemLogLine(it, attention.containsMatchIn(it)) }
}

internal fun List<SystemLogLine>.matching(search: String, problemsOnly: Boolean): List<SystemLogLine> {
    val needle = search.trim()
    return filter { (!problemsOnly || it.needsAttention) && it.text.contains(needle, ignoreCase = true) }
}
