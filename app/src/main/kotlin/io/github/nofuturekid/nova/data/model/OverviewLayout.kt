package io.github.nofuturekid.nova.data.model

/** Built-in identifiers are unchanged. Extensions live in a separate namespace. */
@ConsistentCopyVisibility
data class OverviewCard private constructor(val id: String) {
    companion object {
        val Array = OverviewCard("array")
        val Cpu = OverviewCard("cpu")
        val Memory = OverviewCard("memory")
        val Network = OverviewCard("network")
        val Temperature = OverviewCard("temperature")
        val Docker = OverviewCard("docker")
        val Vms = OverviewCard("vms")
        val System = OverviewCard("system")
        val entries = listOf(Array, Cpu, Memory, Network, Temperature, Docker, Vms, System)

        fun extension(id: String) = OverviewCard("ext.$id")
    }
}

/** Hidden cards keep their position. At least one card must remain visible. */
data class OverviewLayout(
    val order: List<OverviewCard> = OverviewCard.entries,
    val hidden: Set<OverviewCard> = emptySet(),
) {
    val visible get() = order.filterNot { it in hidden }

    fun toggle(card: OverviewCard): OverviewLayout = when {
        card in hidden -> copy(hidden = hidden - card)
        visible.size > 1 -> copy(hidden = hidden + card)
        else -> this
    }

    fun move(card: OverviewCard, by: Int): OverviewLayout {
        val from = order.indexOf(card)
        val to = from + by
        if (from < 0 || to !in order.indices) return this
        return copy(order = order.toMutableList().apply { add(to, removeAt(from)) })
    }

    fun encode(): String = order.joinToString(",") { if (it in hidden) "-${it.id}" else it.id }

    /** The editor only lists enabled cards. Keep disabled modules in their saved slots. */
    internal fun encodeKeepingDisabled(previous: String?): String {
        val tokens = encode().split(',').toMutableList()
        val known = order.mapTo(mutableSetOf()) { it.id }
        previous?.split(',')?.forEachIndexed { index, token ->
            val id = token.removePrefix("-")
            if (id.startsWith("ext.") && known.add(id)) tokens.add(index.coerceAtMost(tokens.size), token)
        }
        return tokens.joinToString(",")
    }

    companion object {
        /** Ignore obsolete and duplicate entries. New cards appear at the end on upgrade. */
        fun decode(value: String?, available: List<OverviewCard> = OverviewCard.entries): OverviewLayout {
            if (value.isNullOrEmpty()) return OverviewLayout(available)
            val known = available.associateBy { it.id }
            val order = linkedSetOf<OverviewCard>()
            val hidden = mutableSetOf<OverviewCard>()
            for (token in value.split(',')) {
                val card = known[token.removePrefix("-")] ?: continue
                if (order.add(card) && token.startsWith('-')) hidden.add(card)
            }
            order.addAll(available)
            // Removing the last visible card must never reveal a hidden network extension.
            if (hidden.size == order.size) hidden.removeAll(OverviewCard.entries.toSet())
            return OverviewLayout(order.toList(), hidden)
        }
    }
}
