package io.github.nofuturekid.nova.extensions.server

// apcaccess can return several flags in one STATUS, including e.g. ONLINE COMMLOST.
private val lostCommunication = Regex(
    """\b(?:COMM(?:UNICATION)?S?[\s_-]*LOST|LOST[\s_-]+COMM(?:UNICATION)?S?)\b""",
    RegexOption.IGNORE_CASE,
)

private val unavailable = Regex("""\b(?:UNKNOWN|OFFLINE)\b""", RegexOption.IGNORE_CASE)

/** Unraid substitutes 100%, 25% and 3600 seconds when apcupsd has no measurements. */
internal data class UpsReading(
    val name: String,
    val status: String,
    val charge: Int?,
    val load: Int?,
    val seconds: Int?,
) {
    val defaultCharge get() = charge == 100
    val defaultLoad get() = load == 25
    val defaultRuntime get() = seconds == 3600
    val matchesDefaults get() = defaultCharge && defaultLoad && defaultRuntime

    companion object {
        fun from(name: String, status: String, charge: Int, load: Int, seconds: Int): UpsReading {
            val label = name.trim().take(120)
            val raw = status.trim()
            // Drop all readings at the mapping boundary, even when a stale reading looks plausible.
            if (lostCommunication.containsMatchIn(raw)) return UpsReading(label, "COMMLOST", null, null, null)
            if (raw.isEmpty() || unavailable.containsMatchIn(raw)) {
                return UpsReading(label, raw.take(80), null, null, null)
            }
            return UpsReading(
                name = label,
                status = raw.take(80),
                charge = charge.takeIf { it in 0..100 },
                load = load.takeIf { it >= 0 }, // Overloads can legitimately exceed 100%.
                seconds = seconds.takeIf { it >= 0 },
            )
        }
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
