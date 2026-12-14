package com.lifecyclebot.engine.truth

/**
 * Owns a pool read from acceptance until its completion callback. The two schedulers must run asynchronously:
 * analytics I/O and held I/O have separate workers, and at most one drain is scheduled/running on each worker.
 * A queued read can move to held priority; a read already doing I/O keeps its existing owner.
 */
internal class PoolReadQueue9527(
    private val scheduleBackground: (Runnable, Long) -> Unit,
    private val scheduleHeld: (Runnable, Long) -> Unit,
    private val read: (List<Pair<String, List<String>>>) -> Unit,
    private val finished: (String) -> Unit,
    private val backgroundDelayMs: Long = 2_000L,
    private val heldDelayMs: Long = 250L,
    private val backgroundCapacity: Int = 400,
    private val heldCapacity: Int = 60,
    private val backgroundBatchSize: Int = 150
) {
    enum class Promotion { PROMOTED, ALREADY_HELD, ACTIVE, NOT_QUEUED, CAPACITY, SCHEDULER_REJECTED }
    data class Snapshot(val queued: Long, val coalesced: Long, val refused: Long, val pending: Int,
                        val heldQueued: Long, val heldDrains: Long, val heldPending: Int,
                        val promoted: Long, val activeJoins: Long, val scheduleFailures: Long)

    private val lock = Any()
    private val background = LinkedHashMap<String, List<String>>()
    private val held = LinkedHashMap<String, List<String>>()
    private val active = HashSet<String>()
    private var backgroundScheduled = false
    private var heldScheduled = false
    private var queued = 0L
    private var coalesced = 0L
    private var refused = 0L
    private var heldQueued = 0L
    private var heldDrains = 0L
    private var promoted = 0L
    private var activeJoins = 0L
    private var scheduleFailures = 0L

    init {
        require(backgroundCapacity > 0 && heldCapacity > 0 && backgroundBatchSize > 0)
        require(backgroundDelayMs >= 0L && heldDelayMs >= 0L)
    }

    fun enqueue(mint: String, pools: List<String>, heldPriority: Boolean = false): Boolean {
        if (mint.isBlank() || pools.isEmpty()) return false
        synchronized(lock) {
            if (mint in active) { coalesced++; activeJoins++; return true }
            if (held.containsKey(mint)) { held[mint] = pools.toList(); coalesced++; return true }
            if (background.containsKey(mint)) {
                if (heldPriority) return promoteLocked(mint, pools) == Promotion.PROMOTED
                background[mint] = pools.toList(); coalesced++; return true
            }
            val queue = if (heldPriority) held else background
            val capacity = if (heldPriority) heldCapacity else backgroundCapacity
            if (queue.size >= capacity) { refused++; return false }
            // Schedule before accepting ownership. If the executor rejects, the caller still owns this request.
            if (!ensureScheduledLocked(heldPriority)) return false
            queue[mint] = pools.toList()
            if (heldPriority) heldQueued++ else queued++
            return true
        }
    }

    fun promote(mint: String): Promotion = synchronized(lock) {
        when {
            mint in held -> { coalesced++; Promotion.ALREADY_HELD }
            mint in active -> { activeJoins++; Promotion.ACTIVE }
            else -> background[mint]?.let { promoteLocked(mint, it) } ?: Promotion.NOT_QUEUED
        }
    }

    private fun promoteLocked(mint: String, pools: List<String>): Promotion {
        // Do not remove the accepted background request until both capacity and scheduling are secured.
        if (held.size >= heldCapacity) { refused++; return Promotion.CAPACITY }
        if (!ensureScheduledLocked(true)) return Promotion.SCHEDULER_REJECTED
        background.remove(mint)
        held[mint] = pools.toList()
        heldQueued++; promoted++
        return Promotion.PROMOTED
    }

    private fun ensureScheduledLocked(heldPriority: Boolean): Boolean {
        if (if (heldPriority) heldScheduled else backgroundScheduled) return true
        try {
            if (heldPriority) {
                scheduleHeld(Runnable { drain(true) }, heldDelayMs)
                heldScheduled = true
            } else {
                scheduleBackground(Runnable { drain(false) }, backgroundDelayMs)
                backgroundScheduled = true
            }
            return true
        } catch (_: Exception) {
            scheduleFailures++; refused++
            return false
        }
    }

    private fun takeLocked(heldPriority: Boolean): List<Pair<String, List<String>>> {
        val queue = if (heldPriority) held else background
        val limit = if (heldPriority) heldCapacity else backgroundBatchSize
        val batch = ArrayList<Pair<String, List<String>>>(minOf(queue.size, limit))
        val it = queue.entries.iterator()
        while (it.hasNext() && batch.size < limit) {
            val entry = it.next()
            batch.add(entry.key to entry.value)
            active.add(entry.key)
            it.remove()
        }
        if (heldPriority && batch.isNotEmpty()) heldDrains++
        return batch
    }

    private fun drain(heldPriority: Boolean) {
        val batch = synchronized(lock) { takeLocked(heldPriority) }
        try {
            if (batch.isNotEmpty()) read(batch)
        } catch (_: Exception) {
            // Every accepted mint still receives its completion callback when a provider/parser fails.
        } finally {
            synchronized(lock) {
                for ((mint, _) in batch) finishLocked(mint)
                if (heldPriority) heldScheduled = false else backgroundScheduled = false
                val queue = if (heldPriority) held else background
                if (queue.isNotEmpty() && !ensureScheduledLocked(heldPriority)) {
                    // Accepted work cannot be stranded after a later scheduler rejection. Release all its owners so
                    // the next request can retry or use the existing per-mint fallback executor.
                    val abandoned = queue.keys.toList()
                    queue.clear()
                    for (mint in abandoned) finishLocked(mint)
                }
            }
        }
    }

    private fun finishLocked(mint: String) {
        active.remove(mint)
        // Completion and active removal are atomic to new admissions/promotions. A late completion must not clear
        // the in-flight ownership of a newly accepted read of the same mint.
        try { finished(mint) } catch (_: Exception) { }
    }

    fun snapshot(): Snapshot = synchronized(lock) {
        Snapshot(queued, coalesced, refused, background.size, heldQueued, heldDrains, held.size,
            promoted, activeJoins, scheduleFailures)
    }
}
