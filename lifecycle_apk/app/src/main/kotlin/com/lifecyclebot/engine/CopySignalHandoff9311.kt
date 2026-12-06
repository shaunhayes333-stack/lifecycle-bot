package com.lifecyclebot.engine

/**
 * A watched-wallet event waits for its runtime token row and a real pipeline lease.
 * Scheduling a wake does not acknowledge it. The normal supervisor can pick up a
 * request whose event worker found no slot. No entry or safety authority lives here.
 */
internal class CopySignalHandoff9311(private val capacity: Int = 128) {
    data class Signal(
        val id: Long,
        val mint: String,
        val wallet: String,
        val generation: Long,
        val paper: Boolean,
        val observedAtMs: Long,
        val expiresAtNs: Long,
    )

    private data class Key(val mint: String, val generation: Long, val paper: Boolean)
    private data class Slot(val signal: Signal, var pending: Boolean = true)
    private val pending = LinkedHashMap<Key, Slot>()
    private var sequence = 0L

    init { require(capacity > 0) }

    @Synchronized
    fun offer(mint: String, wallet: String, generation: Long, paper: Boolean, observedAtMs: Long,
              nowMs: Long = System.currentTimeMillis(), nowNs: Long = System.nanoTime()): Signal? {
        pruneExpired(nowNs)
        val ageMs = nowMs - observedAtMs
        if (mint.isBlank() || wallet.isBlank() || observedAtMs <= 0L || ageMs !in 0L until WINDOW_MS) return null
        // Another observation cannot keep an unserved event alive indefinitely.
        val key = Key(mint, generation, paper)
        pending[key]?.takeIf { it.pending }?.let { return it.signal }
        if (key !in pending && pending.size >= capacity) {
            // A served event may retain attribution until expiry, but cannot displace an unserved observation.
            pending.entries.firstOrNull { !it.value.pending }?.let { pending.remove(it.key) }
            if (pending.size >= capacity) return null // existing merge queue retains intake
        }
        return Signal(++sequence, mint, wallet, generation, paper, observedAtMs,
            nowNs + (WINDOW_MS - ageMs) * 1_000_000L).also { pending[key] = Slot(it) }
    }

    @Synchronized
    fun peek(mint: String, generation: Long, paper: Boolean, nowNs: Long = System.nanoTime()): Signal? {
        return active(mint, generation, paper, nowNs)?.takeIf { pending[Key(mint, generation, paper)]?.pending == true }
    }

    /** Evidence can outlive the first wake, never the original event window. */
    @Synchronized
    fun active(mint: String, generation: Long, paper: Boolean, nowNs: Long = System.nanoTime()): Signal? {
        val key = Key(mint, generation, paper)
        val signal = pending[key]?.signal ?: return null
        if (signal.expiresAtNs - nowNs <= 0L) {
            pending.remove(key)
            return null
        }
        return signal
    }

    /** Call only after the actual per-mint pipeline lease, or canonical held-position routing. */
    @Synchronized
    fun acknowledge(mint: String, generation: Long, paper: Boolean,
                    nowNs: Long = System.nanoTime(), expectedId: Long? = null): Signal? =
        peek(mint, generation, paper, nowNs)?.takeIf { expectedId == null || it.id == expectedId }
            ?.also { pending[Key(mint, generation, paper)]?.pending = false }

    @Synchronized
    fun pendingMints(generation: Long, paper: Boolean, limit: Int,
                     nowNs: Long = System.nanoTime()): List<String> {
        pruneExpired(nowNs)
        val count = limit.coerceIn(0, capacity)
        if (count == 0) return emptyList()
        val result = ArrayList<String>(minOf(count, pending.size))
        for ((key, slot) in pending) {
            if (slot.pending && key.generation == generation && key.paper == paper) {
                result.add(key.mint)
                if (result.size == count) break
            }
        }
        return result
    }

    private fun pruneExpired(nowNs: Long) {
        val it = pending.values.iterator()
        while (it.hasNext()) {
            val signal = it.next().signal
            if (signal.expiresAtNs - nowNs <= 0L) it.remove()
        }
    }

    companion object { const val WINDOW_MS = 60_000L }
}
