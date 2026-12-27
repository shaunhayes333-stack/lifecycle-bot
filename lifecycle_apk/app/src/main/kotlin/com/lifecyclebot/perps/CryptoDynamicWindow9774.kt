package com.lifecyclebot.perps

/**
 * One scanner pass, one order budget. Give the first priced proposal a chance immediately,
 * then open places in proportion to priced rows visited. Later rows keep a share of the
 * budget. Every opening ranks the whole waiting set, including earlier runners-up.
 * This is worker-local. Only the existing execution path can submit an order.
 */
internal class CryptoDynamicWindow9774<T>(private val pricedRows: Int, val paper: Boolean) {
    private val waiting = LinkedHashMap<String, T>()
    private val admitted = HashSet<String>()
    private var lastLimit = 0
    private val limit = 25

    private fun released(visited: Int): Int = when {
        visited <= 0 -> 0
        visited >= pricedRows -> limit
        else -> 1 + (visited - 1) * (limit - 1) / (pricedRows - 1)
    }

    fun hasWaiting(): Boolean = waiting.isNotEmpty()

    fun due(visited: Int, hasNew: Boolean): Boolean {
        val available = released(visited)
        if (available <= admitted.size || (!hasNew && waiting.isEmpty())) return false
        // Don't re-sort a queue of studies on every cold lookup. Each newly priced
        // row in the cold tail must still get a chance before the next blocking read.
        return available > lastLimit || (hasNew && (waiting.isEmpty() || visited >= pricedRows))
    }

    fun candidates(arrivals: List<T>, key: (T) -> String, current: (T) -> Boolean): List<T> {
        waiting.entries.removeIf { !current(it.value) }
        for (row in arrivals) {
            val id = key(row)
            if (id.isNotBlank() && id !in admitted && current(row)) waiting[id] = row
        }
        return waiting.values.toList()
    }

    fun select(ranked: List<T>, visited: Int, final: Boolean, key: (T) -> String,
               plausible: (T) -> Boolean): List<T> {
        lastLimit = if (final) limit else released(visited)
        val chosen = ArrayList<T>()
        for (row in ranked) {
            if (admitted.size >= lastLimit) break
            if (!final && !plausible(row)) continue
            val id = key(row)
            if (waiting[id] !== row) continue
            waiting.remove(id)
            chosen.add(row)
            admitted.add(id)
        }
        return chosen
    }
}
