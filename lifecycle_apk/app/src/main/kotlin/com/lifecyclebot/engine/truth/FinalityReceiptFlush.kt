package com.lifecyclebot.engine.truth

/**
 * Tracks consumers whose ACK/exclusion snapshot still needs a verified store commit.
 * A job owns only the IDs it took. New activity during the write stays dirty, even for
 * the same consumer. Retry snapshot persistence only, never a learner mutation.
 */
internal class FinalityReceiptFlush(
    private val schedule: (Long, () -> Unit) -> Unit,
    private val write: (String) -> Boolean,
) {
    private val dirty = LinkedHashSet<String>()
    private var scheduled = false
    private var failures = 0
    private var failedWrites = 0L

    @Synchronized fun request(consumer: String) {
        dirty.add(consumer)
        enqueue()
    }

    @Synchronized fun status(): String =
        "receiptFlush[pendingConsumers=${dirty.size} scheduled=$scheduled failedWrites=$failedWrites]"

    private fun enqueue() {
        if (scheduled || dirty.isEmpty()) return
        scheduled = true
        try {
            schedule(2_000L shl failures, ::flush)
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // Keep all identities pending. The next request can reschedule the same work.
            scheduled = false
        }
    }

    private fun flush() {
        val batch = synchronized(this) { dirty.toList().also { dirty.clear() } }
        val failed = ArrayList<String>()
        for (name in batch) {
            val committed = try { write(name) } catch (_: Exception) { false }
            if (!committed) failed.add(name)
        }
        synchronized(this) {
            dirty.addAll(failed)
            failedWrites += failed.size
            failures = if (failed.isEmpty() || dirty.size > failed.size) 0 else (failures + 1).coerceAtMost(4)
            scheduled = false
            enqueue()
        }
    }
}
