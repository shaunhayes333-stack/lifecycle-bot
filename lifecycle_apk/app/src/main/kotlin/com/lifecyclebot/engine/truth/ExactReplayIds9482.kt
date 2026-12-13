package com.lifecyclebot.engine.truth

/** Append-only under Ledger8418's monitor. Slots hold the actual pooled IDs.
 * Probing compares full strings, including when different trades have identical hashes.
 * Current-process IDs still need ordered eviction and use the original LinkedHashSet. */
internal class ExactReplayIds9482 {
    private var slots = arrayOfNulls<String>(16)
    var size = 0
        private set

    private fun index(id: String): Int {
        val mask = slots.lastIndex
        val h = id.hashCode()
        var i = (h xor (h ushr 16)) and mask
        while (true) {
            val occupied = slots[i] ?: return i
            if (id == occupied) return i
            i = (i + 1) and mask
        }
    }

    operator fun contains(id: String): Boolean = slots[index(id)] != null

    fun add(id: String) {
        var i = index(id)
        if (slots[i] != null) return
        if ((size + 1) * 3 > slots.size * 2) {
            val old = slots
            slots = arrayOfNulls(old.size * 2)
            for (value in old) if (value != null) slots[index(value)] = value
            i = index(id)
        }
        slots[i] = id
        size++
    }
}
