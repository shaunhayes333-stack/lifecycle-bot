package com.lifecyclebot.engine

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** One published answer owns its source identity. Providers never run under the journal lock here. */
internal class LatestBuySnapshot9306<T>(
    private val revision: () -> Long,
    private val ceiling: () -> Double,
    private val compute: (Int, Double?) -> Computed<T>,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onReuse: () -> Unit = {},
) {
    data class Key(val revision: Long, val cap: Int, val ceilingBits: Long)
    data class Computed<T>(val revision: Long, val byMint: Map<String, T>)
    data class Frame<T>(
        val generation: Long, val observedRevision: Long, val key: Key?,
        val byMint: Map<String, T>, val atMs: Long,
    )

    private val published = AtomicReference(Frame<T>(0L, Long.MIN_VALUE, null, emptyMap(), 0L))
    private val buildLock = Any()
    private val refreshInFlight = AtomicBoolean(false)

    fun cached(): Frame<T> = published.get()
    fun generation(): Long = published.get().generation

    fun read(limit: Int): Map<String, T> {
        val cap = limit.coerceAtLeast(1)
        // The same captured value names and validates this pass. A failed capture cannot mint a memo key.
        val capturedCeiling = try { ceiling() } catch (_: Throwable) { null }
        val bits = capturedCeiling?.toRawBits()
        fun matches(frame: Frame<T>): Boolean {
            val key = frame.key ?: return false
            return bits != null && key.cap == cap && key.ceilingBits == bits && key.revision == revision()
        }
        val first = published.get()
        if (matches(first)) {
            try { onReuse() } catch (_: Throwable) {}
            return first.byMint
        }
        return synchronized(buildLock) {
            val before = published.get()
            if (matches(before)) {
                try { onReuse() } catch (_: Throwable) {}
                return@synchronized before.byMint
            }
            val answer = compute(cap, capturedCeiling)
            val key = bits?.let { Key(answer.revision, cap, it) }
            val next = Frame(before.generation, answer.revision, key, answer.byMint, clock())
            // A reset, incremental promotion, or invalidation during the scan owns the newer UI frame.
            // A journal mutation also forbids publishing a pre-mutation answer as a fresh UI snapshot.
            if (answer.revision == revision()) published.compareAndSet(before, next)
            answer.byMint
        }
    }

    /** Existing UI policy: return its last frame immediately and coalesce refreshes off the UI thread. */
    fun scheduleRefresh(cap: Int, post: (Runnable) -> Unit): Boolean {
        if (!refreshInFlight.compareAndSet(false, true)) return false
        val task = Runnable {
            try { read(cap) } catch (_: Throwable) { /* retain the last published answer */ }
            finally { refreshInFlight.set(false) }
        }
        return try { post(task); true }
        catch (_: Throwable) { refreshInFlight.set(false); false }
    }

    fun invalidate() {
        published.updateAndGet { it.copy(key = null, atMs = 0L) }
    }

    /** Call with the journal reset under its lock; old refreshes and delayed promotions cannot restore it. */
    fun clear() {
        published.updateAndGet { Frame(it.generation + 1L, Long.MIN_VALUE, null, emptyMap(), 0L) }
    }

    /** A validated new BUY remains immediately visible, but it is not a fully validated keyed snapshot. */
    fun promote(mint: String, value: T, sourceRevision: Long, sourceGeneration: Long) {
        val now = clock()
        published.updateAndGet { before ->
            when {
                before.generation != sourceGeneration -> before
                sourceRevision < before.observedRevision -> before.copy(key = null, atMs = 0L)
                else -> Frame(before.generation, sourceRevision, null,
                    PromotedBuyMap9322.append(before.byMint, mint, value), now)
            }
        }
    }

    /** Keep immutable UI frames without copying every retained mint for each new BUY.
     * Lookup walks at most 64 promotions. Iteration materializes a detached, ordered map once;
     * every 64 promotions also compacts, so neither lookup depth nor retained changes can grow.
     * A replacement keeps its original insertion position, exactly as LinkedHashMap.put does. */
    private class PromotedBuyMap9322<T> private constructor(
        private val base: Map<String, T>,
        private val latest: Change<T>,
        private val depth: Int,
        override val size: Int,
    ) : AbstractMap<String, T>() {
        private class Change<T>(val mint: String, val value: T, val previous: Change<T>?)

        private val materialized: Map<String, T> by lazy {
            val out = LinkedHashMap(base)
            val changes = ArrayList<Change<T>>(depth)
            var change: Change<T>? = latest
            while (change != null) { changes.add(change); change = change.previous }
            for (i in changes.lastIndex downTo 0) {
                val row = changes[i]
                out[row.mint] = row.value
            }
            java.util.Collections.unmodifiableMap(out)
        }

        override val entries: Set<Map.Entry<String, T>> get() = materialized.entries

        override fun containsKey(key: String): Boolean {
            var change: Change<T>? = latest
            while (change != null) {
                if (change.mint == key) return true
                change = change.previous
            }
            return base.containsKey(key)
        }

        override fun get(key: String): T? {
            var change: Change<T>? = latest
            while (change != null) {
                if (change.mint == key) return change.value
                change = change.previous
            }
            return base[key]
        }

        companion object {
            fun <T> append(before: Map<String, T>, mint: String, value: T): Map<String, T> {
                val size = before.size + if (before.containsKey(mint)) 0 else 1
                return if (before is PromotedBuyMap9322<T> && before.depth < 64) {
                    PromotedBuyMap9322(before.base, Change(mint, value, before.latest), before.depth + 1, size)
                } else {
                    // A computed Map can be caller-owned and mutable. The old promotion copied it;
                    // detach that first base once, then share only our own immutable snapshots.
                    val base = if (before is PromotedBuyMap9322<T>) before.materialized else LinkedHashMap(before)
                    PromotedBuyMap9322(base, Change(mint, value, null), 1, size)
                }
            }
        }
    }

    companion object {
        /** Raw-tail order and count are preserved; a rejected newer BUY cannot hide an older valid BUY. */
        inline fun <T> newestValidByMint(
            rows: List<T>, cap: Int, mint: (T) -> String, isBuy: (T) -> Boolean, valid: (T) -> Boolean,
        ): Map<String, T> {
            val out = LinkedHashMap<String, T>()
            val it = rows.asReversed().iterator()
            var seen = 0
            while (it.hasNext() && seen < cap) {
                val row = it.next(); seen++
                val id = mint(row)
                if (id.isBlank() || !isBuy(row)) continue
                if (!valid(row)) continue
                if (!out.containsKey(id)) out[id] = row
            }
            return out
        }
    }
}
