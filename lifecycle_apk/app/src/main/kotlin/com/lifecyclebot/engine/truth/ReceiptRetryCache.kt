package com.lifecyclebot.engine.truth

/** Eviction only permits another lookup. Pending receipts live in SQLite. */
internal class ReceiptRetryCache(private val capacity: Int = 512) {
    init { require(capacity > 0) }
    private data class Retry(val attempts: Int, val afterMs: Long)
    private val rows = LinkedHashMap<Long, Retry>()

    @Synchronized fun ready(id: Long, now: Long) = now >= (rows[id]?.afterMs ?: 0L)
    @Synchronized fun defer(id: Long, now: Long, delay: (Int) -> Long) {
        val attempts = ((rows.remove(id)?.attempts ?: 0) + 1).coerceAtMost(4)
        if (rows.size >= capacity) rows.remove(rows.keys.first())
        rows[id] = Retry(attempts, now + delay(attempts))
    }
    @Synchronized fun forget(id: Long) { rows.remove(id) }
    @Synchronized fun size() = rows.size
    @Synchronized fun clear() = rows.clear()
}
