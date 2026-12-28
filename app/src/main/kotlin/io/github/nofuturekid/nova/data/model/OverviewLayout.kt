package io.github.nofuturekid.nova.data.model

/** Stable storage identifiers, independent of both translated labels and enum positions. */
enum class OverviewCard(val id: String) {
    Array("array"), Cpu("cpu"), Memory("memory"), Network("network"), Temperature("temperature"),
    Docker("docker"), Vms("vms"), System("system"),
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

    companion object {
        /** Ignore obsolete and duplicate entries. New cards appear at the end on upgrade. */
        fun decode(value: String?): OverviewLayout {
            if (value.isNullOrEmpty()) return OverviewLayout()
            val order = linkedSetOf<OverviewCard>()
            val hidden = mutableSetOf<OverviewCard>()
            for (token in value.split(',')) {
                val card = OverviewCard.entries.find { it.id == token.removePrefix("-") } ?: continue
                if (order.add(card) && token.startsWith('-')) hidden.add(card)
            }
            order.addAll(OverviewCard.entries)
            return if (hidden.size == order.size) OverviewLayout() else OverviewLayout(order.toList(), hidden)
        }
    }
}
